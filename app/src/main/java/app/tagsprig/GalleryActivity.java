package app.tagsprig;

import android.Manifest.permission;
import android.app.*;
import android.content.*;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.text.*;
import android.util.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;
import app.tagsprig.GalleryLibrary.Photo;

public class GalleryActivity extends Activity implements GalleryLibrary.Listener {
    private static final int PAPER = 0xfffafaf5, INK = 0xff233e33, MOSS = 0xff284b3c,
            MUTED = 0xff57695d, LINE = 0xffdbe2d6, LIGHT = 0xffe4efd9;
    private final ExecutorService previews = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::reload, searchChanged = this::changeFilter;
    private final List<Photo> library = new ArrayList<>(), visible = new ArrayList<>();
    private final LruCache<Uri, Bitmap> cache = new LruCache<Uri, Bitmap>(12 * 1024 * 1024) {
        protected int sizeOf(Uri uri, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private final ContentObserver observer = new ContentObserver(main) {
        public void onChange(boolean self) {
            main.removeCallbacks(refresh);
            main.postDelayed(refresh, 300);
        }
    };
    private boolean observing, active, loading, loadError;
    private int revision, days, kind, pending, failed;
    private String keyword;
    private JSONObject groups;
    private SharedPreferences prefs;
    private GalleryLibrary source;
    private PhotoQuery query;
    private LinearLayout root, masthead, empty;
    private TextView count, status, emptyTitle, emptyBody;
    private Button dateButton, typeButton, access;
    private EditText search;
    private GridView grid;
    private Tiles tiles;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, int radius, int border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (border != 0) d.setStroke(dp(1), border);
        return d;
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }
    private void pad(View v, int x, int y) { v.setPadding(dp(x), dp(y), dp(x), dp(y)); }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }
    private void gap(LinearLayout l, int size) { l.addView(new Space(this), dp(size), dp(size)); }
    private ImageView icon(int res) {
        ImageView image = new ImageView(this);
        image.setImageResource(res);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("gallery", MODE_PRIVATE);
        keyword = prefs.getString("query", legacyName(prefs.getString("keyword", "")));
        days = prefs.getInt("days", 0);
        kind = prefs.getInt("kind", 0);
        try { groups = new JSONObject(prefs.getString("groups", "{}")); }
        catch (JSONException e) { groups = new JSONObject(); }
        source = new GalleryLibrary(this);
        root = column();
        root.setFocusableInTouchMode(true);
        root.setBackgroundColor(PAPER);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        setContentView(root);
        buildHeader();
        buildResults();
        root.setOnApplyWindowInsetsListener((v,insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(dp(18) + bars.left, bars.top, dp(18) + bars.right, bars.bottom);
            masthead.setVisibility(insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE);
            return insets;
        });
        root.requestApplyInsets();
        changeFilter();
    }

    private void buildHeader() {
        masthead = row();
        root.addView(masthead, -1, dp(66));
        ImageView mark = icon(R.drawable.ic_mark);
        mark.setBackground(shape(INK, 11, 0));
        pad(mark, 5, 5);
        masthead.addView(mark, dp(34), dp(34));
        gap(masthead, 9);
        masthead.addView(label("拾序", 20, INK, true));
        gap(masthead, 7);
        masthead.addView(label("TagSprig", 14, MUTED, false), weight());
        ImageButton more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_more);
        more.setBackground(shape(0xffeef1e8, 24, 0));
        more.setContentDescription("更多筛选操作");
        masthead.addView(more, dp(48), dp(48));
        more.setOnClickListener(v -> showMenu(more));

