package app.tagsprig.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import app.tagsprig.R;

/** One native modal surface for prompts, editors and virtualized choice lists. */
public final class AlbumDialog extends Dialog {
    private final AlbumUi ui;
    private final TextView title;
    private final LinearLayout body, buttons;
    private final Button[] actions = new Button[3];
    private ListView list;

    private AlbumDialog(Context context) {
        super(context);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        ui = new AlbumUi(context);
        Window window = getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.setDimAmount(.32f);
        LinearLayout panel = ui.column();
        panel.setBackground(ui.bg(ui.surface,24));
        panel.setPadding(ui.dp(20),ui.dp(20),ui.dp(20),ui.dp(18));
        title = ui.heading("",21);
        title.setVisibility(View.GONE);
        title.setMaxLines(3);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(0,0,0,ui.dp(14));
        title.setAccessibilityHeading(true);
        panel.addView(title);
        body = ui.column();
        panel.addView(body,new LinearLayout.LayoutParams(-1,-2,1));
        buttons = new LinearLayout(context);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(0,ui.dp(18),0,0);
        buttons.setVisibility(View.GONE);
        panel.addView(buttons,-1,-2);
        for (int which : new int[]{BUTTON_NEUTRAL, BUTTON_NEGATIVE, BUTTON_POSITIVE}) {
            Button button = ui.button("",which==BUTTON_POSITIVE, () -> {});
            button.setVisibility(View.GONE);
            buttons.addView(button,new LinearLayout.LayoutParams(0,-2,1));
            actions[-which-1] = button;
        }
        setContentView(panel);
    }

    @Override public void show() {
        super.show();
        int width = getContext().getResources().getDisplayMetrics().widthPixels;
        getWindow().setLayout(Math.min(ui.dp(456),width-ui.dp(32)),-2);
        Motion.enter(getWindow().getDecorView(),10);
    }

    @Override public void setTitle(CharSequence caption) {
        super.setTitle(caption);
        if (title == null) return;
        title.setText(caption);
        title.setVisibility(View.VISIBLE);
    }

    public Button getButton(int which) { return actions[-which-1]; }

    public void setView(View view) {
        if (view instanceof EditText) view.setBackground(ui.bg(ui.paper,12));
        if (view instanceof EditText || view instanceof ScrollView || view instanceof ListView ||
                view instanceof ImageView) {
            body.addView(view,-1,-2);
        } else {
            ScrollView scroll = ui.scroll();
            scroll.addView(view);
            body.addView(scroll,-1,-2);
        }
    }

    private void action(int which, String label, DialogInterface.OnClickListener callback) {
        Button b = getButton(which);
        buttons.setVisibility(View.VISIBLE);
        b.setVisibility(View.VISIBLE);
        b.setText(label);
        if (label.matches("删除|清除|移除|解除配对|断开连接|移入回收")) {
            b.setBackground(ui.bg(getContext().getColor(R.color.danger_tint),AlbumUi.RADIUS));
            b.setTextColor(getContext().getColor(R.color.danger));
        }
        int count=0;
        for (int i=0;i<buttons.getChildCount();i++) {
            View item = buttons.getChildAt(i);
            if (item.getVisibility()==View.VISIBLE)
                ((LinearLayout.LayoutParams)item.getLayoutParams()).setMarginStart(count++>0 ? ui.dp(8) : 0);
        }
        b.setOnClickListener(v -> {
            if (callback!=null) callback.onClick(this,which);
            dismiss();
        });
    }

    private void choices(CharSequence[] labels, int selected, boolean[] many,
                         DialogInterface.OnClickListener pick, DialogInterface.OnMultiChoiceClickListener toggle) {
        list = new ListView(ui.context);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return labels.length; }
            public Object getItem(int index) { return labels[index]; }
            public long getItemId(int index) { return index; }
            public View getView(int index,View recycled,ViewGroup group) {
                TextView row = recycled==null ? ui.text("",16,false) : (TextView)recycled;
                boolean checked = many==null ? index==selected : many[index];
                row.setSelected(checked);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setText(labels[index]);
                row.setStateDescription(many==null && !checked ? null : checked ? "已选中" : "未选中");
                row.setTextColor(checked ? ui.accent : ui.ink);
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,checked ? R.drawable.ic_selected : 0,0);
                row.setBackground(new RippleDrawable(ColorStateList.valueOf(ui.pale),
                        ui.bg(checked ? ui.pale : Color.TRANSPARENT,12),null));
                row.setMinHeight(ui.dp(51));
                row.setPadding(ui.dp(13),ui.dp(8),ui.dp(13),ui.dp(8));
                return row;
            }
        });
        list.setOnItemClickListener((parent,row,index,id) -> {
            if (many != null) {
                many[index] = !many[index];
                toggle.onClick(this,index,many[index]);
                ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
            } else {
                dismiss();
                pick.onClick(this,index);
            }
        });
        if (selected>0) list.setSelection(selected);
        setView(list);
    }

    public static final class Builder {
        private final AlbumDialog dialog;
        public Builder(Context context) { dialog = new AlbumDialog(context); }
        public Builder setTitle(CharSequence title) { dialog.setTitle(title); return this; }
        public Builder setMessage(CharSequence message) {
            TextView text = dialog.ui.text(message.toString(),15,false);
            text.setLineSpacing(dialog.ui.dp(4),1);
            dialog.setView(text);
            return this;
        }
        public Builder setView(View view) { dialog.setView(view); return this; }
        public Builder setNegativeButton(String label, DialogInterface.OnClickListener action) {
            dialog.action(BUTTON_NEGATIVE,label,action); return this;
        }
        public Builder setNeutralButton(String label, DialogInterface.OnClickListener action) {
            dialog.action(BUTTON_NEUTRAL,label,action); return this;
        }
        public Builder setPositiveButton(String label, DialogInterface.OnClickListener action) {
            dialog.action(BUTTON_POSITIVE,label,action); return this;
        }
        public Builder setItems(CharSequence[] items, DialogInterface.OnClickListener action) {
            dialog.choices(items,-1,null,action,null); return this;
        }
        public Builder setSingleChoiceItems(CharSequence[] items,int current,DialogInterface.OnClickListener action) {
            dialog.choices(items,current,null,action,null); return this;
        }
        public Builder setMultiChoiceItems(CharSequence[] items,boolean[] checked,DialogInterface.OnMultiChoiceClickListener action) {
            dialog.choices(items,-1,checked,null,action); return this;
        }
        public Builder setOnCancelListener(DialogInterface.OnCancelListener action) {
            dialog.setOnCancelListener(action); return this;
        }
        public AlbumDialog create() { return dialog; }
        public AlbumDialog show() { dialog.show(); return dialog; }
    }
}