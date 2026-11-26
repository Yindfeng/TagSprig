package app.tagsprig;

import android.Manifest.permission;
import android.app.*;
import android.content.*;
import android.database.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.time.LocalDate;
import java.time.ZoneId;

public class GalleryActivity extends Activity {
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final ExecutorService previews = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::reload;
    private final List<Photo> library = new ArrayList<>(), visible = new ArrayList<>();
    private final LruCache<Uri,Bitmap> cache = new LruCache<Uri,Bitmap>(12 * 1024 * 1024) {
        protected int sizeOf(Uri uri, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private final ContentObserver observer = new ContentObserver(main) {
        public void onChange(boolean self) {
            main.removeCallbacks(refresh);
            main.postDelayed(refresh, 300);
        }
    };
    private boolean observing, active;
    private int revision, days, kind;
    private String keyword;
    private JSONObject groups;
    private SharedPreferences prefs;
    private LinearLayout root, chips;
    private TextView summary, state;
    private Button access;
    private GridView grid;
    private Tiles tiles;
    private final String[] dates = {"全部日期","今天","近 7 天","近 30 天"};
    private final String[] kinds = {"全部图片","截图","其他图片"};

    private static class Photo {
        Uri uri;
        String name;
        long time;
        boolean screenshot;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView label(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(0xff234236);
        t.setPadding(dp(4),dp(6),dp(4),dp(6));
        return t;
    }
    private Button button(String title, Runnable action) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(title);
        b.setTextColor(0xff28624a);
        b.setOnClickListener(v -> action.run());
        return b;
    }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("gallery", MODE_PRIVATE);
        keyword = prefs.getString("keyword","");
        days = prefs.getInt("days",0);
        kind = prefs.getInt("kind",0);
        try { groups = new JSONObject(prefs.getString("groups","{}")); }
        catch (JSONException e) { groups = new JSONObject(); }
        root = column();
        root.setBackgroundColor(0xfffafbf7);
        root.setOnApplyWindowInsetsListener((v,insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(dp(12)+bars.left,bars.top,dp(12)+bars.right,bars.bottom);
            return insets;
        });
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(0x00000000);
        getWindow().setNavigationBarColor(0x00000000);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        setContentView(root);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(bar);
        bar.addView(label("拾序",26),new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(button("筛选",this::editFilter));
        bar.addView(button("存为组",this::saveGroup));
        summary = label("",14);
        root.addView(summary);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        scroll.addView(chips);
        root.addView(scroll);
        showGroups();
        access = button("",this::requestAccess);
        root.addView(access);
        state = label("",14);
        root.addView(state);
        grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(3));
        grid.setVerticalSpacing(dp(3));
        tiles = new Tiles();
        grid.setAdapter(tiles);
        grid.setOnItemClickListener((parent,v,pos,id) -> {
            Photo p = visible.get(pos);
            try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(p.uri,"image/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
            catch (ActivityNotFoundException | SecurityException ex) { toast("无法打开这张图片"); }
        });
        root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
    private void requestAccess() {
        String[] permissions = Build.VERSION.SDK_INT >= 34
                ? new String[]{permission.READ_MEDIA_IMAGES,permission.READ_MEDIA_VISUAL_USER_SELECTED}
                : new String[]{Build.VERSION.SDK_INT >= 33 ? permission.READ_MEDIA_IMAGES : permission.READ_EXTERNAL_STORAGE};
        if (prefs.getBoolean("asked",false) && !canRead() && !shouldShowRequestPermissionRationale(permissions[0])) {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
            return;
        }
        prefs.edit().putBoolean("asked",true).apply();
        requestPermissions(permissions,1);
    }
    private boolean granted(String p) { return checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED; }
    private boolean full() { return granted(Build.VERSION.SDK_INT >= 33 ? permission.READ_MEDIA_IMAGES : permission.READ_EXTERNAL_STORAGE); }
    private boolean canRead() { return full() || (Build.VERSION.SDK_INT >= 34 && granted(permission.READ_MEDIA_VISUAL_USER_SELECTED)); }
    public void onRequestPermissionsResult(int code,String[] p,int[] result) {
        super.onRequestPermissionsResult(code,p,result);
        if (active) reload();
    }
    protected void onResume() {
        super.onResume();
        active = true;
        reload();
    }
    protected void onPause() {
        active = false;
        revision++;
        main.removeCallbacks(refresh);
        if (observing) { getContentResolver().unregisterContentObserver(observer); observing = false; }
        library.clear();
        visible.clear();
        tiles.notifyDataSetInvalidated();
        cache.evictAll();
        super.onPause();
    }
    protected void onDestroy() { reader.shutdownNow(); previews.shutdownNow(); super.onDestroy(); }

    private void reload() {
        if (!active) return;
        int ticket = ++revision;
        access.setVisibility(full() ? View.GONE : View.VISIBLE);
        access.setText(canRead() ? "管理已选照片" : "授权访问照片");
        if (!canRead()) {
            library.clear();
            applyFilter();
            state.setText("授权后即可查看照片和截图");
            return;
        }
        Uri images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        if (!observing) {
            getContentResolver().registerContentObserver(images,true,observer);
            observing = true;
        }
        state.setText("正在读取相册…");
        reader.execute(() -> {
            List<Photo> found = new ArrayList<>();
            String[] cols = {"_id","_display_name","relative_path","datetaken","date_added","volume_name","bucket_display_name"};
            try (Cursor c = getContentResolver().query(images,cols,"is_trashed=0 AND is_pending=0",null,null)) {
                if (c == null) throw new IllegalStateException();
                while (c.moveToNext()) {
                    Photo p = new Photo();
                    p.uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(c.getString(5)),c.getLong(0));
                    p.name = c.isNull(1) ? "" : c.getString(1);
                    String hint = (p.name+" "+c.getString(2)+" "+c.getString(6)).toLowerCase(Locale.ROOT);
                    p.screenshot = hint.contains("screenshot") || hint.contains("screen shot") || hint.contains("screen_shot") || hint.contains("截图") || hint.contains("截屏");
                    p.time = c.getLong(3) > 0 ? c.getLong(3) : c.getLong(4)*1000L;
                    found.add(p);
                }
                found.sort((a,b) -> Long.compare(b.time,a.time));
                runOnUiThread(() -> {
                    if (ticket != revision) return;
                    library.clear();
                    library.addAll(found);
                    applyFilter();
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    if (ticket != revision) return;
                    library.clear();
                    applyFilter();
                    state.setText("读取失败，请检查相册授权后重新打开");
                });
            }
        });
    }
    private void applyFilter() {
        int[] lengths = {0,1,7,30};
        long since = days == 0 ? Long.MIN_VALUE : LocalDate.now().minusDays(lengths[days]-1)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        visible.clear();
        String needle = keyword.toLowerCase(Locale.ROOT);
        for (Photo p : library) {
            if (p.time >= since && (kind == 0 || ((kind == 1) == p.screenshot)) &&
                    p.name.toLowerCase(Locale.ROOT).contains(needle)) visible.add(p);
        }
        tiles.notifyDataSetChanged();
        summary.setText(dates[days]+" · "+kinds[kind]+(keyword.isEmpty() ? "" : " · "+keyword));
        state.setText(visible.isEmpty() ? "没有符合条件的图片" : visible.size()+" 张");
        prefs.edit().putString("keyword",keyword).putInt("days",days).putInt("kind",kind).apply();
    }
    private Spinner spinner(LinearLayout box,String[] values,int selected) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(selected);
        box.addView(s);
        return s;
    }
    private void editFilter() {
        LinearLayout box = column();
        box.setPadding(dp(24),dp(8),dp(24),dp(8));
        Spinner date = spinner(box,dates,days), type = spinner(box,kinds,kind);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("文件名关键词");
        name.setText(keyword);
        box.addView(name);
        new AlertDialog.Builder(this).setTitle("筛选照片").setView(box).setNegativeButton("取消",null)
                .setNeutralButton("清空",(d,w) -> { days=0; kind=0; keyword=""; applyFilter(); })
                .setPositiveButton("应用",(d,w) -> {
                    days=date.getSelectedItemPosition(); kind=type.getSelectedItemPosition();
                    keyword=name.getText().toString().trim(); applyFilter();
                }).show();
    }
    private void saveGroup() {
        EditText input = new EditText(this);
        input.setHint("照片组名称");
        input.setSingleLine(true);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("保存当前筛选").setView(input)
                .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || groups.has(name)) { input.setError("请输入未使用的组名"); return; }
            try { groups.put(name,new JSONArray().put(days).put(kind).put(keyword)); }
            catch (JSONException e) { toast("保存失败"); return; }
            prefs.edit().putString("groups",groups.toString()).apply();
            showGroups();
            dialog.dismiss();
        });
    }
    private void showGroups() {
        chips.removeAllViews();
        Iterator<String> names = groups.keys();
        while (names.hasNext()) {
            String name = names.next();
            chips.addView(button(name,() -> {
                JSONArray rule = groups.optJSONArray(name);
                days=rule.optInt(0); kind=rule.optInt(1); keyword=rule.optString(2);
                applyFilter();
            }));
        }
    }
    private static class ThumbnailView extends ImageView {
        Uri photoUri;
        Future<?> pending;

        ThumbnailView(Context context) { super(context); }
    }

    private class Tiles extends BaseAdapter {
        public int getCount() { return visible.size(); }
        public Photo getItem(int i) { return visible.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View recycled, ViewGroup parent) {
            ThumbnailView tile = recycled == null ? new ThumbnailView(GalleryActivity.this) : (ThumbnailView) recycled;
            if (tile.pending != null) tile.pending.cancel(false);
            Photo p = getItem(i);
            tile.pending = null;
            tile.photoUri = p.uri;
            tile.setContentDescription(p.name);
            int edge = Math.max(dp(80),(grid.getWidth()-2*dp(3))/3);
            tile.setLayoutParams(new AbsListView.LayoutParams(-1,edge));
            tile.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.setBackgroundColor(0xffe4eae3);
            Bitmap hit = cache.get(p.uri);
            tile.setImageBitmap(hit);
            if (hit == null) {
                int ticket = revision;
                tile.pending = previews.submit(() -> {
                    try {
                        Bitmap bitmap = getContentResolver().loadThumbnail(p.uri,new Size(edge,edge),null);
                        runOnUiThread(() -> {
                            if (ticket != revision || !active) return;
                            cache.put(p.uri,bitmap);
                            if (p.uri.equals(tile.photoUri)) tile.setImageBitmap(bitmap);
                        });
                    } catch (java.io.IOException | RuntimeException ignored) { /* Access may change while scrolling. */ }
                });
            }
            return tile;
        }
    }
}

