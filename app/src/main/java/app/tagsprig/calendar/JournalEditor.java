package app.tagsprig.calendar;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.EditText;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.Executor;
import app.tagsprig.R;
import app.tagsprig.ui.AlbumUi;

/** The editor always keeps the date it opened on, even across a midnight refresh. */
final class JournalEditor {
    private final Activity host;
    private final AlbumUi ui;
    private final CalendarPhotos store;
    private final Executor worker;
    private final Runnable changed;
    private LocalDate date;
    private String draft;
    private EditText field;
    private boolean saving;

    JournalEditor(Activity host, AlbumUi ui, CalendarPhotos store, Executor worker, Bundle state, Runnable changed) {
        this.host = host;
        this.ui = ui;
        this.store = store;
        this.worker = worker;
        this.changed = changed;
        if (state != null && state.containsKey("journalDraft")) {
            date = LocalDate.ofEpochDay(state.getLong("journalDate"));
            draft = state.getString("journalDraft");
        }
    }

    void saveState(Bundle out) {
        if (saving || (field == null && draft == null)) return;
        out.putLong("journalDate", date.toEpochDay());
        out.putString("journalDraft", field == null ? draft : field.getText().toString());
    }

    void restore(LocalDate day, String original) {
        if (draft != null && day.equals(date) && original != null) open(day, original, draft);
    }

    void open(LocalDate day, String original, String text) {
        if (field != null || host.isFinishing()) return;
        date = day;
        draft = null;
        EditText input = new EditText(host);
        field = input;
        ui.styleInput(input);
        input.setTextColor(ui.ink);
        input.setHint("写下这一天…");
        input.setHintTextColor(host.getColor(R.color.muted));
        input.setTextSize(16);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(4);
        input.setMaxLines(9);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20000)});
        input.setText(text);
        input.setSelection(0);
        int gap = ui.dp(18);
        AlertDialog.Builder builder = new AlertDialog.Builder(host)
                .setTitle(day.format(DateTimeFormatter.ofPattern("yyyy年M月d日  E", Locale.CHINA)))
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null);
        if (!original.isEmpty()) builder.setNeutralButton("删除", null);
        AlertDialog dialog = builder.create();
        dialog.setView(input, gap, ui.dp(14), gap, 0);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> field = null);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | (original.isEmpty() ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                                      : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN));
        dialog.show();
        if (original.isEmpty()) input.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString().trim();
            if (value.isEmpty()) {
                input.setError(original.isEmpty() ? "写点内容再保存" : "要移除这篇日记，请点删除");
            } else if (original.equals(value)) dialog.dismiss();
            else write(dialog, day, value);
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new AlertDialog.Builder(host).setTitle("删除这篇日记？")
                        .setMessage("只删除文字，保留这一天的照片和提醒。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, which) -> write(dialog, day, "")).show());
    }

    private void setSaving(AlertDialog dialog, boolean busy) {
        saving = busy;
        dialog.setCancelable(!busy);
        field.setEnabled(!busy);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!busy);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!busy);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!busy);
    }

    private void write(AlertDialog dialog, LocalDate day, String text) {
        if (saving) return;
        setSaving(dialog, true);
        worker.execute(() -> {
            try {
                store.saveEntry(day, text);
                host.runOnUiThread(() -> {
                    if (host.isDestroyed()) return;
                    saving = false;
                    dialog.dismiss();
                    changed.run();
                });
            } catch (IOException | RuntimeException failed) {
                host.runOnUiThread(() -> {
                    if (host.isDestroyed()) return;
                    setSaving(dialog, false);
                    field.setError("保存失败，请检查可用空间后重试");
                });
            }
        });
    }
}
