package app.tagsprig;

import app.tagsprig.ui.Motion;

import app.tagsprig.ui.AlbumDialog;
import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.media.PhotoUris;
import app.tagsprig.sync.SyncActivity;
import app.tagsprig.ui.AlbumPalette;
import app.tagsprig.ui.AlbumSheet;
import app.tagsprig.ui.AlbumUi;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Optional, local semantic search. Opening this page never downloads or scans. */
public final class EnhanceActivity extends Activity {
    private static final int REFERENCE = 1, BATCH = 200, TOP = 24;
    private AlbumUi ui;
    private Session session;
    private LinearLayout body;
    private Button manage;
    private EditText input;
    private GridView resultGrid;
    private TextView status;
    private ProgressBar progress;
    private Button cancel;
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(2);

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AlbumPalette.appearance(base));
    }

    @Override protected void onCreate(Bundle saved) {
        setTheme(R.style.TagSprigTheme);
        super.onCreate(saved);
        session = (Session)getLastNonConfigurationInstance();
        if (session == null) session = new Session(getApplicationContext(), getIntent());
        ui = new AlbumUi(this);
        LinearLayout root = ui.column();
        root.setBackgroundResource(R.drawable.paper);
        root.setFocusableInTouchMode(true);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                    | WindowInsets.Type.displayCutout());
            v.setPadding(i.left + ui.dp(AlbumUi.PAGE), i.top + ui.dp(8),
                    i.right + ui.dp(AlbumUi.PAGE), i.bottom + ui.dp(12));
            return insets;
        });
        LinearLayout bar = row();
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(ui.ink);
        back.setBackground(null);
        back.setContentDescription("返回");
        Motion.feedback(back);
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back, ui.dp(56), ui.dp(AlbumUi.TARGET));
        TextView title = ui.heading("智能查找", 25);
        title.setGravity(Gravity.CENTER);
        AlbumUi.fit(title, 16, 25);
        bar.addView(title, weight());
        manage = ui.button("管理", false, this::settings);
        manage.setBackground(null);
        manage.setTextColor(ui.accent);
        bar.addView(manage, ui.dp(56), ui.dp(AlbumUi.TARGET));
        root.addView(bar);
        ui.gap(root, 4);
        body = ui.column();
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
    }

    @Override protected void onStart() {
        super.onStart();
        session.host = this;
        session.resume();
    }

    @Override protected void onStop() {
        remember();
        session.host = null;
        if (!isChangingConfigurations() && session.results) {
            session.cancel();
            session.checkScope = session.results;
        }
        body.removeAllViews();
        super.onStop();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        remember();
        return session;
    }

    @Override protected void onDestroy() {
        if (session.host == this) session.host = null;
        if (!isChangingConfigurations()) session.close();
        thumbnails.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (session.task != Task.IDLE) {
            session.cancel();
        } else if (session.results) {
            session.reset();
            render();
        } else finish();
    }

    private void remember() {
        if (input != null) session.description = input.getText().toString();
        if (resultGrid != null) session.firstVisible = resultGrid.getFirstVisiblePosition();
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    private TextView note(String text) {
        TextView t = ui.text(text, 14, false);
        t.setTextColor(ui.muted);
        t.setLineSpacing(ui.dp(3), 1);
        return t;
    }

    private void action(LinearLayout page, String text, boolean primary, Runnable callback) {
        page.addView(ui.button(text, primary, callback), -1, ui.dp(AlbumUi.TARGET));
        ui.gap(page, 10);
    }

    private String size() {
        return String.format(Locale.CHINA, "%.1f MB", EnhanceModel.SIZE / 1e6);
    }

    private void render() {
        input = null;
        resultGrid = null;
        status = null;
        progress = null;
        cancel = null;
        body.removeAllViews();
        boolean ready = EnhanceModel.ready(this);
        manage.setVisibility(ready && session.task == Task.IDLE ? View.VISIBLE : View.INVISIBLE);
        if (session.results) {
            results();
            return;
        }
        ScrollView scroll = ui.scroll();
        LinearLayout page = ui.column();
        scroll.addView(page);
        body.addView(scroll, -1, -1);
        ui.gap(page, 24);
        if (session.task != Task.IDLE) {
            page.addView(ui.heading("增强包", 23));
            addProgress(page);
            return;
        }
        if (ready) search(page);
        else install(page);
        if (!session.message.isEmpty()) {
            ui.gap(page, 6);
            page.addView(note(session.message));
        }
    }

    private void install(LinearLayout page) {
        page.addView(ui.heading("描述画面，或用照片找相似", 23));
        ui.gap(page, 10);
        page.addView(note("试试「傍晚的海边」。增强包可选，基础分类和文字识别已内置。"));
        ui.gap(page, 24);
        ui.gap(page, 6);
        ui.gap(page, 20);
        page.addView(ui.text("Chinese-CLIP  ·  约 " + size(), 16, false));
        ui.gap(page, 8);
        page.addView(note("从 Hugging Face 下载，或从已配对的电脑导入。查找在本机完成，照片和搜索词不上传。"));
        ui.gap(page, 20);
        action(page, "通过 Wi-Fi 下载", true, () -> session.install(false));
        action(page, "从电脑导入", false, this::fromComputer);
        page.addView(note("从电脑导入时，请连接同一 Wi-Fi，并在 Windows 版「智能查找」中允许已配对手机获取增强模型。"));
    }

    private void fromComputer() {
        if (!getSharedPreferences("phone-link", MODE_PRIVATE).contains("pin")) {
            new AlbumDialog.Builder(this).setTitle("尚未配对电脑")
                    .setMessage("在 Windows 版 tagsprig 的「手机同步」中开始配对，再回到这里导入增强包。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("去配对", (d,w) -> startActivity(new Intent(this, SyncActivity.class))).show();
            return;
        }
        session.install(true);
    }

    private void settings() {
        AlbumSheet sheet = new AlbumSheet(this, "增强包  ·  " + size());
        TextView info = note("Chinese-CLIP 已安装。仅在主动查找时处理可访问的照片。");
        info.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14));
        sheet.add(info);
        sheet.action("移除增强包", 0, () -> new AlbumDialog.Builder(this).setTitle("移除增强包？")
                .setMessage("清除本次搜索结果并释放模型空间。保留原图、筛选组和内置识别。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移除", (d,w) -> session.remove()).show());
        sheet.show("关闭", null);
    }

    private void search(LinearLayout page) {
        if (session.reference == null) {
            page.addView(ui.heading("描述你想找的画面", 22));
            ui.gap(page, 16);
            input = new EditText(this);
            input.setSingleLine();
            input.setText(session.description);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
            input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            input.setOnEditorActionListener((v, id, event) -> {
                if (id != EditorInfo.IME_ACTION_SEARCH) return false;
                startSearch();
                return true;
            });
            page.addView(ui.searchBox(input, "画面描述", ui.surface));
            ui.gap(page, 12);
            action(page, "查找", true, this::startSearch);
            action(page, "以图搜图", false, this::pick);
        } else {
            page.addView(ui.heading("找相似照片", 22));
            ui.gap(page, 16);
            LinearLayout row = row();
            ImageView image = new ImageView(this);
            row.addView(image, ui.dp(72), ui.dp(72));
            thumbnail(image, session.reference, "已选照片", ui.dp(100));
            ui.gap(row, 12);
            row.addView(ui.button("更换照片", false, this::pick), weight());
            page.addView(row);
            ui.gap(page, 16);
            action(page, "查找相似照片", true, this::startSearch);
            action(page, "改用画面描述", false, () -> { session.reference = null; render(); });
        }
        String scope = session.filter.values.isEmpty() ? "全部可访问照片" : session.filter.summary();
        page.addView(note("查找范围 · " + scope + "\n每批最多 " + BATCH + " 张，优先展示最相关的照片，可展开至前 " + TOP + " 张。"));
    }

    private void pick() {
        remember();
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), REFERENCE);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "无法打开系统选图器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REFERENCE || result != RESULT_OK) return;
        List<Uri> selected = PhotoUris.selection(data);
        if (selected.isEmpty()) return;
        session.reference = selected.get(0);
        session.message = "";
        if (session.host == this) render();
    }

    private void startSearch() {
        if (session.task != Task.IDLE) return;
        remember();
        if (session.reference == null && session.description.trim().isEmpty()) {
            input.setError("请输入画面描述");
            return;
        }
        android.view.WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) controller.hide(WindowInsets.Type.ime());
        session.start();
    }

    private void addProgress(LinearLayout page) {
        ui.gap(page, 12);
        status = note("");
        page.addView(status);
        ui.gap(page, 8);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        page.addView(progress, -1, ui.dp(8));
        app.tagsprig.ui.Motion.enter(progress, 4);
        ui.gap(page, 12);
        if (session.task != Task.REMOVE) {
            cancel = ui.button(session.task == Task.INSTALL ? "取消" : "停止", false, session::cancel);
            page.addView(cancel, -1, ui.dp(AlbumUi.TARGET));
        }
        updateProgress();
    }

    private void updateProgress() {
        if (status == null) return;
        status.setText(session.stopping ? "正在停止…" : session.message);
        progress.setIndeterminate(session.total == 0);
        if (session.total > 0) progress.setProgress((int)(session.done * 1000L / session.total), app.tagsprig.ui.Motion.enabled(this));
        if (cancel != null) cancel.setEnabled(!session.stopping);
    }

    private void results() {
        ui.gap(body, 14);
        TextView title = ui.heading(session.reference == null ? session.description : "相似照片", 20);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        if (session.task != Task.IDLE) {
            body.addView(title);
            addProgress(body);
            return;
        }
        LinearLayout row = row();
        row.addView(title, weight());
        Button change = ui.button("重新查找", false, this::onBackPressed);
        change.setBackground(null);
        change.setTextColor(ui.accent);
        row.addView(change, -2, ui.dp(AlbumUi.TARGET));
        body.addView(row);
        List<Match> hits = session.best;
        int near = 0;
        while (near < hits.size() && SemanticEngine.nearBest(hits.get(0).score, hits.get(near).score,
                session.reference != null)) near++;
        int count = session.expanded ? hits.size() : near;
        LinearLayout info = row();
        info.addView(note(session.message + (count == 0 ? "  ·  暂无结果" : "  ·  显示 " + count + " 张")), weight());
        if (near < hits.size()) {
            Button more = ui.button(session.expanded ? "收起" : "展开其余 " + (hits.size() - near) + " 张", false, () -> {
                session.expanded = !session.expanded;
                session.firstVisible = 0;
                render();
            });
            more.setBackground(null);
            more.setTextColor(ui.accent);
            info.addView(more, -2, ui.dp(AlbumUi.TARGET));
        }
        body.addView(info);
        ui.gap(body, 10);
        GridView grid = new GridView(this);
        grid.setVerticalScrollBarEnabled(false);
        grid.setNumColumns(getResources().getConfiguration().screenWidthDp >= 600 ? 5 : 3);
        grid.setHorizontalSpacing(ui.dp(2));
        grid.setVerticalSpacing(ui.dp(2));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return count; }
            @Override public Photo getItem(int i) { return hits.get(i).photo; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                ImageView image = recycled == null ? new ImageView(EnhanceActivity.this) : (ImageView)recycled;
                int side = Math.max(ui.dp(60), grid.getColumnWidth());
                image.setLayoutParams(new AbsListView.LayoutParams(-1, side));
                Photo p = getItem(i);
                thumbnail(image, p.uri, p.name, Math.min(600, side * 3 / 2));
                return image;
            }
        });
        grid.setOnItemClickListener((parent, v, i, id) -> open(hits.get(i).photo));
        body.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        resultGrid = grid;
        if (session.firstVisible > 0) grid.setSelection(session.firstVisible);
        if (session.offset < session.photos.size())
            action(body, "继续下一批", true, session::next);
    }

    private void thumbnail(ImageView image, Uri uri, String name, int edge) {
        image.setImageDrawable(null);
        image.setBackgroundColor(ui.pale);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setContentDescription(name);
        if (image.getTag() instanceof Future) ((Future<?>)image.getTag()).cancel(false);
        image.setTag(R.id.smart_bound_photo, uri);
        image.setTag(thumbnails.submit(() -> {
            try {
                Bitmap b = PhotoUris.preview(this, uri, edge);
                runOnUiThread(() -> {
                    if (!isDestroyed() && uri.equals(image.getTag(R.id.smart_bound_photo))) image.setImageBitmap(b);
                });
            } catch (Exception ignored) { /* The photo may no longer be accessible. */ }
        }));
    }

    private void open(Photo photo) {
        try {
            ClipData clip = PhotoActions.build(this, Collections.singletonList(photo)).getClipData();
            Uri uri = clip.getItemAt(0).getUri();
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*");
            view.setClipData(clip);
            startActivity(view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            session.library.recordVisit(photo);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "无法打开照片，请检查访问权限和看图应用", Toast.LENGTH_SHORT).show();
        }
    }

    private enum Task { IDLE, INSTALL, REMOVE, READ, SEARCH }

    private static final class Match {
        final Photo photo;
        final float score;
        Match(Photo photo, float score) { this.photo = photo; this.score = score; }
    }

    /** Retain a single foreground operation on rotation, never the old Activity or its views. */
    private static final class Session implements GalleryLibrary.Listener {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final GalleryLibrary library;
        private final PhotoFilter filter;
        private final Context app;
        private EnhanceActivity host;
        private Task task = Task.IDLE;
        private volatile boolean stopping, closed;
        private String description = "", message = "";
        private Uri reference;
        private long total, done;
        private boolean results, checkScope, expanded;
        private int offset, skipped, firstVisible;
        private List<Photo> photos = Collections.emptyList();
        private List<Match> best = Collections.emptyList();

        Session(Context app, Intent intent) {
            this.app = app;
            worker.execute(() -> EnhanceModel.discardInterrupted(app));
            library = new GalleryLibrary(app);
            filter = new PhotoFilter(app, intent.getBundleExtra("filter"));
            String uri = intent.getStringExtra("reference");
            if (uri != null) reference = Uri.parse(uri);
        }

        void reset() {
            photos = Collections.emptyList();
            best = Collections.emptyList();
            offset = skipped = firstVisible = 0;
            results = false;
            expanded = false;
            checkScope = false;
            message = "";
        }

        private void begin(Task kind, String text, long size) {
            task = kind;
            message = text;
            total = size;
            done = 0;
            stopping = false;
            if (host != null) host.render();
        }

        private void update(long value, String text) {
            main.post(() -> {
                if (closed) return;
                done = value;
                message = text;
                if (host != null) host.updateProgress();
            });
        }

        private void finish(String text) {
            if (closed) return;
            task = Task.IDLE;
            stopping = false;
            message = text;
            resume();
        }

        void resume() {
            if (host == null) return;
            if (task == Task.IDLE && checkScope) {
                // Coming back from a viewer or Settings can change selected-photo access.
                // Only refresh metadata here. Never resume model inference automatically.
                begin(Task.READ, "正在检查照片访问范围…", 0);
                library.load(GallerySection.PHOTOS, SmartEngine.readPhotos(app), this);
            } else host.render();
        }

        private boolean active() { return !closed && !stopping; }

        void cancel() {
            if (task == Task.READ) {
                library.cancel();
                reset();
                finish("搜索已停止");
            } else if (task == Task.INSTALL || task == Task.SEARCH) {
                stopping = true;
                if (host != null) host.updateProgress();
            }
        }

        void close() {
            closed = true;
            library.close();
            worker.shutdownNow();
        }

        private static String failure(Throwable error, String fallback) {
            String detail = error.getMessage();
            return detail != null && detail.length() < 100 && detail.matches(".*[一-龥].*") ? detail : fallback;
        }

        void install(boolean pc) {
            if (task != Task.IDLE) return;
            String label = pc ? "从电脑导入" : "正在下载";
            begin(Task.INSTALL, label + "…", EnhanceModel.SIZE);
            worker.execute(() -> {
                try {
                    long[] reported = {-1};
                    EnhanceModel.install(app, pc, bytes -> {
                        long percentage = bytes * 100 / EnhanceModel.SIZE;
                        if (percentage == reported[0]) return;
                        reported[0] = percentage;
                        update(bytes, bytes >= EnhanceModel.SIZE ? "正在校验增强包…" :
                                String.format(Locale.CHINA, "%s  ·  %.1f / %.1f MB", label,
                                        bytes / 1e6, EnhanceModel.SIZE / 1e6));
                    }, this::active);
                    main.post(() -> finish(EnhanceModel.ready(app) ? "增强包已安装" : "已取消"));
                } catch (Exception | LinkageError e) {
                    String reason = failure(e, pc ? "导入失败，请确认电脑已开启接收且已安装增强包" :
                            "下载失败，请检查 Wi-Fi 和可用空间，或从电脑导入");
                    main.post(() -> finish(stopping ? "已取消" : reason));
                }
            });
        }

        void remove() {
            if (task != Task.IDLE) return;
            reset();
            description = "";
            reference = null;
            begin(Task.REMOVE, "正在移除增强包…", 0);
            worker.execute(() -> {
                try {
                    EnhanceModel.remove(app);
                    main.post(() -> finish("增强包已移除"));
                } catch (Exception e) {
                    main.post(() -> finish("未能移除增强包，请稍后重试"));
                }
            });
        }

        void start() {
            reset();
            results = true;
            begin(Task.READ, "正在读取可访问的照片…", 0);
            library.load(GallerySection.PHOTOS, SmartEngine.readPhotos(app), this);
        }

        @Override public void onError() {
            reset();
            finish("无法读取照片，请返回照片页检查权限或文件夹");
        }

        @Override public void onPhotos(List<Photo> items) {
            if (closed || task != Task.READ) return;
            items = filter.apply(items);
            if (items.isEmpty()) {
                reset();
                finish(filter.values.isEmpty() ? "暂无可访问的照片，请先在照片页授权或导入" :
                        "当前范围没有照片，请返回照片页调整筛选条件");
                return;
            }
            if (checkScope) {
                checkScope = false;
                boolean same = photos.size() == items.size();
                for (int i = 0; same && i < offset; i++) {
                    Photo before = photos.get(i), now = items.get(i);
                    same = before.identity.equals(now.identity) && before.modified == now.modified
                            && before.generation == now.generation && before.bytes == now.bytes;
                }
                if (!same) {
                    reset();
                    finish("可访问的照片已变化，请重新查找");
                } else {
                    photos = items;
                    finish(summary());
                }
                return;
            }
            photos = items;
            next();
        }

        void next() {
            if ((task != Task.IDLE && task != Task.READ) || offset >= photos.size()) return;
            firstVisible = 0;
            int end = Math.min(offset + BATCH, photos.size());
            begin(Task.SEARCH, "准备在本机搜索…", end - offset);
            worker.execute(() -> rank(end));
        }

        private void rank(int end) {
            int position = offset, errors = skipped;
            List<Match> top = new ArrayList<>(best);
            try (SemanticEngine engine = new SemanticEngine(app)) {
                float[] query = reference == null ? engine.text(description.trim()) : engine.image(reference);
                Uri original = reference;
                if (reference != null) {
                    try {
                        Uri media = MediaStore.getMediaUri(app, reference);
                        if (media != null) original = media;
                    } catch (RuntimeException ignored) { /* Some document providers cannot resolve a media URI. */ }
                }
                while (position < end && active()) {
                    Photo p = photos.get(position++);
                    if (p.uri.equals(reference) || p.uri.equals(original)) continue;
                    try {
                        float score = SemanticEngine.similarity(query, engine.image(p));
                        if (!Float.isFinite(score)) { errors++; continue; }
                        int i = 0;
                        while (i < top.size() && top.get(i).score >= score) i++;
                        if (i < TOP) {
                            top.add(i, new Match(p, score));
                            if (top.size() > TOP) top.remove(TOP);
                        }
                    } catch (Exception unavailable) {
                        if (!active()) { position--; break; }
                        errors++;
                    }
                    if ((position - offset) % 2 == 0 || position == end)
                        update(position - offset, "已搜索 " + position + " / " + photos.size() + " 张");
                }
            } catch (Exception | LinkageError e) {
                String reason = failure(e, reference == null ? "无法搜索，请检查增强包或换个描述" :
                        "无法搜索，请检查增强包或重新选图");
                main.post(() -> {
                    if (closed) return;
                    reset();
                    finish(stopping ? "搜索已停止" : reason);
                });
                return;
            }
            int count = position, unavailable = errors;
            main.post(() -> {
                if (closed) return;
                offset = count;
                skipped = unavailable;
                best = top;
                finish(summary());
            });
        }

        private String summary() {
            String text = (stopping ? "已停止" : "已查找") + "  " + offset + " / " + photos.size() + " 张";
            if (skipped > 0) text += "  ·  跳过 " + skipped;
            return text;
        }
    }
}
