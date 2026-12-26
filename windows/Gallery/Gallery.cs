using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private PhotoSource FolderKind(string dir) => Enum.TryParse<PhotoSource>(state.FolderTypes.GetValueOrDefault(dir), out var kind)
        ? kind : PhotoSource.Folder;

    private sealed record Tile(string Path, string Title, string Detail, double Height, Recycled? Recovery = null,
        DateTime Taken = default);
    private sealed record Row(Tile[] Tiles, int Columns);

    private List<Tile> tiles = [];
    private readonly SemaphoreSlim thumbnailWorkers = new(3);
    private CancellationTokenSource? refreshStop;
    private bool refreshing;
    private int lastCount;
    private bool wasScanning;
    private static readonly string[] Sorts = ["最新优先", "最早优先", "文件名"];

    private void UpdateSortLabel()
    {
        var sort = new StackPanel { Orientation = Orientation.Horizontal };
        sort.Children.Add(new TextBlock { Text = "\uE8CB", Style = (Style)FindResource("Icon"), Margin = new Thickness(0,0,8,0) });
        sort.Children.Add(new TextBlock { Text = Sorts[order] });
        SortButton.Content = sort;
    }

    private void SortMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor(SortButton);
        menu.HorizontalOffset = -58;
        for (int i = 0; i < Sorts.Length; i++)
        {
            int selected = i;
            Option(menu, Sorts[i], () => { order = selected; UpdateSortLabel(); RefreshGallery(); }, i == order);
        }
        menu.IsOpen = true;
    }

    private void ToggleDensity(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor(Density);
        menu.HorizontalOffset = -114;
        for (int i = 0; i < Wall.Densities.Count; i++)
        {
            int chosen = i;
            Option(menu, $"每行 {Wall.Densities[i]} 张", () => Wall.Choose(chosen), Wall.Level == i);
        }
        menu.IsOpen = true;
    }

    private async void RefreshGallery(bool reset = true)
    {
        if (page is Page.Sync or Page.Calendar || index == null) return;
        refreshStop?.Cancel();
        using var stop = refreshStop = new CancellationTokenSource();
        var token = stop.Token;
        refreshing = true;
        try
        {
            var current = index;
            var selected = page;
            var scope = folder;
            var active = album;
            var pending = new List<Entry>();
            var included = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            int unreadableHeaders = 0;
            var hidden = state.Trash.ToArray();
            var recent = state.Recent.ToArray();
            var sort = order;
            var allowed = applied == null ? null : new HashSet<string>(matches,StringComparer.OrdinalIgnoreCase);
            lastCount = current.Items.Count;
            wasScanning = !current.Finished;
            var found = await Task.Run(() =>
            {
                if (selected == Page.Trash)
                    return hidden.Select(t => new Tile(t.Backup, Path.GetFileNameWithoutExtension(t.Original),
                        t.Removed.ToString("yyyy.MM.dd  HH:mm") + "    ·    点击还原", 0, t)).ToList();
                var exclude = hidden.Select(t => t.Original).ToHashSet(StringComparer.OrdinalIgnoreCase);
                if (selected == Page.Recent)
                    return recent.Where(path => !exclude.Contains(path) && File.Exists(path))
                        .Select(path => new Tile(path, Path.GetFileNameWithoutExtension(path), Path.GetFileName(path), 0)).ToList();
                var query = active == null ? null : new AlbumQuery(active);
                var entries = current.Items.Values.Where(e =>
                {
                    token.ThrowIfCancellationRequested();
                    if (exclude.Contains(e.Photo.Path) || (scope != "" && !PhotoIndex.Under(e.Photo.Path, scope))) return false;
                    if (query != null)
                    {
                        bool? match;
                        try { match = query.Evaluate(e); }
                        catch (Exception error) when (PhotoLibrary.Unreadable(error)) { unreadableHeaders++; return false; }
                        if (!match.HasValue) pending.Add(e);
                        if (match != true) return false;
                        included.Add(e.Photo.Path);
                    }
                    return allowed == null || allowed.Contains(e.Photo.Path);
                });
                var sorted = sort switch
                {
                    2 => entries.OrderBy(e => e.Photo.Name, StringComparer.CurrentCultureIgnoreCase),
                    1 => entries.OrderBy(e => e.Photo.Date),
                    _ => entries.OrderByDescending(e => e.Photo.Date)
                };
                token.ThrowIfCancellationRequested();
                return sorted.ThenBy(e => e.Photo.Path).Select(entry =>
                {
                    token.ThrowIfCancellationRequested();
                    Photo p = entry.Photo;
                    return new Tile(p.Path, Path.GetFileNameWithoutExtension(p.Name),
                        p.Date.ToString("yyyy.MM.dd") + "    ·    " + p.Kind, 0, Taken: p.Date);
                }).ToList();
            }, token);
            if (token.IsCancellationRequested || closed || index != current || page != selected || active != album) return;
            Counter.Text = $"{found.Count:N0} 张";
            if (album != null)
            {
                albumPaths = included;
                pendingAlbum = pending;
                UpdateAlbumStatus(unreadableHeaders);
            }
            bool empty = found.Count == 0;
            EmptyAdd.Visibility = empty && page == Page.Photos && album == null && allowed == null && index.Finished ?
                Visibility.Visible : Visibility.Collapsed;
            Empty.Visibility = empty ? Visibility.Visible : Visibility.Collapsed;
            if (empty)
            {
                EmptyBird.Pose = page == Page.Trash ? -2 : page == Page.Recent ? 2 : folder.Length == 0 ? 0 : 3;
                EmptyBird.InvalidateVisual();
                (EmptyTitle.Text, EmptyDetail.Text) = page switch
                {
                    Page.Recent => ("还没有访问记录", "从照片页打开图片后，可以在这里找回最近的 100 张。"),
                    Page.Trash => ("最近回收为空", "回收的照片会保留本机副本，随时可以还原。"),
                    _ when allowed != null => ("没有符合条件的照片", examined < candidates.Count ?
                        "可继续识别下一批照片，或调整筛选条件。" : "可调整筛选条件或清除筛选。"),
                    _ when !index.Finished => ("正在查找照片", "照片会陆续显示。"),
                    _ when active != null && pending.Count > 0 => ("等待识别", "点上方的「开始识别」，仅在本机处理。"),
                    _ when active != null => ("暂无匹配的照片", "新照片符合规则时会自动加入。"),
                    _ => ("还没有照片", "也可以把照片文件夹拖到这里")
                };
            }
            if (!reset && (Gallery.ItemsSource != null || Wall.HasPhotos) && tiles.SequenceEqual(found)) return;
            tiles = found;
            DrawRows(reset);
            if (reset && Gallery.Items.Count > 0) Gallery.ScrollIntoView(Gallery.Items[0]);
        }
        catch (OperationCanceledException) { }
        catch (Exception ex) { Warn("无法显示照片。\n" + ex.Message); }
        finally
        {
            if (refreshStop == stop)
            {
                refreshStop = null;
                refreshing = false;
                if (!closed && index.Finished && wasScanning && page == Page.Photos)
                {
                    wasScanning = false;
                    _ = Dispatcher.InvokeAsync(() => RefreshGallery(false));
                }
            }
        }
    }

    private void ResizeGallery(object sender, SizeChangedEventArgs e)
    {
        if (IsLoaded && e.WidthChanged && Gallery.Visibility == Visibility.Visible && page != Page.Photos) DrawRows();
    }

    private void DrawRows(bool reset = false)
    {
        if (Body.ActualWidth <= 0 || page is Page.Sync or Page.Calendar) return;
        bool wall = page == Page.Photos;
        Density.Visibility = wall ? Visibility.Visible : Visibility.Collapsed;
        WallScroll.Visibility = wall ? Visibility.Visible : Visibility.Collapsed;
        Gallery.Visibility = wall ? Visibility.Collapsed : Visibility.Visible;
        if (wall)
        {
            Gallery.ItemsSource = null;
            Wall.SetPhotos(tiles.Select(t => t.Path).ToArray(), tiles.Select(t => t.Taken).ToArray(), order != 2, reset);
            return;
        }
        if (Wall.HasPhotos) Wall.SetPhotos([], [], false, true);
        double available = Body.ActualWidth;
        int columns = Math.Max(2, (int)Math.Round(available / 312));
        double height = Math.Max(96, Math.Round((available / columns - 12) * 0.65));
        Gallery.ItemsSource = tiles.Select(t => t with { Height = height }).Chunk(columns).Select(t => new Row(t, columns)).ToList();
    }

    private void TileLoaded(object sender, RoutedEventArgs e) => LoadTile((Border)sender);
    private void TileChanged(object sender, DependencyPropertyChangedEventArgs e)
    {
        if (((Border)sender).IsLoaded) LoadTile((Border)sender);
    }

    private async void LoadTile(Border border)
    {
        if (border.DataContext is not Tile tile || ReferenceEquals(border.Tag, tile)) return;
        border.Tag = tile;
        border.Child = null;
        border.Background = null;
        await thumbnailWorkers.WaitAsync();
        try
        {
            if (!border.IsLoaded || !ReferenceEquals(border.DataContext, tile)) { border.Tag = null; return; }
            var image = await Task.Run(() => PhotoLibrary.LoadPreview(tile.Path, 680));
            if (ReferenceEquals(border.DataContext, tile))
                border.Background = new ImageBrush(image) { Stretch = Stretch.UniformToFill };
        }
        catch (Exception)
        {
            if (ReferenceEquals(border.DataContext, tile))
                border.Child = SetBrush(new TextBlock { Text = "无法读取缩略图",
                    HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
                    TextBlock.ForegroundProperty, "Muted");
        }
        finally { thumbnailWorkers.Release(); }
    }
}
