using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;

namespace TagSprig;

internal sealed record PhotoFilter(int Days, string Format, int Shape, int Size,
    string DirectoryText, Subject Content, string Words)
{
    internal const int Batch = 200;
    internal bool Analyze => Content != Subject.Any || Words.Length != 0;
    internal bool Empty => !Analyze && Days == 0 && Format == "" && Shape == 0 && Size == 0 && DirectoryText == "";

    internal bool Includes(Photo photo, DateTime today) =>
        (Days == 0 || (photo.Date.Date >= today.AddDays(1 - Days) && photo.Date.Date <= today)) &&
        (Format == "" || photo.Kind == Format) &&
        (DirectoryText == "" || (Path.GetDirectoryName(photo.Path) ?? "")
            .Contains(DirectoryText,StringComparison.OrdinalIgnoreCase));

    internal bool SizeMatches(long bytes) => SizeMatches(Size,bytes);
    internal static bool SizeMatches(int size, long bytes) => size switch
    {
        1 => bytes < 1048576, 2 => bytes is >= 1048576 and < 5242880, 3 => bytes >= 5242880, _ => true
    };

    internal bool ShapeMatches(int w, int h) => ShapeMatches(Shape,w,h);
    internal static bool ShapeMatches(int shape, int w, int h) => shape switch
    {
        1 => w > h, 2 => w < h, 3 => w == h, _ => true
    };

    internal async Task<(List<string> results, int skipped)> MatchBatch(IReadOnlyList<string> paths,
        IProgress<int> progress, CancellationToken token)
    {
        using var vision = new PhotoVision();
        if (paths.Count != 0 && Analyze) await vision.Prepare(Content,Words);
        var results = new List<string>();
        int skipped = 0;
        for (int i = 0; i < paths.Count; ++i)
        {
            token.ThrowIfCancellationRequested();
            if (i % 10 == 0) progress.Report(i);
            string path = paths[i];
            try
            {
                if (Size != 0 && !SizeMatches(new FileInfo(path).Length)) continue;
                if (Shape != 0 || Analyze)
                {
                    var preview = PhotoLibrary.LoadPreview(path,Words.Length != 0 ? 1600 : Analyze ? 640 : 256);
                    if (!ShapeMatches(preview.PixelWidth,preview.PixelHeight)) continue;
                    if (Analyze && !await vision.Matches(preview, Content, Words)) continue;
                }
                results.Add(path);
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException or NotSupportedException
                or FormatException or ArgumentException or System.Runtime.InteropServices.COMException
                or InvalidOperationException or OverflowException) { skipped++; }
        }
        token.ThrowIfCancellationRequested();
        return (results,skipped);
    }
}
