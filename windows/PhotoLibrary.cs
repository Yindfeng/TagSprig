using System;
using System.Buffers;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.IO.Enumeration;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace TagSprig;

internal sealed record Photo(string Path, DateTime Date, string[] Colors)
{
    public string Name => System.IO.Path.GetFileName(Path);
    public string Kind => NormalizeKind(System.IO.Path.GetExtension(Path));
    internal static string NormalizeKind(string extension) => extension.TrimStart('.').ToUpperInvariant() switch
    {
        "JPEG" or "JFIF" or "JPE" => "JPG",
        "TIF" => "TIFF",
        var kind => kind
    };
}

internal static class PhotoLibrary
{
    private static readonly HashSet<string> Extensions = new(StringComparer.OrdinalIgnoreCase)
    {
        ".jpg", ".jpeg", ".jfif", ".jpe", ".png", ".bmp", ".gif", ".tif", ".tiff", ".webp", ".heic", ".heif", ".avif",
        ".cr2", ".cr3", ".nef", ".arw", ".dng"
    };

    private static readonly HashSet<string> SkippedFolders = new(StringComparer.OrdinalIgnoreCase)
    {
        "Windows", "Windows.old", "Program Files", "Program Files (x86)", "ProgramData",
        "AppData", "WindowsApps", "WpSystem", "System Volume Information", "$Recycle.Bin",
        "Recovery", "PerfLogs", "Cache", "Code Cache", "Temp", "node_modules", "Gradle",
        "NuGet", "SDK", "obj", "build", "textures", "assets", "thumbnails", "librarycache"
    };

    public static bool IsPhoto(string path) => Extensions.Contains(Path.GetExtension(path));

    // Filter during traversal, before allocating paths or descending into folders.
    // RECALL_ON_OPEN and RECALL_ON_DATA_ACCESS mark files backed by cloud storage.
    public static IEnumerable<string> EnumerateFiles(string folder, CancellationToken token,
        Func<string, bool>? descend = null)
    {
        token.ThrowIfCancellationRequested();
        string root = Path.TrimEndingDirectorySeparator(Path.GetFullPath(folder));
        bool wholeDrive = Path.GetPathRoot(root) == root;
        string users = Path.Combine(root, "Users");
        string profile = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        string? profiles = Path.GetDirectoryName(profile);
        const FileAttributes skip = FileAttributes.Hidden | FileAttributes.System | FileAttributes.ReparsePoint |
            FileAttributes.Offline | (FileAttributes)0x40000 | (FileAttributes)0x400000;
        return new FileSystemEnumerable<string>(root, static (ref FileSystemEntry file) => file.ToFullPath(),
            new EnumerationOptions { RecurseSubdirectories = true, IgnoreInaccessible = true, AttributesToSkip = skip })
        {
            ShouldRecursePredicate = (ref FileSystemEntry item) =>
            {
                if (item.FileName.StartsWith(".") ||
                    SkippedFolders.GetAlternateLookup<ReadOnlySpan<char>>().Contains(item.FileName)) return false;
                // Do not index other local accounts when scanning entire drives.
                // Browsing a folder explicitly selected by the user is independent.
                if (wholeDrive && (item.Directory.Equals(users, StringComparison.OrdinalIgnoreCase) ||
                    item.Directory.Equals(profiles, StringComparison.OrdinalIgnoreCase)) &&
                    !item.FileName.Equals("Public", StringComparison.OrdinalIgnoreCase) &&
                    !item.ToFullPath().Equals(profile, StringComparison.OrdinalIgnoreCase)) return false;
                return descend == null || descend(item.ToFullPath());
            },
            ShouldIncludePredicate = (ref FileSystemEntry item) =>
            {
                token.ThrowIfCancellationRequested();
                return !item.IsDirectory &&
                    Extensions.GetAlternateLookup<ReadOnlySpan<char>>().Contains(Path.GetExtension(item.FileName));
            }
        };
    }

    public static Photo? Read(string path, out BitmapSource? thumbnail)
    {
        try
        {
            thumbnail = Decode(path, 360, out var taken);
            return new Photo(path, taken ?? File.GetLastWriteTime(path), Measure(thumbnail));
        }
        catch (Exception error) when (Unreadable(error))
        {
            thumbnail = null;
            return null;
        }
    }

