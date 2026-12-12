using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using Microsoft.Data.Sqlite;

namespace TagSprig;

internal sealed record Entry(Photo Photo, long Stamp, long Size, string Text = "", float[]? Vector = null,
    bool Face = false, bool Analyzed = false, PhotoSource Source = PhotoSource.Unknown);

internal sealed class PhotoIndex
{
    internal readonly ConcurrentDictionary<string, Entry> Items = new(StringComparer.OrdinalIgnoreCase);
    internal volatile string Status = "正在查找照片";
    internal volatile int Done;
    internal volatile bool Finished;
    internal volatile bool Paused;
    internal volatile bool Enumerating = true;
    internal readonly Recognition Engine;
    internal readonly CancellationTokenSource Stop = new();
    private readonly string cacheDirectory;

    internal PhotoIndex(Recognition engine, string data)
    {
        Engine = engine;
        cacheDirectory = data;
    }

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

    internal async Task ScanAsync(string[] roots, bool samples = false,
        IReadOnlyDictionary<string, PhotoSource>? assignments = null,
        IReadOnlyDictionary<string, PhotoSource>? edits = null)
    {
        var token = Stop.Token;
        try
        {
            Directory.CreateDirectory(cacheDirectory);
            using var cache = new IndexCache(cacheDirectory);
            var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var visited = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var pending = new List<(Entry Item, int Priority)>();
            var home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            foreach (string root in roots.Distinct(StringComparer.OrdinalIgnoreCase))
            {
                if (string.IsNullOrWhiteSpace(root) || !Directory.Exists(root)) continue;
                if (!visited.Add(Path.TrimEndingDirectorySeparator(root))) continue;
                var assigned = assignments?.GetValueOrDefault(root) ?? PhotoSource.Unknown;
                bool priority = !root.Equals(home, StringComparison.OrdinalIgnoreCase)
                    && !Path.GetPathRoot(root)!.Equals(root, StringComparison.OrdinalIgnoreCase);
                foreach (var path in PhotoLibrary.EnumerateFiles(root, token, p => !visited.Contains(p)))
                {
                    token.ThrowIfCancellationRequested();
                    while (Paused) await Task.Delay(200, token);
                    if (!seen.Add(path) || Under(path, cacheDirectory)
                        || (!samples && Under(path, AppContext.BaseDirectory))) continue;
                    try
                    {
                        var info = new FileInfo(path);
                        var stamp = info.LastWriteTimeUtc.Ticks;
                        long size = info.Length;
                        if (size == 0) continue;
                        var source = edits?.GetValueOrDefault(path) ?? PhotoSource.Unknown;
                        if (source == PhotoSource.Unknown) source = assigned;
                        if (source == PhotoSource.Unknown) source = PhotoOrigins.Classify(path, size);
                        if (source == PhotoSource.Unknown) continue;
                        var cached = cache.Find(path, stamp, size, Engine.HasModel, Engine.HasOcr);
                        if (cached is not null)
                        {
                            Items[path] = cached with { Source = source };
                            Done++;
                        }
                        else
                        {
                            var entry = new Entry(new Photo(path, info.LastWriteTime, []), stamp, size, Source: source);
                            Items[path] = entry;
                            // Defer small application assets without excluding small photos.
                            int rank = size >= 50_000 ? (priority ? 0 : 1) : (priority ? 2 : 3);
                            pending.Add((entry, rank));
                        }
                    }
                    catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
                }
            }

            Enumerating = false;
            Status = "正在本机识别";
            foreach (var (entry, _) in pending.OrderBy(e => e.Priority).ThenByDescending(e => e.Item.Photo.Date))
            {
                token.ThrowIfCancellationRequested();
                while (Paused) await Task.Delay(200, token);
                string path = entry.Photo.Path;
                var photo = PhotoLibrary.Read(path, out var thumb);
                if (photo == null || thumb == null)
                {
                    Items.TryRemove(path, out _);
                    continue;
                }
                var result = entry with
                {
                    Photo = photo, Vector = Engine.EncodeImage(thumb),
                    Face = await Engine.HasFaceAsync(thumb),
                    Text = await Engine.ReadTextAsync(path), Analyzed = true
                };
                // A user can reclassify the photo while its first analysis is running.
                Items.AddOrUpdate(path, result, (_, current) => result with { Source = current.Source });
                cache.Store(result, Engine.HasOcr);
                Done++;
            }
            Status = "已完成本机索引";
        }
        catch (OperationCanceledException) when (token.IsCancellationRequested) { Status = "已停止"; }
        catch (Exception ex) { Status = "扫描中断 · " + ex.Message; }
        finally { Finished = true; }
    }
}

