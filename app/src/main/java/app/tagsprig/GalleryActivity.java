package app.tagsprig;

import app.tagsprig.ui.AlbumDialog;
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
import app.tagsprig.calendar.PhotoCalendar;
import app.tagsprig.media.PhotoUris;
import app.tagsprig.sync.SyncActivity;
import app.tagsprig.ui.AlbumPalette;
import app.tagsprig.ui.Motion;
import app.tagsprig.ui.Aperture;
import app.tagsprig.ui.AlbumSheet;
import app.tagsprig.ui.AlbumUi;

public class GalleryActivity extends Activity implements GalleryLibrary.Listener {
    private int PAPER, INK, ACCENT, MUTED, LIGHT;
    private static final GallerySection[] OPTIONAL = {GallerySection.RECENT, GallerySection.TRASH};
    private final List<GallerySection> sections = new ArrayList<>();
    private GallerySection section = GallerySection.PHOTOS;
    private LinearLayout photoPage;
    private FluidBar navigation;
    private boolean changingMode;
    private Bitmap[] previousSurface;
    private LinearLayout selectionBar;
    private Button selectionActions;
    private TextView pageTitle;
    private Button today, pick;
    private PhotoFilter filter;
    private ScrollView albums;
    private LinearLayout albumList;
    private List<Photo> unfiltered = Collections.emptyList();
    private PhotoCalendar calendar;
    private ImageButton more;
    private Aperture appearance;
    private final ExecutorService previews = Executors.newFixedThreadPool(3);
    private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter VISIT_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::reload;
    private List<Photo> visible = Collections.emptyList();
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
    private int revision;
    private SharedPreferences prefs;
    private GalleryLibrary source;
    private LinearLayout root, masthead, empty;
    private app.tagsprig.ui.Robin robin;
    private TextView count, emptyTitle, emptyBody;
    private Button access;
    private RecyclerView grid;
    private PhotoGrid timeline;
    private Button importButton;
    private String consentCopy;
    private boolean copying;
    private StaggeredGridLayoutManager layout;
    private Tiles tiles;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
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
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AlbumPalette.appearance(base));
    }

    public void onCreate(Bundle saved) {
        setTheme(R.style.TagSprigTheme);
        super.onCreate(saved);
        PAPER = getColor(R.color.canvas);
        INK = getColor(R.color.ink);
        ACCENT = getColor(R.color.blue_gray);
        MUTED = getColor(R.color.muted);
        LIGHT = getColor(R.color.tint);
        if (saved != null) {
            for (GallerySection tab : GallerySection.values()) {
                if (tab != GallerySection.PICK
                        && tab.name().equals(saved.getString("section"))) section = tab;
            }
            consentCopy = saved.getString("consentCopy");
        }
        filter = new PhotoFilter(this, saved == null ? null : saved.getBundle("filter"));
        prefs = getSharedPreferences("gallery", MODE_PRIVATE);
        // Retire the old overlay notification without touching calendar reminders.
        android.app.NotificationManager notifications = getSystemService(android.app.NotificationManager.class);
        if (notifications.getNotificationChannel("retouch-session") != null)
            notifications.deleteNotificationChannel("retouch-session");
        source = new GalleryLibrary(this);
        root = column();
        root.setFocusableInTouchMode(true);
        root.setBackgroundResource(R.drawable.paper);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        setContentView(root);
        calendar = new PhotoCalendar(this, saved);
        LocalDate requested = saved == null ? CalendarReminders.openedDay(getIntent()) : null;
        if (requested != null) {
            section = GallerySection.CALENDAR;
            calendar.show(requested);
        }
        buildHeader();
        buildResults();
        timeline.restore(saved);
        albums = new AlbumUi(this).scroll();
        albumList = column();
        pad(albumList, AlbumUi.PAGE, 4);
        albums.addView(albumList);
        root.addView(albums, new LinearLayout.LayoutParams(-1,0,1));
        root.addView(calendar.view, new LinearLayout.LayoutParams(-1, 0, 1));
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
        if (saved != null && saved.getBoolean("theme")) finishTheme();
    }

    private void buildHeader() {
        masthead = row();
        masthead.setPadding(dp(20),dp(4),dp(12),dp(4));
        root.addView(masthead, -1, dp(94));
        LinearLayout heading = column();
        pageTitle = label("", 33, INK, true);
        AlbumUi.title(pageTitle);
        AlbumUi.fit(pageTitle, 16, 34);
        heading.addView(pageTitle, -1, dp(48));
        count = label("", 14, MUTED, false);
        count.setIncludeFontPadding(false);
        AlbumUi.fit(count, 11, 14);
        heading.addView(count,-1,dp(getResources().getConfiguration().fontScale > 1.2f ? 26 : 20));
        masthead.addView(heading, weight());
        today = new AlbumUi(this).button("今天", false, () -> calendar.today());
        today.setTextColor(ACCENT);
        today.setBackground(null);
        masthead.addView(today, dp(68), dp(48));
        LinearLayout.LayoutParams bell = new LinearLayout.LayoutParams(-2, dp(48));
        bell.setMarginStart(dp(7));
        masthead.addView(calendar.reminder, bell);
        pick = new AlbumUi(this).button("筛选", false,
                () -> filter.show(this, unfiltered, () -> { applyFilter(); timeline.startOver(); }));
        android.graphics.drawable.Drawable sliders = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_filter).mutate();
        sliders.setBounds(0,0,dp(20),dp(20));
        sliders.setTint(ACCENT);
        pick.setCompoundDrawablesRelative(sliders,null,null,null);
        pick.setCompoundDrawablePadding(dp(6));
        pick.setTextColor(ACCENT);
        pick.setPadding(dp(6),0,dp(6),0);
        pick.setBackground(null);
        LinearLayout.LayoutParams pickParams = new LinearLayout.LayoutParams(-2,dp(48));
        pickParams.setMarginEnd(dp(2));
        masthead.addView(pick, pickParams);
        SharedPreferences mode = AlbumPalette.preferences(this);
        boolean dark = mode.getBoolean(AlbumPalette.DARK, false);
        appearance = new Aperture(this, dark);
        appearance.setContentDescription(dark ? "切换到浅色模式" : "切换到深色模式");
        appearance.setTooltipText(appearance.getContentDescription());
        Motion.feedback(appearance);
        appearance.setOnClickListener(v -> appearance.close(() -> {
            if (isFinishing() || isDestroyed()) return;
            mode.edit().putBoolean(AlbumPalette.DARK,!dark).apply();
            changingMode = true;
            previousSurface = captureSurface();
            recreate();
        }));
        masthead.addView(appearance,dp(48),dp(48));
        more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_more);
        more.setColorFilter(INK);
        more.setBackground(null);
        masthead.addView(more, dp(48), dp(48));
        more.setOnClickListener(this::showMenu);

        photoPage = column();
        pad(photoPage, 12, 0);
        root.addView(photoPage, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void buildNavigation() {
        if (navigation != null) root.removeView(navigation);
        sections.clear();
        sections.add(GallerySection.PHOTOS);
        sections.add(GallerySection.PICK);
        sections.add(GallerySection.CALENDAR);
        sections.add(GallerySection.ALBUMS);
        for (GallerySection extra : OPTIONAL) {
            if (prefs.getBoolean("pin_" + extra.name(), false)) sections.add(extra);
        }
        navigation = new FluidBar(this, sections, this::switchSection);
        int margin = Math.max(0, Math.min(dp(16),
                (getResources().getDisplayMetrics().widthPixels - dp(10 + 48*sections.size()))/2));
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(-1, dp(60));
        bar.setMargins(margin, dp(7), margin, dp(10));
        root.addView(navigation, bar);
    }

    private void switchSection(GallerySection destination) {
        if (destination == GallerySection.PICK) {
            startActivity(new Intent(this, PickActivity.class).putExtra("filter", filter.values));
            return;
        }
        if (section == destination) return;
        timeline.clearSelection();
        if (section == GallerySection.CALENDAR) calendar.suspend();
        section = destination;
        showSection();
        Motion.enter(section == GallerySection.CALENDAR ? calendar.view :
                section == GallerySection.ALBUMS ? albums : photoPage, 8);
        reload();
    }

    private void showSection() {
        AlbumUi.fit(pageTitle,16,34);
        pageTitle.setText(section == GallerySection.CALENDAR ? "日历" : section.title);
        boolean diary = section == GallerySection.CALENDAR;
        calendar.view.setVisibility(diary ? View.VISIBLE : View.GONE);
        calendar.reminder.setVisibility(diary ? View.VISIBLE : View.GONE);
        boolean index = section == GallerySection.ALBUMS;
        albums.setVisibility(index ? View.VISIBLE : View.GONE);
        photoPage.setVisibility(diary || index ? View.GONE : View.VISIBLE);
        count.setVisibility(diary || index ? View.GONE : View.VISIBLE);
        pick.setVisibility(section == GallerySection.PHOTOS ? View.VISIBLE : View.GONE);
        appearance.setVisibility(diary && getResources().getConfiguration().screenWidthDp < 370
                ? View.GONE : View.VISIBLE);
        today.setVisibility(diary ? View.VISIBLE : View.GONE);
        masthead.getLayoutParams().height = dp(diary || index ? 78 :
                getResources().getConfiguration().fontScale > 1.25f ? 106 : 96);
        more.setVisibility(diary ? View.GONE : View.VISIBLE);
        more.setContentDescription("更多照片操作");
        navigation.select(section);
    }

    // A short-lived, downsampled surface bridges only our own theme recreation.
    // Never write a photo or a view reference into saved state.
    @Override public Object onRetainNonConfigurationInstance() { return previousSurface; }

    private Bitmap[] captureSurface() {
        if (!changingMode || !Motion.enabled(this) || root.getWidth()==0 || root.getHeight()==0)
            return null;
        try {
            float scale = Math.min(1f, 960f / Math.max(root.getWidth(), root.getHeight()));
            Bitmap last = Bitmap.createBitmap(Math.max(1,(int)(root.getWidth()*scale)),
                    Math.max(1,(int)(root.getHeight()*scale)), Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(last);
            canvas.scale(scale, scale);
            root.draw(canvas);
            return new Bitmap[]{last};
        } catch (RuntimeException unsupported) {
            return null; // Some providers supply hardware-only bitmaps.
        }
    }

    private void finishTheme() {
        appearance.open();
        if (!(getLastNonConfigurationInstance() instanceof Bitmap[])) return;
        Bitmap[] holder = (Bitmap[])getLastNonConfigurationInstance();
        Bitmap snapshot = holder[0];
        holder[0] = null;
        if (snapshot == null || !Motion.enabled(this)) return;
        android.graphics.drawable.BitmapDrawable layer =
                new android.graphics.drawable.BitmapDrawable(getResources(), snapshot);
        root.post(() -> {
            if (!root.isAttachedToWindow()) return;
            layer.setBounds(0,0,root.getWidth(),root.getHeight());
            root.getOverlay().add(layer);
            android.animation.ValueAnimator fade = android.animation.ValueAnimator.ofInt(255,0);
            fade.setDuration(230);
            fade.addUpdateListener(a -> layer.setAlpha((int)a.getAnimatedValue()));
            fade.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { root.getOverlay().remove(layer); }
            });
            fade.start();
        });
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        calendar.save(out);
        out.putBoolean("theme", changingMode);
        timeline.save(out);
        out.putBundle("filter", filter.values);
        out.putString("section", section.name());
        out.putString("consentCopy", consentCopy);
    }

    @Override public void onBackPressed() {
        if (timeline.clearSelection()) return;
        if (section == GallerySection.CALENDAR && calendar.expandMonth()) return;
        if (section != GallerySection.PHOTOS) switchSection(GallerySection.PHOTOS);
        else if (!filter.values.isEmpty()) { filter.values.clear(); applyFilter(); timeline.startOver(); }
        else super.onBackPressed();
    }

    private static String visitCaption(long millis) {
        java.time.ZonedDateTime time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return (time.toLocalDate().equals(LocalDate.now()) ? "今天" : CARD_DATE.format(time)) + " " + VISIT_TIME.format(time);
    }

    private void photoOptions(Photo p) {
        if (section == GallerySection.TRASH) { trashRequest(p, false); return; }
        AlbumSheet actions = new AlbumSheet(this,p.time>0 ?
                Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).toLocalDate().toString() : "照片操作");
        actions.action("加入相册", R.drawable.tab_albums, () -> filter.assign(this,p,this::reload));
        if (section == GallerySection.PHOTOS)
            actions.action("查找相似照片", R.drawable.ic_search, () -> enhance(p.uri));
        actions.action("分享", 0, () -> PhotoActions.share(this,Collections.singletonList(p)));
        actions.action("贴到日历", R.drawable.tab_calendar, () -> {
            LocalDate date = p.time > 0 ? Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).toLocalDate() : LocalDate.now();
            calendar.postFromGallery(p.uri, date, () -> switchSection(GallerySection.CALENDAR));
        });
        actions.action("移入最近回收", R.drawable.tab_trash, () -> trashRequest(p,true));
        actions.show("取消",null);
    }

    private void trashRequest(Photo p, boolean remove) {
        if (copying || consentCopy != null) { toast("请等当前照片处理完成"); return; }
        LocalPhotos store = LocalPhotos.get(this);
        if (p.localId != null && (remove || p.original == null)) {
            store.move(p.localId, remove ? LocalPhotos.BIN : LocalPhotos.ALBUM);
            reload();
        } else if (remove) {
            prepareRecovery(p);
        } else if (p.original == null) {
            sendConsent(p.uri, false, null);
        } else {
            int state = store.originalState(p);
            if (state == 1) { sendConsent(p.original, false, p.localId); return; }
            Uri tree = PhotoFolder.current(this);
            boolean folderConnected = !p.originalKey.startsWith("tree:") || (tree != null
                    && tree.getAuthority().equals(p.original.getAuthority())
                    && android.provider.DocumentsContract.getTreeDocumentId(tree).equals(android.provider.DocumentsContract.getTreeDocumentId(p.original)));
            if (state == 0 && folderConnected) store.discard(p.localId);
            else store.move(p.localId, LocalPhotos.ALBUM);
            toast(state == 0 && folderConnected ? "原图已可访问" : "已恢复到 tagsprig");
            reload();
        }
    }

    private void prepareRecovery(Photo p) {
        if (copying) { toast("请等当前照片处理完成"); return; }
        copying = true;

        LocalPhotos store = LocalPhotos.get(this);
        LocalPhotos.transfers.execute(() -> {
            try {
                String id = store.copy(p.uri, p);
                main.post(() -> {
                    copying = false;
                    if (!active || isDestroyed()) { store.discard(id); return; }
                    if (p.document) { store.move(id, LocalPhotos.BIN); reload(); }
                    else sendConsent(p.uri, true, id);
                });
            } catch (java.io.IOException | RuntimeException ex) {
                main.post(() -> { copying = false; if (active) toast("未能保存恢复副本，请检查照片权限和可用空间"); });
            }
        });
    }

    private void sendConsent(Uri uri, boolean remove, String copy) {
        consentCopy = copy;
        if (checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            ContentValues change = new ContentValues();
            change.put(MediaStore.MediaColumns.IS_TRASHED, remove ? 1 : 0);
            boolean updated = false;
            try { updated = getContentResolver().update(uri, change, null, null) == 1; }
            catch (SecurityException | IllegalArgumentException ignored) { /* Use the system consent path. */ }
            if (updated) { finishTrashRequest(remove, true); return; }
        }
        try {
            PendingIntent consent = MediaStore.createTrashRequest(getContentResolver(), Collections.singletonList(uri), remove);
            startIntentSenderForResult(consent.getIntentSender(), remove ? 41 : 42, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException | RuntimeException ex) {
            if (remove) LocalPhotos.get(this).discard(copy);
            consentCopy = null;
            toast("暂时无法更改这张照片");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PhotoCalendar.PICK) {
            calendar.picked(result == RESULT_OK && data != null ? data.getData() : null);
            return;
        }
        if (request == 45 && result == RESULT_OK && data != null && data.getData() != null) {
            try { PhotoFolder.connect(this, data.getData()); toast("已连接文件夹"); reload(); }
            catch (RuntimeException ex) { toast("此提供方未授予长期读取权限，可改用其他文件夹或从文件导入"); }
        }
        if (request == 43 && result == RESULT_OK) importPhotos(PhotoUris.selection(data));
        if (request == 41 || request == 42) finishTrashRequest(request == 41, result == RESULT_OK);
    }

    private void finishTrashRequest(boolean remove, boolean accepted) {
        LocalPhotos store = LocalPhotos.get(this);
        if (consentCopy != null) {
            if (remove && accepted) store.move(consentCopy, LocalPhotos.BIN);
            else if (remove || accepted) store.discard(consentCopy);
            consentCopy = null;
        }
        if (accepted) Motion.pulse(navigation, 0);
        if (accepted) toast(remove ? "已移入最近回收" : "已还原到相册");
        if (active) reload();
    }

    private void buildResults() {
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
        timeline = new PhotoGrid(this, prefs, previews, new PhotoGrid.Actions() {
            public void open(Photo photo) { openPhoto(photo); }
            public void selected(int size) {
                boolean entering = size>0 && selectionBar.getVisibility()!=View.VISIBLE;
                selectionBar.setVisibility(size>0 ? View.VISIBLE : View.GONE);
                selectionActions.setVisibility(size==1 ? View.VISIBLE : View.GONE);
                if (entering) Motion.enter(selectionBar, 10);
            }
        });
        content.addView(timeline);
        AlbumUi controls = new AlbumUi(this);
        selectionBar = row();
        selectionBar.setVisibility(View.GONE);
        selectionBar.addView(controls.button("取消",false, () -> timeline.clearSelection()), weight());
        selectionActions = controls.button("更多",false, () -> {
            List<Photo> selected = timeline.selectedPhotos();
            if (selected.size() == 1) photoOptions(selected.get(0));
        });
        selectionBar.addView(selectionActions, weight());
        Button share = controls.button("分享",true,
                () -> PhotoActions.share(this, timeline.selectedPhotos()));
        selectionBar.addView(share,weight());
        photoPage.addView(selectionBar,-1,dp(50));
        empty = column();
        empty.setGravity(Gravity.CENTER);

        pad(empty, 12, 8);
        robin = new app.tagsprig.ui.Robin(this);
        empty.addView(robin, dp(72), dp(72));
        emptyTitle = label("", 19, INK, true);
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle);
        gap(empty, 5);
        emptyBody = label("", 14, MUTED, false);
        emptyBody.setGravity(Gravity.CENTER);
        empty.addView(emptyBody);
        importButton = new AlbumUi(this).button("连接照片文件夹", false, this::folderOptions);
        gap(empty, 12);
        empty.addView(importButton);
        content.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        access = new Button(this);
        access.setTextSize(15);
        access.setTextColor(PAPER);
        access.setBackground(shape(ACCENT, AlbumUi.RADIUS));
        Motion.feedback(access);
        access.setOnClickListener(v -> requestAccess());
        LinearLayout.LayoutParams foot = new LinearLayout.LayoutParams(-1, dp(48));
        foot.setMargins(dp(10),dp(8),dp(10),dp(8));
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
        if (code == PhotoCalendar.NOTIFICATIONS) { calendar.finishReminder(); return; }
        if (active) reload();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        LocalDate date = CalendarReminders.openedDay(intent);
        if (date == null) return;
        switchSection(GallerySection.CALENDAR);
        calendar.show(date);
    }

    protected void onResume() {
        super.onResume();
        app.tagsprig.sync.SyncJob.refresh(this);
        active = true;
        reload();
        boolean awaitingImport = LocalPhotos.importing;
        LocalPhotos store = LocalPhotos.get(this);
        LocalPhotos.transfers.execute(() -> {

            boolean refreshed = false;
            for (Photo p : store.list(LocalPhotos.EXTERNAL)) {
                int state = store.originalState(p);
                if (state == 0) store.discard(p.localId);
                else if (state == 1) { store.move(p.localId, LocalPhotos.BIN); refreshed = true; }
                else { store.move(p.localId, LocalPhotos.UNAVAILABLE); refreshed = true; }
            }
            boolean changed = refreshed;
            main.post(() -> {
                if (!active || isDestroyed()) return;
                if (changed || awaitingImport) reload();

            });
        });
    }

    protected void onPause() {
        active = false;
        timeline.clear();
        unfiltered = Collections.emptyList();
        revision++;
        source.cancel();
        main.removeCallbacks(refresh);
        if (observing) { getContentResolver().unregisterContentObserver(observer); observing = false; }
        visible = Collections.emptyList();
        tiles.notifyDataSetChanged();
        cache.evictAll();
        super.onPause();
    }

    protected void onDestroy() {
        calendar.suspend();
        source.close();
        previews.shutdownNow();
        super.onDestroy();
    }

    private void reload() {
        if (!active) return;
        revision++;
        source.cancel();
        timeline.clear();
        unfiltered = Collections.emptyList();
        if (section == GallerySection.CALENDAR) {
            if (observing) {
                getContentResolver().unregisterContentObserver(observer);
                observing = false;
            }
            main.removeCallbacks(refresh);
            int oldCount = visible.size();
            visible = Collections.emptyList();
            if (oldCount > 0) tiles.notifyDataSetChanged();
            cache.evictAll();
            calendar.refresh();
            return;
        }
        loadError = false;
        loading = true;
        access.setVisibility(section == GallerySection.PHOTOS && !canRead() && PhotoFolder.current(this) == null
                ? View.VISIBLE : View.GONE);
        access.setText("授权访问照片");
        visible = Collections.emptyList();
        tiles.notifyDataSetChanged();
        cache.evictAll();
        render();
        if (canRead() && !observing) try {
            getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            observing = true;
        } catch (RuntimeException ignored) { /* Refresh on resume on limited providers. */ }
        source.load(section == GallerySection.ALBUMS ? GallerySection.PHOTOS : section, canRead(), this);
    }

    public void onPhotos(List<Photo> photos) {
        unfiltered = photos;
        if (section == GallerySection.PHOTOS || section == GallerySection.ALBUMS)
            SmartEngine.refresh(this,photos,null);
        loading = false;
        if (section == GallerySection.ALBUMS) buildAlbums();
        applyFilter();
    }

    private void smartGroups() { startActivity(new Intent(this,SmartActivity.class)); }

    private void enhance() { enhance(null); }

    private void enhance(Uri reference) {
        Intent intent = new Intent(this, EnhanceActivity.class);
        if (section == GallerySection.PHOTOS) intent.putExtra("filter", filter.values);
        if (reference != null) intent.putExtra("reference", reference.toString());
        startActivity(intent);
    }

    private void openSync() { startActivity(new Intent(this, SyncActivity.class)); }

    private void albumRow(String name, String detail, Runnable action) {
        AlbumUi ui = new AlbumUi(this);
        LinearLayout item = row();
        item.setMinimumHeight(dp(62));
        pad(item, 14, 12);
        item.setBackground(ui.bg(ui.surface, 16));
        Motion.press(item);
        ImageView badge = icon(name.equals("收藏") ? R.drawable.ic_heart : R.drawable.tab_albums);
        badge.setColorFilter(ACCENT);
        item.addView(badge,dp(24),dp(24));
        item.addView(new View(this), dp(14), 1);
        TextView title = label(name, 17, INK, false);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        item.addView(title, weight());
        TextView value = label(detail, 14, MUTED, false);
        value.setPadding(dp(8), 0,dp(14),0);
        item.addView(value);
        ImageView next = icon(R.drawable.ic_back);
        next.setColorFilter(MUTED);
        next.setRotation(180);
        item.addView(next,dp(15),dp(15));
        item.setOnClickListener(v -> action.run());
        albumList.addView(item);
        ui.gap(albumList, 8);
    }

    private void buildAlbums() {
        albumList.removeAllViews();
        albumRow("智能筛选组", "自动更新", this::smartGroups);
        albumRow("智能查找", "以图搜图", this::enhance);
        gap(albumList, 8);
        Set<String> available = new HashSet<>();
        for (Photo p : unfiltered) available.add(p.identity);
        for (String name : filter.names()) {
            int n = 0;
            for (String id : filter.members(name)) if (available.contains(id)) n++;
            albumRow(name, n + " 张", () -> {
                filter.values.clear();
                filter.values.putString("相册", name);
                timeline.startOver();
                switchSection(GallerySection.PHOTOS);
            });
        }
        Button add = new AlbumUi(this).button("＋  新建相册", false,
                () -> filter.create(this, () -> {
                    buildAlbums();
                    Motion.enter(albumList, 8);
                }));
        add.setBackground(null);
        add.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        add.setPadding(0,0,0,0);
        add.setTextColor(ACCENT);
        albumList.addView(add, -1, dp(56));
        gap(albumList, 24);
        albumRow("电脑同步", "Windows", this::openSync);
        for (GallerySection extra : OPTIONAL) albumRow(extra.title, "", () -> switchSection(extra));
    }

    private void applyFilter() {
        boolean photos = section == GallerySection.PHOTOS;
        visible = photos ? filter.apply(unfiltered) : unfiltered;
        if (photos) {
            boolean album = filter.values.containsKey("相册");
            AlbumUi.fit(pageTitle,album ? 12 : 16,34);
            pageTitle.setMaxLines(album ? 2 : 1);
            pageTitle.setText(filter.values.getString("相册","照片"));
            pick.setText(filter.values.isEmpty() ? "筛选" : "筛选 " + filter.values.size());
            pick.setBackground(filter.values.isEmpty() ? null : shape(LIGHT,AlbumUi.RADIUS));
        }
        if (photos) timeline.show(visible);
        else {
            updateColumns();
            tiles.notifyDataSetChanged();
        }
        render();
    }

    public void onError() {
        loading = false;
        loadError = true;
        if (section == GallerySection.ALBUMS) buildAlbums();
        render();
    }

    private void render() {
        boolean granted = canRead() || PhotoFolder.current(this) != null;
        String total = visible.size() + " 张";
        if (section == GallerySection.PHOTOS && !visible.isEmpty()) {
            boolean compact = getResources().getConfiguration().screenWidthDp < 365
                    || getResources().getConfiguration().fontScale > 1.25f;
            String summary = filter.summary(false);
            if (summary.isEmpty() && !compact) {
                long newest = visible.get(0).time;
                long oldest = visible.get(visible.size()-1).time;
                if (oldest > 0 && newest > 0) {
                    LocalDate from = Instant.ofEpochMilli(oldest).atZone(ZoneId.systemDefault()).toLocalDate();
                    LocalDate to = Instant.ofEpochMilli(newest).atZone(ZoneId.systemDefault()).toLocalDate();
                    DateTimeFormatter stamp = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.CHINA);
                    summary = from.equals(to) ? to.format(stamp) : from.getYear() == to.getYear()
                            ? from.getYear() + " 年" : from.getYear() + " – " + to.getYear();
                }
            }
            if (!summary.isEmpty()) total += (compact ? "  /  " : "   /   ") + summary;
        }
        count.setText(loading ? "" : total);
        boolean hasMatches = !visible.isEmpty();
        importButton.setVisibility(section == GallerySection.PHOTOS && !loading
                && !hasMatches ? View.VISIBLE : View.GONE);
        empty.setVisibility(hasMatches ? View.GONE : View.VISIBLE);
        boolean browsing = section == GallerySection.PHOTOS;
        timeline.setVisibility(hasMatches && browsing ? View.VISIBLE : View.GONE);
        grid.setVisibility(hasMatches && !browsing ? View.VISIBLE : View.GONE);
        if (hasMatches) return;
        if (loadError) setEmpty("相册读取失败", "请检查照片权限，或重新连接照片文件夹。");
        else if (loading) setEmpty("正在读取相册", "");
        else if (section == GallerySection.RECENT) setEmpty("还没有访问记录", "在照片页打开一张照片，就能在这里再找到它");
        else if (section == GallerySection.TRASH) setEmpty("最近回收为空", "这里显示本应用回收的照片和系统公开的回收记录。手机图库的私有回收站需在原图库中查看。");
        else if (section == GallerySection.PHOTOS && !filter.values.isEmpty())
            setEmpty("没有符合条件的照片", "点筛选调整范围，或长按一张照片后点更多");
        else if (!granted) setEmpty("连接你的相册", "");
        else setEmpty("相册里还没有照片", full() ? "拍摄或保存照片后，就能在这里找到它" : "可在右上角管理已选照片");
    }

    private void setEmpty(String title, String body) {
        robin.setVisibility(loading || getResources().getConfiguration().screenHeightDp < 490 ? View.GONE : View.VISIBLE);
        robin.pose(section == GallerySection.TRASH ? -2 : filter.values.containsKey("相册") ? 2 :
                !filter.values.isEmpty() ? 4 : 0);
        emptyTitle.setText(title);
        emptyBody.setText(body);
        emptyBody.setVisibility(body.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showMenu(View anchor) {
        AlbumSheet menu = new AlbumSheet(this, section.title);
        if (section == GallerySection.PHOTOS) {
            for (GallerySection extra : OPTIONAL) {
                if (!sections.contains(extra)) menu.action(extra.title, extra.icon, () -> switchSection(extra));
            }
            if (!sections.containsAll(Arrays.asList(OPTIONAL))) menu.group();
        } else {
            menu.action("返回照片", R.drawable.tab_photos, () -> switchSection(GallerySection.PHOTOS));
        }
        menu.action("智能筛选组", R.drawable.tab_albums, this::smartGroups);
        if (section == GallerySection.PHOTOS) menu.action("智能查找", 0, this::enhance);
        menu.action("电脑同步", 0, this::openSync);
        SharedPreferences legacy = getSharedPreferences("retouch-selection", MODE_PRIVATE);
        if (legacy.contains("uris")) menu.action("清除旧版选图授权", 0, () -> {
            try {
                org.json.JSONArray list = new org.json.JSONArray(legacy.getString("uris","[]"));
                for (int i = 0; i < list.length(); i++) {
                    Uri uri = Uri.parse(list.getString(i));
                    if (uri.equals(PhotoFolder.current(this)) ||
                            uri.toString().equals(getSharedPreferences("phone-link",0).getString("tree",null))) continue;
                    try { getContentResolver().releasePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (SecurityException ignored) { }
                }
                legacy.edit().remove("uris").apply();
                toast("旧版选图授权已清除，照片不变");
            } catch (org.json.JSONException badData) { toast("无法读取旧版选图记录"); }
        });
        menu.action("底栏设置", R.drawable.ic_more, this::chooseTabs);
        menu.action("关于应用", 0, () -> new AboutApp(this).show());
        if (section == GallerySection.PHOTOS) {
            menu.group();
            menu.action(PhotoFolder.current(this) == null ? "连接照片文件夹" : "管理照片文件夹", 0, this::folderOptions);
            menu.action("从文件导入照片", 0, this::pickPhotos);
            if (!full()) menu.action(canRead() ? "管理已选照片" : "管理系统相册权限", 0, this::requestAccess);
        }
        menu.show("关闭", null);
    }

    private void chooseTabs() {
        AlbumSheet sheet = new AlbumSheet(this, "在底栏显示");
        for (GallerySection extra : OPTIONAL) {
            String key = "pin_" + extra.name();
            Switch toggle = new Switch(this);
            toggle.setText(extra.title);
            toggle.setTextSize(17);
            toggle.setTextColor(INK);
            toggle.setMinHeight(dp(56));
            pad(toggle, 18, 0);
            android.content.res.ColorStateList track = new android.content.res.ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                    new int[]{ACCENT, MUTED});
            toggle.setTrackTintList(track);
            toggle.setThumbTintList(android.content.res.ColorStateList.valueOf(PAPER));
            toggle.setChecked(prefs.getBoolean(key, false));
            toggle.setOnCheckedChangeListener((button, checked) -> {
                prefs.edit().putBoolean(key, checked).apply();
                buildNavigation();
                showSection();
            });
            sheet.add(toggle);
        }
        sheet.show("关闭", null);
    }

    private void pickPhotos() {
        if (copying || LocalPhotos.importing) { toast("请等当前照片处理完成"); return; }
        new AlbumDialog.Builder(this).setTitle("从文件导入照片")
                .setMessage("选中的图片会复制到 tagsprig 本机空间。卓易通用户可在文件选择器中查看「我的设备（鸿蒙）」。若看不到照片，可先到卓易通的「我的 → 文件互传」导入。")
                .setNegativeButton("取消", null).setPositiveButton("选择照片", (d,w) -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    try { startActivityForResult(pick, 43); }
                    catch (ActivityNotFoundException ex) {
                        try { startActivityForResult(pick.setAction(Intent.ACTION_GET_CONTENT), 43); }
                        catch (ActivityNotFoundException unavailable) { toast("未找到文件选择器，可先通过卓易通「文件互传」导入图库"); }
                    }
                }).show();
    }

    private void folderOptions() {
        AlbumDialog.Builder choice = new AlbumDialog.Builder(this).setTitle("连接照片文件夹")
                .setMessage("选一次常用文件夹，之后打开 tagsprig 会读取其中的照片及子文件夹。卓易通里可查看「我的设备（鸿蒙）」或文件互传目录。")
                .setPositiveButton("选择文件夹", (d,w) -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    try { startActivityForResult(pick, 45); }
                    catch (ActivityNotFoundException ex) { toast("此设备没有文件夹选择器，可从右上角选择文件导入"); }
                }).setNegativeButton("取消", null);
        if (PhotoFolder.current(this) != null) choice.setNeutralButton("断开连接", (d,w) -> { PhotoFolder.connect(this, null); reload(); });
        choice.show();
    }

    private void importPhotos(List<Uri> selected) {
        if (selected.isEmpty()) return;
        copying = true;
        LocalPhotos.importing = true;
        toast("正在导入 " + selected.size() + " 张照片");
        LocalPhotos store = LocalPhotos.get(this);
        LocalPhotos.transfers.execute(() -> {
            int done = 0;
            for (Uri uri : selected) {
                try { store.copy(uri, null); done++; }
                catch (java.io.IOException | RuntimeException ignored) { /* Other selected files may still be readable. */ }
            }
            int total = done;
            LocalPhotos.importing = false;
            main.post(() -> {
                copying = false;
                if (!isDestroyed()) {
                    toast("已导入 " + total + " 张" + (total == selected.size() ? "" : "，其余图片无法读取或空间不足"));
                    reload();
                }
            });
        });
    }

    private void updateColumns() {
        int columns = Math.max(1, Math.min(4, grid.getWidth() / dp(155)));
        if (visible.size() == 1 && grid.getWidth() < dp(530)) columns = 1;
        if (columns != layout.getSpanCount()) layout.setSpanCount(columns);
    }

    private void openPhoto(Photo p) {
        if (p.localId == null && section != GallerySection.TRASH) { viewOriginal(p); return; }
        Uri uri = p.localId == null ? p.uri : androidx.core.content.FileProvider.getUriForFile(
                this, getPackageName() + ".photos", new java.io.File(p.uri.getPath()), p.name);
        viewInGallery(p, uri);
    }

    private void viewOriginal(Photo p) {
        if (copying) return;
        copying = true;
        LocalPhotos store = LocalPhotos.get(this);
        LocalPhotos.transfers.execute(() -> {
            // Open before launching the viewer so unlinking the original cannot interrupt the copy.
            java.io.InputStream opened;
            try { opened = getContentResolver().openInputStream(p.uri); }
            catch (java.io.IOException | RuntimeException e) { opened = null; }
            final java.io.InputStream stream = opened;
            main.post(() -> {
                copying = false;
                boolean launched = active && !isDestroyed() && viewInGallery(p, p.uri);
                LocalPhotos.transfers.execute(() -> {
                    try (java.io.InputStream in = stream) {
                        if (!launched) return;
                        String id = store.copyFrom(p.uri, p, in);
                        store.move(id, LocalPhotos.EXTERNAL);
                    } catch (java.io.IOException | RuntimeException e) {
                        main.post(() -> { if (!isDestroyed()) toast("本机恢复副本未保存，回收记录将以系统图库为准"); });
                    }
                });
            });
        });
    }

    private boolean viewInGallery(Photo p, Uri uri) {
        try {
            String mime = getContentResolver().getType(uri);
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime == null ? "image/*" : mime);
            view.setClipData(ClipData.newRawUri("photo", uri));
            startActivity(view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            if (section != GallerySection.TRASH) source.recordVisit(p);
            return true;
        } catch (ActivityNotFoundException | SecurityException ex) {
            toast("未找到可读取这张照片的图库"); return false;
        }
    }

    private class PhotoCard extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView date, detail;
        Future<?> pending;
        String key;
        final LinearLayout meta;
        Photo bound;

        PhotoCard(LinearLayout card) {
            super(card);
            StaggeredGridLayoutManager.LayoutParams lp = new StaggeredGridLayoutManager.LayoutParams(-1, -2);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            card.setLayoutParams(lp);
            card.setBackground(shape(getColor(R.color.surface), AlbumUi.PHOTO));
            image = new ImageView(GalleryActivity.this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackground(shape(LIGHT, AlbumUi.PHOTO));
            image.setClipToOutline(true);
            card.addView(image);
            meta = row();
            pad(meta, 10, 6);
            card.addView(meta, -1, -2);
            date = label("", 13, INK, true);
            detail = label("", 11, MUTED, false);
            meta.addView(date, weight());
            meta.addView(detail);
            Motion.feedback(detail);
            detail.setOnClickListener(v -> {
                if (section == GallerySection.TRASH && bound != null) trashRequest(bound, false);
            });
            Motion.feedback(card);
            card.setOnClickListener(v -> {
                if (bound == null) return;
                openPhoto(bound);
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
            String match = "";
            if (section == GallerySection.RECENT) {
                caption = visitCaption(p.shelfTime);
            } else if (section == GallerySection.TRASH) {
                caption = p.sourceUnavailable ? "原图不可访问" : p.localId != null ? "已回收" : p.shelfTime > 0 ? CARD_DATE.format(Instant.ofEpochMilli(p.shelfTime)
                        .atZone(ZoneId.systemDefault())) + "到期" : "已回收";
                match = "还原";
            }
            meta.setVisibility(section == GallerySection.PHOTOS ? View.GONE : View.VISIBLE);
            date.setText(caption);
            detail.setText(match);
            boolean restore = section == GallerySection.TRASH;
            detail.setClickable(restore);
            detail.setFocusable(restore);
            detail.setGravity(Gravity.CENTER);
            detail.setMinHeight(restore ? dp(48) : 0);
            detail.setMinWidth(restore ? dp(48) : 0);
            detail.setTextColor(restore ? ACCENT : MUTED);
            itemView.setContentDescription(p.name + "，" + caption + (match.isEmpty() ? "" : "，" + match));
            int width = Math.max(dp(100), grid.getWidth() / layout.getSpanCount() - dp(6));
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
                    Bitmap preview = p.localId != null || p.document ? PhotoUris.preview(GalleryActivity.this, p.uri, Math.max(width, height))
                            : getContentResolver().loadThumbnail(p.uri, new Size(width, height), null);
                    // Some providers return tiny cached thumbnails even for large portrait tiles.
                    if (!p.document && p.localId == null && preview != null &&
                            Math.max(preview.getWidth(), preview.getHeight()) < Math.max(width, height) * .65f) {
                        try { preview = PhotoUris.preview(GalleryActivity.this, p.uri, Math.max(width, height)); }
                        catch (java.io.IOException | RuntimeException ignored) { /* Keep the available thumbnail. */ }
                    }
                    Bitmap bitmap = preview;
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
        @Override public int getItemCount() { return section == GallerySection.PHOTOS ? 0 : visible.size(); }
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

