using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private HashSet<string>? albumPaths;
    private List<Entry> pendingAlbum = [];
    private CancellationTokenSource? albumStop;

    private void AlbumSidebar()
    {
        AlbumList.Children.Clear();
        FoldIcon.Text = state.AlbumsCollapsed ? "\uE76C" : "\uE70D";
        EmptyAlbumsLabel.Visibility = state.Albums.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        AlbumHeader.Visibility = state.Albums.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        AlbumHeader.ToolTip = state.AlbumsCollapsed ? "展开智能相册" : "折叠智能相册";
        AutomationProperties.SetItemStatus(AlbumHeader, state.AlbumsCollapsed ? "已折叠" : "已展开");
        if (state.AlbumsCollapsed) return;
        foreach (var item in state.Albums)
        {
            var link = NavButton(item.Name, "\uE8B9", item == album, () => Navigate(Page.Photos, smart: item));
            link.ToolTip = item.Name;
            link.ContextMenu = AlbumCommands(item);
            AlbumList.Children.Add(link);
        }
    }

    private void FoldAlbums(object sender, RoutedEventArgs e)
    {
        state.AlbumsCollapsed = !state.AlbumsCollapsed;
        if (!Save()) state.AlbumsCollapsed = !state.AlbumsCollapsed;
        AlbumSidebar();
        Motion.Turn(FoldIcon, state.AlbumsCollapsed ? 90 : -90);
        if (!state.AlbumsCollapsed) Motion.Slide(AlbumList,-6);
    }

    private void NewAlbum(object sender, RoutedEventArgs e) => EditAlbum(null);

    private void EditAlbum(SmartAlbum? original)
    {
        var dialog = new AlbumEditor(this,original,state.Albums);
        if (dialog.ShowDialog() == true && dialog.Result is { } result) ReplaceAlbum(original,result);
    }

    private void ManageAlbum(object sender, RoutedEventArgs e)
    {
        if (album == null) return;
        var menu = AlbumCommands(album,AlbumMore);
        menu.HorizontalOffset = -100;
        menu.IsOpen = true;
    }

    private ContextMenu AlbumCommands(SmartAlbum item, Button? anchor = null)
    {
        var menu = anchor == null ? new ContextMenu() : MenuFor(anchor);
        Option(menu,"编辑规则与名称",() => EditAlbum(item));
        int at = state.Albums.IndexOf(item);
        if (at > 0) Option(menu,"上移",() => MoveAlbum(item,-1));
        if (at < state.Albums.Count-1) Option(menu,"下移",() => MoveAlbum(item,1));
        if (item.Excluded.Length > 0)
            Option(menu,$"撤销全部排除 · {item.Excluded.Length}",() => ReplaceAlbum(item,item with { Excluded = [] }));
        Option(menu,"删除智能相册",() =>
        {
            if (Prompt.Show(this, $"删除「{item.Name}」？\n\n只删除相册规则与关联记录，原图保留。",
                "删除智能相册", MessageBoxButton.OKCancel) == MessageBoxResult.OK)
                ReplaceAlbum(item,null);
        });
        return menu;
    }

    private void MoveAlbum(SmartAlbum item, int delta)
    {
        int at = state.Albums.IndexOf(item), next = at + delta;
        if (at < 0 || next < 0 || next >= state.Albums.Count) return;
        var reordered = state.Albums.ToList();
        reordered.RemoveAt(at);
        reordered.Insert(next,item);
        if (!CommitAlbums(reordered, false)) return;
        AlbumSidebar();
        Motion.Slide((FrameworkElement)AlbumList.Children[next],delta * 12);
    }

    private bool CommitAlbums(List<SmartAlbum> albums, bool collapsed)
    {
        var prior = (state.Albums, state.AlbumsCollapsed);
        (state.Albums, state.AlbumsCollapsed) = (albums, collapsed);
        if (Save()) return true;
        (state.Albums, state.AlbumsCollapsed) = prior;
        return false;
    }

    private void ReplaceAlbum(SmartAlbum? before, SmartAlbum? after)
    {
        var changed = state.Albums.ToList();
        if (before == null && after != null) changed.Add(after);
        else
        {
            int at = before == null ? -1 : changed.IndexOf(before);
            if (at < 0) return;
            if (after == null) changed.RemoveAt(at);
            else changed[at] = after;
        }
        if (!CommitAlbums(changed,false)) return;
        if (after == null && album != before) AlbumSidebar();
        else Navigate(Page.Photos,smart:after);
    }

    private void ExcludePhoto(SmartAlbum current, string path)
    {
        if (current != album || current.Excluded.Contains(path,StringComparer.OrdinalIgnoreCase)) return;
        ReplaceAlbum(current,current with { Excluded = [..current.Excluded, path] });
    }

    private void UpdateAlbumStatus(int unreadable)
    {
        if (album == null || albumStop != null) return;
        bool pending = pendingAlbum.Count > 0;
        AlbumStatus.Text = (album.Any ? "任一满足" : "全部满足") + $"  ·  {album.Rules.Length} 个条件"
            + (pending ? $"  ·  {pendingAlbum.Count:N0} 张待识别" : "")
            + (album.Excluded.Length > 0 ? $"  ·  排除 {album.Excluded.Length:N0} 张" : "")
            + (unreadable > 0 ? $"  ·  {unreadable} 张无法读取" : "");
        AnalyzeAlbum.Content = $"开始识别 · {Math.Min(pendingAlbum.Count,PhotoFilter.Batch)} 张";
        AnalyzeAlbum.Visibility = pending ? Visibility.Visible : Visibility.Collapsed;
    }

    private async void RecognizeAlbum(object sender, RoutedEventArgs e)
    {
        if (albumStop != null) { albumStop.Cancel(); return; }
        if (album is not { } active || pendingAlbum.Count == 0) return;
        using var stop = albumStop = new CancellationTokenSource();
        var files = pendingAlbum.Take(PhotoFilter.Batch).ToArray();
        AnalyzeAlbum.Content = "停止识别";
        AlbumStatus.Text = "正在准备本机识别…";
        AlbumMore.IsEnabled = false;
        var progress = new Progress<int>(done =>
        {
            if (albumStop == stop && !stop.IsCancellationRequested)
                AlbumStatus.Text = $"正在本机识别  {done} / {files.Length}";
        });
        try
        {
            var (updated,skipped) = await Task.Run(() => new AlbumQuery(active).Analyze(files,progress,stop.Token),stop.Token);
            if (closed || active != album || stop.IsCancellationRequested) return;
            ReplaceAlbum(active,updated);
            if (skipped > 0) Warn($"跳过 {skipped} 张暂时无法读取的照片。");
        }
        catch (OperationCanceledException) { }
        catch (Exception ex)
        {
            if (!closed && !stop.IsCancellationRequested) Warn("未能完成本机识别。\n" + ex.Message);
        }
        finally
        {
            if (albumStop == stop)
            {
                albumStop = null;
                AlbumMore.IsEnabled = true;
                UpdateAlbumStatus(0);
            }
        }
    }
}
