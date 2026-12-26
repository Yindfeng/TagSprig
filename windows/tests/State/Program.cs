using System;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text.Json;
using TagSprig;

static void Check(bool condition, string message)
{
    if (!condition) throw new InvalidOperationException(message);
    Console.WriteLine("PASS " + message);
}

static string Hash(string path) => Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(path)));

var legacy = JsonSerializer.Deserialize<LibraryState>("{}")!;
Check(!legacy.ReceivePhone && legacy.Inbox.Length == 0, "legacy installs do not enable the receiver");
var previous = JsonSerializer.Deserialize<LibraryState>("""{"MotionMode":2,"Theme":3,"Queue":["a.jpg"],"ReceivePhone":true,"Inbox":"test"}""")!;
Check(previous.DarkMode == null && previous.ReceivePhone && previous.Inbox == "test", "legacy settings keep phone pairing");
var state = new LibraryState { ReceivePhone = true, Inbox = @"C:\Inbox", PhotoDensity = 4, DarkMode = true };
for (int i = 0; i < 103; i++) state.Record($"img{i}.jpg");
state.Record("IMG50.JPG");
Check(state.Recent.Count == 100 && state.Recent[0] == "IMG50.JPG" &&
      state.Recent[^1] == "img3.jpg" && !state.Recent.Contains("img50.jpg"),
      "100 most recent distinct paths, newest first");
var loaded = JsonSerializer.Deserialize<LibraryState>(JsonSerializer.Serialize(state))!;
Check(loaded.ReceivePhone && state.Inbox == loaded.Inbox, "receiver settings round trip");
Check(loaded.PhotoDensity == 4 && legacy.PhotoDensity == 1, "grid density round trip and legacy default");
Check(loaded.DarkMode == true && loaded.Recent.SequenceEqual(state.Recent), "appearance and history round trip");

var temp = Directory.CreateTempSubdirectory("TagSprigState-");
try
{
    var root = temp.FullName;
    var fresh = LibraryState.Load(root);
    Check(!fresh.AllDrives && fresh.Folders.Count == 0, "new libraries wait for a source");
    var settings = Path.Combine(root, "library.json");
    File.WriteAllText(settings, """{"DarkMode":true,"AllDrives":false,"Folders":["old"],"MotionMode":2}""");
    var migrated = LibraryState.Load(root);
    migrated.Save(root);
    Check(migrated.DarkMode == true && !migrated.AllDrives && migrated.Folders.SequenceEqual(["old"])
        && !File.ReadAllText(settings).Contains("MotionMode"), "upgrade retains sources and drops obsolete preference");
    var source = Path.Combine(root, "原图.jpg");
    var restoreFolder = Path.Combine(root, "还原");
    File.Copy(Path.Combine(AppContext.BaseDirectory, "photo.jpg"), source);
    var hash = Hash(source);
    state.Record(source);
    File.SetAttributes(source, FileAttributes.ReadOnly);
    try
    {
        await state.RecycleAsync(source, root);
        Check(File.GetAttributes(source).HasFlag(FileAttributes.ReadOnly), "read-only source attributes preserved");
    }
    finally { File.SetAttributes(source, FileAttributes.Normal); }
    await state.RecycleAsync(source, root);
    var item = state.Trash.Single();
    Check(Hash(source) == hash && Hash(item.Backup) == hash && !state.Recent.Contains(source),
          "one recovery copy, source unchanged, removed from recent");
    Check(await state.RestoreAsync(item, restoreFolder) == source && File.Exists(item.Backup) && state.Trash.Count == 0,
          "same original reconnected, backup retained pending save");
    LibraryState.DiscardCopy(item, root);
    Check(!File.Exists(item.Backup) && Hash(source) == hash, "only the private backup is discarded");

    await state.RecycleAsync(source, root);
    item = state.Trash.Single();
    File.Delete(source);
    string path = await state.RestoreAsync(item, restoreFolder);
    Check(path == source && Hash(path) == hash, "missing original restored with identical SHA-256 " + hash);

    await state.RecycleAsync(source, root);
    item = state.Trash.Single();
    var edit = File.ReadAllBytes(source);
    edit[^1] ^= 1; // Simulate a different file of the exact same length.
    File.WriteAllBytes(source, edit);
    string editedHash = Hash(source);
    path = await state.RestoreAsync(item, restoreFolder);
    Check(Path.GetDirectoryName(path) == restoreFolder && Hash(path) == hash && Hash(source) == editedHash,
          "changed original kept intact, backup restored separately");

    await state.RecycleAsync(source, root);
    item = state.Trash.Single();
    using (File.Open(source, FileMode.Open, FileAccess.ReadWrite, FileShare.None))
    {
        string alternate = await state.RestoreAsync(item, restoreFolder);
        Check(path != alternate && Hash(path) == hash && Hash(alternate) == editedHash,
              "locked source and name conflict preserve both files");
    }

    await state.RecycleAsync(source, root);
    item = state.Trash.Single();
    File.WriteAllText(source, "new content");
    try
    {
        await state.RestoreAsync(item, source); // A file cannot be the recovery directory.
        throw new InvalidOperationException("restore should fail");
    }
    catch (IOException)
    {
        Check(state.Trash.Contains(item) && Hash(item.Backup) == editedHash,
              "failed restore preserves state and recovery copy");
    }
    var other = Path.Combine(root, Guid.NewGuid().ToString("N") + ".jpg");
    File.Copy(source, other);
    LibraryState.DiscardCopy(item with { Backup = other }, root);
    Check(File.Exists(other), "discard ignores a path outside the private recovery folder");
}
finally
{
    if (temp.Parent?.FullName == Path.TrimEndingDirectorySeparator(Path.GetTempPath())
        && temp.Name.StartsWith("TagSprigState-", StringComparison.Ordinal)) temp.Delete(recursive: true);
}
