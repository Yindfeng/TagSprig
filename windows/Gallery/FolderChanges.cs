using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Threading;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private readonly List<FileSystemWatcher> watchers = [];
    private readonly DispatcherTimer folderTimer = new() { Interval = TimeSpan.FromSeconds(1) };
    private int foldersDirty;
    private bool checkingFolders;

    private void StopWatching()
    {
        folderTimer.Stop();
        folderTimer.Tick -= RefreshFolders;
        foreach (var watcher in watchers) watcher.Dispose();
        watchers.Clear();
    }

    // Listen only to manually connected sources. Re-enumerate with the same traversal
    // safeguards as the initial index; never ingest a path straight from an event.
    private void WatchFolders()
    {
        StopWatching();
        foreach (var root in state.Folders)
        {
            if (!Directory.Exists(root)) continue;
            try
            {
                var watcher = new FileSystemWatcher(root) {
                    IncludeSubdirectories = true,
                    NotifyFilter = NotifyFilters.FileName | NotifyFilters.DirectoryName | NotifyFilters.LastWrite | NotifyFilters.Size
                };
                watchers.Add(watcher);
                watcher.Created += Changed;
                watcher.Deleted += Changed;
                watcher.Changed += Changed;
                watcher.Renamed += Changed;
                watcher.Error += (_,_) => Interlocked.Exchange(ref foldersDirty,1);
                watcher.EnableRaisingEvents = true;
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException)
            {
                // F5 still refreshes volumes which do not support change notifications.
            }
        }
        folderTimer.Tick += RefreshFolders;
        if (watchers.Count > 0) folderTimer.Start();

        void Changed(object sender, FileSystemEventArgs e)
        {
            if (PhotoIndex.Under(e.FullPath,data) || PhotoIndex.Under(e.FullPath,AppContext.BaseDirectory)) return;
            if (e.ChangeType != WatcherChangeTypes.Changed || PhotoLibrary.IsPhoto(e.FullPath))
                Interlocked.Exchange(ref foldersDirty,1);
        }
    }

    private async void RefreshFolders(object? sender, EventArgs e)
    {
        if (closed || checkingFolders || !index.Finished || Interlocked.Exchange(ref foldersDirty,0) == 0) return;
        checkingFolders = true;
        var target = index;
        var subset = new PhotoIndex(data);
        var cancel = target.Stop.Token.Register(subset.Stop.Cancel);
        try
        {
            var folders = state.Folders.OrderByDescending(x => x.Length).ToArray();
            var assigned = folders.ToDictionary(x => x,FolderKind,StringComparer.OrdinalIgnoreCase);
            var edits = ManualSources();
            var missing = await Task.Run(async () =>
            {
                await subset.ScanAsync(folders,assigned,edits);
                return target.Items.Keys.Where(path => !subset.Items.ContainsKey(path) &&
                    folders.Any(root => PhotoIndex.Under(path,root))).ToArray();
            });
            if (closed || target != index || target.Stop.IsCancellationRequested) return;
            foreach (string path in missing) target.Items.TryRemove(path,out _);
            foreach (var (path,item) in subset.Items) target.Items[path] = item;
            target.Status = $"共 {target.Items.Count:N0} 张照片";
            ProgressText.Text = target.Status;
            ScanStatus.ToolTip = target.Status;
            RefreshGallery(false);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or ArgumentException)
        {
            if (target == index) ProgressText.Text = "请按 F5 刷新来源";
        }
        finally { checkingFolders = false; cancel.Dispose(); subset.Stop.Dispose(); }
    }

    private Dictionary<string, PhotoSource> ManualSources()
    {
        var edits = new Dictionary<string, PhotoSource>(StringComparer.OrdinalIgnoreCase);
        foreach (var (path, value) in state.SourceEdits)
            if (Enum.TryParse<PhotoSource>(value, out var source)) edits[path] = source;
        return edits;
    }
}
