package app.tagsprig;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Instant;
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
    private static final String NUMBER = "(?:\\d{1,4}|[二三四五六七八九]?十[一二三四五六七八九]?|[一二两三四五六七八九])";
    private static final Pattern DATE = Pattern.compile(
            "(?<!\\d)(\\d{4})[-年](\\d{1,2})[-月](\\d{1,2})日?(?!\\d)"
            + "|(?:最近|过去|近|这)\\s*(" + NUMBER + ")\\s*(?:个)?(星期|礼拜|周|天)(?:以内|内)?"
            + "|今天|昨天|这个月|本月|上个月|上月|本周|这周|这个星期|上周|上星期");
    private static final Pattern VISUAL = Pattern.compile("黑白(?:摄影|照|色调)?|甜美(?:风格|风|系)?|甜甜的?|甜系|可爱(?:风格|风|系)?|人像(?:摄影|照)?|人物(?:照)?|自拍(?:照)?|人脸|肖像|截图|截屏|有文字|含文字|(?:粉红|橘|红|橙|黄|绿|青|蓝|紫|粉|棕|黑|白|灰)色系?");
    private static final Pattern LITERAL = Pattern.compile("(文字|文件名)\\s*[:：]");
    private static final Pattern QUOTED_TEXT = Pattern.compile("(?:写着|写有|印着|带有文字)\\s*[“「\"]([^”」\"]+)[”」\"]");
    private static final Pattern REQUEST = Pattern.compile("^(?:麻烦|请问|请)?(?:你)?(?:帮我|给我|我想|我想要)?(?:找一找|找找看|找一下|找找|找出|找|搜一下|搜搜|搜|看一看|看一下|看看|看|筛选出|筛选)(?:一下|一些|几张|一下子)?");
    private static final Pattern CONNECTOR = Pattern.compile("(?:我拍摄|我拍|拍摄|拍|保存|那种|那几张|那些|一点|一些|风格|风|里面|里|带有|带点|偏|的|照片|相片|图片|相册|照|呀|吧|吗|呢)*");
    long start = Long.MIN_VALUE, end = Long.MAX_VALUE;
    int type, colors;
    boolean sweet, portrait, monochrome, hasText, invalid;
    String semanticPrompt = "";
    String textOnly = "", nameOnly = "";
    final List<String> words = new ArrayList<>();
    private final List<String> wordsFromImage = new ArrayList<>();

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
        Matcher quoted = QUOTED_TEXT.matcher(raw);
        StringBuffer unquoted = new StringBuffer();
        while (quoted.find()) {
            q.wordsFromImage.add(normalize(quoted.group(1)));
            q.hasText = true;
            quoted.appendReplacement(unquoted, " ");
        }
        quoted.appendTail(unquoted);
        raw = unquoted.toString().trim();
        Matcher request = REQUEST.matcher(raw);
        if (request.find() && (request.end() > 1 || DATE.matcher(raw).find() || VISUAL.matcher(raw).find() || q.hasText || !q.nameOnly.isEmpty()))
            raw = raw.substring(request.end());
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
                    int n = number(dates.group(4)) * (dates.group(5).equals("天") ? 1 : 7);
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
            if (term.startsWith("黑白")) q.monochrome = true;
            else if (term.startsWith("甜") || term.startsWith("可爱")) q.sweet = true;
            else if (term.equals("截图") || term.equals("截屏")) {
                if (q.type == 2) q.invalid = true;
                q.type = 1;
            } else if (term.endsWith("文字")) q.hasText = true;
            else if (term.contains("色")) q.colors |= Palette.mask(term);
            else q.portrait = true;
            visual.appendReplacement(remaining, " ");
        }
        visual.appendTail(remaining);
        for (String word : remaining.toString().trim().split("[\\s，,。！？!?]+")) {
            if ((structured || q.hasText) && CONNECTOR.matcher(word).matches()) continue;
            if (structured) word = word.replaceFirst("^(?:拍摄的|拍的|的)(?=.)", "");
            word = word.replaceFirst("(?<=.)(?:的照片|的相片|的图片)$", "");
            if (!word.isEmpty()) q.words.add(normalize(word));
        }
        if (!q.words.isEmpty()) {
            q.semanticPrompt = PhotographyTerms.prompt(String.join(" ", q.words));
        }
        return q;
    }

    private static int number(String token) {
        if (Character.isDigit(token.charAt(0))) return Integer.parseInt(token);
        String digits = "零一二三四五六七八九";
        token = token.replace('两', '二');
        int ten = token.indexOf('十');
        if (ten < 0) return digits.indexOf(token.charAt(0));
        int tens = ten == 0 ? 1 : digits.indexOf(token.charAt(0));
        return 10 * tens + (ten == token.length() - 1 ? 0 : digits.indexOf(token.charAt(ten + 1)));
    }

    private void addDate(String term, LocalDate today, ZoneId zone) {
        LocalDate tomorrow = today.plusDays(1), month = today.withDayOfMonth(1);
        switch (term) {
            case "昨天": intersect(today.minusDays(1), today, zone); break;
            case "今天": intersect(today, tomorrow, zone); break;
            case "这个月": case "本月": intersect(month, month.plusMonths(1), zone); break;
            case "上月": case "上个月": intersect(month.minusMonths(1), month, zone); break;
            case "本周": case "这周": case "这个星期": case "上星期": case "上周":
                LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
                if (term.startsWith("上")) monday = monday.minusWeeks(1);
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

    String visualSummary(ZoneId zone) {
        List<String> conditions = new ArrayList<>();
        if (start != Long.MIN_VALUE && end != Long.MAX_VALUE && start < end) {
            LocalDate first = Instant.ofEpochMilli(start).atZone(zone).toLocalDate();
            LocalDate last = Instant.ofEpochMilli(end - 1).atZone(zone).toLocalDate();
            conditions.add(first.equals(last) ? first.toString() : first + " 至 " + last);
        }
        if (sweet) conditions.add("甜美系");
        if (portrait) conditions.add("人像");
        if (monochrome) conditions.add("黑白");
        return String.join(" · ", conditions);
    }

    boolean acceptsFeatures(PhotoFeatures features) {
        if ((sweet || portrait || monochrome || colors != 0 || hasText) && features == null) return false;
        if (monochrome && !features.monochrome) return false;
        if (portrait && !features.portrait) return false;
        String body = features == null ? "" : features.text;
        if (sweet && !features.sweet || colors != 0 && (features.colors & colors) != colors) return false;
        if (hasText && (body.isEmpty() || !body.contains(textOnly))) return false;
        for (String word : wordsFromImage) if (!body.contains(word)) return false;
        return true;
    }

    boolean matchesWords(String name, PhotoFeatures features) {
        String body = features == null ? "" : features.text;
        for (String word : words) if (!name.contains(word) && !body.contains(word)) return false;
        return true;
    }

    boolean matches(String name, PhotoFeatures features) {
        return acceptsFeatures(features) && matchesWords(name, features);
    }
}
