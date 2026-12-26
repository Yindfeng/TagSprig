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
    private static readonly (PhotoSource Source, string Name, string Icon)[] Collections =
    [
        (PhotoSource.Screenshot, "屏幕截图", "\uE8B9"),
        (PhotoSource.Camera, "相机照片", "\uE722"),
        (PhotoSource.Game, "游戏拍照", "\uE7FC"),
        (PhotoSource.Folder, "自选相册", "\uE838")
    ];

    private static string Scope(PhotoSource source) => "@" + source;
    private static PhotoSource? Category(string scope) => scope.StartsWith('@') &&
        Enum.TryParse<PhotoSource>(scope[1..], out var source) ? source : null;
    private static string CollectionName(PhotoSource kind) => Collections.First(c => c.Source == kind).Name;
    private PhotoSource FolderKind(string dir) => Enum.TryParse<PhotoSource>(state.FolderTypes.GetValueOrDefault(dir), out var kind)
        ? kind : PhotoSource.Folder;

    private static void CategoryOption(ContextMenu menu, PhotoSource kind, string name, Action<PhotoSource> select)
    {
        string shape = kind switch
        {
            PhotoSource.Screenshot => "M8,3 H4 Q2,3 2,5 V9 M16,3 H20 Q22,3 22,5 V9 M2,15 V19 Q2,21 4,21 H8 M16,21 H20 Q22,21 22,19 V15 M6,12 H18",
            PhotoSource.Camera => "M4,6 H8 L10,3 H14 L16,6 H20 Q22,6 22,8 V18 Q22,20 20,20 H4 Q2,20 2,18 V8 Q2,6 4,6 Z M16,13 A4,4 0 1 0 8,13 A4,4 0 1 0 16,13",
            PhotoSource.Game => "M7,5 H17 Q20,5 21,10 L23,17 Q22,22 18,18 L15,15 H9 L6,18 Q2,22 1,17 L3,10 Q4,5 7,5 M5,10 H10 M7.5,7.5 V12.5 M15,11 H16 M18,9 H19",
            _ => "M2,6 Q2,4 4,4 H9 L12,7 H20 Q22,7 22,9 V18 Q22,20 20,20 H4 Q2,20 2,18 Z M12,10 V17 M8.5,13.5 H15.5"
        };
        var symbol = new System.Windows.Shapes.Path { Width=19, Height=19, Stretch=Stretch.Uniform,
            StrokeThickness=1.55, Data=Geometry.Parse(shape), StrokeLineJoin=PenLineJoin.Round,
            StrokeStartLineCap=PenLineCap.Round, StrokeEndLineCap=PenLineCap.Round };
        symbol.SetResourceReference(System.Windows.Shapes.Shape.StrokeProperty,"Accent");
        var option = new MenuItem { Header=name, Icon=symbol };
        option.Click += (_,_) => select(kind);
        menu.Items.Add(option);
    }

    private static void ChooseCategory(Button target, Action<PhotoSource> select)
    {
        var menu = MenuFor(target);
        foreach (var (kind, name, _) in Collections)
            CategoryOption(menu,kind,name,select);
        menu.IsOpen = true;
    }

    private sealed record Tile(string Path, string Title, string Detail, double Height, Recycled? Recovery = null,
        PhotoSource Source = PhotoSource.Unknown, bool Preview = false, DateTime Taken = default)
    {
        public Visibility CaptionVisibility => Preview ? Visibility.Collapsed : Visibility.Visible;
    }
    private sealed record Row(Tile[] Tiles, int Columns, PhotoSource Source = PhotoSource.Unknown, int Count = 0)
    {
        public Visibility HeaderVisibility => Source == PhotoSource.Unknown ? Visibility.Collapsed : Visibility.Visible;
        public Visibility TileVisibility => Tiles.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
        public string Heading => Source == PhotoSource.Unknown ? "" : CollectionName(Source);
        public string Link => Count == 0 ? "＋  添加文件夹" : $"查看全部 {Count:N0} 张   ›";
    }

    private void OpenCollection(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).DataContext is not Row row) return;
        if (row.Count == 0) PickFolder(row.Source);
        else Navigate(Page.Photos, Scope(row.Source));
    }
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

    private void ViewAll(object sender, RoutedEventArgs e)
    {
        allPhotos = true;
        Heading.Text = "全部照片";
        DrawRows(true);
        Empty.Visibility = tiles.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        if (tiles.Count == 0) RefreshGallery();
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
            var category = Category(scope);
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
                var entries = current.Items.Values.Where(e => !exclude.Contains(e.Photo.Path)
                    && (allowed == null || allowed.Contains(e.Photo.Path))
                    && (scope == "" || (category.HasValue ? e.Source == category : PhotoIndex.Under(e.Photo.Path, scope))));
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
                        p.Date.ToString("yyyy.MM.dd") + "    ·    " + p.Kind, 0, Source: entry.Source, Taken: p.Date);
                }).ToList();
            }, token);
            if (token.IsCancellationRequested || closed || index != current || page != selected) return;
            Counter.Text = $"{found.Count:N0} 张";
            bool empty = found.Count == 0;
            EmptyAdd.Visibility = empty && page == Page.Photos && allowed == null && index.Finished ?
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
        if (IsLoaded && e.WidthChanged && Gallery.Visibility == Visibility.Visible) DrawRows();
    }

    private void DrawRows(bool reset = false)
    {
        if (Body.ActualWidth <= 0 || page is Page.Sync or Page.Calendar) return;
        bool overview = page == Page.Photos && folder == "" && !allPhotos && applied == null;
        bool wall = page == Page.Photos && !overview;
        AllPhotos.Visibility = overview ? Visibility.Visible : Visibility.Collapsed;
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
        if (overview && tiles.Count > 0)
        {
            int perGroup = Math.Max(3, (int)Math.Round(available / 201));
            double thumbHeight = Math.Max(88, Math.Round((available / perGroup - 12) * 0.64));
            var groups = new List<Row>();
            foreach (var (kind, _, _) in Collections)
            {
                var matches = tiles.Where(t => t.Source == kind).ToList();
                if (matches.Count == 0 && kind == PhotoSource.Folder) continue;
                var preview = matches.Take(perGroup).Select(t => t with { Height = thumbHeight, Preview = true }).ToArray();
                groups.Add(new Row(preview, perGroup, kind, matches.Count));
            }
            Gallery.ItemsSource = groups;
            return;
        }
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
