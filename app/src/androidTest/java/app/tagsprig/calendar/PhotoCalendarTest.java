package app.tagsprig.calendar;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import app.tagsprig.CalendarReminders;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoCalendarTest {
    @Test public void monthStartsMondayAndCountsRealDaysAcrossLeapYear() {
        assertEquals(0, PhotoCalendar.firstColumn(YearMonth.of(2025, 12)));
        assertEquals(6, PhotoCalendar.firstColumn(YearMonth.of(2026, 2)));
        LocalDate leap = LocalDate.of(2024, 2, 29);
        assertEquals("还有 2 天", CalendarDay.distance(leap.plusDays(1), leap.minusDays(1)));
        assertEquals("今天", CalendarDay.distance(leap, leap));
        assertEquals("已过去 1 天", CalendarDay.distance(leap.minusDays(1), leap));
        assertEquals("还有 1 天", CalendarDay.distance(LocalDate.of(2027,1,1), LocalDate.of(2026,12,31)));
    }

    @Test public void festivalsFollowBothCalendars() {
        assertEquals("圣诞节", new CalendarDay(LocalDate.of(2026,12,25)).holiday);
        assertEquals("除夕", new CalendarDay(LocalDate.of(2026,2,16)).holiday);
        assertEquals("春节", new CalendarDay(LocalDate.of(2026,2,17)).holiday);
        assertEquals("国庆节 · 中秋节", new CalendarDay(LocalDate.of(2020,10,1)).holiday);
        assertEquals("母亲节", new CalendarDay(LocalDate.of(2026,5,10)).holiday);
    }

    @Test public void lunarLabelsRemainVisibleOnHolidaysAndLeapMonths() {
        CalendarDay spring = new CalendarDay(LocalDate.of(2026, 2, 17));
        assertEquals("正月初一", spring.lunar);
        assertEquals("正月", spring.shortLunar);
        assertTrue(spring.caption(LocalDate.of(2026, 2, 17)).contains("农历正月初一"));
        assertEquals("闰六月", new CalendarDay(LocalDate.of(2025, 7, 25)).shortLunar);
        assertEquals("十五", new CalendarDay(LocalDate.of(2020, 10, 1)).shortLunar);
    }

    @Test public void journalIsOptionalAndIndependentOfPhotos() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir = Files.createTempDirectory(context.getCacheDir().toPath(), "journal").toFile();
        LocalDate date = LocalDate.of(2024, 2, 29);
        try {
            CalendarPhotos store = new CalendarPhotos(context, dir);
            String text = "湖边\n等日落 🌇";
            assertEquals("", store.entry(date));
            store.saveEntry(date, text);
            assertFalse(store.contains(date));
            CalendarPhotos reopened = new CalendarPhotos(context, dir);
            assertEquals(text, reopened.entry(date));
            assertEquals("", reopened.entry(date.plusDays(1)));
            assertEquals(Collections.singletonList(date), reopened.anniversaries(LocalDate.of(2028, 2, 29)));
            assertTrue(reopened.anniversaries(LocalDate.of(2025, 2, 28)).isEmpty());
            reopened.saveEntry(date, "晚霞");
            assertEquals("晚霞", reopened.entry(date));
            reopened.saveEntry(date, "");
            assertEquals("", reopened.entry(date));
            assertTrue(reopened.anniversaries(LocalDate.of(2028, 2, 29)).isEmpty());
        } finally {
            File[] files = dir.listFiles();
            if (files != null) for (File file : files) file.delete();
            dir.delete();
        }
    }

    @Test public void postedDaysSurviveRestartReplacementAndRemoval() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir = Files.createTempDirectory(context.getCacheDir().toPath(), "calendar").toFile();
        File original = new File(dir, "source.jpg");
        LocalDate christmas = LocalDate.of(2026,12,25);
        try {
            try (InputStream input = InstrumentationRegistry.getInstrumentation().getContext()
                    .getAssets().open("formal-portrait.jpg")) {
                Files.copy(input, original.toPath());
            }
            byte[] before = Files.readAllBytes(original.toPath());
            CalendarPhotos store = new CalendarPhotos(context, dir);
            for (LocalDate date : Arrays.asList(christmas.minusYears(3), christmas.minusYears(1),
                    christmas.minusDays(1), christmas, christmas.plusYears(1), LocalDate.of(2024,2,29))) {
                store.put(date, Uri.fromFile(original));
            }
            store.saveEntry(christmas, "雪");
            store.put(christmas, Uri.fromFile(original));
            assertEquals("雪", store.entry(christmas));
            store.saveEntry(christmas, "");
            assertTrue(store.contains(christmas));
            store.saveEntry(christmas, "日记");
            assertArrayEquals(before, Files.readAllBytes(original.toPath()));
            assertTrue(original.delete());
            CalendarPhotos reopened = new CalendarPhotos(context, dir);
            try {
                reopened.put(christmas, Uri.fromFile(original));
                fail("missing source");
            } catch (IOException expected) { /* previous print must still be readable */ }
            assertNotNull(reopened.read(christmas, 210));
            assertEquals(Arrays.asList(christmas.minusYears(1), christmas.minusYears(3)), reopened.anniversaries(christmas));
            assertEquals(Collections.emptyList(), reopened.anniversaries(LocalDate.of(2025,2,28)));
            assertEquals(Collections.singletonList(LocalDate.of(2024,2,29)), reopened.anniversaries(LocalDate.of(2028,2,29)));
            reopened.remove(christmas);
            assertFalse(reopened.contains(christmas));
            assertEquals("日记", reopened.entry(christmas));
            assertTrue(reopened.contains(christmas.minusYears(1)));
        } finally {
            File[] files = dir.listFiles();
            if (files != null) for (File file : files) file.delete();
            dir.delete();
        }
    }

    @Test public void ignoresInvalidCalendarLaunchDates() {
        assertNull(CalendarReminders.openedDay(new Intent()));
        assertNull(CalendarReminders.openedDay(new Intent("app.tagsprig.CALENDAR_DAY").putExtra("day", Long.MAX_VALUE)));
    }
}
