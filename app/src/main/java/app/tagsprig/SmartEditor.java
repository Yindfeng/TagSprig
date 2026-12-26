package app.tagsprig;

import android.app.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.ui.*;
import java.util.*;
import java.util.function.Consumer;

final class SmartEditor {
    private final Activity host;
    private final AlbumUi ui;
    private final SmartRule rule;
    private final List<Photo> photos;
    private final Set<String> extraFolders;
    private final LinearLayout rows;
    private final EditText name;

    SmartEditor(Activity host, SmartRule rule, List<Photo> photos, Set<String> extraFolders, Runnable done) {
        this.host = host;
        this.rule = rule;
        this.photos = photos;
        this.extraFolders = extraFolders;
        ui = new AlbumUi(host);
        LinearLayout form = ui.column();
        form.setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(8));
        name = new EditText(host);
        ui.styleInput(name);
        name.setTextColor(ui.ink);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        name.setSingleLine(true);
        name.setHint("给筛选组起个名字");
        name.setText(rule.name);
        form.addView(name);
        ui.gap(form,12);
        LinearLayout logic = new LinearLayout(host);
        Button all = ui.button("全部满足",false,() -> {});
        Button any = ui.button("任一满足",false,() -> {});
        Runnable style = () -> {
            all.setTextColor(rule.any ? ui.ink : ui.paper);
            any.setTextColor(rule.any ? ui.paper : ui.ink);
            all.setBackground(ui.bg(rule.any ? ui.pale : ui.accent,AlbumUi.RADIUS));
            any.setBackground(ui.bg(rule.any ? ui.accent : ui.pale,AlbumUi.RADIUS));
            all.setSelected(!rule.any);
            any.setSelected(rule.any);
        };
        all.setOnClickListener(v -> { rule.any = false; style.run(); });
        any.setOnClickListener(v -> { rule.any = true; style.run(); });
        style.run();
        logic.addView(all,new LinearLayout.LayoutParams(0,ui.dp(AlbumUi.TARGET),1));
        ui.gap(logic,8);
        logic.addView(any,new LinearLayout.LayoutParams(0,ui.dp(AlbumUi.TARGET),1));
        form.addView(logic);
        rows = ui.column();
        form.addView(rows);
        form.addView(ui.button("＋ 添加条件",false,this::add),-1,ui.dp(AlbumUi.TARGET));
        ui.gap(form,12);
        TextView note = ui.text("拍摄时间缺失时用入库或文件日期，日期未知不匹配。截图按文件名和目录判断。旧图需主动扫描。文字和分类仅存本机，ML Kit 可能发送使用统计。",13,false);
        note.setTextColor(ui.muted);
        form.addView(note);
        ScrollView wrap = ui.scroll();
        wrap.addView(form);
        render();
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle(rule.name.isEmpty() ? "新建筛选组" : "编辑筛选组")
                .setView(wrap).setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("请填写名称"); return; }
            for (SmartRule old : SmartRule.load(host)) if (!rule.id.equals(old.id) && old.name.equals(title)) {
                name.setError("请换一个名称");
                return;
            }
            if (rule.conditions.isEmpty()) { toast("请至少添加一个条件"); return; }
            rule.name = title;
            rule.save(host);
            dialog.dismiss();
            done.run();
        });
    }

    private void toast(String s) { Toast.makeText(host,s,Toast.LENGTH_SHORT).show(); }

    private void render() {
        rows.removeAllViews();
        ui.gap(rows,10);
        for (String part : rule.conditions) {
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            String text = part.startsWith("近天:") ? "最近 " + part.substring(3) + " 天" : part.replaceFirst(":","   ");
            TextView field = ui.text(text,15,false);
            field.setMinHeight(ui.dp(AlbumUi.TARGET));
            field.setGravity(Gravity.CENTER_VERTICAL);
            field.setOnClickListener(v -> choose(part.substring(0,part.indexOf(':')),part));
            row.addView(field,new LinearLayout.LayoutParams(0,-2,1));
            Button remove = ui.button("×",false,() -> { rule.conditions.remove(part); render(); });
            remove.setContentDescription("移除条件 " + text);
            row.addView(remove,ui.dp(AlbumUi.TARGET),ui.dp(AlbumUi.TARGET));
            rows.addView(row);
            ui.gap(rows,6);
        }
        if ((rule.needs() & SmartRule.VISUAL)!=0) {
            rows.addView(ui.button("图像标签阈值  " + rule.threshold + "%  ›",false,() ->
                    pick("图像标签阈值",Arrays.asList("60","70","80","90"),value -> {
                        rule.threshold = Integer.parseInt(value);
                        render();
                    })));
            TextView note = ui.text("分数低或类别接近归为未分类。人像依据可见人脸，视频不做识别。",12,false);
            note.setTextColor(ui.muted);
            rows.addView(note);
        }
        ui.gap(rows,8);
    }

    private void add() {
        String[] keys = {"年份","月份","近天","日期","类型","截图","文件夹","文字","关键字","内容"};
        String[] captions = {"指定年份","指定年月","最近 N 天","日期范围","媒体类型","截图来源","文件夹",
                "是否识别到文字","图片文字包含","画面内容"};
        new AlertDialog.Builder(host).setTitle("添加条件").setItems(captions,(d,i) -> choose(keys[i],null)).show().getListView().setVerticalScrollBarEnabled(false);
    }

    private void pick(String title, Collection<String> options, Consumer<String> accept) {
        String[] choices = options.toArray(new String[0]);
        new AlertDialog.Builder(host).setTitle(title).setItems(choices,(d,i) -> accept.accept(choices[i])).show().getListView().setVerticalScrollBarEnabled(false);
    }

    private void choose(String key,String old) {
        Consumer<String> apply = value -> {
            String part = key + ":" + value;
            if (rule.conditions.contains(part)) return;
            if (old!=null) rule.conditions.set(rule.conditions.indexOf(old),part);
            else rule.conditions.add(part);
            render();
        };
        String hint;
        switch (key) {
            case "截图": pick("截图",Arrays.asList("是","否"),apply); return;
            case "文字": pick("识别到文字",Arrays.asList("有","无"),apply); return;
            case "内容": pick("画面内容",Arrays.asList(SmartRule.CATEGORIES),apply); return;
            case "类型":
                Set<String> formats = new LinkedHashSet<>(Arrays.asList("图片","视频","JPEG","PNG","WEBP","GIF","HEIC","AVIF","DNG"));
                for (Photo p : photos) formats.add(PhotoFilter.format(p));
                pick("媒体类型",formats,apply);
                return;
            case "文件夹":
                Set<String> dirs = new TreeSet<>(extraFolders);
                for (Photo p : photos) dirs.add(p.folder);
                if (!dirs.isEmpty()) { pick("选择文件夹",dirs,apply); return; }
                hint = null; break;
            case "近天": hint = "如 30，包含今天"; break;
            case "年份": hint = "如 2024"; break;
            case "月份": hint = "如 2024-03"; break;
            case "日期": hint = "2023-01-01~2025-12-31"; break;
            default: hint = null;
        }
        EditText value = new EditText(host);
        ui.styleInput(value);
        value.setSingleLine();
        if (hint != null) value.setHint(hint);
        if (old!=null) value.setText(old.substring(old.indexOf(':')+1));
        if ("年份".equals(key) || "近天".equals(key)) value.setInputType(InputType.TYPE_CLASS_NUMBER);
        String label = "近天".equals(key) ? "最近 N 天" : "关键字".equals(key) ? "图片文字包含" : key;
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle(label)
                .setNegativeButton("取消",null).setPositiveButton("确定",null).create();
        dialog.setView(hint == null ? ui.searchBox(value, label, ui.paper) : value,
                ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(6));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String part = SmartRule.validate(key,value.getText().toString());
                apply.accept(part.substring(part.indexOf(':')+1));
                dialog.dismiss();
            } catch (RuntimeException e) { value.setError(hint == null ? "请填写有效内容" : "请按示例填写有效内容"); }
        });
    }
}
