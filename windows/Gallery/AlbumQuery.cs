using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;

namespace TagSprig;

// A query is a snapshot for one album refresh. Narrow with file data first,
// then optional image headers. Never run a vision engine from Evaluate().
internal sealed class AlbumQuery
{
    private readonly SmartAlbum album;
    private readonly HashSet<string> excluded;
    private readonly Dictionary<string, AlbumResult> results;
    private readonly (AlbumRule Rule, string[] Terms)[] conditions;
    private readonly bool exclusionsOnly;

    internal static string[] Split(string value) =>
        value.Split([',','，','、','|','｜',';','；'], StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);

    internal AlbumQuery(SmartAlbum album)
    {
        this.album = album;
        excluded = new(album.Excluded, StringComparer.OrdinalIgnoreCase);
        results = new(album.Results, StringComparer.OrdinalIgnoreCase);
        exclusionsOnly = album.Rules.All(r => r.Exclude);
        conditions = album.Rules.OrderBy(r => r.Field switch {
                AlbumField.Text or AlbumField.Subject => 2, AlbumField.Taken or AlbumField.Shape => 1, _ => 0
            }).Select(r => (r, Split(r.Value))).ToArray();
    }

    private sealed record Content(string Words, bool Face, Subject Category);

    internal bool? Evaluate(Entry file) => Evaluate(file, null);

    private bool? Evaluate(Entry file, Content? content)
    {
        var photo = file.Photo;
        if (conditions.Length == 0 || excluded.Contains(photo.Path)) return false;
        if (content == null && results.TryGetValue(photo.Path, out var prior) &&
            prior.Modified == photo.Date.Ticks && prior.Bytes == file.Bytes && prior.Source == file.Source.ToString())
            return prior.Match;

        bool accepted = exclusionsOnly, pending = false, pendingExclusion = false;
        (DateOnly Day, int Width, int Height)? header = null;
        foreach (var (rule, words) in conditions)
        {
            if (!rule.Exclude && accepted && album.Any) continue;
            if (rule.Field is AlbumField.Shape or AlbumField.Taken)
                header ??= PhotoLibrary.Inspect(photo);
            bool? match = rule.Field switch
            {
                AlbumField.Name => Contains(photo.Name, words),
                AlbumField.Folder => Contains(Path.GetDirectoryName(photo.Path) ?? "", words),
                AlbumField.Format => words.Any(w => Photo.NormalizeKind(w) == photo.Kind),
                AlbumField.Source => file.Source.ToString() == rule.Value,
                AlbumField.Size => PhotoFilter.SizeMatches(int.Parse(rule.Value, CultureInfo.InvariantCulture), file.Bytes),
                AlbumField.Shape => PhotoFilter.ShapeMatches(int.Parse(rule.Value, CultureInfo.InvariantCulture),
                    header!.Value.Width, header.Value.Height),
                AlbumField.Taken => header!.Value.Day >= ParseDate(rule.Value) && header.Value.Day <= ParseDate(rule.Until),
                AlbumField.Text => content == null ? null :
                    words.Any(w => content.Words.Contains(PhotoVision.Normalize(w), StringComparison.Ordinal)),
                AlbumField.Subject => content == null ? null : rule.Value == nameof(Subject.Portrait) ?
                    content.Face : rule.Value == content.Category.ToString(),
                _ => false
            };
            if (rule.Exclude)
            {
                if (match == true) return false;
                pendingExclusion |= !match.HasValue;
            }
            else if (!match.HasValue) pending = true;
            else if (match.Value) accepted = true;
            else if (!album.Any) return false;
        }
        if (!accepted && !pending) return false;
        if (pendingExclusion || (pending && !(accepted && album.Any))) return null;
        return accepted;
    }

    private static DateOnly ParseDate(string date) =>
        DateOnly.ParseExact(date, "yyyy-MM-dd", CultureInfo.InvariantCulture);

    private static bool Contains(string text, string[] words) =>
        words.Any(word => text.Contains(word, StringComparison.OrdinalIgnoreCase));

    // Explicit operation only. One decode and at most one call per engine per image.
    internal async Task<(SmartAlbum Updated, int Skipped)> Analyze(IReadOnlyList<Entry> files,
        IProgress<int> progress, CancellationToken token)
    {
        var updates = new Dictionary<string,AlbumResult>(results, StringComparer.OrdinalIgnoreCase);
        var subjects = conditions.Where(c => c.Rule.Field == AlbumField.Subject)
            .Select(c => Enum.Parse<Subject>(c.Rule.Value)).Distinct().ToArray();
        bool faces = subjects.Contains(Subject.Portrait), classify = subjects.Any(s => s != Subject.Portrait);
        string words = string.Join(" ", conditions.Where(c => c.Rule.Field == AlbumField.Text).Select(c => c.Rule.Value));
        using var engine = new PhotoVision();
        token.ThrowIfCancellationRequested();
        await engine.Prepare(Subject.Any, words);
        foreach (var subject in subjects) await engine.Prepare(subject, "");
        int skipped = 0;
        for (int i = 0; i < Math.Min(files.Count, PhotoFilter.Batch); i++)
        {
            token.ThrowIfCancellationRequested();
            var file = files[i];
            try
            {
                var image = PhotoLibrary.LoadPreview(file.Photo.Path, words.Length > 0 ? 1600 : 640);
                var text = words.Length > 0 ? await engine.ReadText(image) : "";
                var face = faces && await engine.HasFace(image);
                var category = classify ? engine.Classify(image) : Subject.Any;
                bool match = Evaluate(file, new Content(text,face,category)) == true;
                updates[file.Photo.Path] = new(file.Photo.Date.Ticks,file.Bytes,file.Source.ToString(),match);
            }
            catch (Exception e) when (PhotoLibrary.Unreadable(e)) { skipped++; }
            progress.Report(i + 1);
        }
        token.ThrowIfCancellationRequested();
        return (album with { Results = updates }, skipped);
    }
}
