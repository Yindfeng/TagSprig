using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace TagSprig;

internal sealed class PhotoSearch(Recognition engine)
{
    private const float Minimum = .375f, NearBest = .035f;
    private static readonly Regex Literal = new(@"(文字|文件名)\s*:");
    private static readonly Regex Quoted = new(@"(?:写着|写有|印着|带有文字)\s*[“「""]([^”」""]+)[”」""]");
    private static readonly Regex Portrait = new(@"人像(?:摄影|照)?|人物照?|自拍照?|人脸|肖像");
    private static readonly Regex Sweet = new(@"甜美(?:风格|风|系)?|甜甜的?|甜系|可爱(?:风格|风|系)?");
    // Match the whole game capture phrase before considering the generic 截图 filter.
    private static readonly Regex Source = new(
        @"(?<game>在?游戏(?:内|里|中)?的?(?:屏幕截图|截图|截屏|拍照|拍摄|拍的|照片|相册|留影|摄影))" +
        @"|(?<camera>(?:从|由)?相机(?:里?导入|拍摄|拍照|拍的|照片|相册)?)" +
        @"|(?<folder>自选相册)|(?<other>其他图片)|(?:屏幕)?(?:截图|截屏)|屏幕快照");
    private readonly Lock cacheLock = new();
    private readonly Dictionary<string, Lazy<float[]?>> phrases = new(StringComparer.Ordinal);
    private readonly Queue<string> order = new();

    // Overlapping searches can share a pending inference without serializing unrelated phrases.
    private float[]? Encode(string phrase, CancellationToken token)
    {
        token.ThrowIfCancellationRequested();
        Lazy<float[]?> encoding;
        lock (cacheLock)
        {
            if (!phrases.TryGetValue(phrase, out encoding!))
            {
                if (order.Count >= 32) phrases.Remove(order.Dequeue());
                order.Enqueue(phrase);
                encoding = new Lazy<float[]?>(() => engine.EncodeText(phrase));
                phrases.Add(phrase, encoding);
            }
        }
        var result = encoding.Value;
        token.ThrowIfCancellationRequested();
        return result;
    }

