package app.tagsprig;

import android.app.*;
import android.content.*;
import android.os.Build;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/** The next one-shot local reminder shares one inexact alarm. No image leaves app storage. */
public final class CalendarReminders extends BroadcastReceiver {
    private static final String CHANNEL = "calendar-reminders";
    private static final String FIRE = "app.tagsprig.CALENDAR_ALARM";
    private static final String OPEN = "app.tagsprig.CALENDAR_DAY";
    private static final String DAY = "day";

    public static SharedPreferences times(Context context) {
        return context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE);
    }

    public static String time(Context context, LocalDate day) {
        return times(context).getString(day.toString(), null);
    }

    public static boolean enabled(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "拍摄提醒", NotificationManager.IMPORTANCE_DEFAULT));
        return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL).getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    public static void set(Context context, LocalDate day, LocalTime time) {
        SharedPreferences.Editor edit = times(context).edit();
        if (time == null) edit.remove(day.toString());
        else edit.putString(day.toString(), time.toString());
        edit.apply();
        schedule(context);
    }

    public static long trigger(LocalDate day, LocalTime time) {
        return day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public static LocalDate openedDay(Intent intent) {
        if (intent == null || !OPEN.equals(intent.getAction())) return null;
        long day = intent.getLongExtra(DAY, Long.MIN_VALUE);
        if (day < 0 || day > LocalDate.of(2100, 12, 31).toEpochDay()) return null;
        return LocalDate.ofEpochDay(day);
    }

    private static void schedule(Context context) {
        long next = Long.MAX_VALUE;
        long now = System.currentTimeMillis();
        SharedPreferences.Editor edit = times(context).edit();
        for (Map.Entry<String, ?> entry : times(context).getAll().entrySet()) {
            LocalDate day = LocalDate.parse(entry.getKey());
            long at = trigger(day, LocalTime.parse((String)entry.getValue()));
            if (at > now) {
                next = Math.min(next, at);
            } else {
                edit.remove(entry.getKey());
                if (day.equals(LocalDate.now()) && enabled(context)) notifyDay(context, day);
            }
        }
        edit.apply();
        PendingIntent alarm = PendingIntent.getBroadcast(context, 0,
                new Intent(context, CalendarReminders.class).setAction(FIRE), PendingIntent.FLAG_IMMUTABLE);
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        if (next == Long.MAX_VALUE) manager.cancel(alarm);
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm);
    }

    private static void notifyDay(Context context, LocalDate day) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        int id = (int)day.toEpochDay();
        Intent open = new Intent(context, GalleryActivity.class).setAction(OPEN).putExtra(DAY, day.toEpochDay())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE);
        String title = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA).format(day) + " · 拍摄提醒";
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.tab_calendar).setContentTitle(title)
                .setContentText("拍一张今天的照片，贴进日历").setContentIntent(tap)
                .setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build();
        context.getSystemService(NotificationManager.class).notify(id, notification);
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (FIRE.equals(action) || Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) schedule(context);
    }
}