    private static bool Unreadable(Exception error) => error is
        IOException or UnauthorizedAccessException or NotSupportedException or FormatException or
        ArgumentException or InvalidOperationException or COMException or OverflowException;

    public static BitmapSource LoadPreview(string path, int maxWidth = 1600) =>
        Decode(path, maxWidth, out _);

    private static BitmapSource Decode(string path, int maxEdge, out DateTime? taken)
    {
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(maxEdge);
        using var file = new FileStream(path, FileMode.Open, FileAccess.Read,
            FileShare.ReadWrite | FileShare.Delete);
        var frame = BitmapDecoder.Create(file, BitmapCreateOptions.DelayCreation, BitmapCacheOption.None).Frames[0];
        taken = null;
        ushort orientation = 1;
        try
        {
            if (frame.Metadata is BitmapMetadata metadata)
            {
                var key = metadata.Format == "tiff" ? "/ifd/{ushort=274}" : "/app1/ifd/{ushort=274}";
                if (metadata.GetQuery(key) is ushort value) orientation = value;
                if (DateTime.TryParse(metadata.DateTaken, CultureInfo.InvariantCulture,
                    DateTimeStyles.AssumeLocal, out var date)) taken = date;
            }
        }
        catch (Exception error) when (Unreadable(error)) { /* Optional metadata. */ }

        int width = frame.PixelWidth, height = frame.PixelHeight;
        file.Position = 0;
        var bitmap = new BitmapImage();
        bitmap.BeginInit();
        bitmap.CacheOption = BitmapCacheOption.OnLoad;
        bitmap.StreamSource = file;
        // WPF truncates a computed short edge to zero on very narrow panoramas.
        double scale = Math.Min(1, (double)maxEdge / Math.Max(width, height));
        bitmap.DecodePixelWidth = Math.Max(1, (int)Math.Round(width * scale));
        bitmap.DecodePixelHeight = Math.Max(1, (int)Math.Round(height * scale));
        bitmap.EndInit();
        bitmap.Freeze();
        if (orientation is < 2 or > 8) return bitmap;

        // EXIF 5 and 7 are reflections in the two diagonals.
        Matrix transform = orientation switch
        {
            2 => new(-1, 0, 0, 1, 0, 0),
            3 => new(-1, 0, 0, -1, 0, 0),
            4 => new(1, 0, 0, -1, 0, 0),
            5 => new(0, 1, 1, 0, 0, 0),
            6 => new(0, 1, -1, 0, 0, 0),
            7 => new(0, -1, -1, 0, 0, 0),
            _ => new(0, -1, 1, 0, 0, 0)
        };
        var rotated = new TransformedBitmap(bitmap, new MatrixTransform(transform));
        rotated.Freeze();
        return rotated;
    }

    // Use the Android Palette's hue bins and 16% area threshold.
    private static string[] Measure(BitmapSource image)
    {
        var sample = new FormatConvertedBitmap(image, PixelFormats.Bgra32, null, 0);
        int width = sample.PixelWidth, height = sample.PixelHeight;
        var pixels = ArrayPool<byte>.Shared.Rent(width * height * 4);
        try
        {
            sample.CopyPixels(pixels, width * 4, 0);
            return Histogram(pixels, width, height);
        }
        finally { ArrayPool<byte>.Shared.Return(pixels); }
    }

