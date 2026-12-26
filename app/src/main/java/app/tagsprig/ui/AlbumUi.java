package app.tagsprig.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.util.TypedValue;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.widget.*;
import app.tagsprig.R;

public final class AlbumUi {
    public static final int PAGE = 20, RADIUS = 12, PHOTO = 8, TARGET = 48;
    public static final Typeface TITLE = Typeface.create("serif", Typeface.NORMAL);
    public final int paper, surface, ink, accent, pale, muted, divider;
    final Context context;
    public AlbumUi(Context context) {
        this.context = context;
        surface = context.getColor(R.color.surface);
        divider = context.getColor(R.color.divider);
        muted = context.getColor(R.color.muted);
        paper = context.getColor(R.color.canvas);
        ink = context.getColor(R.color.ink);
        accent = context.getColor(R.color.blue_gray);
        pale = context.getColor(R.color.tint);
    }
    public int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    public int hairline() { return Math.max(1,dp(.5f)); }

    public void rule(LinearLayout list, int inset) {
        View line = new View(context);
        line.setBackgroundColor(divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,hairline());
        lp.setMarginStart(dp(inset));
        list.addView(line,lp);
    }

    public static void fit(TextView label, int min, int max) {
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setAutoSizeTextTypeUniformWithConfiguration(min,max,1,TypedValue.COMPLEX_UNIT_SP);
    }

    public static void title(TextView view) {
        view.setTypeface(TITLE);
        view.setLetterSpacing(.035f);
        view.setIncludeFontPadding(false);
    }

    public TextView heading(String text, int size) {
        TextView t = text(text,size,false);
        title(t);
        return t;
    }

    public GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    public ScrollView scroll() {
        ScrollView view = new ScrollView(context);
        view.setVerticalScrollBarEnabled(false);
        return view;
    }

    private android.graphics.drawable.StateListDrawable inputFill(int normal) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, bg(pale,RADIUS));
        states.addState(new int[]{android.R.attr.state_hovered}, bg(pale,RADIUS));
        states.addState(new int[]{}, bg(normal,RADIUS));
        if (Motion.enabled(context)) states.setEnterFadeDuration(120);
        return states;
    }

    public void styleInput(EditText field) { styleInput(field, paper); }

    public void styleInput(EditText field, int fill) {
        field.setVerticalScrollBarEnabled(false);
        field.setDefaultFocusHighlightEnabled(false);
        field.setBackground(inputFill(fill));
        field.setPadding(dp(12), dp(8), dp(12), dp(8));
        field.setMinHeight(dp(TARGET));
        field.setHintTextColor(muted);
        field.setTextColor(ink);
    }
    public LinearLayout searchBox(EditText input, String label, int color) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setAddStatesFromChildren(true);
        row.setBackground(inputFill(color));
        styleInput(input);
        input.setBackground(null);
        input.setContentDescription(label);
        input.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        input.setCompoundDrawablePadding(dp(10));
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton clear = new ImageButton(context);
        clear.setContentDescription("清除" + label);
        clear.setImageResource(R.drawable.ic_clear_query);
        clear.setBackground(null);
        Motion.press(clear);
        clear.setOnClickListener(v -> {
            input.getText().clear();
            input.requestFocus();
        });
        clear.setVisibility(input.length() == 0 ? View.GONE : View.VISIBLE);
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (s.length() > 0 && clear.getVisibility() != View.VISIBLE) Motion.pulse(clear, -12);
                clear.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
            }
            public void afterTextChanged(android.text.Editable s) {}
        });
        row.addView(clear, dp(TARGET), dp(TARGET));
        return row;
    }

    public LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    public TextView text(String title, int sp, boolean bold) {
        TextView t = new TextView(context);
        t.setText(title);
        t.setTextSize(sp);
        t.setTextColor(ink);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    public Button button(String title, boolean primary, Runnable action) {
        Button b = new Button(context, null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setText(title);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(dp(TARGET));
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setStateListAnimator(null);
        Motion.press(b);
        b.setIncludeFontPadding(false);
        fit(b,12,16);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),
                bg(primary ? accent : pale, RADIUS), null));
        b.setTextColor(primary ? paper : ink);
        b.setOnClickListener(v -> action.run());
        return b;
    }
    public void gap(LinearLayout l, int size) { l.addView(new Space(context), dp(size), dp(size)); }
}
