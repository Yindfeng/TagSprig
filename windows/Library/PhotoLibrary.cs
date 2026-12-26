using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Enumeration;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace TagSprig;

internal sealed record Photo(string Path, DateTime Date)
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

    internal static bool Unreadable(Exception error) => error is
        IOException or UnauthorizedAccessException or NotSupportedException or FormatException or
        ArgumentException or InvalidOperationException or COMException or OverflowException;

    // Read WIC headers only for user-selected date/shape conditions. Some formats have
    // no EXIF timestamp. In that case use the same local file date as the photo wall.
    internal static (DateOnly Day, int Width, int Height) Inspect(Photo photo)
    {
        using var file = new FileStream(photo.Path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
        var frame = BitmapDecoder.Create(file, BitmapCreateOptions.DelayCreation, BitmapCacheOption.None).Frames[0];
        int width = frame.PixelWidth, height = frame.PixelHeight;
        DateTime date = photo.Date;
        try
        {
            if (frame.Metadata is BitmapMetadata metadata)
            {
                string key = metadata.Format == "tiff" ? "/ifd/{ushort=274}" : "/app1/ifd/{ushort=274}";
                if (metadata.GetQuery(key) is ushort orientation and >= 5 and <= 8) (width,height) = (height,width);
                if (DateTime.TryParse(metadata.DateTaken, out var taken)) date = taken;
            }
        }
        catch (Exception e) when (Unreadable(e)) { }
        return (DateOnly.FromDateTime(date), width, height);
    }

    public static BitmapSource LoadPreview(string path, int maxEdge = 1600)
    {
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(maxEdge);
        using var file = new FileStream(path, FileMode.Open, FileAccess.Read,
            FileShare.ReadWrite | FileShare.Delete);
        var frame = BitmapDecoder.Create(file, BitmapCreateOptions.DelayCreation, BitmapCacheOption.None).Frames[0];
        ushort orientation = 1;
        try
        {
            if (frame.Metadata is BitmapMetadata metadata)
            {
                var key = metadata.Format == "tiff" ? "/ifd/{ushort=274}" : "/app1/ifd/{ushort=274}";
                if (metadata.GetQuery(key) is ushort value) orientation = value;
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
}