    public List<(Entry Entry, string Reason)> Find(IEnumerable<Entry> source, string query,
        IReadOnlyDictionary<string, string> tagsByPath, CancellationToken token)
    {
        token.ThrowIfCancellationRequested();
        var hits = new List<(Entry, string)>();
        if (string.IsNullOrWhiteSpace(query))
        {
            foreach (var entry in source)
            {
                token.ThrowIfCancellationRequested();
                hits.Add((entry, ""));
            }
            return hits;
        }

        // Parse only the prefix. A filename like “昨天的蓝色人像.jpg” is literal after 文件名：.
        query = query.Normalize(NormalizationForm.FormKC).Trim();
        var literal = Literal.Match(query);
        var prefix = literal.Success ? query[..literal.Index] : query;
        var quoted = new List<string>();
        prefix = Quoted.Replace(prefix, m => { quoted.Add(Compact(m.Groups[1].Value)); return " "; });
        PhotoSource? required = null;
        bool other = false, conflict = false;
        prefix = Source.Replace(prefix, m =>
        {
            if (m.Groups["other"].Success) other = true;
            else
            {
                var kind = m.Groups["game"].Success ? PhotoSource.Game
                    : m.Groups["camera"].Success ? PhotoSource.Camera
                    : m.Groups["folder"].Success ? PhotoSource.Folder : PhotoSource.Screenshot;
                if (required != null && required != kind) conflict = true;
                required = kind;
            }
            return " ";
        });
        if (conflict || (other && required == PhotoSource.Screenshot)) return hits;
        bool hasText = quoted.Count > 0 || literal.Groups[1].Value == "文字"
            || prefix.Contains("有文字") || prefix.Contains("含文字");
        bool portrait = Portrait.IsMatch(prefix), sweet = Sweet.IsMatch(prefix);
        prefix = Portrait.Replace(Sweet.Replace(prefix, " "), " ");
        prefix = Regex.Replace(prefix, @"黑白(?:摄影|色调|照)", "黑白 ");
        query = prefix + (literal.Success ? " " + query[literal.Index..] : "");
        var subject = PhotoLibrary.Subject(query);
        var terms = subject.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        var reason = hasText ? "图中文字" : literal.Success ? "文件名命中"
            : sweet ? "甜美系" : portrait ? "人像" : "";
        float[]? style = null, formal = null, stillLife = null, phrase = null;
        var visual = new List<(Entry Entry, float Score)>();
        float best = Minimum;
        foreach (var entry in source)
        {
            token.ThrowIfCancellationRequested();
            var photo = entry.Photo;
            if ((required != null && entry.Source != required) ||
                (other && entry.Source == PhotoSource.Screenshot)) continue;
            if (!PhotoLibrary.MatchesFilters(photo, query) || (portrait && !entry.Face)) continue;
            if (hasText && string.IsNullOrWhiteSpace(entry.Text)) continue;
            if (quoted.Count > 0 && !ContainsAll(Compact(entry.Text), quoted)) continue;
            var tags = tagsByPath.GetValueOrDefault(photo.Path, "");
            bool taggedStyle = sweet && Sweet.IsMatch(tags);
            if (sweet && !taggedStyle)
            {
                if (entry.Vector == null || !engine.HasModel) continue;
                if (entry.Face)
                {
                    style ??= Encode("清新甜美的生活人像写真", token);
                    formal ??= Encode("正式的职业肖像与工作服", token);
                    if (style == null || formal == null || !IsSweetPortrait(entry, style, formal)) continue;
                }
                else
                {
                    stillLife ??= Encode("浪漫甜美的鲜花、甜品、毛绒玩具", token);
                    if (stillLife == null || Recognition.Similarity(entry.Vector, stillLife) < Minimum) continue;
                }
            }
            bool tagged = terms.Length > 0 && tags.Length > 0 && ContainsAll(Compact(tags), terms);
            bool direct = tagged || PhotoLibrary.Matches(photo, query, entry.Text);
            if (direct)
            {
                string label = tagged || (taggedStyle && terms.Length == 0) ? "自定义词"
                    : terms.Length == 0 ? reason : ContainsAll(photo.Name, terms) ? "文件名命中" : "图中文字";
                hits.Add((entry, label));
            }
            // A literal hit can also be the strongest visual match. Include its score
            // in the cutoff so unrelated images cannot become the new "best" match.
            if (subject.Length > 0 && entry.Vector != null && engine.HasModel)
            {
                phrase ??= Encode(subject, token);
                if (phrase == null) continue;
                float score = Recognition.Similarity(entry.Vector, phrase);
                if (score < Minimum) continue;
                if (!direct) visual.Add((entry, score));
                best = Math.Max(best, score);
            }
        }
        // Preserve input order for all literal hits and ties in the visual ranking.
        foreach (var item in visual.Where(v => v.Score >= best - NearBest).OrderByDescending(v => v.Score))
        {
            token.ThrowIfCancellationRequested();
            hits.Add((item.Entry, "画面相似"));
        }
        return hits;
    }

    private static bool IsSweetPortrait(Entry entry, float[] style, float[] formal)
    {
        bool soft = entry.Photo.Colors.Any(c => c is "粉色" or "白色" or "橙色");
        float score = Recognition.Similarity(entry.Vector!, style);
        return score >= (soft ? .345f : .39f)
            && score >= Recognition.Similarity(entry.Vector!, formal) + .012f;
    }

    private static string Compact(string text) =>
        Regex.Replace(text.Normalize(NormalizationForm.FormKC), @"\s+", "");

    private static bool ContainsAll(string text, IEnumerable<string> terms) =>
        terms.All(term => text.Contains(term, StringComparison.OrdinalIgnoreCase));
}
