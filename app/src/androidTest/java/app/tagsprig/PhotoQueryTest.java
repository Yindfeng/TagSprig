package app.tagsprig;

import org.junit.Test;
import static org.junit.Assert.*;
import java.time.*;

public class PhotoQueryTest {
    private final ZoneId zone = ZoneId.of("Asia/Shanghai");
    private final LocalDate today = LocalDate.of(2026, 11, 28);

    private PhotoQuery parse(String input) { return PhotoQuery.parse(input, 0, 0, today, zone); }
    private long midnight(LocalDate day) { return day.atStartOfDay(zone).toInstant().toEpochMilli(); }

    @Test public void styleAndColorUsePixelEvidenceEvenWithMisleadingFilenames() {
        PhotoQuery q = parse("甜美系粉色照片");
        PhotoFeatures pink = new PhotoFeatures(Palette.mask("粉色"), false, "", true);
        assertFalse(q.matches("甜美系", pink));
        assertFalse(q.matches("粉色", new PhotoFeatures(0, true, "", true)));
        assertTrue(q.matches("img001", new PhotoFeatures(pink.colors, true, "", true)));
        assertFalse(q.matches("甜美系粉色照片", null));
    }

    @Test public void relativeDatesIntersectPickerAndUseLocalMidnight() {
        PhotoQuery q = PhotoQuery.parse("近7天的甜美系照片", 4, 0, today, zone);
        assertEquals(midnight(today.minusDays(1)), q.start);
        assertEquals(midnight(today), q.end);
        assertTrue(q.words.isEmpty());
        assertTrue(q.acceptsMetadata(q.end - 1, false, ""));
        assertFalse(q.acceptsMetadata(q.end, false, ""));
    }

    @Test public void datesHandleLeapDaysAndInvalidInput() {
        assertEquals(midnight(LocalDate.of(2024, 2, 29)), parse("2024年2月29日").start);
        assertTrue(parse("2025-02-29").invalid);
        assertEquals(midnight(today.plusDays(1)), parse("今天").end);
        assertTrue(parse("近0天").invalid);
        assertEquals(midnight(LocalDate.of(2026, 11, 16)), parse("上周").start);
    }

    @Test public void literalScopeProtectsColorAndTimeWordsInsideTextOrFileNames() {
        PhotoQuery q = parse("今天 截图 文字：蓝色 Friday");
        PhotoFeatures f = new PhotoFeatures(0, false, PhotoQuery.normalize("蓝色\nＦＲＩＤＡＹ"), true);
        assertTrue(q.matches("", f));
        assertFalse(q.matches("蓝色friday", null));
        assertTrue(q.acceptsMetadata(midnight(today), true, ""));
        assertFalse(q.acceptsMetadata(midnight(today), false, ""));
        PhotoQuery old = parse("文件名：昨天 红色");
        assertTrue(old.acceptsMetadata(0, false, "昨天红色.png"));
        assertTrue(old.matches("昨天红色.png", null));
        assertFalse(old.acceptsMetadata(0, false, "其他.png"));
    }

    @Test public void genericTermsCanMatchFileOrBodyAndAllMustMatch() {
        PhotoQuery q = parse("车票 NJ");
        assertFalse(q.matches("nj.jpg", null));
        assertTrue(q.matches("nj.jpg", new PhotoFeatures(0, false, "车票", true)));
        assertTrue(parse("有文字").matches("", new PhotoFeatures(0, false, "车票", true)));
        assertTrue(PhotoQuery.parse("截图", 0, 2, today, zone).invalid);
    }

    @Test public void palettePreservesSignificantSecondaryColorsAndIgnoresTinyAccents() {
        Palette p = Palette.measure(new int[]{0xff0000ff, 0xff0000ff, 0xff0000ff, 0xffffccdd,
                0xffffccdd, 0xffffffff, 0xff0000ff, 0x00ff0000});
        assertEquals(Palette.mask("蓝色") | Palette.mask("粉色"), p.colors);
    }
}
