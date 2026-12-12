using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text.Json;
using System.Threading.Tasks;

namespace TagSprig;

internal sealed record Filter(string Query = "", string Date = "", string Type = "", string Color = "",
    string Scope = "", string Location = "")
{
    public string Full => string.Join(" ", new[] { Date, Type, Color, Query }.Where(s => s.Length > 0));
}

internal sealed record Recycled(string Original, string Backup, DateTime Removed);
internal sealed class LibraryState
{
    public int Theme { get; set; }
    public bool AllDrives { get; set; } = true;
    public List<string> Folders { get; set; } = [];
    public Dictionary<string, string> FolderTypes { get; set; } = [];
    public Dictionary<string, string> SourceEdits { get; set; } = [];
    public Dictionary<string, string> Tags { get; set; } = [];
    public Dictionary<string, Filter> Groups { get; set; } = [];
    public List<string> Recent { get; set; } = [];
    public List<Recycled> Trash { get; set; } = [];
    public string Reference { get; set; } = "";
    public List<string> Queue { get; set; } = [];
    public string Editor { get; set; } = "";

    internal static readonly string Data = Path.Combine(Environment.GetFolderPath(
        Environment.SpecialFolder.LocalApplicationData), "TagSprig", "Windows");
    internal static readonly string Samples = Path.Combine(AppContext.BaseDirectory, "Samples");
    private static readonly string StatePath = Path.Combine(Data, "library.json");

    internal static LibraryState Load() =>
        File.Exists(StatePath) ? JsonSerializer.Deserialize<LibraryState>(File.ReadAllText(StatePath))
            ?? throw new InvalidDataException("无法读取相册设置。") : new();

    internal void Save()
    {
        Directory.CreateDirectory(Data);
        string temp = StatePath + ".tmp";
        File.WriteAllText(temp, JsonSerializer.Serialize(this));
        File.Move(temp, StatePath, true);
    }

    internal void Record(string path)
    {
        Recent.RemoveAll(p => string.Equals(p, path, StringComparison.OrdinalIgnoreCase));
        Recent.Insert(0, path);
        if (Recent.Count > 100) Recent.RemoveRange(100, Recent.Count - 100);
    }

    // Connected folders are read-only. A private recovery copy also survives
    // an external edit or disappearance of the source after the app hides it.
    internal async Task RecycleAsync(string path, string dataRoot)
    {
        if (Trash.Any(t => string.Equals(t.Original, path, StringComparison.OrdinalIgnoreCase))) return;
        string dir = Directory.CreateDirectory(Path.Combine(dataRoot, "Recovery")).FullName;
        string backup = Path.Combine(dir, Guid.NewGuid().ToString("N") + Path.GetExtension(path));
        await Task.Run(() =>
        {
            File.Copy(path, backup);
            // An original may be read-only. The private backup must be removable after a successful restore.
            File.SetAttributes(backup, File.GetAttributes(backup) & ~FileAttributes.ReadOnly);
        });
        Trash.Insert(0, new(path, backup, DateTime.Now));
        Recent.RemoveAll(p => string.Equals(p, path, StringComparison.OrdinalIgnoreCase));
    }

    internal Task<string> RestoreAsync(Recycled item) => RestoreAsync(item, Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Pictures", "TagSprig"));

    internal async Task<string> RestoreAsync(Recycled item, string recoveryFolder)
    {
        var path = await Task.Run(() =>
        {
            using var backup = File.OpenRead(item.Backup);
            try
            {
                if (!File.Exists(item.Original))
                {
                    File.Copy(item.Backup, item.Original, overwrite: false);
                    return item.Original;
                }
                using var current = File.OpenRead(item.Original);
                if (current.Length == backup.Length &&
                    SHA256.HashData(current).AsSpan().SequenceEqual(SHA256.HashData(backup)))
                    return item.Original;
            }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException)
            {
                // A disconnected drive, locked image or concurrent edit must not consume the backup.
            }

            if (!Path.IsPathFullyQualified(recoveryFolder)) throw new IOException("无法定位还原文件夹。");
            Directory.CreateDirectory(recoveryFolder);
            string destination = Path.Combine(recoveryFolder, Path.GetFileName(item.Original));
            for (int number = 1; Path.Exists(destination); number++)
            {
                string name = Path.GetFileNameWithoutExtension(item.Original);
                if (name.Length > 200) name = "TagSprig";
                string suffix = number == 1 ? "还原" : $"还原 {number}";
                destination = Path.Combine(recoveryFolder, $"{name} ({suffix}){Path.GetExtension(item.Original)}");
            }
            File.Copy(item.Backup, destination, overwrite: false);
            return destination;
        });
        // The caller saves the new state before allowing DiscardCopy to delete the backup.
        Trash.Remove(item);
        return path;
    }

    internal static void DiscardCopy(Recycled item) => DiscardCopy(item, Data);

    internal static void DiscardCopy(Recycled item, string dataRoot)
    {
        string root = Path.GetFullPath(Path.Combine(dataRoot, "Recovery"));
        if (string.Equals(Path.GetDirectoryName(Path.GetFullPath(item.Backup)), root, StringComparison.OrdinalIgnoreCase)
            && Guid.TryParseExact(Path.GetFileNameWithoutExtension(item.Backup), "N", out _))
            File.Delete(item.Backup);
    }
}
