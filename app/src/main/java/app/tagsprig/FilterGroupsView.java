package app.tagsprig;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

final class FilterGroupsView extends ScrollView {
    interface Selection { void apply(int date, int type, String phrase); }
    private final SharedPreferences prefs;
    private final Selection onSelect;
    private final AlbumUi ui;
    private final LinearLayout groupRows;
    private JSONObject groups;

    FilterGroupsView(Context context, SharedPreferences prefs, Selection onSelect) {
        super(context);
        this.prefs = prefs;
        this.onSelect = onSelect;
        ui = new AlbumUi(context);
        try { groups = new JSONObject(prefs.getString("groups", "{}")); }
        catch (JSONException e) { groups = new JSONObject(); }
        groupRows = ui.column();
        pad(groupRows, 18, 4);
        addView(groupRows);
    }

    private TextView secondary(String value, int size) {
        TextView text = ui.text(value, size, false);
        text.setTextColor(getContext().getColor(R.color.muted));
        return text;
    }

    private ImageView icon(int res) {
        ImageView image = new ImageView(getContext());
        image.setImageResource(res);
        image.setColorFilter(ui.accent);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    private void pad(View v, int horizontal, int vertical) {
        v.setPadding(ui.dp(horizontal), ui.dp(vertical), ui.dp(horizontal), ui.dp(vertical));
    }

    private static String ruleText(JSONArray rule) {
        return rule.length() >= 4 ? rule.optString(2) : GalleryActivity.legacyName(rule.optString(2));
    }

    void refresh() {
        groupRows.removeAllViews();
        List<String> names = new ArrayList<>();
        groups.keys().forEachRemaining(names::add);
        Collections.sort(names);
        if (names.isEmpty()) {
            LinearLayout blank = ui.column();
            blank.setGravity(Gravity.CENTER);
            pad(blank, 16, 40);
            blank.setBackground(ui.bg(0xffffffff, 20));
            blank.addView(icon(R.drawable.tab_groups), ui.dp(42), ui.dp(42));
            ui.gap(blank, 12);
            blank.addView(ui.text("还没有筛选组", 20, true));
            ui.gap(blank, 6);
            blank.addView(secondary("点右上角 ＋，保存常用的查找条件", 14));
            groupRows.addView(blank, -1, -2);
        }
        for (String name : names) {
            JSONArray rule = groups.optJSONArray(name);
            if (rule == null) continue;
            int date = Math.max(0, Math.min(rule.optInt(0), PhotoQuery.DATES.length - 1));
            int type = Math.max(0, Math.min(rule.optInt(1), PhotoQuery.TYPES.length - 1));
            String phrase = ruleText(rule);
            LinearLayout cell = new LinearLayout(getContext());
            cell.setGravity(Gravity.CENTER_VERTICAL);
            pad(cell, 14, 12);
            cell.setBackground(ui.bg(0xffffffff, 16));
            ImageView glyph = icon(R.drawable.tab_groups);
            glyph.setBackground(ui.bg(ui.pale, 12));
            pad(glyph, 9, 9);
            cell.addView(glyph, ui.dp(41), ui.dp(41));
            ui.gap(cell, 12);
            LinearLayout lines = ui.column();
            lines.addView(ui.text(name, 17, true));
            lines.addView(secondary((phrase.isEmpty() ? "" : phrase + " · ") + PhotoQuery.DATES[date] + " · " + PhotoQuery.TYPES[type], 13));
            cell.addView(lines, new LinearLayout.LayoutParams(0, -2, 1));
            cell.addView(secondary("›", 22));
            cell.setOnClickListener(v -> onSelect.apply(date, type, phrase));
            cell.setOnLongClickListener(v -> {
                new AlertDialog.Builder(getContext()).setTitle("移除筛选组「" + name + "」？")
                        .setNegativeButton("取消", null).setPositiveButton("移除", (dialog, button) -> {
                            groups.remove(name);
                            prefs.edit().putString("groups", groups.toString()).apply();
                            refresh();
                        }).show();
                return true;
            });
            groupRows.addView(cell, -1, -2);
            ui.gap(groupRows, 8);
        }
    }

    void save(String keyword, int days, int kind, boolean creating) {
        EditText input = new EditText(getContext());
        ui.styleInput(input);
        input.setHint("照片组名称");
        input.setSingleLine(true);
        LinearLayout form = ui.column();
        pad(form, 20, 8);
        form.addView(input);
        EditText phrase = new EditText(getContext());
        ui.styleInput(phrase);
        phrase.setSingleLine(true);
        phrase.setHint("搜索词（可选）");
        phrase.setText(keyword);
        Spinner dates = new Spinner(getContext()), types = new Spinner(getContext());
        if (creating) {
            ui.gap(form, 6);
            form.addView(phrase);
            addChoices(form, dates, PhotoQuery.DATES, days);
            addChoices(form, types, PhotoQuery.TYPES, kind);
        }
        AlertDialog dialog = new AlertDialog.Builder(getContext()).setTitle(creating ? "新建筛选组" : "保存当前筛选").setView(form)
                .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || groups.has(name)) { input.setError("请输入未使用的组名"); return; }
            try {
                groups.put(name, new JSONArray().put(creating ? dates.getSelectedItemPosition() : days)
                        .put(creating ? types.getSelectedItemPosition() : kind)
                        .put(creating ? phrase.getText().toString().trim() : keyword).put(2));
            }
            catch (JSONException e) { Toast.makeText(getContext(), "保存失败", Toast.LENGTH_SHORT).show(); return; }
            prefs.edit().putString("groups",groups.toString()).apply();
            refresh();
            Toast.makeText(getContext(), "已保存筛选组", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
    }
    private void addChoices(LinearLayout form, Spinner spinner, String[] options, int checked) {
        ArrayAdapter<String> choices = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item, options);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        ui.gap(form, 6);
        spinner.setPopupBackgroundDrawable(ui.bg(0xffffffff, 14));
        spinner.setAdapter(choices);
        spinner.setSelection(checked);
        form.addView(spinner, -1, ui.dp(48));
    }
}