        LinearLayout panel = column();
        panel.setBackground(shape(MOSS, 22, 0));
        pad(panel, 16, 14);
        root.addView(panel, -1, -2);
        TextView heading = label("相册筛选", 26, 0xfffafbf2, true);
        panel.addView(heading);
        gap(panel, 10);
        LinearLayout field = row();
        pad(field, 12, 0);
        field.setBackground(shape(PAPER, 12, 0));
        panel.addView(field, -1, -2);
        field.addView(icon(R.drawable.ic_search), dp(20), dp(20));
        gap(field, 9);
        search = new EditText(this);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackgroundColor(0);
        search.setMinHeight(dp(50));
        pad(search, 0, 4);
        search.setHint("试试「最近一周拍的甜美人像」");
        search.setContentDescription("搜索风格、颜色、时间或图中文字");
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setText(keyword);
        field.addView(search, weight());
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                keyword = s.toString();
                main.removeCallbacks(searchChanged);
                main.postDelayed(searchChanged, 180);
            }
            public void afterTextChanged(Editable s) { }
        });
        search.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            changeFilter();
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(), 0);
            return true;
        });
        gap(panel, 6);
        LinearLayout filters = row();
        panel.addView(filters);
        dateButton = filterButton(filters, R.drawable.ic_date, true);
        gap(filters, 8);
        typeButton = filterButton(filters, R.drawable.ic_type, false);
    }

    private Button filterButton(LinearLayout parent, int res, boolean date) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTextColor(LIGHT);
        pad(b, 8, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        android.graphics.drawable.Drawable glyph = getDrawable(res);
        glyph.setBounds(0, 0, dp(17), dp(17));
        b.setCompoundDrawables(glyph, null, null, null);
        b.setCompoundDrawablePadding(dp(5));
        parent.addView(b, -2, dp(48));
        b.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(date ? "时间范围" : "图片类型")
                .setSingleChoiceItems(date ? PhotoQuery.DATES : PhotoQuery.TYPES, date ? days : kind, (dialog,i) -> {
                    if (date) days = i; else kind = i;
                    changeFilter();
                    dialog.dismiss();
                }).setNegativeButton("取消", null).show());
        return b;
    }

    private void buildResults() {
        gap(root, 16);
        LinearLayout bar = row();
        root.addView(bar, -1, -2);
        bar.addView(label("筛选结果", 20, INK, true), weight());
        count = label("", 14, MUTED, true);
        bar.addView(count);
        status = label("", 13, MUTED, false);
        root.addView(status);
        gap(root, 8);

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(5));
        grid.setVerticalSpacing(dp(5));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        tiles = new Tiles();
        grid.setAdapter(tiles);
        grid.setOnItemClickListener((parent,v,pos,id) -> {
            Photo p = visible.get(pos);
            try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(p.uri,"image/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
            catch (ActivityNotFoundException | SecurityException ex) { toast("无法打开这张图片"); }
        });
        content.addView(grid);
        empty = column();
        empty.setGravity(Gravity.CENTER);
        empty.setBackground(shape(0xfff2f4ec, 18, LINE));
        pad(empty, 12, 8);
        empty.addView(icon(R.drawable.ic_empty), dp(70), dp(70));
        gap(empty, 8);
        emptyTitle = label("", 19, INK, true);
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle);
        gap(empty, 5);
        emptyBody = label("", 14, MUTED, false);
        emptyBody.setGravity(Gravity.CENTER);
        empty.addView(emptyBody);
        content.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        access = new Button(this);
        access.setTextSize(15);
        access.setTextColor(PAPER);
        access.setBackground(shape(MOSS, 14, 0));
        access.setOnClickListener(v -> requestAccess());
        LinearLayout.LayoutParams foot = new LinearLayout.LayoutParams(-1, dp(48));
        foot.setMargins(0,dp(8),0,dp(8));
        root.addView(access, foot);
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
        source.cancel();
        main.removeCallbacks(refresh);
        main.removeCallbacks(searchChanged);
        changeFilter();
        if (observing) { getContentResolver().unregisterContentObserver(observer); observing = false; }
        library.clear();
        visible.clear();
        tiles.notifyDataSetInvalidated();
        cache.evictAll();
        super.onPause();
    }

    protected void onDestroy() {
        source.close();
        previews.shutdownNow();
        super.onDestroy();
    }

    private void reload() {
        if (!active) return;
        revision++;
        source.cancel();
        pending = failed = 0;
        loadError = false;
        loading = canRead();
        access.setVisibility(full() ? View.GONE : View.VISIBLE);
        access.setText(loading ? "管理已选照片" : "授权访问照片");
        library.clear();
        cache.evictAll();
        changeFilter();
        if (!loading) {
            source.clearCache();
            return;
        }
        if (!observing) {
            getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            observing = true;
        }
        source.load(this);
    }

    public void onPhotos(List<Photo> photos, int remaining) {
        library.clear();
        library.addAll(photos);
        loading = false;
        onProgress(remaining, 0);
    }

    public void onProgress(int remaining, int errors) {
        pending = remaining;
        failed = errors;
        render();
    }

    public void onError() {
        loading = false;
        loadError = true;
        pending = 0;
        render();
    }

    private void changeFilter() {
        main.removeCallbacks(searchChanged);
        query = PhotoQuery.parse(keyword, days, kind, LocalDate.now(), ZoneId.systemDefault());
        dateButton.setText(PhotoQuery.DATES[days] + " ⌄");
        typeButton.setText(PhotoQuery.TYPES[kind] + " ⌄");
        prefs.edit().putString("query", keyword).putInt("days", days).putInt("kind", kind).apply();
        render();
    }

    private void render() {
        List<Photo> matches = new ArrayList<>();
        for (Photo p : library) {
            if (query.acceptsMetadata(p.time, p.screenshot, p.searchName) && query.matches(p.searchName, p.features)) matches.add(p);
        }
        if (!matches.equals(visible)) {
            visible.clear();
            visible.addAll(matches);
            tiles.notifyDataSetChanged();
        }
        boolean granted = canRead();
        count.setText(loading || !granted ? "" : visible.size() + " 张");
        String progress = "";
        if (pending > 0) progress = "本机识别中 · " + (library.size() - pending) + " / " + library.size();
        if (failed > 0) progress += (progress.isEmpty() ? "" : "  ·  ") + failed + " 张未完整识别";
        String summary = granted && !keyword.trim().isEmpty() ? query.visualSummary(ZoneId.systemDefault()) : "";
        String detail = summary.isEmpty() ? progress : progress.isEmpty() ? summary : summary + "\n" + progress;
        status.setText(detail);
        status.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        boolean hasMatches = !visible.isEmpty();
        empty.setVisibility(hasMatches ? View.GONE : View.VISIBLE);
        grid.setVisibility(hasMatches ? View.VISIBLE : View.GONE);
        if (hasMatches) return;
        if (!granted) setEmpty("连接你的相册", "授权后，按风格、时间、颜色或图中文字查找照片");
        else if (loadError) setEmpty("相册读取失败", "请检查相册访问权限，返回页面后会重新读取");
        else if (loading) setEmpty("正在读取相册", "");
        else if (library.isEmpty()) setEmpty("相册里还没有照片", full() ? "拍摄或保存照片后，就能在这里找到它" : "可在下方管理已选照片");
        else if (query.invalid || query.start >= query.end) setEmpty("条件无法同时满足", "请检查日期、图片类型或移除重复条件");
        else if (pending > 0) setEmpty("正在查找匹配照片", "识别完成的结果会陆续出现在这里");
        else setEmpty("没有找到匹配照片", "试试其他关键词，或放宽时间范围");
    }

    private void setEmpty(String title, String body) {
        emptyTitle.setText(title);
        emptyBody.setText(body);
        emptyBody.setVisibility(body.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("保存当前筛选").setOnMenuItemClickListener(item -> { saveGroup(); return true; });
        menu.getMenu().add("已存筛选组").setEnabled(groups.length() > 0)
                .setOnMenuItemClickListener(item -> { chooseGroup(); return true; });
        menu.getMenu().add("清空条件").setOnMenuItemClickListener(item -> { setRule(0, 0, ""); return true; });
        menu.show();
    }

    private void setRule(int date, int type, String value) {
        days = date;
        kind = type;
        search.setText(value);
        search.setSelection(value.length());
        changeFilter();
    }

    private static String legacyName(String name) { return name.isEmpty() ? "" : "文件名：" + name; }

    private void chooseGroup() {
        List<String> names = new ArrayList<>();
        groups.keys().forEachRemaining(names::add);
        Collections.sort(names);
        new AlertDialog.Builder(this).setTitle("已存筛选组").setItems(names.toArray(new String[0]), (d,i) -> {
            JSONArray rule = groups.optJSONArray(names.get(i));
            if (rule != null) setRule(rule.optInt(0), rule.optInt(1),
                    rule.length() >= 4 ? rule.optString(2) : legacyName(rule.optString(2)));
        }).setNegativeButton("取消", null).show();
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
            try { groups.put(name,new JSONArray().put(days).put(kind).put(keyword).put(2)); }
            catch (JSONException e) { toast("保存失败"); return; }
            prefs.edit().putString("groups",groups.toString()).apply();
            toast("已保存筛选组");
            dialog.dismiss();
        });
    }
    private static class ThumbnailRequest {
        Uri photoUri;
        Future<?> pending;
    }

    private class Tiles extends BaseAdapter {
        public int getCount() { return visible.size(); }
        public Photo getItem(int i) { return visible.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View recycled, ViewGroup parent) {
            ImageView tile = recycled == null ? new ImageView(GalleryActivity.this) : (ImageView) recycled;
            if (recycled == null) {
                tile.setTag(new ThumbnailRequest());
                tile.setScaleType(ImageView.ScaleType.CENTER_CROP);
                tile.setBackground(shape(0xffe4eae3, 10, 0));
                tile.setClipToOutline(true);
            }
            ThumbnailRequest request = (ThumbnailRequest)tile.getTag();
            if (request.pending != null) request.pending.cancel(false);
            Photo p = getItem(i);
            request.pending = null;
            request.photoUri = p.uri;
            tile.setContentDescription(p.name);
            int edge = Math.max(dp(80),(grid.getWidth()-2*dp(5))/3);
            tile.setLayoutParams(new AbsListView.LayoutParams(-1,edge));
            Bitmap hit = cache.get(p.uri);
            tile.setImageBitmap(hit);
            if (hit == null) {
                int ticket = revision;
                request.pending = previews.submit(() -> {
                    try {
                        Bitmap bitmap = getContentResolver().loadThumbnail(p.uri,new Size(edge,edge),null);
                        runOnUiThread(() -> {
                            if (ticket != revision || !active) return;
                            cache.put(p.uri,bitmap);
                            if (p.uri.equals(request.photoUri)) tile.setImageBitmap(bitmap);
                        });
                    } catch (java.io.IOException | RuntimeException ignored) { /* Access may change while scrolling. */ }
                });
            }
            return tile;
        }
    }
}

