package app.tagsprig;

import app.tagsprig.ui.Motion;

import app.tagsprig.ui.AlbumDialog;
import android.Manifest.permission;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import app.tagsprig.GalleryLibrary.Photo;
import android.content.SharedPreferences;
import app.tagsprig.ui.AlbumPalette;
import app.tagsprig.ui.AlbumUi;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;

/** A bounded, user-initiated, picking session. */
public final class PickActivity extends Activity implements GalleryLibrary.Listener {
    private AlbumUi ui;
    private LinearLayout root;
    private GalleryLibrary library;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService analysis = Executors.newSingleThreadExecutor();
    private final PickDetails details = new PickDetails();
    private final Map<String,Boolean> choices = new HashMap<>();
    private final Deque<Change> history = new ArrayDeque<>();
    private final SimpleDateFormat date = new SimpleDateFormat("yyyy年M月d日", Locale.CHINA);
    private List<Photo> all = Collections.emptyList(), batch = Collections.emptyList();
    private List<PickGroups> groups = Collections.emptyList();
    private int offset, scrollY;
    private volatile int generation;
    private ScrollView scroll;
    private Photo current;
    // Only accessed by the decoding worker. Hold at most one preview ahead.
    private Photo ahead;
    private Bitmap preview;
    private boolean review, busy;
    private PickTrash pending;
    private String resumePhoto;
    private boolean sessions;
    private PhotoFilter filter;
    private SharedPreferences progress;
    private String first;

