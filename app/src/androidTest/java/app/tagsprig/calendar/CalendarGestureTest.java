package app.tagsprig.calendar;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.GalleryActivity;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import static org.junit.Assert.fail;

public class CalendarGestureTest {
    private final Instrumentation app = InstrumentationRegistry.getInstrumentation();
    private Activity activity;

    @Test public void dragCalendarWithoutChangingTheSelectedDay() {
        Intent launch = Intent.makeMainActivity(new ComponentName(app.getTargetContext(), GalleryActivity.class));
        activity = app.startActivitySync(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            touch("照片日历", 0, 0);
            // Keep the touch away from both screen edges, regardless of month and weekday.
            LocalDate[] day = new LocalDate[1];
            await("month to load", () -> {
                for (View cell : visible("，农历")) {
                    LocalDate date = LocalDate.parse(cell.getContentDescription().toString().substring(0, 10));
                    int weekday = date.getDayOfWeek().getValue();
                    if (!cell.isSelected() && date.getDayOfMonth() >= 8 && weekday >= 3 && weekday <= 5) {
                        day[0] = date;
                        return true;
                    }
                }
                return false;
            });
            String selected = day[0] + "，";
            String adjacent = day[0].plusDays(1) + "，";
            touch(selected, 0, 0);
            expect(selected, true);

            // Starting on another cell catches a leaked click after a cancelled drag.
            touch(adjacent, 0, 16);
            expect(selected, true);
            touch(adjacent, -90, 0);
            expect(selected, true);
            touch(adjacent, 0, 145);
            expect(selected, false);
            touch(adjacent, 0, -145);
            expect(selected, true);
            touch("展开整月", 0, 0);
            expect(selected, false);
            touch("收起为一周", 0, 0);
            expect(selected, true);
        } finally {
            app.runOnMainSync(activity::finish);
        }
    }

    private void expect(String date, boolean week) {
        String toggle = week ? "展开整月" : "收起为一周";
        Rect previous = new Rect();
        long[] stableSince = new long[1];
        await(date + " selected with " + toggle, () -> {
            List<View> days = visible("，农历");
            List<View> arrows = visible(toggle);
            if ((week ? days.size() != 7 : days.size() < 14) || arrows.isEmpty()) return false;
            // Wait for the grid to settle before starting the next gesture.
            Rect bounds = new Rect();
            arrows.get(0).getGlobalVisibleRect(bounds);
            if (!previous.equals(bounds)) {
                previous.set(bounds);
                stableSince[0] = SystemClock.uptimeMillis();
            }
            if (SystemClock.uptimeMillis() - stableSince[0] < 100) return false;
            for (View cell : days) {
                if (cell.isSelected()) return cell.getContentDescription().toString().startsWith(date);
            }
            return false;
        });
    }

    private List<View> visible(String description) {
        ArrayList<View> result = new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(result, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        result.removeIf(v -> !v.isShown() || !v.getGlobalVisibleRect(new Rect()));
        return result;
    }

    private void await(String message, BooleanSupplier ready) {
        long timeout = SystemClock.uptimeMillis() + 5000;
        boolean[] found = new boolean[1];
        do {
            app.runOnMainSync(() -> found[0] = ready.getAsBoolean());
            if (found[0]) return;
            SystemClock.sleep(30);
        } while (SystemClock.uptimeMillis() < timeout);
        fail("Timed out waiting for " + message);
    }

    private void touch(String description, int dxDp, int dyDp) {
        Rect bounds = new Rect();
        await(description, () -> {
            List<View> matches = visible(description);
            return !matches.isEmpty() && matches.get(0).getGlobalVisibleRect(bounds);
        });
        float density = activity.getResources().getDisplayMetrics().density;
        long start = SystemClock.uptimeMillis();
        int steps = dxDp == 0 && dyDp == 0 ? 1 : 10;
        for (int i = 0; i <= steps; i++) {
            int action = i == 0 ? MotionEvent.ACTION_DOWN : i == steps ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                    bounds.centerX() + dxDp * density * i / steps, bounds.centerY() + dyDp * density * i / steps, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            app.runOnMainSync(() -> activity.dispatchTouchEvent(event));
            event.recycle();
            SystemClock.sleep(16);
        }
        app.waitForIdleSync();
    }
}
