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
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import app.tagsprig.GalleryLibrary.Photo;

public class GalleryActivity extends Activity implements GalleryLibrary.Listener {
    private int PAPER, INK, MOSS, MUTED, LINE, LIGHT;
    private GallerySection section = GallerySection.PHOTOS;
    private LinearLayout photoPage, filterPanel, navigation;
    private FilterGroupsView groupPage;
    private TextView pageTitle, resultTitle;
    private ImageButton more;
    private final ExecutorService previews = Executors.newFixedThreadPool(3);
    private final ExecutorService searches = Executors.newSingleThreadExecutor();
    private Future<?> searchJob;
    private int searchVersion;
    private PhotoSearch engine;
    private Map<Photo,String> reasons = Collections.emptyMap();
    private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter VISIT_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::reload, searchChanged = this::changeFilter;
    private final List<Photo> library = new ArrayList<>(), visible = new ArrayList<>();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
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
    private SharedPreferences prefs;
    private GalleryLibrary source;
    private PhotoQuery query;
    private boolean scrollToStart;
    private LinearLayout root, masthead, empty;
    private TextView count, status, emptyTitle, emptyBody;
    private Button dateButton, typeButton, access;
    private EditText search;
    private RecyclerView grid;
    private StaggeredGridLayoutManager layout;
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
        PAPER = getColor(R.color.canvas);
        INK = getColor(R.color.ink);
        MOSS = getColor(R.color.iris);
        MUTED = getColor(R.color.muted);
        LINE = getColor(R.color.divider);
        LIGHT = getColor(R.color.tint);
        if (saved != null) section = GallerySection.valueOf(saved.getString("section", "PHOTOS"));
        prefs = getSharedPreferences("gallery", MODE_PRIVATE);
        keyword = prefs.getString("query", legacyName(prefs.getString("keyword", "")));
        days = prefs.getInt("days", 0);
        kind = prefs.getInt("kind", 0);
        source = new GalleryLibrary(this);
        engine = new PhotoSearch(source.model);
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
        groupPage = new FilterGroupsView(this, prefs, (date, type, phrase) -> {
            setRule(date, type, phrase);
            switchSection(GallerySection.PHOTOS);
        });
        root.addView(groupPage, new LinearLayout.LayoutParams(-1, 0, 1));
        buildNavigation();
        showSection();
        root.setOnApplyWindowInsetsListener((v,insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            navigation.setVisibility(insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE);
            masthead.setVisibility(insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE);
            return insets;
        });
        root.requestApplyInsets();
        changeFilter();
    }

    private void buildHeader() {
        masthead = row();
        pad(masthead, 18, 0);
        root.addView(masthead, -1, dp(74));
        pageTitle = label("", 32, INK, true);
        masthead.addView(pageTitle, weight());
        more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_more);
        more.setColorFilter(MOSS);
        more.setBackground(shape(LIGHT, 24, 0));
        masthead.addView(more, dp(48), dp(48));
        more.setOnClickListener(v -> {
            if (section == GallerySection.GROUPS) groupPage.save(keyword, days, kind, true);
            else showMenu(more);
        });

        photoPage = column();
        pad(photoPage, 16, 0);
        root.addView(photoPage, new LinearLayout.LayoutParams(-1, 0, 1));
        filterPanel = column();
        photoPage.addView(filterPanel, -1, -2);
        LinearLayout panel = filterPanel;
        LinearLayout field = row();
        pad(field, 12, 0);
        field.setBackground(shape(0xffeaeaf1, 15, 0));
        panel.addView(field, -1, -2);
        ImageView glass = icon(R.drawable.ic_search);
        glass.setColorFilter(MUTED);
        field.addView(glass, dp(20), dp(20));
        gap(field, 9);
        search = new EditText(this);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackgroundColor(0);
        search.setMinHeight(dp(46));
        pad(search, 0, 4);
        search.setHint("搜索照片、文字或颜色");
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
        b.setTextColor(MOSS);
        pad(b, 8, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        android.graphics.drawable.Drawable glyph = getDrawable(res);
        glyph = glyph.mutate();
        glyph.setTint(MOSS);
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

    private void buildNavigation() {
        navigation = column();
        navigation.setBackgroundColor(0xffffffff);
        View line = new View(this);
        line.setBackgroundColor(LINE);
        navigation.addView(line, -1, dp(1));
        LinearLayout tabs = row();
        navigation.addView(tabs, -1, dp(62));
        for (GallerySection destination : GallerySection.values()) {
            LinearLayout tab = column();
            tab.setGravity(Gravity.CENTER);
            tab.setFocusable(true);
            tab.setContentDescription(destination.title);
            tab.addView(icon(destination.icon), dp(23), dp(23));
            gap(tab, 2);
            TextView caption = label(destination.title, 12, MUTED, false);
            caption.setGravity(Gravity.CENTER);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tab.addView(caption);
            tab.setOnClickListener(v -> switchSection(destination));
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        }
        root.addView(navigation, -1, -2);
    }

    private void switchSection(GallerySection destination) {
        if (section == destination) return;
        search.clearFocus();
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(), 0);
        section = destination;
        searchVersion++;
        if (searchJob != null) searchJob.cancel(false);
        showSection();
        reload();
    }

    private void showSection() {
        pageTitle.setText(section.title);
        boolean groupsOpen = section == GallerySection.GROUPS;
        boolean photosOpen = section == GallerySection.PHOTOS;
        more.setVisibility(groupsOpen || photosOpen ? View.VISIBLE : View.GONE);
        more.setContentDescription(groupsOpen ? "新建筛选组" : "更多筛选操作");
        more.setImageResource(groupsOpen ? R.drawable.ic_add_group : R.drawable.ic_more);
        photoPage.setVisibility(groupsOpen ? View.GONE : View.VISIBLE);
        filterPanel.setVisibility(photosOpen ? View.VISIBLE : View.GONE);
        groupPage.setVisibility(groupsOpen ? View.VISIBLE : View.GONE);
        resultTitle.setText(section == GallerySection.RECENT ? "按访问时间" : "可还原的照片");
        LinearLayout tabs = (LinearLayout)navigation.getChildAt(1);
        for (GallerySection destination : GallerySection.values()) {
            LinearLayout tab = (LinearLayout)tabs.getChildAt(destination.ordinal());
            boolean selected = section == destination;
            int color = selected ? MOSS : MUTED;
            tab.setSelected(selected);
            ((ImageView)tab.getChildAt(0)).setColorFilter(color);
            TextView text = (TextView)tab.getChildAt(2);
            text.setTextColor(color);
            text.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (groupsOpen) groupPage.refresh();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("section", section.name());
    }

    @Override public void onBackPressed() {
        if (section != GallerySection.PHOTOS) switchSection(GallerySection.PHOTOS);
        else super.onBackPressed();
    }

    private static String visitCaption(long millis) {
        java.time.ZonedDateTime time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return (time.toLocalDate().equals(LocalDate.now()) ? "今天" : CARD_DATE.format(time)) + " " + VISIT_TIME.format(time);
    }

    private void photoOptions(Photo p) {
        if (section == GallerySection.TRASH) { trashRequest(p, false); return; }
        new AlertDialog.Builder(this).setTitle(p.name)
                .setItems(new String[]{"编辑搜索词", "移入最近回收"}, (d,i) -> {
                    if (i == 0) editKeywords(p); else trashRequest(p, true);
                }).show();
    }

    private void trashRequest(Photo p, boolean remove) {
        try {
            PendingIntent consent = MediaStore.createTrashRequest(getContentResolver(), Collections.singletonList(p.uri), remove);
            startIntentSenderForResult(consent.getIntentSender(), remove ? 41 : 42, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException | RuntimeException ex) {
            toast("暂时无法更改这张照片");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request == 41 || request == 42) && result == RESULT_OK) {
            toast(request == 41 ? "已移入最近回收" : "已还原到相册");
            if (active) reload();
        }
    }

    private void buildResults() {
        gap(photoPage, 8);
        LinearLayout bar = row();
        photoPage.addView(bar, -1, -2);
        resultTitle = label("照片图库", 17, INK, true);
        bar.addView(resultTitle, weight());
        count = label("", 14, MUTED, true);
        bar.addView(count);
        status = label("", 13, MUTED, false);
        photoPage.addView(status);
        gap(photoPage, 8);

        FrameLayout content = new FrameLayout(this);
        photoPage.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        grid = new RecyclerView(this);
        layout = new StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL);
        grid.setLayoutManager(layout);
        grid.setItemAnimator(null);
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        tiles = new Tiles();
        grid.setAdapter(tiles);
        grid.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r - l != or - ol) grid.post(() -> {
                if (isDestroyed()) return;
                updateColumns();
                tiles.notifyDataSetChanged();
            });
        });
        content.addView(grid);
        empty = column();
        empty.setGravity(Gravity.CENTER);
        empty.setBackground(shape(0xffffffff, 20, 0));
        pad(empty, 12, 8);
        empty.addView(icon(R.mipmap.ic_launcher), dp(64), dp(64));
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
        photoPage.addView(access, foot);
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
        searchVersion++;
        if (searchJob != null) searchJob.cancel(false);
        revision++;
        source.cancel();
        main.removeCallbacks(refresh);
        main.removeCallbacks(searchChanged);
        changeFilter();
        if (observing) { getContentResolver().unregisterContentObserver(observer); observing = false; }
        library.clear();
        visible.clear();
        tiles.notifyDataSetChanged();
        cache.evictAll();
        super.onPause();
    }

    protected void onDestroy() {
        searches.shutdownNow();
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
        visible.clear();
        reasons = Collections.emptyMap();
        tiles.notifyDataSetChanged();
        cache.evictAll();
        changeFilter();
        if (section == GallerySection.GROUPS) { loading = false; return; }
        if (!loading) {
            source.clearCache();
            return;
        }
        if (!observing) {
            getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            observing = true;
        }
        source.load(section, this);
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
        scrollToStart = true;
        if (active && section == GallerySection.PHOTOS && !query.semanticPrompt.isEmpty() && !library.isEmpty()) {
            status.setText("正在匹配画面…");
            status.setVisibility(View.VISIBLE);
        }
        dateButton.setText(PhotoQuery.DATES[days] + " ⌄");
        typeButton.setText(PhotoQuery.TYPES[kind] + " ⌄");
        prefs.edit().putString("query", keyword).putInt("days", days).putInt("kind", kind).apply();
        render();
    }

    private void render() {
        if (!active) return;
        if (section == GallerySection.GROUPS) return;
        if (section != GallerySection.PHOTOS) {
            PhotoSearch.Results shelf = new PhotoSearch.Results();
            shelf.photos.addAll(library);
            display(shelf);
            return;
        }
        int ticket = ++searchVersion;
        if (searchJob != null) searchJob.cancel(false);
        PhotoQuery current = query;
        List<Photo> snapshot = new ArrayList<>(library);
        searchJob = searches.submit(() -> {
            PhotoSearch.Results result = engine.find(current, snapshot);
            main.post(() -> {
                if (active && ticket == searchVersion) display(result);
            });
        });
    }

    private void display(PhotoSearch.Results result) {
        if (!result.photos.equals(visible) || !result.reasons.equals(reasons)) {
            visible.clear();
            visible.addAll(result.photos);
            reasons = result.reasons;
            updateColumns();
            tiles.notifyDataSetChanged();
        }
        if (scrollToStart && !visible.isEmpty()) {
            grid.scrollToPosition(0);
            scrollToStart = false;
        }
        if (section == GallerySection.PHOTOS)
            resultTitle.setText(keyword.trim().isEmpty() && days == 0 && kind == 0 ? "照片图库" : "筛选结果");
        boolean granted = canRead();
        count.setText(loading || !granted ? "" : visible.size() + " 张");
        String progress = "";
        if (pending > 0) progress = "本机识别中 · " + (library.size() - pending) + " / " + library.size();
        if (failed > 0) progress += (progress.isEmpty() ? "" : "  ·  ") + failed + " 张未完整识别";
        if (result.modelUnavailable) progress += (progress.isEmpty() ? "" : "  ·  ") + "画面搜索暂不可用，已查找文字";
        String summary = section == GallerySection.PHOTOS && granted && !keyword.trim().isEmpty() ? query.visualSummary(ZoneId.systemDefault()) : "";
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
        else if (section == GallerySection.RECENT) setEmpty("还没有访问记录", "在照片页打开一张照片，就能在这里再找到它");
        else if (section == GallerySection.TRASH) setEmpty("最近回收为空", "长按照片可移入系统回收站");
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
        menu.getMenu().add("保存当前筛选").setOnMenuItemClickListener(item -> { groupPage.save(keyword, days, kind, false); return true; });
        menu.getMenu().add("修图助手").setOnMenuItemClickListener(item -> {
            startActivity(new Intent(this, RetouchActivity.class)); return true;
        });
        menu.getMenu().add("清空条件").setOnMenuItemClickListener(item -> { setRule(0, 0, ""); return true; });
        menu.show();
    }

    private void setRule(int date, int type, String value) {
        days = Math.max(0, Math.min(date, PhotoQuery.DATES.length - 1));
        kind = Math.max(0, Math.min(type, PhotoQuery.TYPES.length - 1));
        search.setText(value);
        search.setSelection(value.length());
        changeFilter();
    }

    static String legacyName(String name) { return name.isEmpty() ? "" : "文件名：" + name; }

    private void updateColumns() {
        int columns = Math.max(1, Math.min(4, grid.getWidth() / dp(155)));
        if (visible.size() == 1 && grid.getWidth() < dp(530)) columns = 1;
        if (columns != layout.getSpanCount()) layout.setSpanCount(columns);
    }

    private void openPhoto(Photo p) {
        try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(p.uri, "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            source.recordVisit(p);
        }
        catch (ActivityNotFoundException | SecurityException ex) { toast("无法打开这张图片"); }
    }

    private void editKeywords(Photo p) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("例如：毕业展、街头纪实");
        input.setText(p.annotation);
        LinearLayout box = column();
        pad(box, 22, 6);
        box.addView(input);
        new AlertDialog.Builder(this).setTitle("照片搜索词").setView(box)
                .setNegativeButton("取消", null).setPositiveButton("保存", (dialog, button) -> {
                    source.annotate(p, input.getText().toString().trim());
                    render();
                    toast("已保存搜索词");
                }).show();
    }

    private class PhotoCard extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView date, detail;
        Future<?> pending;
        String key;
        Photo bound;

        PhotoCard(LinearLayout card) {
            super(card);
            StaggeredGridLayoutManager.LayoutParams lp = new StaggeredGridLayoutManager.LayoutParams(-1, -2);
            lp.setMargins(dp(4), dp(3), dp(4), dp(9));
            card.setLayoutParams(lp);
            pad(card, 4, 4);
            card.setBackground(shape(0xffffffff, 17, 0));
            image = new ImageView(GalleryActivity.this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackground(shape(LIGHT, 13, 0));
            image.setClipToOutline(true);
            card.addView(image);
            LinearLayout meta = row();
            pad(meta, 6, 7);
            card.addView(meta, -1, -2);
            date = label("", 13, INK, true);
            detail = label("", 11, MUTED, false);
            meta.addView(date, weight());
            meta.addView(detail);
            card.setOnClickListener(v -> {
                if (bound == null) return;
                if (section == GallerySection.TRASH) trashRequest(bound, false); else openPhoto(bound);
            });
            card.setOnLongClickListener(v -> {
                if (bound == null) return false;
                photoOptions(bound);
                return true;
            });
        }

        void bind(Photo p) {
            if (pending != null) pending.cancel(false);
            bound = p;
            LocalDate day = Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).toLocalDate();
            String caption = day.getYear() == LocalDate.now().getYear() ? CARD_DATE.format(day) : day.toString();
            String match = reasons.getOrDefault(p, p.screenshot ? "截图" : "照片");
            if (section == GallerySection.RECENT) {
                caption = visitCaption(p.shelfTime);
                match = "已访问";
            } else if (section == GallerySection.TRASH) {
                caption = p.shelfTime > 0 ? CARD_DATE.format(Instant.ofEpochMilli(p.shelfTime)
                        .atZone(ZoneId.systemDefault())) + "到期" : "已回收";
                match = "还原";
            }
            date.setText(caption);
            detail.setText(match);
            itemView.setContentDescription(p.name + "，" + caption + "，" + match);
            int width = Math.max(dp(100), grid.getWidth() / layout.getSpanCount() - dp(16));
            float aspect = p.width > 0 && p.height > 0 ? (float)p.height / p.width : 1;
            int height = Math.round(width * Math.max(.52f, Math.min(1.5f, aspect)));
            image.setLayoutParams(new LinearLayout.LayoutParams(-1, height));
            String wanted = p.uri + "@" + width + "x" + height;
            key = wanted;
            Bitmap hit = cache.get(wanted);
            image.setImageBitmap(hit);
            if (hit != null) return;
            int ticket = revision;
            pending = previews.submit(() -> {
                try {
                    Bitmap bitmap = getContentResolver().loadThumbnail(p.uri, new Size(width, height), null);
                    runOnUiThread(() -> {
                        if (ticket != revision || !active) return;
                        cache.put(wanted, bitmap);
                        if (wanted.equals(key)) image.setImageBitmap(bitmap);
                    });
                } catch (java.io.IOException | RuntimeException ignored) { /* A photo can be removed mid-scroll. */ }
            });
        }
    }

    private class Tiles extends RecyclerView.Adapter<PhotoCard> {
        @Override public int getItemCount() { return visible.size(); }
        @Override public PhotoCard onCreateViewHolder(ViewGroup parent, int type) { return new PhotoCard(column()); }
        @Override public void onBindViewHolder(PhotoCard card, int position) { card.bind(visible.get(position)); }
        @Override public void onViewRecycled(PhotoCard card) {
            if (card.pending != null) card.pending.cancel(false);
            card.bound = null;
            card.key = null;
            card.image.setImageDrawable(null);
        }
    }
}

