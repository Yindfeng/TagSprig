using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;

namespace TagSprig;

internal sealed record Entry(Photo Photo, PhotoSource Source, long Bytes);

internal sealed class PhotoIndex
{
    internal readonly ConcurrentDictionary<string, Entry> Items = new(StringComparer.OrdinalIgnoreCase);
    internal volatile string Status = "正在查找照片";
    internal volatile bool Finished;
    internal volatile bool Paused = false;
    internal readonly CancellationTokenSource Stop = new();
    private readonly string cacheDirectory;

    internal PhotoIndex(string data) => cacheDirectory = data;

    internal static IEnumerable<string> Drives() => DriveInfo.GetDrives()
        .Where(d => d.DriveType == DriveType.Fixed && d.IsReady).Select(d => d.Name);

    internal static IEnumerable<(string Label, string Path)> PersonalFolders()
    {
        yield return ("图片", Environment.GetFolderPath(Environment.SpecialFolder.MyPictures));
        yield return ("桌面", Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory));
        yield return ("下载", Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads"));
        yield return ("文档", Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments));
    }

    internal static IEnumerable<string> Roots(LibraryState state)
    {
        foreach (var path in state.Folders.OrderByDescending(p => p.Length)) yield return path;
        if (!state.AllDrives) yield break;
        // Show typical photo locations before walking the rest of the disks.
        var home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        foreach (var (_, path) in PersonalFolders()) yield return path;
        foreach (var path in PhotoOrigins.ExtraCaptureRoots()) yield return path;
        yield return home;
        foreach (string drive in Drives()) yield return drive;
    }

    internal static bool Under(string path, string folder) => path.StartsWith(
        Path.TrimEndingDirectorySeparator(folder).TrimEnd('\\') + "\\", StringComparison.OrdinalIgnoreCase);

    internal async Task ScanAsync(string[] roots,
        IReadOnlyDictionary<string, PhotoSource>? assignments = null,
        IReadOnlyDictionary<string, PhotoSource>? edits = null)
    {
        var token = Stop.Token;
        try
        {
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var visited = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            foreach (string root in roots.Distinct(StringComparer.OrdinalIgnoreCase))
            {
                if (string.IsNullOrWhiteSpace(root) || !Directory.Exists(root)) continue;
                if (!visited.Add(Path.TrimEndingDirectorySeparator(root))) continue;
                var assigned = assignments?.GetValueOrDefault(root) ?? PhotoSource.Unknown;
                foreach (var path in PhotoLibrary.EnumerateFiles(root, token, p => !visited.Contains(p)))
                {
                    token.ThrowIfCancellationRequested();
                    while (Paused) await Task.Delay(200, token);
                    if (!seen.Add(path) || Under(path, cacheDirectory)
                        || Under(path, AppContext.BaseDirectory)) continue;
                    try
                    {
                        var info = new FileInfo(path);
                        long size = info.Length;
                        if (size == 0) continue;
                        var source = edits?.GetValueOrDefault(path) ?? PhotoSource.Unknown;
                        if (source == PhotoSource.Unknown && assigned != PhotoSource.Folder) source = assigned;
                        if (source == PhotoSource.Unknown) source = PhotoOrigins.Classify(path, size);
                        // A manually connected folder admits ordinary photos too. Use the name/path
                        // classifier first; user overrides and historical assignments still take priority.
                        if (source == PhotoSource.Unknown && assigned == PhotoSource.Folder) source = assigned;
                        if (source == PhotoSource.Unknown) continue;
                        // Only enumerate file metadata. Thumbnails are decoded by visible gallery tiles.
                        Items[path] = new Entry(new Photo(path, info.LastWriteTime), source, size);
                    }
                    catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
                }
            }

            Status = $"共 {Items.Count:N0} 张照片";
        }
        catch (OperationCanceledException) when (token.IsCancellationRequested) { Status = "已停止"; }
        catch (Exception ex) { Status = "扫描中断 · " + ex.Message; }
        finally { Finished = true; }
    }
}
