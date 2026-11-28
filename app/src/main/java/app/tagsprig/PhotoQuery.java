package app.tagsprig;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Time, type, visual evidence and text are conjunctive. Time ranges are half-open. */
final class PhotoQuery {
    static final String[] DATES = {"全部时间", "今天", "近 7 天", "近 30 天", "昨天", "本月", "上个月"};
    static final String[] TYPES = {"全部图片", "截图", "其他图片"};
    private static final Pattern DATE = Pattern.compile(
            "(?<!\\d)(\\d{4})[-年](\\d{1,2})[-月](\\d{1,2})日?(?!\\d)|(?:最近|过去|近)\\s*(\\d{1,4})\\s*天|今天|昨天|本月|上个月|上月|近一周|最近一周|本周|上周");
    private static final Pattern VISUAL = Pattern.compile("甜美系?|可爱系|截图|截屏|有文字|含文字|(?:粉红|橘|红|橙|黄|绿|青|蓝|紫|粉|棕|黑|白|灰)色系?");
    private static final Pattern LITERAL = Pattern.compile("(文字|文件名)\\s*[:：]");
    long start = Long.MIN_VALUE, end = Long.MAX_VALUE;
    int type, colors;
    boolean sweet, hasText, invalid;
    String textOnly = "", nameOnly = "";
    final List<String> words = new ArrayList<>();

    static String normalize(String raw) {
        return Normalizer.normalize(raw, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    static PhotoQuery parse(String raw, int days, int type, LocalDate today, ZoneId zone) {
        PhotoQuery q = new PhotoQuery();
        q.type = type;
        q.addDate(DATES[days], today, zone);
        Matcher literal = LITERAL.matcher(raw);
        if (literal.find()) {
            String value = normalize(raw.substring(literal.end()));
            if (literal.group(1).equals("文字")) {
                q.hasText = true;
                q.textOnly = value;
            } else q.nameOnly = value;
            raw = raw.substring(0, literal.start());
        }
        Matcher dates = DATE.matcher(raw);
        StringBuffer rest = new StringBuffer();
        boolean structured = false;
        while (dates.find()) {
            structured = true;
            try {
                if (dates.group(1) != null) {
                    LocalDate date = LocalDate.of(Integer.parseInt(dates.group(1)), Integer.parseInt(dates.group(2)), Integer.parseInt(dates.group(3)));
                    q.intersect(date, date.plusDays(1), zone);
                } else if (dates.group(4) != null) {
                    int n = Integer.parseInt(dates.group(4));
                    if (n == 0) q.invalid = true;
                    else q.intersect(today.minusDays(n - 1), today.plusDays(1), zone);
                } else q.addDate(dates.group(), today, zone);
            } catch (DateTimeException ex) { q.invalid = true; }
            dates.appendReplacement(rest, " ");
        }
        dates.appendTail(rest);
        Matcher visual = VISUAL.matcher(rest);
        StringBuffer remaining = new StringBuffer();
        while (visual.find()) {
            structured = true;
            String term = visual.group();
            if (term.startsWith("甜") || term.equals("可爱系")) q.sweet = true;
            else if (term.equals("截图") || term.equals("截屏")) {
                if (q.type == 2) q.invalid = true;
                q.type = 1;
            } else if (term.endsWith("文字")) q.hasText = true;
            else q.colors |= Palette.mask(term);
            visual.appendReplacement(remaining, " ");
        }
        visual.appendTail(remaining);
        for (String word : remaining.toString().trim().split("[\\s，,]+")) {
            if (structured && word.matches("的?(照片|图片)?")) continue;
            if (!word.isEmpty()) q.words.add(normalize(word));
        }
        return q;
    }

    private void addDate(String term, LocalDate today, ZoneId zone) {
        LocalDate tomorrow = today.plusDays(1), month = today.withDayOfMonth(1);
        switch (term) {
            case "昨天": intersect(today.minusDays(1), today, zone); break;
            case "今天": intersect(today, tomorrow, zone); break;
            case "本月": intersect(month, month.plusMonths(1), zone); break;
            case "上月": case "上个月": intersect(month.minusMonths(1), month, zone); break;
            case "本周": case "上周":
                LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
                if (term.equals("上周")) monday = monday.minusWeeks(1);
                intersect(monday, monday.plusWeeks(1), zone);
                break;
            case "近 30 天": intersect(today.minusDays(29), tomorrow, zone); break;
            case "近 7 天": case "近一周": case "最近一周": intersect(today.minusDays(6), tomorrow, zone); break;
            default: break;
        }
    }

    private void intersect(LocalDate first, LocalDate limit, ZoneId zone) {
        start = Math.max(start, first.atStartOfDay(zone).toInstant().toEpochMilli());
        end = Math.min(end, limit.atStartOfDay(zone).toInstant().toEpochMilli());
    }

    boolean acceptsMetadata(long time, boolean screenshot, String name) {
        return !invalid && time >= start && time < end && (type == 0 || screenshot == (type == 1)) && name.contains(nameOnly);
    }

    boolean matches(String name, PhotoFeatures features) {
        if ((sweet || colors != 0 || hasText) && features == null) return false;
        String body = features == null ? "" : features.text;
        if (sweet && !features.sweet || colors != 0 && (features.colors & colors) != colors) return false;
        if (hasText && (body.isEmpty() || !body.contains(textOnly))) return false;
        for (String word : words) if (!name.contains(word) && !body.contains(word)) return false;
        return true;
    }
}
