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

    private static void ChooseCategory(Button target, Action<PhotoSource> select)
    {
        var menu = MenuFor(target);
        foreach (var (kind, name, _) in Collections)
            Option(menu, "添加到" + name + "…", () => select(kind));
        menu.IsOpen = true;
    }

    private sealed record Tile(string Path, string Title, string Detail, double Height, Recycled? Recovery = null,
        PhotoSource Source = PhotoSource.Unknown, bool Preview = false)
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
        else Navigate(Page.Photos, Scope(row.Source), filter);
    }
    private List<Tile> tiles = [];
    private readonly SemaphoreSlim thumbnailWorkers = new(3);
    private CancellationTokenSource? searchStop;
    private PhotoSearch? ranking;
    private bool searchRunning;
    private int lastCount, lastDone;
    private bool wasScanning;
    private static readonly string[] Sorts = ["最新优先", "最早优先", "文件名"];

    private void BuildChips()
    {
        Chips.Children.Clear();
        void Chip(string label, string active, string icon, string[] choices, Action<string> set)
        {
            Button? b = null;
            b = ActionButton(active == "" ? label : active, () =>
            {
                var menu = MenuFor(b!);
                foreach (var item in choices.Prepend(""))
                    Option(menu, item == "" ? label : item, () =>
                    {
                        set(item); BuildChips(); RefreshGallery();
                    }, active == item);
                menu.IsOpen = true;
            }, icon, "Chip");
            ((StackPanel)b.Content).Children.Add(new TextBlock { Text = "\uE70D", Style = (Style)FindResource("Icon"),
                FontSize = 10, Margin = new Thickness(8, 0, 0, 0) });
            if (active != "")
            {
                SetBrush(b, BackgroundProperty, "Tint");
                SetBrush(b, ForegroundProperty, "Accent");
            }
            Chips.Children.Add(b);
        }
        Chip("全部时间", filter.Date, "\uE787", ["今天", "昨天", "近7天", "近30天", "本月", "上个月"],
            value => filter = filter with { Date = value });
        Chip("全部格式", filter.Type, "\uEB9F", ["JPG", "PNG", "GIF", "WebP", "HEIC", "TIFF", "BMP", "AVIF"],
            value => filter = filter with { Type = value });
        Chip("颜色", filter.Color, "\uE790", ["红色", "橙色", "黄色", "绿色", "青色", "蓝色", "紫色", "粉色", "棕色", "黑色", "白色", "灰色", "黑白"],
            value => filter = filter with { Color = value });
        if (filter.Full.Length > 0 || filter.Location != "")
        {
            var clear = ActionButton("清空条件", () => Navigate(Page.Photos, folder));
            SetBrush(clear, ForegroundProperty, "Accent");
            Chips.Children.Add(clear);
        }
        Tools.Children.Clear();
        if (page == Page.Photos)
        {
            if (Category(folder) is { } source)
            {
                Button? locations = null;
                locations = ActionButton(filter.Location == "" ? "按文件夹" : "已选文件夹", () =>
                {
                    var menu = MenuFor(locations!);
                    void Pick(string path) { filter = filter with { Location = path }; BuildChips(); RefreshGallery(); }
                    Option(menu, "全部文件夹", () => Pick(""), filter.Location == "");
                    foreach (var group in index.Items.Values.Where(p => p.Source == source)
                        .GroupBy(p => Path.GetDirectoryName(p.Photo.Path)!, StringComparer.OrdinalIgnoreCase)
                        .OrderByDescending(g => g.Count()))
                    {
                        string path = group.Key;
                        string label = path.Length > 52 ? "…" + path[^52..] : path;
                        Option(menu, $"{label}   ·   {group.Count()} 张", () => Pick(path), filter.Location == path);
                    }
                    menu.IsOpen = true;
                }, "\uE8B7", "Chip");
                locations.ToolTip = filter.Location == "" ? "按照片所在的文件夹筛选" : filter.Location;
                Tools.Children.Add(locations);
            }
            var save = ActionButton("保存筛选", SaveGroup, "\uE74E");
            SetBrush(save, ForegroundProperty, "Accent");
            SetBrush(save, BackgroundProperty, "Tint");
            Tools.Children.Add(save);
        }
        var sort = new StackPanel { Orientation = Orientation.Horizontal };
        sort.Children.Add(new TextBlock { Text = "\uE8CB", Style = (Style)FindResource("Icon"), Margin = new Thickness(0,0,8,0) });
        sort.Children.Add(new TextBlock { Text = Sorts[order] });
        SortButton.Content = sort;
    }

    private void QueryChanged(object sender, TextChangedEventArgs e)
    {
        if (!IsLoaded || index == null) return;
        string text = Search.Text.Trim();
        Placeholder.Visibility = HintKey.Visibility = text == "" ? Visibility.Visible : Visibility.Collapsed;
        ClearText.Visibility = text == "" ? Visibility.Collapsed : Visibility.Visible;
        if (filter.Query == text) return;
        filter = filter with { Query = text };
        if (page != Page.Photos) { Navigate(Page.Photos, "", filter); return; }
        BuildChips(); RefreshGallery(true, 200);
    }

    private void ClearQuery(object sender, RoutedEventArgs e) => Search.Clear();
    private void SortMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor(SortButton);
        for (int i = 0; i < Sorts.Length; i++)
        {
            int selected = i;
            Option(menu, Sorts[i], () => { order = selected; BuildChips(); RefreshGallery(); }, i == order);
        }
        menu.IsOpen = true;
    }

    private void ToggleDensity(object sender, RoutedEventArgs e) { compact = !compact; DrawRows(); }

    private async void RefreshGallery(bool reset = true, int delay = 0)
    {
        if (page is Page.Groups or Page.Retouch || index == null) return;
        searchStop?.Cancel();
        using var stop = searchStop = new CancellationTokenSource();
        var token = stop.Token;
        searchRunning = true;
        try
        {
            if (delay > 0) await Task.Delay(delay, token);
            var current = index;
            var selected = page;
            var scope = folder;
            var category = Category(scope);
            var location = filter.Location;
            var query = filter.Full;
            var tags = new Dictionary<string, string>(state.Tags, StringComparer.OrdinalIgnoreCase);
            var hidden = state.Trash.ToArray();
            var recent = state.Recent.ToArray();
            var sort = order;
            var search = ranking ??= new PhotoSearch(engine);
            lastCount = current.Items.Count;
            lastDone = current.Done;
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
                    && (location == "" || string.Equals(Path.GetDirectoryName(e.Photo.Path), location, StringComparison.OrdinalIgnoreCase))
                    && (scope == "" || (category.HasValue ? e.Source == category : PhotoIndex.Under(e.Photo.Path, scope))));
                var sorted = sort switch
                {
                    2 => entries.OrderBy(e => e.Photo.Name, StringComparer.CurrentCultureIgnoreCase),
                    1 => entries.OrderBy(e => e.Photo.Date),
                    _ => entries.OrderByDescending(e => e.Photo.Date)
                };
                token.ThrowIfCancellationRequested();
                return search.Find(sorted.ThenBy(e => e.Photo.Path), query, tags, token).Select(match =>
                {
                    Photo p = match.Entry.Photo;
                    string detail = p.Date.ToString("yyyy.MM.dd") + "    ·    " +
                        (match.Reason != "" ? match.Reason : p.Kind);
                    if (tags.TryGetValue(p.Path, out var tag)) detail += "    ·    " + tag;
                    return new Tile(p.Path, Path.GetFileNameWithoutExtension(p.Name), detail, 0, Source: match.Entry.Source);
                }).ToList();
            }, token);
            if (token.IsCancellationRequested || closed || index != current || page != selected) return;
            Counter.Text = $"{found.Count:N0} 张";
            bool empty = found.Count == 0 && !(page == Page.Photos && scope == "" && query == "");
            Empty.Visibility = empty ? Visibility.Visible : Visibility.Collapsed;
            if (empty)
            {
                (EmptyTitle.Text, EmptyDetail.Text) = page switch
                {
                    Page.Recent => ("还没有访问记录", "从照片页打开图片后，可以在这里找回最近的 100 张。"),
                    Page.Trash => ("最近回收为空", "回收的照片会保留本机副本，随时可以还原。"),
                    _ when !index.Finished => ("正在查找照片", "照片会陆续显示，画面与文字识别在本机后台进行。"),
                    _ when query != "" => ("没有符合条件的照片", "试试其他关键词，或清空筛选条件。"),
                    _ => ("暂时没有照片", "添加照片文件夹，或将文件夹拖到此窗口。")
                };
            }
            if (!reset && Gallery.ItemsSource != null && tiles.SequenceEqual(found)) return;
            tiles = found;
            DrawRows();
            if (reset && Gallery.Items.Count > 0) Gallery.ScrollIntoView(Gallery.Items[0]);
        }
        catch (OperationCanceledException) { }
        catch (Exception ex) { Warn("无法显示照片。\n" + ex.Message); }
        finally
        {
            if (searchStop == stop)
            {
                searchStop = null;
                searchRunning = false;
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
        if (IsLoaded && e.WidthChanged) DrawRows();
    }

    private void DrawRows()
    {
        if (Body.ActualWidth <= 0 || Gallery.Visibility != Visibility.Visible) return;
        double available = Body.ActualWidth - SystemParameters.VerticalScrollBarWidth;
        if (page == Page.Photos && folder == "")
        {
            int perGroup = Math.Max(3, (int)Math.Round(available / (compact ? 148 : 201)));
            double thumbHeight = Math.Max(88, Math.Round((available / perGroup - 18) * 0.64));
            var groups = new List<Row>();
            foreach (var (kind, _, _) in Collections)
            {
                var matches = tiles.Where(t => t.Source == kind).ToList();
                if (matches.Count == 0 && (filter.Full != "" || kind == PhotoSource.Folder)) continue;
                var preview = matches.Take(perGroup).Select(t => t with { Height = thumbHeight, Preview = filter.Full == "" }).ToArray();
                groups.Add(new Row(preview, perGroup, kind, matches.Count));
            }
            Gallery.ItemsSource = groups;
            return;
        }
        int columns = Math.Max(2, (int)Math.Round(available / (compact ? 200 : 312)));
        double height = Math.Max(96, Math.Round((available / columns - 18) * 0.65));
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
                border.Child = new TextBlock { Text = "无法读取缩略图", Foreground = (Brush)FindResource("Muted"),
                    HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
        }
        finally { thumbnailWorkers.Release(); }
    }
}
