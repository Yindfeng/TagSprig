package app.tagsprig.calendar;

import app.tagsprig.ui.AlbumDialog;
import app.tagsprig.ui.Motion;
import android.animation.ValueAnimator;
import android.app.Activity;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import app.tagsprig.CalendarReminders;
import app.tagsprig.R;
import app.tagsprig.ui.AlbumSheet;
import app.tagsprig.ui.AlbumUi;

/** One local print per day. This page never queries the device gallery. */
public final class PhotoCalendar {
    public final ScrollView view;
    public final TextView reminder;
    public static final int NOTIFICATIONS = 52;
    private final SharedPreferences hearts;
    private final Map<LocalDate, CalendarDay> labels = new HashMap<>();
    private final HorizontalScrollView memories;
    private LocalDate reminderDay;
    private LocalTime reminderTime;
    private volatile int coverVersion;
    public static final int PICK = 51;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日  E", Locale.CHINA);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy年 M月", Locale.CHINA);
    private final Activity host;
    private final AlbumUi ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CalendarPhotos store;
    private final TextView heading, dateTitle, dateInfo, excerpt;
    private final ImageButton previous, next, toggle;
    private final Map<LocalDate, String> entries = new HashMap<>();
    private final JournalEditor editor;
    private boolean compact;
    private final LinearLayout dates;
    private final FrameLayout cover, calendarWindow, handle;
    private final List<View> adjacentDays = new ArrayList<>();
    private final ValueAnimator settle = new ValueAnimator();
    private int rowHeight, selectedRow, detailHeight;
    private float expansion;
    private final Map<LocalDate, Bitmap> photos = new HashMap<>();
    private final Map<LocalDate, FrameLayout> cells = new HashMap<>();
    private final int muted;
    private LocalDate selected = LocalDate.now(), pending;
    private volatile int generation;
    private boolean ready;
    private Bitmap large;

    public PhotoCalendar(Activity host, Bundle state) {
        view = new CalendarScroll(host);
        view.setFillViewport(true);
        settle.setInterpolator(new DecelerateInterpolator());
        settle.addUpdateListener(a -> renderExpansion((float) a.getAnimatedValue()));
        hearts = host.getSharedPreferences("calendar-hearts", 0);
        this.host = host;
        ui = new AlbumUi(host);
        muted = host.getColor(R.color.muted);
        store = new CalendarPhotos(host);
        editor = new JournalEditor(host, ui, store, IO, state, () -> {
            if (view.getVisibility() == View.VISIBLE) refresh();
        });
        compact = state != null && state.getBoolean("calendarWeek");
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
        reminder.setMinWidth(dp(48));
        reminder.setBackground(null);
        Motion.feedback(reminder);
        reminder.setOnClickListener(v -> { Motion.pulse(v,-16); editReminder(); });
        view.setVerticalScrollBarEnabled(false);
        LinearLayout page = ui.column();
        int edge = host.getResources().getConfiguration().screenWidthDp < 350 ? 6 : 14;
        page.setPadding(dp(edge), 0, dp(edge), dp(12));
        view.addView(page, new ScrollView.LayoutParams(-1, -2));

        LinearLayout bar = row();
        bar.setPadding(dp(6), 0, 0, 0);
        heading = ui.heading("", 23);
        Motion.feedback(heading);
        heading.setOnClickListener(v -> datePicker(selected, this::show));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setSingleLine();
        heading.setAutoSizeTextTypeUniformWithConfiguration(15, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        bar.addView(heading, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout arrows = row();
        arrows.setBackground(ui.bg(ui.surface, AlbumUi.RADIUS));
        previous = arrow(-1);
        next = arrow(1);
        arrows.addView(previous, dp(48), dp(48));
        arrows.addView(next, dp(48), dp(48));
        bar.addView(arrows);
        page.addView(bar);
        LinearLayout week = row();
        for (int i = 0; i < 7; i++) {
            TextView name = ui.text(String.valueOf("一二三四五六日".charAt(i)), 13, false);
            name.setGravity(Gravity.CENTER);
            name.setTextColor(muted);
            week.addView(name, new LinearLayout.LayoutParams(0, dp(37), 1));
        }
        ui.gap(page, 8);
        page.addView(week);
        dates = ui.column();
        calendarWindow = new FrameLayout(host);
        calendarWindow.addView(dates, -1, -2);
        page.addView(calendarWindow, -1, -2);
        toggle = new ImageButton(host);
        toggle.setImageResource(R.drawable.ic_back);
        toggle.setColorFilter(muted);
        toggle.setBackgroundColor(Color.TRANSPARENT);
        Motion.feedback(toggle);
        toggle.setOnClickListener(v -> setCompact(!compact));
        handle = new FrameLayout(host);
        handle.addView(toggle, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        handle.setOnClickListener(v -> toggle.performClick());
        page.addView(handle, -1, dp(48));
        ui.gap(page, 14);

        dateTitle = ui.heading("", 20);
        dateInfo = ui.text("", 14, false);
        dateInfo.setTextColor(muted);
        LinearLayout details = ui.column();
        details.addView(dateTitle);
        ui.gap(details, 4);
        details.addView(dateInfo);
        LinearLayout dateLink = link(details);
        dateLink.setPadding(dp(6), 0, dp(6), dp(10));
        Motion.feedback(dateLink);
        dateLink.setOnClickListener(v -> datePicker(selected, this::show));
        page.addView(dateLink, -1, -2);

        cover = new FrameLayout(host);
        cover.setClipToOutline(true);
        cover.setBackground(ui.bg(ui.surface, AlbumUi.RADIUS));
        page.addView(cover, -1, dp(144));
        ui.gap(page, 10);
        excerpt = ui.text("", 16, false);
        excerpt.setMaxLines(2);
        excerpt.setEllipsize(android.text.TextUtils.TruncateAt.END);

        excerpt.setCompoundDrawablePadding(dp(12));
        LinearLayout journal = link(excerpt);
        journal.setPadding(dp(16), dp(10), dp(12), dp(10));
        journal.setMinimumHeight(dp(56));
        journal.setBackground(ui.bg(ui.surface, AlbumUi.RADIUS));
        Motion.feedback(journal);
        journal.setOnClickListener(v -> {
            if (!ready) return;
            String text = entries.getOrDefault(selected, "");
            if (text == null) Toast.makeText(host, "日记暂时无法读取", Toast.LENGTH_SHORT).show();
            else editor.open(selected, text, text);
        });
        page.addView(journal, -1, -2);
        memories = new HorizontalScrollView(host);
        memories.setHorizontalScrollBarEnabled(false);
        memories.setVisibility(View.GONE);
        page.addView(memories, -1, dp(67));
    }

    private LinearLayout link(View content) {
        LinearLayout row = row();
        row.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView arrow = new ImageView(host);
        arrow.setImageResource(R.drawable.ic_back);
        arrow.setScaleX(-1);
        arrow.setColorFilter(muted);
        row.addView(arrow, dp(17), dp(17));
        return row;
    }

    public boolean expandMonth() {
        if (!compact) return false;
        setCompact(false);
        return true;
    }

    private void updateControls() {
        toggle.setContentDescription(compact ? "展开整月" : "收起为一周");
        previous.setContentDescription(compact ? "上一周" : "上个月");
        next.setContentDescription(compact ? "下一周" : "下个月");
    }

    private void setCompact(boolean week) {
        compact = week;
        updateControls();
        view.scrollTo(0, 0);
        if (!ready) return;
        settle.cancel();
        float target = week ? 0f : 1f;
        if (expansion == target) return;
        settle.setFloatValues(expansion, target);
        settle.setDuration(Motion.duration(host,100 + Math.round(140 * Math.abs(target - expansion))));
        settle.start();
    }

    // Keep the selected week in view. The grid is laid out once at its full height.
    private void renderExpansion(float fraction) {
        expansion = fraction;
        int rows = dates.getChildCount();
        if (rows == 0) return;
        int height = rowHeight + Math.round((rows - 1) * rowHeight * fraction);
        calendarWindow.getLayoutParams().height = height;
        dates.setTranslationY(-Math.round(selectedRow * rowHeight * (1f - fraction)));
        for (int i = 0; i < rows; i++) {
            dates.getChildAt(i).setVisibility(fraction > 0 || i == selectedRow ? View.VISIBLE : View.INVISIBLE);
        }
        for (View cell : adjacentDays) {
            cell.setVisibility(fraction == 1 ? View.INVISIBLE : View.VISIBLE);
            cell.setAlpha(1f - fraction);
        }
        toggle.setRotation(-90f + 180f * fraction);
        cover.getLayoutParams().height = Math.round(detailHeight + (Math.min(dp(110),detailHeight) - detailHeight) * fraction);
        calendarWindow.requestLayout();
        cover.requestLayout();
    }

    /** Pass taps, horizontal carousels and ordinary content scrolling to their original views. */
    private final class CalendarScroll extends ScrollView {
        private final int slop;
        private float startX, startY, startFraction;
        private boolean tracking, claimed, dragging;

        CalendarScroll(Activity host) {
            super(host);
            slop = ViewConfiguration.get(host).getScaledTouchSlop();
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                startX = event.getX();
                startY = event.getY();
                tracking = ready && getScrollY() == 0 && (compact || startY <= handle.getBottom());
                claimed = dragging = false;
            }
            float dx = event.getX() - startX;
            float dy = event.getY() - startY;
            if (!ready || action == MotionEvent.ACTION_POINTER_DOWN) {
                tracking = false;
                if (dragging && ready) setCompact(compact);
                dragging = false;
            }
            if (tracking && action == MotionEvent.ACTION_MOVE && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                tracking = false;
                boolean vertical = Math.abs(dy) > Math.abs(dx) * 1.2f;
                dragging = vertical && (compact ? dy > 0 : dy < 0);
                // Drags that cannot scroll the grid should never turn into a tap on a date.
                boolean scroll = vertical && canScrollVertically(dy < 0 ? 1 : -1);
                claimed = dragging || (startY <= handle.getBottom() && !scroll);
                if (claimed) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    if (dragging) {
                        settle.cancel();
                        startFraction = expansion;
                    }
                }
            }
            if (!claimed) return super.dispatchTouchEvent(event);
            if (dragging && action == MotionEvent.ACTION_MOVE) {
                int travel = rowHeight * (dates.getChildCount() - 1);
                renderExpansion(Math.max(0f, Math.min(1f, startFraction + dy / travel)));
            }
            if (dragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                boolean change = action == MotionEvent.ACTION_UP && (compact ? dy : -dy) >= dp(36);
                setCompact(change ? !compact : compact);
                dragging = false;
            }
            return true;
        }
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
        Motion.feedback(button);
        button.setOnClickListener(v -> {
            LocalDate date = compact ? selected.plusWeeks(step) : selected.plusMonths(step);
            if (date.getYear() < 1900 || date.getYear() > 2100) return;
            Motion.enter(calendarWindow, 12*step);
            selected = compact ? date : YearMonth.from(date).equals(YearMonth.now()) ? LocalDate.now() : date.withDayOfMonth(1);
            refresh();
        });
        return button;
    }

    public void save(Bundle out) {
        editor.saveState(out);
        out.putBoolean("calendarWeek", compact);
        out.putLong("calendarDay", selected.toEpochDay());
        if (reminderDay != null) {
            out.putLong("reminderDay", reminderDay.toEpochDay());
            out.putString("reminderTime", reminderTime.toString());
        }
        if (pending != null) out.putLong("pickDay", pending.toEpochDay());
    }

    public void today() { show(LocalDate.now()); }

    public void show(LocalDate day) {
        compact = true;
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

    public void suspend() {
        settle.cancel();
        ready = false;
        CalendarReminders.times(host).unregisterOnSharedPreferenceChangeListener(alarmChange);
        main.removeCallbacks(midnight);
        generation++;
        coverVersion++;
        memories.removeAllViews();
        photos.clear();
        entries.clear();
        excerpt.setText("");
        adjacentDays.clear();
        cells.clear();
        large = null;
        dates.removeAllViews();
        cover.removeAllViews();
    }

    public void refresh() {
        settle.cancel();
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
        updateControls();
        // Build complete weeks so expanding and collapsing never require another disk read.
        LocalDate first = month.atDay(1).minusDays(firstColumn(month));
        int rows = (firstColumn(month) + month.lengthOfMonth() + 6) / 7;
        heading.setContentDescription(heading.getText() + "，跳转日期");
        IO.execute(() -> {
            Map<LocalDate, CalendarDay> details = new HashMap<>();
            Map<LocalDate, Bitmap> result = new HashMap<>();
            Map<LocalDate, String> notes = new HashMap<>();
            for (int d = 0; d < rows * 7; d++) {
                if (generation != ticket) return;
                LocalDate date = first.plusDays(d);
                details.put(date, new CalendarDay(date));
                try {
                    String text = store.entry(date);
                    if (!text.isEmpty()) notes.put(date, text);
                } catch (IOException | RuntimeException unreadable) {
                    notes.put(date, null);
                }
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
                entries.clear();
                entries.putAll(notes);
                ready = true;
                buildDates(first, rows, month);
                editor.restore(selected, entries.getOrDefault(selected, ""));
            });
        });
    }

    static int firstColumn(YearMonth month) {
        return month.atDay(1).getDayOfWeek().getValue() - 1;
    }

    private void buildDates(LocalDate first, int rows, YearMonth month) {
        dates.removeAllViews();
        cells.clear();
        adjacentDays.clear();
        int width = host.getResources().getConfiguration().screenWidthDp;
        rowHeight = dp(Math.min(74, Math.max(50, (width - 28) / 7 + 6)));
        dates.getLayoutParams().height = rows * rowHeight;
        for (int r = 0; r < rows; r++) {
            LinearLayout week = row();
            dates.addView(week, -1, rowHeight);
            for (int c = 0; c < 7; c++) {
                LocalDate day = first.plusDays(r * 7L + c);
                LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -1, 1);
                if (day.getYear() > 2100) {
                    week.addView(new Space(host), slot);
                    continue;
                }
                FrameLayout cell = new FrameLayout(host);
                cells.put(day, cell);
                if (!month.equals(YearMonth.from(day))) adjacentDays.add(cell);
                week.addView(cell, slot);
                drawDay(day);
                Motion.feedback(cell);
                cell.setOnClickListener(v -> {
                    if (!ready) return;
                    if (!month.equals(YearMonth.from(day))) {
                        show(day);
                        return;
                    }
                    LocalDate old = selected;
                    selected = day;
                    drawDay(old);
                    drawDay(day);
                    Motion.pulse(cell,0);
                    updateCover();
                    setCompact(true);
                });
            }
        }
        expansion = compact ? 0f : 1f;
        updateCover();
    }

    private void drawDay(LocalDate day) {
        FrameLayout cell = cells.get(day);
        cell.removeAllViews();
        boolean chosen = selected.equals(day), today = LocalDate.now().equals(day);
        Bitmap image = photos.get(day);
        boolean posted = photos.containsKey(day);
        cell.setSelected(chosen);
        CalendarDay label = labels.get(day);
        boolean written = entries.containsKey(day);
        String holiday = label.holiday;
        String alarm = CalendarReminders.time(host, day);
        boolean heart = posted && hearts.getBoolean(day.toString(), false);
        cell.setContentDescription(day + "，" + labels.get(day).caption(day) + (posted ? "，已贴照片" : "")
                + (written ? "，有日记" : "") + (heart ? "，爱心" : "") + (alarm == null ? "" : "，拍摄提醒 " + alarm));
        FrameLayout tile = new FrameLayout(host);
        GradientDrawable bg = ui.bg(chosen ? ui.pale : Color.TRANSPARENT, 10);
        tile.setBackground(bg);
        tile.setClipToOutline(true);
        FrameLayout.LayoutParams inset = new FrameLayout.LayoutParams(-1, -1);
        inset.setMargins(dp(2), dp(3), dp(2), dp(3));
        cell.addView(tile, inset);
        if (image != null) {
            tile.addView(photo(image), -1, -1);
        }
        LinearLayout stacked = ui.column();
        stacked.setGravity(Gravity.CENTER);
        TextView number = ui.text(String.valueOf(day.getDayOfMonth()), 16, chosen || today || image != null);
        number.setTextColor(image != null ? Color.WHITE : chosen || today ? ui.accent : ui.ink);
        number.setIncludeFontPadding(false);
        number.setGravity(Gravity.CENTER);
        number.setAutoSizeTextTypeUniformWithConfiguration(12, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        stacked.addView(number, -1, dp(21));
        TextView tag = ui.text(holiday.isEmpty() ? label.shortLunar : holiday.split(" · ")[0], 10, false);
        tag.setSingleLine();
        tag.setIncludeFontPadding(false);
        tag.setTextColor(image != null ? Color.WHITE : chosen || !holiday.isEmpty() ? ui.accent : muted);
        tag.setGravity(Gravity.CENTER);
        tag.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        if (image != null) {
            if (chosen) {
                number.setBackground(ui.bg(ui.accent, 9));
                number.setTextColor(ui.paper);
            } else number.setShadowLayer(dp(3),0,1,Color.BLACK);
            tag.setShadowLayer(dp(3),0,1,Color.BLACK);
        }
        stacked.addView(tag, -1, dp(16));
        tile.addView(stacked, -1, -1);
        if (written) {
            View mark = new View(host);
            mark.setBackground(ui.bg(image == null ? ui.accent : Color.WHITE, 3));
            FrameLayout.LayoutParams spot = new FrameLayout.LayoutParams(dp(5), dp(5), Gravity.TOP | Gravity.START);
            spot.setMargins(dp(6), dp(6), 0, 0);
            tile.addView(mark, spot);
        }
        if (heart || alarm != null) {
            ImageView badge = new ImageView(host);
            badge.setImageResource(heart ? R.drawable.ic_calendar_heart : R.drawable.ic_bell);
            if (!heart && image != null) badge.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(11), dp(11), Gravity.TOP | Gravity.END);
            corner.setMargins(0, dp(4), dp(4), 0);
            tile.addView(badge, corner);
        }
        if (today) {
            View line = new View(host);
            line.setBackground(ui.bg(image == null ? ui.accent : Color.WHITE, 2));
            FrameLayout.LayoutParams mark = new FrameLayout.LayoutParams(dp(12), dp(2), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            mark.bottomMargin = dp(4);
            tile.addView(line, mark);
        }
    }

    private ImageView photo(Bitmap image) {
        ImageView view = new ImageView(host);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageBitmap(image);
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
        cover.setClickable(false);
        CalendarDay label = labels.get(day);
        dateTitle.setText(label.holiday.isEmpty() ? DAY.format(day) :
                host.getString(R.string.calendar_date_parts, DAY.format(day), label.holiday));
        if (!label.holiday.isEmpty() && dateTitle.getPaint().measureText(dateTitle.getText().toString())
                > dp(host.getResources().getConfiguration().screenWidthDp - 64)) {
            dateTitle.setText(host.getString(R.string.two_lines,DAY.format(day),label.holiday));
        }
        dateInfo.setText(host.getString(R.string.calendar_lunar_distance, label.lunar,
                CalendarDay.distance(day, LocalDate.now())));
        String text = entries.getOrDefault(day, "");
        excerpt.setText(text == null ? "日记暂时无法读取" : text.isEmpty() ? "写日记" : text);
        excerpt.setCompoundDrawablesRelativeWithIntrinsicBounds(
                text != null && text.isEmpty() ? R.drawable.calendar_journal : 0, 0, 0, 0);
        excerpt.setTextColor(entries.containsKey(day) ? ui.ink : ui.accent);
        Bitmap image = photos.get(day);
        int height = host.getResources().getConfiguration().screenHeightDp;
        // Keep the journal within reach on compact phones and large display scales.
        int photoHeight = Math.max(128, Math.min(Math.min(360, height / 3), height - 550));
        detailHeight = dp(image != null ? photoHeight : 66);
        selectedRow = (firstColumn(YearMonth.from(day)) + day.getDayOfMonth() - 1) / 7;
        renderExpansion(expansion);
        cover.setOnLongClickListener(null);
        cover.setLongClickable(false);
        if (image == null) {
            boolean lost = photos.containsKey(day);
            TextView add = ui.text(lost ? "重新选图" : "贴照片", 16, false);
            add.setTextColor(ui.accent);
            add.setGravity(Gravity.CENTER_VERTICAL);
            add.setPadding(dp(16),0,dp(16),0);
            add.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.calendar_print,0,0,0);
            add.setCompoundDrawablePadding(dp(12));
            cover.addView(add,-1,-1);
            Motion.feedback(cover);
            cover.setOnClickListener(v -> pick(day));
            if (lost) cover.setOnLongClickListener(v -> { if (ready) actions(day); return true; });
            return;
        }
        ImageView featured = photo(image);
        FrameLayout.LayoutParams print = new FrameLayout.LayoutParams(-1,-1);
        print.setMargins(dp(7),dp(8),dp(7),dp(12));
        cover.addView(featured, print);
        View tape = new View(host);
        tape.setRotation(-4);
        tape.setBackground(ui.bg(0xc9ead6ab,1));
        cover.addView(tape, new FrameLayout.LayoutParams(dp(84),dp(14), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        Motion.enter(featured, -9);
        if (Motion.enabled(host)) {
            featured.setRotation(-2);
            featured.animate().rotation(0).setDuration(370).start();
        }
        Motion.enter(tape, -16);
        ImageButton options = new ImageButton(host);
        options.setContentDescription("管理这一天的照片");
        options.setImageResource(R.drawable.ic_more);
        options.setColorFilter(Color.WHITE);
        options.setBackground(ui.bg(0x66000000, 24));
        Motion.feedback(options);
        options.setOnClickListener(v -> { if (ready) actions(day); });
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        corner.setMargins(0, dp(10), dp(10), 0);
        cover.addView(options, corner);
        featured.setContentDescription("放大查看 " + day);
        Motion.feedback(featured);
        featured.setOnClickListener(v -> {
            if (!ready || !day.equals(selected)) return;
            ImageView full = photo(large == null ? image : large);
            full.setScaleType(ImageView.ScaleType.FIT_CENTER);
            full.setAdjustViewBounds(true);
            full.setBackground(ui.bg(ui.paper, 18));
            full.setClipToOutline(true);
            AlbumDialog dialog = new AlbumDialog.Builder(host).setView(full).create();
            full.setOnClickListener(view -> dialog.dismiss());
            dialog.show();
            full.post(() -> Motion.expand(featured, full));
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

    private void loadMemories(LocalDate day, int ticket) {
        memories.setVisibility(View.GONE);
        memories.removeAllViews();
        IO.execute(() -> {
            List<LocalDate> earlier = store.anniversaries(day);
            if (earlier.isEmpty() || ticket != coverVersion) return;
            Map<LocalDate, Bitmap> thumbs = new HashMap<>();
            for (LocalDate past : earlier) {
                if (ticket != coverVersion) return;
                if (store.contains(past)) {
                    try { thumbs.put(past, store.read(past, 160)); }
                    catch (IOException | RuntimeException ignored) { /* A note may still be available. */ }
                }
            }
            main.post(() -> {
                if (ticket != coverVersion || host.isDestroyed()) return;
                LinearLayout strip = row();
                strip.setPadding(dp(6), dp(10), 0, 0);
                TextView title = ui.text("往年今天", 15, true);
                title.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.calendar_memory,0,0,0);
                title.setCompoundDrawablePadding(dp(6));
                title.setGravity(Gravity.CENTER_VERTICAL);
                strip.addView(title);
                for (LocalDate past : earlier) {
                    ui.gap(strip, 12);
                    LinearLayout link = row();
                    link.setBackground(ui.bg(ui.surface, 18));
                    link.setPadding(dp(4), dp(4), dp(13), dp(4));
                    ImageView thumb = photo(thumbs.get(past));
                    if (thumbs.get(past) == null) {
                        thumb.setImageResource(R.drawable.calendar_journal);
                        thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    }
                    thumb.setBackground(ui.bg(ui.pale, 14));
                    thumb.setClipToOutline(true);
                    link.addView(thumb, dp(48), dp(48));
                    ui.gap(link, 9);
                    link.addView(ui.text(past.getYear() + "年", 15, true));
                    link.setContentDescription("查看 " + past + " 的记录");
                    link.setOnClickListener(v -> previewMemory(past, ticket));
                    strip.addView(link);
                }
                memories.addView(strip);
                memories.scrollTo(0, 0);
                memories.setVisibility(View.VISIBLE);
                Motion.enter(strip, 8);
            });
        });
    }

    private void previewMemory(LocalDate date, int ticket) {
        IO.execute(() -> {
            try {
                String note = store.entry(date);
                Bitmap earlier = null;
                if (store.contains(date)) {
                    try { earlier = store.read(date, 1440); }
                    catch (IOException | RuntimeException failed) { if (note.isEmpty()) throw failed; }
                }
                Bitmap prior = earlier;
                main.post(() -> {
                    if (ticket != coverVersion || host.isFinishing() || host.isDestroyed()) return;
                    LinearLayout pictures = ui.column();
                    pictures.setPadding(dp(14), dp(12), dp(14), dp(12));
                    addPreview(pictures, date, prior, note);
                    Bitmap current = large != null ? large : photos.get(selected);
                    if (current != null || entries.containsKey(selected))
                        addPreview(pictures, selected, current, entries.get(selected));
                    ScrollView scroll = ui.scroll();
                    scroll.addView(pictures);
                    AlbumDialog dialog = new AlbumDialog.Builder(host).setView(scroll).create();
                    pictures.setOnClickListener(v -> dialog.dismiss());
                    dialog.show();
                });
            } catch (IOException | RuntimeException ignored) {
                main.post(() -> Toast.makeText(host, "无法打开这天的记录", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void addPreview(LinearLayout list, LocalDate date, Bitmap bitmap, String note) {
        TextView text = ui.text(date.format(DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)), 16, true);
        text.setGravity(Gravity.CENTER_VERTICAL);
        list.addView(text, -1, dp(39));
        if (note != null && !note.isEmpty()) {
            list.addView(ui.text(note, 15, false), -1, -2);
            ui.gap(list, 10);
        }
        if (bitmap == null) return;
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
        android.graphics.drawable.Drawable bell = host.getDrawable(R.drawable.calendar_bell);
        reminder.setBackground(time == null ? null : ui.bg(ui.pale, 16));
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

    public void finishReminder() {
        if (reminderDay == null) return;
        if (!CalendarReminders.enabled(host)) {
            Toast.makeText(host, "通知未开启，未设置提醒", Toast.LENGTH_SHORT).show();
        } else if (CalendarReminders.trigger(reminderDay, reminderTime) > System.currentTimeMillis()) {
            CalendarReminders.set(host, reminderDay, reminderTime);
            Motion.pulse(reminder, 16);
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

    public void picked(Uri image) {
        LocalDate date = pending;
        pending = null;
        if (date != null && image != null && "content".equals(image.getScheme())) change(date, image);
    }

    private void change(LocalDate date, Uri source) {
        selected = date;
        compact = true;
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

    public void postFromGallery(Uri uri, LocalDate initial, Runnable openCalendar) {
        datePicker(initial, day -> IO.execute(() -> {
            boolean replacing = store.contains(day);
            main.post(() -> {
                if (host.isFinishing() || host.isDestroyed()) return;
                Runnable apply = () -> {
                    openCalendar.run();
                    change(day, uri);
                };
                if (!replacing) apply.run();
                else new AlbumDialog.Builder(host).setTitle(DAY.format(day) + " 已贴照片")
                        .setPositiveButton("替换", (dialog, which) -> apply.run())
                        .setNegativeButton("取消", null).show();
            });
        }));
    }
}
