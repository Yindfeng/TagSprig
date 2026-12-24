package app.tagsprig.ui;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.Locale;
import java.util.function.Consumer;
import app.tagsprig.R;

/** A rounded, scrollable action sheet that also fits short landscape windows. */
public final class AlbumSheet {
    private final AlbumUi ui;
    private final Dialog dialog;
    private final LinearLayout page;
    private LinearLayout group;

    public AlbumSheet(Activity host, String title) {
        ui = new AlbumUi(host);
        dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        ScrollView scroll = new ScrollView(host);
        page = ui.column();
        page.setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(18));
        scroll.addView(page);
        scroll.setBackground(ui.bg(ui.paper, 20));
        scroll.setClipToOutline(true);
        dialog.setContentView(scroll);
        TextView label = ui.heading(title, 22);
        label.setGravity(Gravity.START);
        label.setPadding(ui.dp(6), ui.dp(4), ui.dp(6), ui.dp(4));
        page.addView(label);
        group();
    }

    public void group() {
        ui.gap(page, 14);
        group = ui.column();
        group.setBackground(ui.bg(ui.surface, AlbumUi.RADIUS));
        group.setClipToOutline(true);
        page.addView(group);
    }

    public void add(View view) {
        if (group.getChildCount() > 0) {
            View divider = new View(ui.context);
            divider.setBackgroundColor(ui.context.getColor(R.color.divider));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
            lp.setMarginStart(ui.dp(18));
            group.addView(divider, lp);
        }
        group.addView(view, -1, -2);
    }

    public void actionView(View item, Runnable callback) {
        item.setOnClickListener(v -> { dialog.dismiss(); callback.run(); });
        add(item);
    }

    public void action(String text, int icon, Runnable callback) {
        TextView item = ui.text(text, 16, false);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinHeight(ui.dp(54));
        item.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        if (icon != 0) {
            android.graphics.drawable.Drawable d = ui.context.getDrawable(icon).mutate();
            d.setTint(ui.muted);
            item.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
            item.setCompoundDrawablePadding(ui.dp(12));
        }
        actionView(item, callback);
    }

    public void show(String done, Runnable callback) {
        ui.gap(page, 14);
        page.addView(ui.button(done, callback != null, () -> {
            dialog.dismiss();
            if (callback != null) callback.run();
        }), -1, ui.dp(48));
        Window window = dialog.getWindow();
        window.setGravity(Gravity.BOTTOM);
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setDimAmount(.22f);
        window.setWindowAnimations(android.R.style.Animation_Dialog);
        dialog.show();
        int width = Math.min(ui.dp(480), ui.context.getResources().getDisplayMetrics().widthPixels - ui.dp(24));
        window.setLayout(width, -2);
        android.view.WindowManager.LayoutParams params = window.getAttributes();
        params.y = ui.dp(12);
        window.setAttributes(params);
    }

    private NumberPicker wheel(LinearLayout row, int min, int max, int value, String unit) {
        NumberPicker picker = new NumberPicker(ui.context);
        picker.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
        picker.setMinValue(min);
        picker.setMaxValue(max);
        picker.setTextColor(ui.ink);
        picker.setSelectionDividerHeight(0);
        picker.setValue(value);
        picker.setFormatter(n -> String.format(Locale.CHINA, "%02d%s", n, unit));
        picker.setWrapSelectorWheel(min != 1900);
        row.addView(picker, new LinearLayout.LayoutParams(0, ui.dp(168), 1));
        return picker;
    }

    public void pickDate(LocalDate date, Consumer<LocalDate> accept) {
        LinearLayout row = new LinearLayout(ui.context);
        NumberPicker year = wheel(row, 1900, 2100, date.getYear(), "年");
        NumberPicker month = wheel(row, 1, 12, date.getMonthValue(), "月");
        NumberPicker day = wheel(row, 1, date.lengthOfMonth(), date.getDayOfMonth(), "日");
        NumberPicker.OnValueChangeListener adjust = (v, old, next) ->
                day.setMaxValue(YearMonth.of(year.getValue(), month.getValue()).lengthOfMonth());
        year.setOnValueChangedListener(adjust);
        month.setOnValueChangedListener(adjust);
        add(row);
        show("完成", () -> accept.accept(LocalDate.of(year.getValue(), month.getValue(), day.getValue())));
    }

    public void pickTime(LocalTime time, Consumer<LocalTime> save, Runnable remove) {
        LinearLayout row = new LinearLayout(ui.context);
        NumberPicker hour = wheel(row, 0, 23, time.getHour(), " 时");
        NumberPicker minute = wheel(row, 0, 59, time.getMinute(), " 分");
        add(row);
        if (remove != null) action("取消提醒", R.drawable.ic_bell, remove);
        show("设置提醒", () -> save.accept(LocalTime.of(hour.getValue(), minute.getValue())));
    }
}
