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
        PhotoFeatures pink = new PhotoFeatures(Palette.mask("粉色"), false, false, "", true);
        assertFalse(q.matches("甜美系", pink));
        assertFalse(q.matches("粉色", new PhotoFeatures(0, true, false, "", true)));
        assertTrue(q.matches("img001", new PhotoFeatures(pink.colors, true, false, "", true)));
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
        PhotoFeatures f = new PhotoFeatures(0, false, false, PhotoQuery.normalize("蓝色\nＦＲＩＤＡＹ"), true);
        assertTrue(q.matches("", f));
        assertFalse(q.matches("蓝色friday", null));
        assertTrue(q.acceptsMetadata(midnight(today), true, ""));
        assertFalse(q.acceptsMetadata(midnight(today), false, ""));
        PhotoQuery old = parse("文件名：昨天 红色");
        assertTrue(old.acceptsMetadata(0, false, "昨天红色.png"));
        assertTrue(old.matches("昨天红色.png", null));
        assertFalse(old.acceptsMetadata(0, false, "其他.png"));
    }

    @Test public void spokenQueriesCombineRollingDatesStyleAndPortraits() {
        PhotoFeatures person = new PhotoFeatures(0, true, true, "", true);
        PhotoFeatures rose = new PhotoFeatures(0, true, false, "", true);
        for (String text : new String[]{"我想看最近一周拍的甜甜的人像", "帮我找一下过去七天的可爱风人物照",
                "看看甜美系的人像，最近一个星期拍的"}) {
            PhotoQuery q = parse(text);
            assertEquals(text, midnight(today.minusDays(6)), q.start);
            assertEquals(midnight(today.plusDays(1)), q.end);
            assertTrue(text, q.matches("img", person));
            assertFalse(q.matches("img", rose));
            assertFalse(q.matches("img", new PhotoFeatures(0, false, true, "", true)));
        }
        assertTrue(parse("近7天的甜美系照片").matches("img", rose));
        assertFalse(parse("近7天的甜美系照片").acceptsMetadata(midnight(today.minusDays(14)), false, ""));
    }

    @Test public void conversationPreservesQuotedTextAndUnknownConstraints() {
        PhotoQuery q = parse("请帮我找昨天写着“蓝色车票”的截图");
        assertTrue(q.acceptsMetadata(midnight(today.minusDays(1)), true, ""));
        assertTrue(q.matches("img", new PhotoFeatures(0, false, false, "蓝色车票", true)));
        assertFalse(q.matches("蓝色车票.png", new PhotoFeatures(0, false, false, "", true)));
        assertFalse(parse("最近两周的海边人像").matches("img", new PhotoFeatures(0, false, true, "", true)));
        assertEquals(midnight(today.minusDays(13)), parse("最近两周").start);
        assertEquals(midnight(today.minusDays(11)), parse("过去十二天").start);
        assertFalse(parse("找茬").matches("茬", null));
    }

    @Test public void genericTermsCanMatchFileOrBodyAndAllMustMatch() {
        PhotoQuery q = parse("车票 NJ");
        assertFalse(q.matches("nj.jpg", null));
        assertTrue(q.matches("nj.jpg", new PhotoFeatures(0, false, false, "车票", true)));
        assertTrue(parse("有文字").matches("", new PhotoFeatures(0, false, false, "车票", true)));
        assertTrue(PhotoQuery.parse("截图", 0, 2, today, zone).invalid);
    }

    @Test public void palettePreservesSignificantSecondaryColorsAndIgnoresTinyAccents() {
        Palette p = Palette.measure(new int[]{0xff0000ff, 0xff0000ff, 0xff0000ff, 0xffffccdd,
                0xffffccdd, 0xffffffff, 0xff0000ff, 0x00ff0000});
        assertEquals(Palette.mask("蓝色") | Palette.mask("粉色"), p.colors);
    }

    @Test public void openDescriptionAndGenreShortcutsKeepExplicitFilters() {
        PhotoQuery q = parse("请帮我找最近一周拍的黑白街头摄影");
        assertTrue(q.monochrome);
        assertEquals(midnight(today.minusDays(6)), q.start);
        assertTrue(q.semanticPrompt.contains("街道"));
        PhotoFeatures colorful = new PhotoFeatures(0, false, false, "街头摄影", true);
        assertFalse(q.matches("街头摄影.jpg", colorful));
        assertEquals("在绿茵场上踢足球", parse("帮我找在绿茵场上踢足球的照片").semanticPrompt);
        assertEquals("毕业展", parse("昨天的毕业展").words.get(0));
        assertTrue(parse("文字：黑白建筑摄影").semanticPrompt.isEmpty());
        for (String genre : PhotographyTerms.examples()) {
            PhotoQuery style = parse(genre);
            assertTrue(genre, style.portrait || style.monochrome || !style.semanticPrompt.isEmpty());
        }
    }
}
