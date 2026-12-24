package app.tagsprig;

import android.content.*;
import app.tagsprig.GalleryLibrary.Photo;
import org.json.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Match metadata and cached evidence. Missing evidence never means "no text". */
final class SmartRule {
    static final int OCR = 1, VISUAL = 2;
    static final String[] CATEGORIES = {"未分类", "人像", "动物", "美食", "风景"};
    private static final Pattern SCREEN = Pattern.compile(
            "(?i)(^|[/\\\\:])(screen[ _-]?(?:shots?|captures?)|屏幕截图|屏幕快照|截图|截屏)(?:$|[/\\\\ _.(0-9-])");
    String id = UUID.randomUUID().toString(), name = "";
    boolean any;
    int threshold = 70;
    final List<String> conditions = new ArrayList<>();
    final Set<String> excluded = new HashSet<>();

    static String normalized(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\u3000]+","");
    }
    static boolean screenshot(Photo p) {
        return !p.video && (SCREEN.matcher(p.folder).find() || SCREEN.matcher(p.name).find());
    }

    static final class Facts {
        String text;
        int category = -1, confidence;
        int failed;
        int available() { return (text != null ? OCR : 0) | (category >= 0 ? VISUAL : 0); }
        int label(int threshold) { return confidence < threshold ? 0 : category; }
    }

    int needs() {
        int bits = 0;
        for (String condition : conditions) bits |= kind(condition);
        return bits;
    }
    static int kind(String part) {
        if (part.startsWith("文字:") || part.startsWith("关键字:")) return OCR;
        return part.startsWith("内容:") ? VISUAL : 0;
    }

    // -1 matches, 0 cannot match, positive values specify the missing models.
    int evaluate(Photo p, Facts f, LocalDate today) {
        if (excluded.contains(p.identity) || conditions.isEmpty()) return 0;
        int missing = 0;
        for (String part : conditions) {
            int need = kind(part);
            if (need != 0 && !p.video && (f.available() & need) == 0) {
                missing |= need;
                continue;
            }
            boolean match = !(p.video && need != 0) && test(part,p,f,today);
            if (any && match) return -1;
            if (!any && !match) return 0;
        }
        return missing > 0 ? missing : any ? 0 : -1;
    }

    private boolean test(String condition, Photo p, Facts facts, LocalDate today) {
        int colon = condition.indexOf(':');
        String key = condition.substring(0,colon), value = condition.substring(colon+1);
        switch (key) {
            case "截图": return !p.video && screenshot(p) == value.equals("是");
            case "文件夹": return value.equals(p.folder);
            case "类型": return value.equals("视频") ? p.video : !p.video &&
                    (value.equals("图片") || value.equals(PhotoFilter.format(p)));
            case "文字": return facts.text.isEmpty() == value.equals("无");
            case "关键字": return facts.text.contains(normalized(value));
            case "内容": return CATEGORIES[facts.label(threshold)].equals(value);
        }
        if (p.time <= 0) return false;
        LocalDate date = Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).toLocalDate();
        switch (key) {
            case "年份": return date.getYear() == Integer.parseInt(value);
            case "月份": return YearMonth.from(date).equals(YearMonth.parse(value));
            case "近天": return !date.isAfter(today) && date.isAfter(today.minusDays(Integer.parseInt(value)));
            case "日期":
                String[] parts = value.split("~");
                return !date.isBefore(LocalDate.parse(parts[0])) && !date.isAfter(LocalDate.parse(parts[1]));
            default: return false;
        }
    }

    static String validate(String field,String raw) {
        String value = raw.trim();
        if (normalized(value).isEmpty() || value.length()>100) throw new IllegalArgumentException();
        switch(field) {
            case "近天":
                int n = Integer.parseInt(value);
                if (n < 1 || n > 36500) throw new IllegalArgumentException();
                value = String.valueOf(n);
                break;
            case "年份":
                if (!value.matches("[1-9][0-9]{3}")) throw new IllegalArgumentException();
                break;
            case "月份": value = YearMonth.parse(value).toString(); break;
            case "日期":
                String[] range = value.split("~",-1);
                if (range.length!=2 || LocalDate.parse(range[0]).isAfter(LocalDate.parse(range[1])))
                    throw new IllegalArgumentException();
                break;
        }
        return field + ":" + value;
    }

    String summary() {
        List<String> display = new ArrayList<>();
        for (String c : conditions) display.add(c.startsWith("近天:") ? "最近 " + c.substring(3) + " 天"
                : c.replaceFirst(":"," · ").replace("~"," 至 "));
        return String.join(any ? " 或 " : " 且 ",display);
    }

    String encode() {
        try {
            return new JSONObject().put("id",id).put("name",name).put("any",any)
                    .put("threshold",threshold).put("conditions",new JSONArray(conditions))
                    .put("excluded",new JSONArray(excluded)).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    static SmartRule decode(String json) throws JSONException {
        JSONObject obj = new JSONObject(json);
        SmartRule rule = new SmartRule();
        rule.id = obj.getString("id");
        rule.name = obj.getString("name");
        rule.any = obj.getBoolean("any");
        rule.threshold = obj.optInt("threshold",70);
        JSONArray parts = obj.getJSONArray("conditions"), removed = obj.getJSONArray("excluded");
        for (int i=0;i<parts.length();i++) rule.conditions.add(parts.getString(i));
        for (int i=0;i<removed.length();i++) rule.excluded.add(removed.getString(i));
        return rule;
    }

    static SharedPreferences store(Context c) { return c.getSharedPreferences("smart-rules-v1",0); }
    void save(Context c) { store(c).edit().putString(id,encode()).apply(); }
    void delete(Context c) { store(c).edit().remove(id).apply(); }
    static List<SmartRule> load(Context c) {
        List<SmartRule> list = new ArrayList<>();
        for (Object json : store(c).getAll().values()) {
            try { list.add(decode(json.toString())); } catch (JSONException ignored) { }
        }
        list.sort(Comparator.comparing(r -> r.name));
        return list;
    }
}
