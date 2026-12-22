package app.tagsprig.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.*;
import app.tagsprig.R;

public final class AlbumUi {
    public final int paper, surface, ink, accent, pale, muted, divider;
    final Context context;
    public AlbumUi(Context context) {
        this.context = context;
        surface = context.getColor(R.color.surface);
        divider = context.getColor(R.color.divider);
        muted = context.getColor(R.color.muted);
        paper = context.getColor(R.color.canvas);
        ink = context.getColor(R.color.ink);
        AlbumPalette palette = AlbumPalette.current(context);
        accent = context.getColor(palette.accent);
        pale = context.getColor(palette.tint);
    }
    public int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    public GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    public void styleInput(EditText field) {
        field.setBackground(bg(paper, 12));
        field.setPadding(dp(12), dp(8), dp(12), dp(8));
        field.setMinHeight(dp(46));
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
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setBackground(bg(primary ? accent : pale, 24));
        b.setTextColor(primary ? paper : ink);
        b.setOnClickListener(v -> action.run());
        return b;
    }
    public void gap(LinearLayout l, int size) { l.addView(new Space(context), dp(size), dp(size)); }
}