    private static string[] Histogram(byte[] pixels, int width, int height)
    {
        var counts = new Dictionary<string, int>();
        int total = 0, neutral = 0;
        double low = 1, high = 0;
        for (int y = 0; y < height; y += Math.Max(1, height / 64))
        for (int x = 0; x < width; x += Math.Max(1, width / 64))
        {
            int i = (y * width + x) * 4;
            if (pixels[i + 3] < 128) continue;
            double r = pixels[i + 2] / 255d, g = pixels[i + 1] / 255d, b = pixels[i] / 255d;
            double v = Math.Max(r, Math.Max(g, b)), delta = v - Math.Min(r, Math.Min(g, b));
            double s = v == 0 ? 0 : delta / v;
            double h = delta == 0 ? 0 : v == r ? (g - b) / delta :
                v == g ? 2 + (b - r) / delta : 4 + (r - g) / delta;
            h = (h * 60 + 360) % 360;
            string color = v < .18 ? "黑色" :
                s < .09 ? (v > .86 ? "白色" : "灰色") :
                h is >= 315 and < 355 && v > .48 && s < .65 ? "粉色" :
                (h >= 310 || h < 12) && v > .72 && (s < .6 || h is >= 310 and < 350) ? "粉色" :
                h < 15 || h >= 345 ? "红色" :
                h < 48 && v < .69 ? "棕色" :
                h < 43 ? "橙色" : h < 70 ? "黄色" : h < 165 ? "绿色" :
                h < 196 ? "青色" : h < 258 ? "蓝色" : "紫色";
            counts[color] = counts.GetValueOrDefault(color) + 1;
            total++;
            if (delta < .045) neutral++;
            low = Math.Min(low, v);
            high = Math.Max(high, v);
        }
        var colors = counts.Where(pair => pair.Value >= .16 * total)
            .OrderByDescending(pair => pair.Value).Select(pair => pair.Key).ToList();
        if (neutral >= .96 * total && high - low >= .15) colors.Add("黑白");
        return colors.ToArray();
    }

    [ThreadStatic] private static Search? lastSearch;

    private static Search Parse(string query)
    {
        var today = DateTime.Today;
        if (lastSearch?.Query != query || lastSearch.Today != today)
            lastSearch = new Search(query, today);
        return lastSearch;
    }

    public static string Subject(string query) => Parse(query).Subject;

    public static bool MatchesFilters(Photo photo, string query) =>
        string.IsNullOrWhiteSpace(query) || Parse(query).AcceptsFilters(photo);

    public static bool Matches(Photo photo, string query, string tags) =>
        string.IsNullOrWhiteSpace(query) || Parse(query).Accepts(photo, tags);

    private sealed class Search
    {
        private static readonly Regex DateTerm = new(
            @"(?<!\d)(?<year>[0-9]{4})[-年](?<month>[0-9]{1,2})(?:[-月](?<day>[0-9]{1,2})日?|月?)(?!\d)" +
            @"|(?:最近|过去|近|这)\s*(?<count>[0-9]{1,4}|[一二两三四五六七八九]?十[一二三四五六七八九]?|[一二两三四五六七八九])\s*个?(?<unit>星期|周|天)(?:以内|内)?" +
            @"|今天|昨天|这个月|本月|上个月|上月|这周|本周|上周");
        private static readonly Regex ColorTerm = new(@"黑白|(?:粉红|[红橙橘黄绿青蓝紫粉棕黑白灰])色系?");
        public string Query { get; }
        public DateTime Today { get; }
        public string Subject { get; }
        private readonly List<string> colors = [];
        private readonly List<string> terms = [];
        private readonly List<string> kinds = [];
        private readonly string filename = "";
        private readonly string? ocr;
        private bool screenshots, others;
        private DateTime start = DateTime.MinValue, end = DateTime.MaxValue;