// Only derived data goes into this local cache. Enumeration is always the source
// of truth for visibility; a lost folder cannot reappear just from an index hit.
internal sealed class IndexCache : IDisposable
{
    private readonly SqliteConnection database;
    private readonly SqliteCommand lookup;
    static IndexCache() => SQLitePCL.raw.SetProvider(new SQLitePCL.SQLite3Provider_winsqlite3());

    internal IndexCache(string root)
    {
        database = new SqliteConnection(new SqliteConnectionStringBuilder {
            DataSource = Path.Combine(root, "index.sqlite"), Pooling = false, DefaultTimeout = 5
        }.ToString());
        database.Open();
        using var cmd = database.CreateCommand();
        cmd.CommandText = @"PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL;
            CREATE TABLE IF NOT EXISTS photos(
                path TEXT PRIMARY KEY, stamp INTEGER, size INTEGER, date INTEGER,
                colors TEXT, ocr TEXT, embedding BLOB, face INTEGER, hasOcr INTEGER)";
        cmd.ExecuteNonQuery();
        lookup = database.CreateCommand();
        lookup.CommandText = @"SELECT date,colors,ocr,embedding,face,hasOcr FROM photos
            WHERE path=$path AND stamp=$stamp AND size=$size";
        lookup.Parameters.Add("$path", SqliteType.Text);
        lookup.Parameters.Add("$stamp", SqliteType.Integer);
        lookup.Parameters.Add("$size", SqliteType.Integer);
        lookup.Prepare();
    }

    internal Entry? Find(string path, long stamp, long size, bool model, bool ocr)
    {
        lookup.Parameters[0].Value = path;
        lookup.Parameters[1].Value = stamp;
        lookup.Parameters[2].Value = size;
        using var r = lookup.ExecuteReader();
        if (!r.Read() || (model && r.IsDBNull(3)) || (ocr && !r.GetBoolean(5))) return null;
        var photo = new Photo(path, new DateTime(r.GetInt64(0), DateTimeKind.Local),
            r.GetString(1).Split(',', StringSplitOptions.RemoveEmptyEntries));
        float[]? vector = r.IsDBNull(3) ? null : MemoryMarshal.Cast<byte, float>((byte[])r[3]).ToArray();
        return new(photo, stamp, size, r.GetString(2), vector, r.GetBoolean(4), true);
    }

    internal void Store(Entry entry, bool ocr)
    {
        using var cmd = database.CreateCommand();
        cmd.CommandText = @"INSERT OR REPLACE INTO photos VALUES
            ($path,$stamp,$size,$date,$colors,$ocr,$embedding,$face,$hasOcr)";
        cmd.Parameters.AddWithValue("$path", entry.Photo.Path);
        cmd.Parameters.AddWithValue("$stamp", entry.Stamp);
        cmd.Parameters.AddWithValue("$size", entry.Size);
        cmd.Parameters.AddWithValue("$date", entry.Photo.Date.Ticks);
        cmd.Parameters.AddWithValue("$colors", string.Join(',', entry.Photo.Colors));
        cmd.Parameters.AddWithValue("$ocr", entry.Text);
        cmd.Parameters.AddWithValue("$embedding", entry.Vector == null ? DBNull.Value :
            MemoryMarshal.AsBytes(entry.Vector.AsSpan()).ToArray());
        cmd.Parameters.AddWithValue("$face", entry.Face);
        cmd.Parameters.AddWithValue("$hasOcr", ocr);
        cmd.ExecuteNonQuery();
    }

    public void Dispose()
    {
        lookup.Dispose();
        database.Dispose();
    }
}
