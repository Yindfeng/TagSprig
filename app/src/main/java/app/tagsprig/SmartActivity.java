package app.tagsprig;

import app.tagsprig.ui.AlbumDialog;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.*;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import app.tagsprig.GalleryLibrary.Photo;
import app.tagsprig.ui.*;
import java.util.*;
import java.util.concurrent.*;

public final class SmartActivity extends Activity implements GalleryLibrary.Listener,SmartEngine.Listener {
    private AlbumUi ui;
    private GalleryLibrary source;
    private LinearLayout root, content;
    private TextView title, message;
    private Button options, pause;
    private List<Photo> photos = Collections.emptyList();
    private List<SmartRule> rules = Collections.emptyList();
    private SmartEngine.Snapshot snapshot;
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(2);
    private String selected,undo;
    private boolean active, loading;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable reload = this::load;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean self) {
            if (active) { main.removeCallbacks(reload); main.postDelayed(reload,500); }
        }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AlbumPalette.appearance(base));
    }
    @Override protected void onCreate(Bundle saved) {
        setTheme(app.tagsprig.R.style.TagSprigTheme);
        super.onCreate(saved);
        if (saved!=null) selected = saved.getString("selected");
        source = new GalleryLibrary(this);
        ui = new AlbumUi(this);
        root = ui.column();
        root.setBackgroundResource(app.tagsprig.R.drawable.paper);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v,i) -> {
            Insets b = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(b.left+ui.dp(AlbumUi.PAGE),b.top+ui.dp(8),b.right+ui.dp(AlbumUi.PAGE),b.bottom+ui.dp(12));
            return i;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(ui.ink);
        back.setBackground(null);
        back.setContentDescription("返回");
        Motion.feedback(back);
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back,ui.dp(AlbumUi.TARGET),ui.dp(AlbumUi.TARGET));
        title = ui.heading("智能筛选组",26);
        title.setGravity(Gravity.CENTER);
        AlbumUi.fit(title,14,26);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        options = ui.button("•••",false,this::menu);
        options.setContentDescription("管理筛选与扫描");
        options.setBackground(null);
        bar.addView(options,ui.dp(AlbumUi.TARGET),ui.dp(AlbumUi.TARGET));
        root.addView(bar);
        message = ui.text("正在读取…",13,false);
        message.setTextColor(ui.muted);
        message.setPadding(0,ui.dp(12),0,ui.dp(12));
        LinearLayout statusBar = new LinearLayout(this);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.addView(message,new LinearLayout.LayoutParams(0,-2,1));
        pause = ui.button("暂停",false,() -> { SmartEngine.stop(this,false); refresh(); });
        pause.setVisibility(View.GONE);
        statusBar.addView(pause,-2,ui.dp(AlbumUi.TARGET));
        root.addView(statusBar);
        ui.gap(root,4);
        content = ui.column();
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        if (Build.VERSION.SDK_INT>=33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
    }
    @Override public void onBackPressed() {
        if (selected==null) finish();
        else { selected=null; undo=null; render(); }
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("selected",selected);
    }
    @Override protected void onResume() {
        super.onResume();
        active=true;
        snapshot=null;
        photos=Collections.emptyList();
        content.removeAllViews();
        load();
        try { getContentResolver().registerContentObserver(MediaStore.AUTHORITY_URI,true,observer); }
        catch (SecurityException ignored) { }
    }
    @Override protected void onPause() {
        active=false;
        main.removeCallbacks(reload);
        source.cancel();
        getContentResolver().unregisterContentObserver(observer);
        super.onPause();
    }
    @Override protected void onDestroy() {
        source.close();
        thumbnails.shutdownNow();
        super.onDestroy();
    }
    private void load() {
        if (!active) return;
        loading=true;
        if (!SmartEngine.readPhotos(this)) {
            snapshot=null;
            content.removeAllViews();
        }
        source.load(GallerySection.PHOTOS,SmartEngine.readPhotos(this),this);
    }
    @Override public void onError() {
        loading=false;
        message.setText("无法读取，请检查照片权限或重新连接文件夹");
    }
    @Override public void onPhotos(List<Photo> all) {
        photos = all;
        loading=false;
        refresh();
    }
    private void refresh() {
        rules = SmartRule.load(this);
        message.setText("正在匹配…");
        boolean manual=SmartEngine.prefs(this).getBoolean("past",false);
        pause.setVisibility(manual && !SmartEngine.paused(this) ? View.VISIBLE : View.GONE);
        render();
        SmartEngine.refresh(this,photos,this);
    }
    @Override public void status(String text) {
        if (active) {
            message.setText(text);
            if (!SmartEngine.paused(this)) pause.setVisibility(View.VISIBLE);
        }
    }
    @Override public void update(SmartEngine.Snapshot result) {
        if (!active) return;
        pause.setVisibility(View.GONE);
        snapshot = result;
        String status = (SmartEngine.paused(this) ? "已暂停  ·  " : "") + "可见 " + result.count + " 项";
        if (result.missing>0) status += "  ·  " + result.missing + " 张待扫描";
        if (result.failed>0) status += "  ·  " + result.failed + " 张失败";
        if (result.scans>0) status += "  ·  本轮识别 " + result.scans;
        message.setText(status);
        render();
    }
    private SmartRule current() {
        for (SmartRule r : rules) if (r.id.equals(selected)) return r;
        return null;
    }
    private TextView note(String text) {
        TextView t = ui.text(text,14,false);
        t.setTextColor(ui.muted);
        t.setLineSpacing(ui.dp(3),1);
        return t;
    }
    private void render() {
        content.removeAllViews();
        SmartRule group = current();
        if (group!=null) { showResults(group); return; }
        selected=null;
        title.setText("智能筛选组");
        ScrollView scroll = ui.scroll();
        LinearLayout list = ui.column();
        scroll.addView(list);
        content.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if (rules.isEmpty()) {
            ui.gap(list,14);
            list.addView(ui.heading("想把哪些照片放在一起？",22));
            ui.gap(list,10);
            list.addView(note("例如，选「截图」和「最近 30 天」，以后新截图会自动出现。一张照片可进多个组，原图始终留在原处。"));
            ui.gap(list,20);
        }
        boolean ai=false;
        for (SmartRule rule : rules) {
            ai |= rule.needs()!=0;
            LinearLayout card = ui.column();
            card.setPadding(0,ui.dp(16),0,ui.dp(16));
            List<Photo> matches = snapshot==null ? null : snapshot.matches.get(rule.id);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = ui.heading(rule.name,20);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            row.addView(note(matches==null ? "…" : matches.size()+" 项   ›"));
            card.addView(row);
            ui.gap(card,6);
            card.addView(note(rule.summary()));
            Motion.feedback(card);
            card.setOnClickListener(v -> { selected=rule.id; render(); });
            list.addView(card);
            ui.gap(list,6);
        }
        if (!rules.isEmpty()) ui.gap(list,16);
        if (ai) {
            list.addView(note("新增和变化的照片在打开相册时补齐。只在本机处理，首次使用请主动扫描旧照片。系统停止应用后下次打开再继续。"));
            ui.gap(list,10);
            if (SmartEngine.paused(this)) list.addView(ui.button("继续扫描",false,this::resumeScan));
            else if (pause.getVisibility()!=View.VISIBLE && (snapshot==null || snapshot.missing>0)) list.addView(ui.button("扫描旧照片",false,this::scan));
            if (snapshot!=null && snapshot.failed>0) list.addView(ui.button("重试失败项",false,this::retry));
            ui.gap(list,12);
        }
        if (!SmartEngine.readPhotos(this) && PhotoFolder.current(this)==null)
            list.addView(note("未授权系统照片。可返回照片页授权或导入，已导入的照片仍可使用。"));
        ui.gap(content,10);
        content.addView(ui.button("＋ 新建筛选组",true,() -> edit(new SmartRule())),-1,ui.dp(50));
    }
    private void edit(SmartRule group) {
        try { new SmartEditor(this,SmartRule.decode(group.encode()),photos,
                snapshot==null ? Collections.emptySet() : snapshot.folders,this::refresh); }
        catch (org.json.JSONException e) { message.setText("无法读取此组"); }
    }
    private void scan() {
        new AlbumDialog.Builder(this).setTitle("扫描已有照片？")
                .setMessage("仅处理已授权、规则需要且尚未识别的照片。设备会保存必要的识别文字和分类结果，可随时暂停或清除。ML Kit 可能发送性能和使用统计，不上传图片、文字或识别结果。")
                .setNegativeButton("取消",null).setPositiveButton("开始扫描",(d,i) -> {
                    SmartEngine.prefs(this).edit().putBoolean("past",true).apply();
                    resumeScan();
                }).show();
    }
    private void resumeScan() {
        SmartEngine.prefs(this).edit().putBoolean("paused",false).apply();
        if (!loading) refresh();
    }
    private void retry() {
        SmartEngine.prefs(this).edit().putBoolean("retry",true).apply();
        resumeScan();
    }
    private void menu() {
        AlbumSheet sheet = new AlbumSheet(this,"筛选组管理");
        SmartRule group = current();
        if (group!=null) {
            sheet.action("编辑名称和条件",0,() -> edit(group));
            sheet.action("已排除  ·  " + group.excluded.size(),0,() -> removed(group));
            sheet.action("删除筛选组",0,() -> new AlbumDialog.Builder(this).setTitle("删除「"+group.name+"」？")
                    .setMessage("只删除分组和排除记录，照片不变。").setNegativeButton("取消",null)
                    .setPositiveButton("删除",(d,i) -> {
                        group.delete(this);
                        selected=null;
                        undo=null;
                        if (SmartRule.store(this).getAll().isEmpty()) SmartEngine.clear(this,() -> { if (active) refresh(); });
                        else refresh();
                    }).show());
            sheet.group();
        }
        sheet.action("扫描旧照片",0,this::scan);
        if (SmartEngine.paused(this)) sheet.action("继续扫描",0,this::resumeScan);
        else sheet.action("暂停扫描",0,() -> { SmartEngine.stop(this,false); refresh(); });
        sheet.action("取消本轮扫描",0,() -> {
            SmartEngine.stop(this,true);
            pause.setVisibility(View.GONE);
            render();
            message.setText("本轮已取消，已完成结果保留");
        });
        sheet.action("重试失败项",0,this::retry);
        sheet.group();
        sheet.action("刷新结果",0,this::load);
        boolean video = SmartEngine.prefs(this).getBoolean("videos",false);
        sheet.action(video ? "不再匹配视频" : "允许匹配视频",0,() -> {
            SmartEngine.prefs(this).edit().putBoolean("videos",!video).apply();
            if (!video && Build.VERSION.SDK_INT>=33 && !SmartEngine.granted(this,Manifest.permission.READ_MEDIA_VIDEO))
                requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO},7);
            else if (!video && Build.VERSION.SDK_INT<33 && !SmartEngine.readPhotos(this))
                requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},7);
            else load();
        });
        long bytes = getDatabasePath(SmartIndex.NAME).length();
        sheet.action("清除识别索引  ·  "+(bytes+1023)/1024+" KB",0,() ->
                new AlbumDialog.Builder(this).setTitle("清除本机识别记录？")
                .setMessage("保留分组、排除记录和照片。现有照片需主动重新扫描。识别组件随应用安装，无单独下载。")
                .setNegativeButton("取消",null).setPositiveButton("清除",(d,i) ->
                        SmartEngine.clear(this,() -> { if (active) refresh(); })).show());
        sheet.show("关闭",null);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (code==7) {
            boolean allowed = grants.length>0 && grants[0]==PackageManager.PERMISSION_GRANTED;
            if (!allowed) {
                SmartEngine.prefs(this).edit().putBoolean("videos",false).apply();
                Toast.makeText(this,"未授权视频，照片仍可使用",Toast.LENGTH_SHORT).show();
            }
            load();
        }
    }

    private void removed(SmartRule group) {
        if (group.excluded.isEmpty()) { message.setText("还没有排除项"); return; }
        AlbumSheet sheet = new AlbumSheet(this,"点按恢复参与匹配");
        for (String id : group.excluded) {
            String name = snapshot==null ? null : snapshot.names.get(id);
            sheet.action(name==null ? "当前不可见的项目" : name,0,() -> restore(group,id));
        }
        sheet.show("关闭",null);
    }
    private void restore(SmartRule group,String id) {
        group.excluded.remove(id);
        group.save(this);
        undo=null;
        refresh();
    }
    private void showResults(SmartRule group) {
        title.setText(group.name);
        TextView criteria = note(group.summary() + "   ·   编辑 ›");
        Motion.feedback(criteria);
        criteria.setOnClickListener(v -> edit(group));
        criteria.setMinHeight(ui.dp(AlbumUi.TARGET));
        criteria.setGravity(Gravity.CENTER_VERTICAL);
        criteria.setMaxLines(3);
        content.addView(criteria);
        ui.gap(content,12);
        if (undo!=null) content.addView(ui.button("已移出本组  ·  撤销",false,() -> restore(group,undo)));
        List<Photo> items = snapshot==null ? null : snapshot.matches.get(group.id);
        if (items==null || items.isEmpty()) {
            ui.gap(content,24);
            content.addView(ui.heading("暂无匹配项",20));
            ui.gap(content,10);
            content.addView(note("可调整条件，或在右上角扫描尚未识别的照片。"));
            return;
        }
        content.addView(note(items.size()+" 项  ·  轻点查看，长按仅从本组移除"));
        ui.gap(content,8);
        GridView grid = new GridView(this);
        grid.setVerticalScrollBarEnabled(false);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(ui.dp(4));
        grid.setVerticalSpacing(ui.dp(4));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Photo getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View view, ViewGroup parent) {
                ImageView image = view==null ? new ImageView(SmartActivity.this) : (ImageView)view;
                Photo p = getItem(i);
                image.setLayoutParams(new AbsListView.LayoutParams(-1,Math.max(ui.dp(90),parent.getWidth()/3)));
                image.setBackground(ui.bg(ui.pale,AlbumUi.PHOTO));
                image.setClipToOutline(true);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setContentDescription(p.name);
                image.setImageResource(p.video ? android.R.drawable.ic_media_play : R.drawable.tab_photos);
                if (image.getTag() instanceof Future) ((Future<?>)image.getTag()).cancel(false);
                image.setTag(R.id.smart_bound_photo,p);
                if (!p.video) image.setTag(thumbnails.submit(() -> {
                    try {
                        Bitmap b = PickGroups.decode(SmartActivity.this,p.uri,360);
                        main.post(() -> { if (active && image.getTag(R.id.smart_bound_photo)==p) image.setImageBitmap(b); });
                    } catch (Exception ignored) { }
                }));
                return image;
            }
        });
        grid.setOnItemClickListener((parent,v,i,id) -> open(items.get(i)));
        grid.setOnItemLongClickListener((parent,v,i,id) -> {
            undo=items.get(i).identity;
            group.excluded.add(undo);
            group.save(this);
            items.remove(i);
            render();
            refresh();
            return true;
        });
        content.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
    }

    private void open(Photo p) {
        if (p.video) {
            try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(p.uri,"video/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
            catch (RuntimeException unavailable) { message.setText("暂无可用播放器"); }
            return;
        }
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setContentDescription(p.name);
        AlbumDialog dialog = new AlbumDialog.Builder(this).setView(image).setPositiveButton("关闭",null).show();
        thumbnails.execute(() -> {
            try {
                Bitmap b = PickGroups.decode(this,p.uri,1600);
                main.post(() -> { if (dialog.isShowing()) image.setImageBitmap(b); });
            } catch (Exception ex) { main.post(() -> { if (dialog.isShowing()) dialog.setTitle("无法读取"); }); }
        });
    }
}