        public Search(string query, DateTime today)
        {
            Query = query;
            Today = today;
            string text = query.Normalize(NormalizationForm.FormKC).Trim();
            var literal = Regex.Match(text, @"(文件名|文字)\s*:");
            if (literal.Success)
            {
                var value = Compact(text[(literal.Index + literal.Length)..]);
                if (literal.Groups[1].Value == "文件名") filename = value;
                else ocr = value;
                text = text[..literal.Index];
            }
            text = Regex.Replace(text, @"^(?:麻烦|请问|请)?(?:帮我|给我|我想要?)?(?:找一找|找找|找出|看看|搜搜|筛选|找|看|搜)(?:一下|一些|几张)?", "");
            text = DateTerm.Replace(text, match =>
            {
                try { AddDate(match); }
                catch (ArgumentOutOfRangeException) { start = DateTime.MaxValue; }
                return " ";
            });
            text = ColorTerm.Replace(text, match =>
            {
                colors.Add(match.Value.TrimEnd('系').Replace("粉红", "粉").Replace('橘', '橙'));
                return " ";
            });
            // The caller checks whether OCR returned text for 有文字 and 含文字.
            text = Regex.Replace(text, @"(?:屏幕)?截图|截屏|其他图片|有文字|含文字", match =>
            {
                if (match.Value == "其他图片") others = true;
                else if (match.Value is not ("有文字" or "含文字")) screenshots = true;
                return " ";
            });
            foreach (var word in Regex.Split(text, @"[\s,，。!?、]+"))
            {
                var term = Regex.Replace(word, @"^(?:拍摄的|拍的|的)|(?:的?(?:照片|相片|图片))$", "");
                if (term.Length == 0) continue;
                if (Extensions.Contains("." + term.TrimStart('.'))) kinds.Add(Photo.NormalizeKind(term));
                else terms.Add(term);
            }
            Subject = literal.Success ? "" : string.Join(" ", terms);
        }

        private static string Compact(string text) => Regex.Replace(text, @"\s+", "");

        public bool AcceptsFilters(Photo photo)
        {
            if (photo.Date < start || photo.Date >= end) return false;
            if ((screenshots || others) && (screenshots == others || PhotoOrigins.IsScreenshot(photo.Path) != screenshots))
                return false;
            foreach (string color in colors)
                if (!photo.Colors.Contains(color)) return false;
            foreach (var kind in kinds)
                if (kind != photo.Kind) return false;
            return filename.Length == 0 || Compact(photo.Name.Normalize(NormalizationForm.FormKC))
                .Contains(filename, StringComparison.OrdinalIgnoreCase);
        }

        public bool Accepts(Photo photo, string tags)
        {
            if (!AcceptsFilters(photo)) return false;
            if (ocr != null && (string.IsNullOrWhiteSpace(tags) || !Compact(tags.Normalize(NormalizationForm.FormKC))
                .Contains(ocr, StringComparison.OrdinalIgnoreCase))) return false;
            if (terms.Count == 0) return true;
            string name = photo.Name.Normalize(NormalizationForm.FormKC);
            foreach (var term in terms)
            {
                if (!name.Contains(term, StringComparison.OrdinalIgnoreCase) &&
                    !tags.Contains(term, StringComparison.OrdinalIgnoreCase)) return false;
            }
            return true;
        }

        private void AddDate(Match match)
        {
            DateTime first, limit;
            if (match.Groups["year"].Success)
            {
                bool hasDay = match.Groups["day"].Success;
                first = new DateTime(int.Parse(match.Groups["year"].Value), int.Parse(match.Groups["month"].Value),
                    hasDay ? int.Parse(match.Groups["day"].Value) : 1);
                limit = hasDay ? first.AddDays(1) : first.AddMonths(1);
            }
            else if (match.Groups["count"].Success)
            {
                var count = match.Groups["count"].Value.Replace('两', '二');
                if (!int.TryParse(count, out int n))
                {
                    const string digits = "零一二三四五六七八九";
                    int ten = count.IndexOf('十');
                    n = ten < 0 ? digits.IndexOf(count[0]) :
                        (ten == 0 ? 1 : digits.IndexOf(count[0])) * 10 + (count.EndsWith('十') ? 0 : digits.IndexOf(count[^1]));
                }
                limit = Today.AddDays(1);
                first = limit.AddDays(-n * (match.Groups["unit"].Value == "天" ? 1 : 7));
            }
            else if (match.Value.EndsWith('月'))
            {
                first = Today.AddDays(1 - Today.Day).AddMonths(match.Value.StartsWith('上') ? -1 : 0);
                limit = first.AddMonths(1);
            }
            else if (match.Value.EndsWith('周'))
            {
                first = Today.AddDays(-((int)Today.DayOfWeek + 6) % 7 - (match.Value == "上周" ? 7 : 0));
                limit = first.AddDays(7);
            }
            else
            {
                first = match.Value == "今天" ? Today : Today.AddDays(-1);
                limit = first.AddDays(1);
            }
            if (first > start) start = first;
            if (limit < end) end = limit;
        }
    }
}
