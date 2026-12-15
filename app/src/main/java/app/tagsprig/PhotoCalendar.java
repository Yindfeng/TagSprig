package app.tagsprig;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One local print per day. This page never queries the device gallery. */
final class PhotoCalendar {
    final ScrollView view;
    final TextView reminder;
    static final int NOTIFICATIONS = 52;
    private final SharedPreferences hearts;
    private final Map<LocalDate, CalendarDay> labels = new HashMap<>();
    private final HorizontalScrollView memories;
    private LocalDate reminderDay;
    private LocalTime reminderTime;
    private volatile int coverVersion;
    static final int PICK = 51;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日  E", Locale.CHINA);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy年 M月", Locale.CHINA);
    private final Activity host;
    private final AlbumUi ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CalendarPhotos store;
    private final TextView heading, count;
    private final LinearLayout dates;
    private final FrameLayout cover;
    private final Map<LocalDate, Bitmap> photos = new HashMap<>();
    private final Map<LocalDate, FrameLayout> cells = new HashMap<>();
    private final int muted;
    private LocalDate selected = LocalDate.now(), pending;
    private volatile int generation;
    private boolean ready;
    private Bitmap large;

    PhotoCalendar(Activity host, Bundle state) {
        view = new ScrollView(host);
        hearts = host.getSharedPreferences("calendar-hearts", 0);
        this.host = host;
        ui = new AlbumUi(host);
        muted = host.getColor(R.color.muted);
        store = new CalendarPhotos(host);
        if (state != null) {
            if (state.containsKey("calendarDay")) selected = LocalDate.ofEpochDay(state.getLong("calendarDay"));
            if (state.containsKey("reminderDay")) {
                reminderDay = LocalDate.ofEpochDay(state.getLong("reminderDay"));
                reminderTime = LocalTime.parse(state.getString("reminderTime"));
            }
            if (state.containsKey("pickDay")) pending = LocalDate.ofEpochDay(state.getLong("pickDay"));
        }
        reminder = ui.text("", 14, true);
        reminder.setGravity(Gravity.CENTER);
        reminder.setSingleLine();
        reminder.setTextColor(ui.accent);
        reminder.setBackground(ui.bg(ui.pale, 24));
        reminder.setOnClickListener(v -> editReminder());
        view.setVerticalScrollBarEnabled(false);
        LinearLayout page = ui.column();
        page.setPadding(dp(14), 0, dp(14), dp(12));
        view.addView(page, new ScrollView.LayoutParams(-1, -2));

        cover = new FrameLayout(host);
        cover.setClipToOutline(true);
        cover.setBackground(ui.bg(ui.pale, 26));
        int height = host.getResources().getConfiguration().screenHeightDp;
        page.addView(cover, -1, dp(Math.max(142, Math.min(230, height / 4))));
        memories = new HorizontalScrollView(host);
        memories.setHorizontalScrollBarEnabled(false);
        memories.setVisibility(View.GONE);
        page.addView(memories, -1, dp(67));
        ui.gap(page, 12);

        LinearLayout bar = row();
        bar.setPadding(dp(6), 0, 0, 0);
        heading = ui.text("", 22, true);
        heading.setOnClickListener(v -> datePicker(selected, this::show));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setSingleLine();
        heading.setAutoSizeTextTypeUniformWithConfiguration(15, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        bar.addView(heading, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout arrows = row();
        arrows.setBackground(ui.bg(Color.WHITE, 24));
        arrows.addView(arrow(-1), dp(46), dp(44));
        arrows.addView(arrow(1), dp(46), dp(44));
        bar.addView(arrows);
        page.addView(bar);
        LinearLayout week = row();
        for (int i = 0; i < 7; i++) {
            TextView name = ui.text(String.valueOf("一二三四五六日".charAt(i)), 13, false);
            name.setGravity(Gravity.CENTER);
            name.setTextColor(i < 5 ? muted : ui.accent);
            week.addView(name, new LinearLayout.LayoutParams(0, dp(37), 1));
        }
        page.addView(week);
        dates = ui.column();
        page.addView(dates);
        count = ui.text("", 13, false);
        count.setGravity(Gravity.CENTER);
        count.setTextColor(muted);
        ui.gap(page, 10);
        page.addView(count);
    }

    private int dp(int n) { return ui.dp(n); }

    private LinearLayout row() {
        LinearLayout line = new LinearLayout(host);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private ImageButton arrow(int step) {
        ImageButton button = new ImageButton(host);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setImageResource(R.drawable.ic_back);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setScaleX(-step);
        button.setColorFilter(ui.accent);
        button.setContentDescription(step < 0 ? "上个月" : "下个月");
        button.setOnClickListener(v -> {
            LocalDate date = selected.plusMonths(step);
            if (date.getYear() < 1900 || date.getYear() > 2100) return;
            show(YearMonth.from(date).equals(YearMonth.now()) ? LocalDate.now() : date.withDayOfMonth(1));
        });
        return button;
    }

    void save(Bundle out) {
        out.putLong("calendarDay", selected.toEpochDay());
        if (reminderDay != null) {
            out.putLong("reminderDay", reminderDay.toEpochDay());
            out.putString("reminderTime", reminderTime.toString());
        }
        if (pending != null) out.putLong("pickDay", pending.toEpochDay());
    }

    void today() { show(LocalDate.now()); }

    void show(LocalDate day) {
        selected = day;
        view.smoothScrollTo(0, 0);
        refresh();
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener alarmChange = this::alarmChanged;

    private void alarmChanged(SharedPreferences prefs, String key) {
        if (!ready || key == null) return;
        LocalDate date = LocalDate.parse(key);
        if (cells.containsKey(date)) drawDay(date);
        if (selected.equals(date)) updateBell();
    }

    private final Runnable midnight = this::refresh;

    void suspend() {
        ready = false;
        CalendarReminders.times(host).unregisterOnSharedPreferenceChangeListener(alarmChange);
        main.removeCallbacks(midnight);
        generation++;
        coverVersion++;
        memories.removeAllViews();
        photos.clear();
        cells.clear();
        large = null;
        dates.removeAllViews();
        cover.removeAllViews();
    }

    void refresh() {
        CalendarReminders.times(host).registerOnSharedPreferenceChangeListener(alarmChange);
        main.removeCallbacks(midnight);
        long tomorrow = CalendarReminders.trigger(LocalDate.now().plusDays(1), LocalTime.MIDNIGHT);
        main.postDelayed(midnight, Math.max(1000, tomorrow - System.currentTimeMillis()));
        int ticket = ++generation;
        coverVersion++;
        ready = false;
        YearMonth month = YearMonth.from(selected);
        updateBell();
        heading.setText(MONTH.format(selected));
        heading.setContentDescription(heading.getText() + "，跳转日期");
        IO.execute(() -> {
            Map<LocalDate, CalendarDay> details = new HashMap<>();
            Map<LocalDate, Bitmap> result = new HashMap<>();
            for (int d = 1; d <= month.lengthOfMonth(); d++) {
                if (generation != ticket) return;
                LocalDate date = month.atDay(d);
                details.put(date, new CalendarDay(date));
                if (!store.contains(date)) continue;
                try { result.put(date, store.read(date, 210)); }
                catch (IOException | RuntimeException unreadable) { result.put(date, null); }
            }
            main.post(() -> {
                if (generation != ticket || host.isDestroyed()) return;
                labels.clear();
                labels.putAll(details);
                photos.clear();
                photos.putAll(result);
                ready = true;
                buildMonth(month);
            });
        });
    }

    static int firstColumn(YearMonth month) {
        return month.atDay(1).getDayOfWeek().getValue() - 1;
    }

    private void buildMonth(YearMonth month) {
        dates.removeAllViews();
        cells.clear();
        int start = firstColumn(month);
        int rows = (start + month.lengthOfMonth() + 6) / 7;
        int size = Math.min(74, Math.max(44, (host.getResources().getConfiguration().screenWidthDp - 28) / 7 + 6));
        for (int r = 0; r < rows; r++) {
            LinearLayout week = row();
            dates.addView(week, -1, dp(size));
            for (int c = 0; c < 7; c++) {
                int n = r * 7 + c - start + 1;
                LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -1, 1);
                if (n < 1 || n > month.lengthOfMonth()) {
                    week.addView(new Space(host), slot);
                    continue;
                }
                LocalDate day = month.atDay(n);
                FrameLayout cell = new FrameLayout(host);
                cells.put(day, cell);
                week.addView(cell, slot);
                drawDay(day);
                cell.setOnClickListener(v -> {
                    if (!ready) return;
                    LocalDate old = selected;
                    selected = day;
                    if (!old.equals(day)) drawDay(old);
                    drawDay(day);
                    updateCover();
                    view.smoothScrollTo(0, 0);
                });
            }
        }
        count.setText(photos.isEmpty() ? "" : "这个月已贴 " + photos.size() + " 天");
        count.setVisibility(photos.isEmpty() ? View.GONE : View.VISIBLE);
        updateCover();
    }

    private void drawDay(LocalDate day) {
        FrameLayout cell = cells.get(day);
        cell.removeAllViews();
        boolean chosen = selected.equals(day), today = LocalDate.now().equals(day);
        Bitmap image = photos.get(day);
        boolean posted = photos.containsKey(day);
        cell.setSelected(chosen);
        String holiday = labels.get(day).holiday;
        String alarm = CalendarReminders.time(host, day);
        boolean heart = posted && hearts.getBoolean(day.toString(), false);
        cell.setContentDescription(day + "，" + labels.get(day).caption(day) + (posted ? "，已贴照片" : "")
                + (heart ? "，爱心" : "") + (alarm == null ? "" : "，拍摄提醒 " + alarm));
        FrameLayout tile = new FrameLayout(host);
        GradientDrawable bg = ui.bg(chosen ? ui.pale : Color.WHITE, 14);
        tile.setBackground(bg);
        tile.setClipToOutline(true);
        FrameLayout.LayoutParams inset = new FrameLayout.LayoutParams(-1, -1);
        inset.setMargins(dp(2), dp(3), dp(2), dp(3));
        cell.addView(tile, inset);
        if (chosen) {
            GradientDrawable outline = ui.bg(Color.TRANSPARENT, 14);
            outline.setStroke(dp(2), ui.accent);
            tile.setForeground(outline);
        }
        if (image != null) {
            tile.addView(photo(image), -1, -1);
            // White date on a shaded edge keeps the photograph visible even in small cells.
            tile.addView(shade(), -1, -1);
        }
        TextView number = ui.text(String.valueOf(day.getDayOfMonth()), image == null ? 16 : 12, chosen || image != null || today);
        number.setTextColor(image != null ? Color.WHITE : chosen || today || day.getDayOfWeek().getValue() > 5 ? ui.accent : ui.ink);
        number.setGravity(Gravity.CENTER);
        if (image == null && !holiday.isEmpty()) {
            LinearLayout stacked = ui.column();
            stacked.setGravity(Gravity.CENTER);
            stacked.addView(number);
            TextView tag = ui.text(holiday.split(" · ")[0], 10, false);
            tag.setSingleLine();
            tag.setTextColor(ui.accent);
            tag.setGravity(Gravity.CENTER);
            tag.setAutoSizeTextTypeUniformWithConfiguration(8, 10, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            stacked.addView(tag, -1, dp(15));
            tile.addView(stacked, -1, -1);
        } else if (image == null) tile.addView(number, -1, -1);
        else {
            number.setPadding(dp(6), 0, 0, dp(3));
            tile.addView(number, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
        }
        if (heart || alarm != null) {
            ImageView badge = new ImageView(host);
            badge.setImageResource(heart ? R.drawable.ic_calendar_heart : R.drawable.ic_bell);
            if (!heart && image != null) badge.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.TOP | Gravity.END);
            corner.setMargins(0, dp(4), dp(4), 0);
            tile.addView(badge, corner);
        }
        if (today) {
            View dot = new View(host);
            dot.setBackground(ui.bg(image == null ? ui.accent : Color.WHITE, 3));
            FrameLayout.LayoutParams mark = new FrameLayout.LayoutParams(dp(5), dp(5),
                    Gravity.BOTTOM | (image == null && holiday.isEmpty() ? Gravity.CENTER_HORIZONTAL : Gravity.END));
            mark.setMargins(0, 0, image == null && holiday.isEmpty() ? 0 : dp(5), dp(5));
            tile.addView(dot, mark);
        }
    }

    private ImageView photo(Bitmap image) {
        ImageView view = new ImageView(host);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageBitmap(image);
        return view;
    }

    private View shade() {
        View view = new View(host);
        view.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x04000000, 0xA0000000}));
        return view;
    }

    private void updateCover() {
        LocalDate day = selected;
        int ticket = ++coverVersion;
        updateBell();
        loadMemories(day, ticket);
        cover.removeAllViews();
        large = null;
        cover.setOnClickListener(null);
        Bitmap image = photos.get(day);
        if (image == null) {
            ImageView art = new ImageView(host);
            art.setImageResource(R.drawable.calendar_print);
            int width = Math.min(160, host.getResources().getConfiguration().screenWidthDp / 3);
            FrameLayout.LayoutParams print = new FrameLayout.LayoutParams(dp(width), -1, Gravity.END);
            print.rightMargin = dp(11);
            cover.addView(art, print);
            LinearLayout prompt = ui.column();
            TextView title = ui.text(DAY.format(day), 19, true);
            title.setSingleLine();
            title.setAutoSizeTextTypeUniformWithConfiguration(13, 19, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            prompt.addView(title, -1, dp(34));
            TextView detail = caption(day, ui.accent);
            prompt.addView(detail, -1, dp(24));
            ui.gap(prompt, 11);
            boolean lost = photos.containsKey(day);
            Button add = ui.button(lost ? "重新选图" : "＋ 贴照片", true, () -> pick(day));
            prompt.addView(add, dp(120), dp(46));
            FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
            left.setMargins(dp(21), 0, dp(width + 14), 0);
            cover.addView(prompt, left);
            if (lost) add.setOnLongClickListener(v -> { actions(day); return true; });
            return;
        }
        ImageView featured = photo(image);
        cover.addView(featured, -1, -1);
        cover.addView(shade(), -1, -1);
        LinearLayout footer = row();
        TextView date = ui.text(DAY.format(day), 22, true);
        date.setTextColor(Color.WHITE);
        LinearLayout info = ui.column();
        info.addView(date);
        info.addView(caption(day, Color.WHITE), -1, dp(23));
        footer.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton options = new ImageButton(host);
        options.setContentDescription("管理这一天的照片");
        options.setImageResource(R.drawable.ic_more);
        options.setColorFilter(Color.WHITE);
        options.setBackground(ui.bg(0x55000000, 24));
        options.setOnClickListener(v -> { if (ready) actions(day); });
        footer.addView(options, dp(44), dp(44));
        footer.setPadding(dp(20), 0, dp(14), dp(12));
        cover.addView(footer, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        featured.setContentDescription("放大查看 " + day);
        featured.setOnClickListener(v -> {
            ImageView full = photo(large == null ? image : large);
            full.setScaleType(ImageView.ScaleType.FIT_CENTER);
            full.setAdjustViewBounds(true);
            full.setBackground(ui.bg(ui.paper, 18));
            full.setClipToOutline(true);
            AlertDialog dialog = new AlertDialog.Builder(host).setView(full).create();
            full.setOnClickListener(view -> dialog.dismiss());
            dialog.show();
        });
        IO.execute(() -> {
            if (ticket != coverVersion) return;
            try {
                Bitmap detail = store.read(day, 1440);
                main.post(() -> {
                    if (ticket != coverVersion || !day.equals(selected) || host.isDestroyed()) return;
                    large = detail;
                    featured.setImageBitmap(detail);
                });
            } catch (IOException | RuntimeException ignored) { /* Keep the thumbnail. */ }
        });
    }

    private TextView caption(LocalDate day, int color) {
        TextView label = ui.text(labels.get(day).caption(day), 14, false);
        label.setTextColor(color);
        label.setSingleLine();
        label.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        return label;
    }

    private void loadMemories(LocalDate day, int ticket) {
        memories.setVisibility(View.GONE);
        memories.removeAllViews();
        IO.execute(() -> {
            List<LocalDate> earlier = store.anniversaries(day);
            if (earlier.isEmpty() || ticket != coverVersion) return;
            Map<LocalDate, Bitmap> thumbs = new HashMap<>();
            for (LocalDate past : earlier) {
                if (ticket != coverVersion) return;
                try { thumbs.put(past, store.read(past, 160)); }
                catch (IOException | RuntimeException ignored) { /* Don't show unreadable memories. */ }
            }
            main.post(() -> {
                if (ticket != coverVersion || host.isDestroyed() || thumbs.isEmpty()) return;
                LinearLayout strip = row();
                strip.setPadding(dp(6), dp(10), 0, 0);
                strip.addView(ui.text("往年今天", 15, true));
                for (LocalDate past : earlier) {
                    if (!thumbs.containsKey(past)) continue;
                    ui.gap(strip, 12);
                    LinearLayout link = row();
                    link.setBackground(ui.bg(Color.WHITE, 18));
                    link.setPadding(dp(4), dp(4), dp(13), dp(4));
                    ImageView thumb = photo(thumbs.get(past));
                    thumb.setBackground(ui.bg(ui.pale, 14));
                    thumb.setClipToOutline(true);
                    link.addView(thumb, dp(48), dp(48));
                    ui.gap(link, 9);
                    link.addView(ui.text(past.getYear() + "年", 15, true));
                    link.setContentDescription("查看 " + past + " 的照片");
                    link.setOnClickListener(v -> previewMemory(past, ticket));
                    strip.addView(link);
                }
                memories.addView(strip);
                memories.scrollTo(0, 0);
                memories.setVisibility(View.VISIBLE);
            });
        });
    }

    private void previewMemory(LocalDate date, int ticket) {
        IO.execute(() -> {
            try {
                Bitmap earlier = store.read(date, 1440);
                main.post(() -> {
                    if (ticket != coverVersion || host.isFinishing() || host.isDestroyed()) return;
                    LinearLayout pictures = ui.column();
                    pictures.setPadding(dp(14), dp(12), dp(14), dp(12));
                    addPreview(pictures, date, earlier);
                    if (large != null) addPreview(pictures, selected, large);
                    ScrollView scroll = new ScrollView(host);
                    scroll.addView(pictures);
                    AlertDialog dialog = new AlertDialog.Builder(host).setView(scroll).create();
                    pictures.setOnClickListener(v -> dialog.dismiss());
                    dialog.show();
                });
            } catch (IOException | RuntimeException ignored) {
                main.post(() -> Toast.makeText(host, "无法打开这张照片", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void addPreview(LinearLayout list, LocalDate date, Bitmap bitmap) {
        TextView text = ui.text(date.format(DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)), 16, true);
        text.setGravity(Gravity.CENTER_VERTICAL);
        list.addView(text, -1, dp(39));
        ImageView image = photo(bitmap);
        image.setBackground(ui.bg(ui.paper, 17));
        image.setClipToOutline(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setAdjustViewBounds(true);
        image.setMaxHeight(dp(host.getResources().getConfiguration().screenHeightDp / 3));
        list.addView(image, new LinearLayout.LayoutParams(-2, -2));
        ((LinearLayout.LayoutParams)image.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
    }

    private void updateBell() {
        String time = CalendarReminders.time(host, selected);
        boolean enabled = !selected.isBefore(LocalDate.now()) || time != null;
        reminder.setVisibility(enabled ? View.VISIBLE : View.GONE);
        reminder.setText(time == null ? "" : time);
        reminder.setContentDescription(time == null ? "设置拍摄提醒" : "拍摄提醒 " + time + "，修改或取消");
        android.graphics.drawable.Drawable bell = host.getDrawable(R.drawable.ic_bell).mutate();
        bell.setTint(ui.accent);
        reminder.setCompoundDrawablesWithIntrinsicBounds(bell, null, null, null);
        reminder.setCompoundDrawablePadding(time == null ? 0 : dp(5));
        reminder.setPadding(dp(10), 0, dp(10), 0);
    }

    private void editReminder() {
        LocalDate day = selected;
        String saved = CalendarReminders.time(host, day);
        LocalTime now = LocalTime.now();
        LocalTime initial = saved != null ? LocalTime.parse(saved)
                : day.equals(LocalDate.now()) ? (now.isAfter(LocalTime.of(23, 44))
                        ? LocalTime.of(23, 59) : now.plusMinutes(15)) : LocalTime.of(9, 0);
        AlbumSheet picker = new AlbumSheet(host, DAY.format(day) + " · 拍摄提醒");
        picker.pickTime(initial, time -> {
            if (CalendarReminders.trigger(day, time) <= System.currentTimeMillis()) {
                Toast.makeText(host, "请选择未来的时间", Toast.LENGTH_SHORT).show();
                return;
            }
            reminderDay = day;
            reminderTime = time;
            if (Build.VERSION.SDK_INT >= 33 && host.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                host.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
            } else finishReminder();
        }, saved == null ? null : () -> {
            CalendarReminders.set(host, day, null);
        });
    }

    void finishReminder() {
        if (reminderDay == null) return;
        if (!CalendarReminders.enabled(host)) {
            Toast.makeText(host, "通知未开启，未设置提醒", Toast.LENGTH_SHORT).show();
        } else if (CalendarReminders.trigger(reminderDay, reminderTime) > System.currentTimeMillis()) {
            CalendarReminders.set(host, reminderDay, reminderTime);
            Toast.makeText(host, "已设为 " + reminderTime + " 提醒，系统省电时可能延迟", Toast.LENGTH_SHORT).show();
        } else Toast.makeText(host, "这个时间已经过去", Toast.LENGTH_SHORT).show();
        reminderDay = null;
        reminderTime = null;
    }

    private void actions(LocalDate date) {
        AlbumSheet menu = new AlbumSheet(host, DAY.format(date));
        menu.action("更换照片", R.drawable.tab_photos, () -> pick(date));
        boolean heart = hearts.getBoolean(date.toString(), false);
        menu.action(heart ? "取下爱心" : "贴一颗爱心", R.drawable.ic_calendar_heart, () -> {
            hearts.edit().putBoolean(date.toString(), !heart).apply();
            if (cells.containsKey(date)) drawDay(date);
        });
        menu.action("从日历取下", R.drawable.tab_calendar, () -> change(date, null));
        menu.show("取消", null);
    }

    private void pick(LocalDate day) {
        if (!ready) return;
        pending = day;
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                host.startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK);
                return;
            } catch (ActivityNotFoundException ignored) { /* Try the document picker. */ }
        }
        try {
            host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK);
        } catch (ActivityNotFoundException ex) {
            pending = null;
            Toast.makeText(host, "未找到图片选择器", Toast.LENGTH_SHORT).show();
        }
    }

    void picked(Uri image) {
        LocalDate date = pending;
        pending = null;
        if (date != null && image != null && "content".equals(image.getScheme())) change(date, image);
    }

    private void change(LocalDate date, Uri source) {
        selected = date;
        ready = false;
        IO.execute(() -> {
            try {
                if (source == null) {
                    store.remove(date);
                    hearts.edit().remove(date.toString()).apply();
                }
                else store.put(date, source);
            } catch (IOException | RuntimeException error) {
                main.post(() -> {
                    if (!host.isDestroyed()) Toast.makeText(host, source == null ? "未能取下照片" :
                            "未能贴上照片，请检查图片或可用空间", Toast.LENGTH_SHORT).show();
                });
            }
        });
        // Enqueued after the write, including when the activity resumes or rotates.
        refresh();
        view.smoothScrollTo(0, 0);
    }

    private void datePicker(LocalDate day, java.util.function.Consumer<LocalDate> accept) {
        new AlbumSheet(host, "选择日期").pickDate(day, accept);
    }

    void postFromGallery(Uri uri, LocalDate initial, Runnable openCalendar) {
        datePicker(initial, day -> IO.execute(() -> {
            boolean replacing = store.contains(day);
            main.post(() -> {
                if (host.isFinishing() || host.isDestroyed()) return;
                Runnable apply = () -> {
                    openCalendar.run();
                    change(day, uri);
                };
                if (!replacing) apply.run();
                else new AlertDialog.Builder(host).setTitle(DAY.format(day) + " 已贴照片")
                        .setPositiveButton("替换", (dialog, which) -> apply.run())
                        .setNegativeButton("取消", null).show();
            });
        }));
    }
}