    private static final class Change {
        final Photo photo;
        final Boolean before;
        Change(Photo photo, Boolean before) { this.photo = photo; this.before = before; }
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AlbumPalette.appearance(base));
    }

    @Override protected void onCreate(Bundle saved) {
        setTheme(app.tagsprig.R.style.TagSprigTheme);
        super.onCreate(saved);
        ui = new AlbumUi(this);
        root = ui.column();
        root.setBackgroundResource(app.tagsprig.R.drawable.paper);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets pad = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(pad.left + ui.dp(16), pad.top + ui.dp(4), pad.right + ui.dp(16), pad.bottom + ui.dp(12));
            return insets;
        });
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
        library = new GalleryLibrary(this);
        filter = new PhotoFilter(this, getIntent().getBundleExtra("filter"));
        progress = getSharedPreferences("pick-progress", MODE_PRIVATE);
        if (saved == null) {
            if (filter.scope().equals(progress.getString("scope", null))) {
                sessions = progress.getBoolean("sessions",false);
                first = progress.getString("first",null);
                offset = progress.getInt("offset",0);
                resumePhoto = progress.getString("current",null);
                for (String key : progress.getStringSet("keep",Collections.emptySet())) choices.put(key,true);
                for (String key : progress.getStringSet("remove",Collections.emptySet())) choices.put(key,false);
            }
        } else {
            sessions = saved.getBoolean("sessions");
            offset = saved.getInt("offset");
            scrollY = saved.getInt("scroll");
            resumePhoto = saved.getString("current");
            review = saved.getBoolean("review");
            Bundle marks = saved.getBundle("marks");
            for (String key : marks.keySet()) choices.put(key, marks.getBoolean(key));
            if (saved.containsKey("pending")) {
                pending = new PickTrash(this, saved.getBundle("pending"));
                busy = true;
                loading("等待系统确认…");
                return;
            }
        }
        load();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("sessions",sessions);
        out.putInt("offset", offset);
        out.putInt("scroll", scroll == null ? scrollY : scroll.getScrollY());
        out.putString("current", current == null ? resumePhoto : current.identity);
        out.putBoolean("review", review);
        Bundle marks = new Bundle();
        choices.forEach(marks::putBoolean);
        out.putBundle("marks", marks);
        if (pending != null) out.putBundle("pending", pending.save());
    }

    private boolean granted(String name) {
        return checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED;
    }

    private void load() {
        groups = Collections.emptyList();
        loading("正在读取照片…");
        boolean read = granted(Build.VERSION.SDK_INT >= 33 ? permission.READ_MEDIA_IMAGES : permission.READ_EXTERNAL_STORAGE)
                || (Build.VERSION.SDK_INT >= 34 && granted(permission.READ_MEDIA_VISUAL_USER_SELECTED));
        library.load(GallerySection.PHOTOS, read, this);
    }

    @Override public void onError() { loading("无法读取照片，请返回照片页检查授权"); }

    @Override public void onPhotos(List<Photo> photos) {
        all = filter.apply(photos);
        if (first != null && (!choices.isEmpty() || resumePhoto != null) && all.size() > PickGroups.LIMIT) {
            for (int i = 0; i < all.size(); i++) if (first.equals(all.get(i).identity)) {
                offset = i;
                break;
            }
            first = null;
        }
        if (all.isEmpty()) {
            loading(filter.values.isEmpty() ? "暂无可挑选的照片，请先在照片页授权或导入" : "当前筛选没有照片，请返回调整");
            return;
        }
        group(offset < all.size() ? offset : 0);
    }

    private void group(int start) {
        offset = start;
        history.clear();
        batch = new ArrayList<>(all.subList(start, Math.min(start + PickGroups.LIMIT, all.size())));
        Set<String> ids = new HashSet<>();
        for (Photo p : batch) ids.add(p.identity);
        choices.keySet().retainAll(ids);
        TextView status = loading("正在本机分组…");
        int token = generation;
        List<Photo> input = batch;
        worker.execute(() -> {
            try {
                int[] done = {0};
                List<PickGroups> result = sessions ? PickGroups.sessions(input) : PickGroups.build(this, input, step -> {
                    int count = done[0] += step;
                    if (count % 5 == 0) runOnUiThread(() -> {
                        if (token == generation) status.setText(getString(R.string.pick_progress, count, input.size()));
                    });
                });
                runOnUiThread(() -> {
                    if (token != generation) return;
                    groups = result;
                    String saved = resumePhoto;
                    resumePhoto = null;
                    if (saved != null) {
                        for (PickGroups g : groups) for (Photo p : g.photos)
                            if (p.identity.equals(saved)) { showPhoto(g, p); return; }
                    }
                    if (review && marked(batch) > 0) summary();
                    else overview();
                });
            } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        });
    }

    private int marked(List<Photo> list) {
        int n = 0;
        for (Photo p : list) if (choices.containsKey(p.identity)) n++;
        return n;
    }

    private List<Photo> selected(boolean keep) {
        List<Photo> result = new ArrayList<>();
        for (Photo p : batch) if (Boolean.valueOf(keep).equals(choices.get(p.identity))) result.add(p);
        return result;
    }

    private void clear() {
        generation++;
        root.removeAllViews();
        if (scroll != null) scrollY = scroll.getScrollY();
        scroll = null;
        current = null;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void fill(LinearLayout parent, View child) {
        parent.addView(child, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
    }

    private Button link(String label, Runnable action) {
        Button b = ui.button(label, false, action);
        b.setTextColor(ui.accent);
        b.setBackground(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private void header(String title, String back, Button end) {
        LinearLayout bar = row();
        bar.addView(link("‹  " + back, this::onBackPressed));
        TextView label = ui.text(title, 16, true);
        label.setGravity(Gravity.CENTER);
        fill(bar, label);
        if (end != null) bar.addView(end);
        else bar.addView(new Space(this), ui.dp(62), 1);
        root.addView(bar, MATCH_PARENT, ui.dp(48));
    }

    private TextView loading(String message) {
        clear();
        if (!busy) header("", "照片", null);
        TextView status = ui.text(message, 16, false);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(ui.muted);
        root.addView(status, MATCH_PARENT, MATCH_PARENT);
        return status;
    }

    private LinearLayout content() {
        LinearLayout list = ui.column();
        ScrollView container = ui.scroll();
        container.addView(list);
        root.addView(container, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        return list;
    }

    private TextView caption(String text) {
        TextView t = ui.text(text, 14, false);
        t.setTextColor(ui.muted);
        return t;
    }

    private String day(Photo photo) { return photo.time > 0 ? date.format(new Date(photo.time)) : "日期未知"; }

    private void range() {
        String[] pages = new String[(all.size() + PickGroups.LIMIT - 1) / PickGroups.LIMIT];
        for (int i = 0; i < pages.length; i++) {
            int first = i * PickGroups.LIMIT, last = Math.min(first + PickGroups.LIMIT, all.size());
            pages[i] = (first + 1) + " – " + last + "     " + day(all.get(first));
        }
        new AlbumDialog.Builder(this).setTitle("按时间从新到旧").setItems(pages, (dialog, i) -> {
            if (offset != i * PickGroups.LIMIT) leave(() -> {
                scrollY = 0;
                choices.clear();
                group(i * PickGroups.LIMIT);
            });
        }).show();
    }

    private void overview() {
        clear();
        worker.execute(() -> { preview = null; ahead = null; });
        review = false;
        header("", "照片", all.size() > batch.size() ? link("切换范围", this::range) : null);
        LinearLayout list = content();
        scroll = (ScrollView) list.getParent();
        ScrollView view = scroll;
        LinearLayout heading = row();
        TextView title = ui.heading("挑片",34);
        AlbumUi.fit(title,18,34);
        fill(heading, title);
        if (!choices.isEmpty()) heading.addView(link("重新挑选", () -> leave(() -> {
            choices.clear();
            history.clear();
            overview();
        })));
        list.addView(heading,MATCH_PARENT,ui.dp(50));
        ui.gap(list, 4);
        String scope = all.size() == batch.size() ? batch.size() + " 张照片"
                : "第 " + (offset + 1) + " – " + (offset + batch.size()) + " 张";
        list.addView(caption(scope + "   ·   " + groups.size() + " 组   ·   已挑 " + marked(batch) + " 张"));
        if (!filter.values.isEmpty()) {
            TextView rules = caption(filter.summary());
            rules.setMaxLines(2);
            rules.setEllipsize(android.text.TextUtils.TruncateAt.END);
            list.addView(rules);
        }
        LinearLayout modes = row();
        fill(modes, ui.button("相似照片", !sessions, () -> { if (sessions) { sessions = false; group(offset); } }));
        ui.gap(modes, 4);
        fill(modes, ui.button("拍摄场次", sessions, () -> { if (!sessions) { sessions = true; group(offset); } }));
        ui.gap(list, 14);
        modes.setBackground(ui.bg(ui.pale, AlbumUi.RADIUS));
        modes.setPadding(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4));
        for (int i : new int[]{0,2}) {
            boolean active = (i == 2) == sessions;
            Button mode = (Button)modes.getChildAt(i);
            mode.setSelected(active);
            mode.setBackground(active ? ui.bg(ui.surface,8) : null);
            mode.setTextColor(active ? ui.accent : ui.muted);
        }
        list.addView(modes, MATCH_PARENT, ui.dp(56));
        ui.gap(list, 12);
        for (PickGroups g : groups) {
            LinearLayout card = ui.column();
            LinearLayout strip = row();
            for (int i = 0; i < Math.min(g.photos.size(), 3); i++) {
                if (i > 0) ui.gap(strip, 3);
                fill(strip, thumbnail(g.photos.get(i)));
            }
            strip.setBackground(ui.bg(ui.pale,AlbumUi.PHOTO));
            strip.setClipToOutline(true);
            LinearLayout info = row();
            info.setPadding(0, 0, ui.dp(2), 0);
            int count = marked(g.photos);
            TextView name = ui.heading(!sessions && g.singles ? "其他单张" : day(g.photos.get(0)), 18);
            AlbumUi.fit(name,12,18);
            name.setGravity(Gravity.CENTER_VERTICAL);
            fill(info, name);
            TextView progress = caption((count == g.photos.size() ? "已完成" : count == 0
                    ? g.photos.size() + " 张" : count + " / " + g.photos.size()) + "   ›");
            if (count > 0) progress.setTextColor(ui.accent);
            info.addView(progress);
            card.addView(info, MATCH_PARENT, ui.dp(50));
            card.addView(strip, MATCH_PARENT, ui.dp(124));
            Motion.feedback(card);
            card.setOnClickListener(v -> {
                for (Photo p : g.photos) if (!choices.containsKey(p.identity)) { showPhoto(g, p); return; }
                showPhoto(g, g.photos.get(0));
            });
            list.addView(card);
            ui.gap(list, 20);
            ui.rule(list,0);
        }
        view.post(() -> view.scrollTo(0, scrollY));
        if (marked(batch) != 0) {
            ui.gap(root, 8);
            root.addView(ui.button("查看结果   ·   保留 " + selected(true).size() + "   待删除 " + selected(false).size(),
                    true, this::summary), MATCH_PARENT, ui.dp(52));
        }
    }

    private ImageView thumbnail(Photo photo) {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(ui.pale);
        int token = generation;
        worker.execute(() -> {
            if (token != generation) return;
            try {
                Bitmap thumb = PickGroups.decode(this, photo.uri, 232);
                runOnUiThread(() -> { if (token == generation) image.setImageBitmap(thumb); });
            } catch (IOException | RuntimeException ignored) { }
        });
        return image;
    }

    private void showPhoto(PickGroups g, Photo photo) {
        clear();
        review = false;
        current = photo;
        int token = generation;
        int position = g.photos.indexOf(photo);
        header((position + 1) + " / " + g.photos.size(), "分组", link("跳过", () -> next(g, position)));
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(g.photos.size());
        progress.setProgress(position + 1);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.accent));
        root.addView(progress, MATCH_PARENT, ui.dp(6));
        Boolean mark = choices.get(photo.identity);
        TextView state = caption(mark == null ? day(photo) : mark ? "已保留" : "待删除");
        if (g.photos.size() > 1) {
            state.append("    ·    同屏对比  ›");
            state.setTextColor(ui.accent);
            Photo other = g.photos.get(position + 1 < g.photos.size() ? position + 1 : position - 1);
            Motion.feedback(state);
            state.setOnClickListener(v -> new PhotoCompare(this, ui, worker, photo, other,
                    chosen -> showPhoto(g, chosen)));
        }
        state.setGravity(Gravity.CENTER);
        AlbumUi.fit(state,11,14);
        root.addView(state, MATCH_PARENT, ui.dp(48));
        ui.gap(root, 8);
        SwipePhoto card = new SwipePhoto(this, ui, keep -> {
            if (token != generation) return;
            change(photo, keep);
            next(g, position);
        });
        root.addView(card, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        TextView hint = caption("正在读取照片…");
        hint.setGravity(Gravity.CENTER);
        root.addView(hint, MATCH_PARENT, ui.dp(48));
        LinearLayout actions = row();
        Button keep = ui.button("←  左滑保留", false, () -> card.choose(true));
        keep.setTextColor(ui.accent);
        fill(actions, keep);
        actions.addView(undoButton());
        Button remove = ui.button("右滑待删  →", false, () -> card.choose(false));
        remove.setBackground(ui.bg(getColor(R.color.danger_tint), AlbumUi.RADIUS));
        remove.setTextColor(getColor(R.color.danger));
        fill(actions, remove);
        root.addView(actions, MATCH_PARENT, ui.dp(52));
        keep.setEnabled(false);
        remove.setEnabled(false);
        worker.execute(() -> {
            if (token != generation) return;
            try {
                Bitmap cached = ahead == photo ? preview : null;
                preview = null;
                ahead = null;
                Bitmap bitmap = cached != null ? cached : PickGroups.decode(this, photo.uri, 1600);
                runOnUiThread(() -> {
                    if (token != generation) return;
                    card.show(bitmap, photo.name);
                    keep.setEnabled(true);
                    remove.setEnabled(true);
                    hint.setText("双击照片放大查看");
                    analysis.execute(() -> {
                        if (token != generation) return;
                        try {
                            String advice = details.inspect(bitmap);
                            runOnUiThread(() -> { if (token == generation) hint.setText(advice); });
                        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    });
                });
                if (token == generation && position + 1 < g.photos.size()) {
                    Photo following = g.photos.get(position + 1);
                    try {
                        Bitmap nextPreview = PickGroups.decode(this, following.uri, 1600);
                        if (token == generation) {
                            preview = nextPreview;
                            ahead = following;
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // Retry when the user opens the photo.
                    }
                }
            } catch (IOException | RuntimeException failed) {
                runOnUiThread(() -> { if (token == generation) hint.setText("无法打开这张照片，请点右上角跳过"); });
            }
        });
    }

    private void next(PickGroups g, int position) {
        if (position + 1 < g.photos.size()) {
            showPhoto(g, g.photos.get(position + 1));
            return;
        }
        if (marked(batch) == batch.size()) summary();
        else overview();
    }

    private void change(Photo photo, Boolean value) {
        Boolean previous = value == null ? choices.remove(photo.identity) : choices.put(photo.identity, value);
        if (!Objects.equals(previous, value)) history.push(new Change(photo, previous));
    }

    private Button undoButton() {
        Button undo = link("撤销", () -> {
            if (history.isEmpty()) return;
            Change last = history.pop();
            if (last.before == null) choices.remove(last.photo.identity);
            else choices.put(last.photo.identity, last.before);
            for (PickGroups g : groups) if (g.photos.contains(last.photo)) { showPhoto(g, last.photo); return; }
        });
        undo.setEnabled(!history.isEmpty());
        if (!undo.isEnabled()) undo.setTextColor(ui.muted);
        return undo;
    }

    private void summary() {
        clear();
        review = true;
        worker.execute(() -> { preview = null; ahead = null; });
        header("", "分组", undoButton());
        LinearLayout list = content();
        list.addView(ui.heading("挑片结果", 30));
        ui.gap(list, 6);
        list.addView(caption("轻点照片可撤回标记，原图暂未改动"));
        List<Photo> remove = selected(false), kept = selected(true);
        section(list, "待删除", remove);
        section(list, "已保留", kept);
        if (!kept.isEmpty()) {
            ui.gap(root, 8);
            LinearLayout actions = row();
            fill(actions,ui.button("存入已挑选",true,() -> {
                filter.savePicks(kept);
                Toast.makeText(this,"已存入「相册 · 已挑选」",Toast.LENGTH_SHORT).show();
            }));
            ui.gap(actions,8);
            fill(actions,ui.button("分享 " + kept.size() + " 张",false,() -> PhotoActions.share(this,kept)));
            root.addView(actions,MATCH_PARENT,ui.dp(48));
        }
        if (!remove.isEmpty()) {
            ui.gap(root, 8);
            Button trash = ui.button("移入最近回收   ·   " + remove.size() + " 张", false,
                    () -> confirm(remove));
            trash.setTextColor(getColor(R.color.danger));
            trash.setBackground(ui.bg(getColor(R.color.danger_tint), AlbumUi.RADIUS));
            root.addView(trash, MATCH_PARENT, ui.dp(52));
        }
    }

    private void section(LinearLayout list, String title, List<Photo> photos) {
        if (photos.isEmpty()) return;
        ui.gap(list, 20);
        list.addView(ui.heading(title + "   " + photos.size(), 19));
        for (int i = 0; i < photos.size(); i += 3) {
            LinearLayout line = row();
            for (int j = 0; j < 3; j++) {
                if (j > 0) ui.gap(line, 6);
                if (i + j >= photos.size()) { fill(line, new Space(this)); continue; }
                Photo p = photos.get(i + j);
                ImageView image = thumbnail(p);
                image.setContentDescription("撤回" + title + "标记 " + p.name);
                image.setBackground(ui.bg(ui.pale, AlbumUi.PHOTO));
                image.setClipToOutline(true);
                Motion.feedback(image);
                image.setOnClickListener(v -> {
                    change(p, null);
                    if (marked(batch) == 0) overview(); else summary();
                });
                fill(line, image);
            }
            ui.gap(list, 6);
            list.addView(line, MATCH_PARENT, ui.dp(110));
        }
    }

    private void confirm(List<Photo> remove) {
        boolean folder = false, allMedia = true;
        for (Photo p : remove) {
            folder |= p.document;
            allMedia &= !p.document && p.localId == null;
        }
        if (allMedia) {
            moveToTrash(remove);
            return;
        }
        String body = "可在 tagsprig 最近回收中恢复。" + (folder ? "授权文件夹中的原件会留在原处。" : "");
        new AlbumDialog.Builder(this).setTitle("将 " + remove.size() + " 张照片移入最近回收？")
                .setMessage(body).setNegativeButton("取消", null)
                .setPositiveButton("移入回收", (dialog, which) -> moveToTrash(remove)).show();
    }

    private void moveToTrash(List<Photo> remove) {
        busy = true;
        loading("正在保存可恢复副本…");
        new PickTrash(this, null).start(remove);
    }

    void waiting(PickTrash trash) { pending = trash; }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PickTrash.REQUEST && pending != null) {
            pending.result(result);
            pending = null;
        }
    }

    void completed(boolean reload, String notice) {
        if (isDestroyed()) return;
        busy = false;
        Toast.makeText(this, notice, Toast.LENGTH_SHORT).show();
        if (reload) {
            choices.values().removeIf(value -> !value);
            history.clear();
            load();
        } else if (batch.isEmpty()) load();
        else summary();
    }

    private void leave(Runnable action) {
        if (choices.isEmpty()) { action.run(); return; }
        new AlbumDialog.Builder(this).setTitle("结束本轮挑片？")
                .setMessage("本轮标记会清除，待删除的照片仍在原处。")
                .setNegativeButton("继续挑片", null).setPositiveButton("结束", (dialog, which) -> action.run()).show();
    }

    @Override public void onBackPressed() {
        if (busy) return;
        if (current != null || (review && !groups.isEmpty())) overview();
        else finish();
    }

    @Override protected void onPause() {
        super.onPause();
        if (batch.isEmpty()) return;
        Set<String> keep = new HashSet<>(), remove = new HashSet<>();
        choices.forEach((id,value) -> (value ? keep : remove).add(id));
        progress.edit().clear().putString("scope",filter.scope()).putBoolean("sessions", sessions)
                .putInt("offset",offset).putString("first",batch.get(0).identity)
                .putString("current", current == null ? null : current.identity)
                .putStringSet("keep",keep).putStringSet("remove",remove).apply();
    }

    @Override protected void onDestroy() {
        generation++;
        library.close();
        worker.shutdownNow();
        analysis.execute(details::close);
        analysis.shutdown();
        super.onDestroy();
    }
}
