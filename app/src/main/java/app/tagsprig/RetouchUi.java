package app.tagsprig;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.*;

final class RetouchUi {
    static final int PAPER=0xfffafaf5, INK=0xff233e33, GREEN=0xff284b3c, PALE=0xffe7eee4;
    final Context context;
    RetouchUi(Context context) { this.context = context; }
    int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    TextView text(String title, int sp, boolean bold) {
        TextView t = new TextView(context);
        t.setText(title);
        t.setTextSize(sp);
        t.setTextColor(INK);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    Button button(String title, boolean primary, Runnable action) {
        Button b = new Button(context, null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setText(title);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setBackground(bg(primary ? GREEN : PALE, 12));
        b.setTextColor(primary ? PAPER : INK);
        b.setOnClickListener(v -> action.run());
        return b;
    }
    void gap(LinearLayout l, int size) { l.addView(new Space(context), dp(size), dp(size)); }
}
