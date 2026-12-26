package app.tagsprig;

import app.tagsprig.ui.AlbumDialog;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.ui.*;
import java.time.*;
import java.util.*;

final class PhotoFilter {
    static final String PICKS = "已挑选";
    private static final List<String> BUILTIN = Arrays.asList("收藏", "灵感", PICKS);
    private static final String[] KEYS = {"相册","时间","文件夹","格式","画幅","大小"};
    private final SharedPreferences albums;
    final Bundle values;

    PhotoFilter(Context c, Bundle saved) {
        albums = c.getSharedPreferences("photo-albums", 0);
        values = saved == null ? new Bundle() : new Bundle(saved);
    }

    private Set<String> read(String key) {
        return albums.getStringSet(key, Collections.emptySet());
    }

    List<String> names() {
        List<String> names = new ArrayList<>(BUILTIN);
        names.addAll(new TreeSet<>(read("names")));
        return names;
    }

    Set<String> members(String name) { return read("album/" + name); }

    void savePicks(List<Photo> photos) {
        Set<String> ids = new HashSet<>(members(PICKS));
        for (Photo photo : photos) ids.add(photo.identity);
        albums.edit().putStringSet("album/" + PICKS, ids).apply();
    }

    void create(Activity host, Runnable refresh) {
        AlbumUi ui = new AlbumUi(host);
        EditText input = new EditText(host);
        ui.styleInput(input);
        input.setSingleLine();
        input.setHint("相册名称");
        input.setTextSize(16);
        input.setOnFocusChangeListener((v, focused) ->
                v.setBackground(ui.bg(focused ? ui.pale : ui.paper, AlbumUi.RADIUS)));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        Dialog dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = ui.column();
        panel.setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(18));
        panel.setBackground(ui.bg(ui.surface, 24));
        TextView heading = ui.heading("新建相册", 22);
        heading.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.tab_albums,0,0,0);
        heading.setCompoundDrawablePadding(ui.dp(12));
        panel.addView(heading);
        ui.gap(panel, 18);
        panel.addView(input, -1, -2);
        TextView error = ui.text("", 14, false);
        error.setTextColor(host.getColor(R.color.danger));
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        panel.addView(error);
        ui.gap(panel, 18);
        LinearLayout buttons = new LinearLayout(host);
        buttons.addView(ui.button("取消", false, dialog::dismiss), new LinearLayout.LayoutParams(0, -2, 1));
        ui.gap(buttons, 12);
        Button create = ui.button("创建", true, () -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || name.equals("全部") || names().contains(name)) {
                error.setText(name.isEmpty() ? "请填写相册名称" : "此名称已使用，请换一个");
                error.setVisibility(View.VISIBLE);
                input.requestFocus();
                return;
            }
            Set<String> custom = new HashSet<>(read("names"));
            custom.add(name);
            albums.edit().putStringSet("names", custom).apply();
            dialog.dismiss();
            refresh.run();
        });
        buttons.addView(create, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(buttons);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            create.performClick();
            return true;
        });
        ScrollView scroll = ui.scroll();
        scroll.addView(panel);
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setDimAmount(.26f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        app.tagsprig.ui.Motion.enter(panel, 10);
        window.setLayout(Math.min(ui.dp(392), host.getResources().getDisplayMetrics().widthPixels - ui.dp(40)), -2);
    }

    void assign(Activity host, Photo photo, Runnable refresh) {
        String[] names = names().toArray(new String[0]);
        boolean[] checked = new boolean[names.length];
        for (int i = 0; i < names.length; i++) checked[i] = members(names[i]).contains(photo.identity);
        new AlbumDialog.Builder(host).setTitle("加入相册").setMultiChoiceItems(names, checked, (d,i,on) -> checked[i] = on)
                .setNeutralButton("新建", (d,i) -> create(host, () -> assign(host, photo, refresh)))
                .setNegativeButton("取消", null).setPositiveButton("保存", (d,which) -> {
                    SharedPreferences.Editor e = albums.edit();
                    for (int i = 0; i < names.length; i++) {
                        Set<String> ids = new HashSet<>(members(names[i]));
                        if (checked[i] ? ids.add(photo.identity) : ids.remove(photo.identity))
                            e.putStringSet("album/" + names[i], ids);
                    }
                    e.apply();
                    refresh.run();
                }).show();
    }

    static String format(Photo p) {
        int dot = p.name == null ? -1 : p.name.lastIndexOf('.');
        String ext = dot < 0 ? "" : p.name.substring(dot+1).toUpperCase(Locale.ROOT);
        return ext.equals("JPG") ? "JPEG" : ext.isEmpty() ? "未知" : ext;
    }

    static String shape(Photo p) {
        if (p.width <= 0 || p.height <= 0) return "未知";
        return p.width == p.height ? "方形" : p.width > p.height ? "横向" : "竖向";
    }

    static String size(Photo p) {
        if (p.bytes <= 0) return "未知";
        return p.bytes < 1048576 ? "小于 1 MB" : p.bytes < 5242880 ? "1 至 5 MB" : "5 MB 及以上";
    }

    String summary() { return summary(true); }

    String summary(boolean includeAlbum) {
        List<String> parts = new ArrayList<>();
        for (String key : KEYS) {
            if (values.containsKey(key) && (includeAlbum || !key.equals("相册"))) parts.add(values.getString(key));
        }
        return String.join(" · ", parts);
    }

    String scope() {
        List<String> parts = new ArrayList<>();
        for (String key : KEYS) parts.add(values.getString(key, ""));
        return new org.json.JSONArray(parts).toString();
    }

    List<Photo> apply(List<Photo> all) {
        if (values.isEmpty()) return all;
        List<Photo> result = new ArrayList<>();
        Set<String> ids = values.containsKey("相册") ? members(values.getString("相册")) : null;
        String time = values.getString("时间","");
        int days = time.equals("今天") ? 1 : time.equals("近 7 天") ? 7 : 30;
        LocalDate now = LocalDate.now();
        long start = now.minusDays(days-1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long end = now.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        for (Photo p : all) {
            if (ids != null && !ids.contains(p.identity)) continue;
            if (!time.isEmpty() && (p.time < start || p.time >= end)) continue;
            if (values.containsKey("文件夹") && !p.folder.equals(values.getString("文件夹"))) continue;
            if (values.containsKey("格式") && !format(p).equals(values.getString("格式"))) continue;
            if (values.containsKey("画幅") && !shape(p).equals(values.getString("画幅"))) continue;
            if (values.containsKey("大小") && !size(p).equals(values.getString("大小"))) continue;
            result.add(p);
        }
        return result;
    }

    void show(Activity host, List<Photo> all, Runnable refresh) {
        AlbumUi ui = new AlbumUi(host);
        AlbumSheet sheet = new AlbumSheet(host, "筛选照片");
        Set<String> folders = new TreeSet<>(), formats = new TreeSet<>();
        for (Photo p : all) { folders.add(p.folder); formats.add(format(p)); }
        List<Collection<String>> choices = Arrays.asList(names(), Arrays.asList("今天","近 7 天","近 30 天"),
                folders, formats, Arrays.asList("横向","竖向","方形","未知"),
                Arrays.asList("小于 1 MB","1 至 5 MB","5 MB 及以上","未知"));
        Bundle draft = new Bundle(values);
        TextView matches = ui.text("",14,false);
        matches.setTextColor(ui.muted);
        matches.setPadding(ui.dp(16),ui.dp(14),ui.dp(16),ui.dp(14));
        sheet.add(matches);
        Runnable describe = () -> {
            PhotoFilter selection = new PhotoFilter(host,draft);
            matches.setText(host.getString(R.string.filter_count,selection.apply(all).size(),
                    draft.isEmpty() ? "全部照片" : selection.summary()));
        };
        describe.run();
        for (int i = 0; i < KEYS.length; i++) {
            String key = KEYS[i];
            List<String> options = new ArrayList<>(choices.get(i));
            options.add(0,"全部");
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(ui.dp(16),ui.dp(10),ui.dp(16),ui.dp(10));
            row.setMinimumHeight(ui.dp(56));
            row.addView(ui.text(key,16,false));
            TextView value = ui.text("",15,false);
            value.setGravity(Gravity.END);
            value.setMaxLines(2);
            value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            value.setPadding(ui.dp(12),0,ui.dp(12),0);
            row.addView(value,new LinearLayout.LayoutParams(0,-2,1));
            ImageView chevron = new ImageView(host);
            chevron.setImageResource(R.drawable.ic_back);
            chevron.setRotation(180);
            chevron.setColorFilter(ui.muted);
            row.addView(chevron,ui.dp(15),ui.dp(15));
            Runnable update = () -> {
                value.setText(draft.getString(key,"全部"));
                value.setTextColor(draft.containsKey(key) ? ui.accent : ui.muted);
                row.setSelected(draft.containsKey(key));
            };
            update.run();
            Motion.feedback(row);
            row.setOnClickListener(v -> new AlbumDialog.Builder(host).setTitle(key)
                    .setSingleChoiceItems(options.toArray(new String[0]),options.indexOf(draft.getString(key,"全部")),
                            (dialog,index) -> {
                                if (index == 0) draft.remove(key); else draft.putString(key,options.get(index));
                                update.run();
                                describe.run();
                                dialog.dismiss();
                            }).show());
            sheet.add(row);
        }
        sheet.group();
        sheet.action("智能筛选组", R.drawable.tab_albums,
                () -> host.startActivity(new Intent(host,SmartActivity.class)));
        sheet.action("清除筛选", 0, () -> { values.clear(); refresh.run(); });
        sheet.show("查看照片", () -> { values.clear(); values.putAll(draft); refresh.run(); });
    }
}
