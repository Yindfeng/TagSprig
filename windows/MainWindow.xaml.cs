using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using Microsoft.Win32;

namespace TagSprig;

internal sealed partial class MainWindow : Window
{
    private enum Page { Photos, Calendar, Sync, Recent, Trash }
    private Page page;
    private readonly LibraryState state;
    private readonly DispatcherTimer pulse = new() { Interval = TimeSpan.FromMilliseconds(1250) };
    private PhotoIndex index = null!;
    private string folder = "";
    private bool allPhotos;
    private int order;
    private readonly string data;
    private bool closed;
    private readonly Dictionary<string, Brush> lightBrushes = new();
    private static readonly Dictionary<string, string> Night = new()
    {
        ["Danger"] = "#FFA49C", ["Paper"] = "#191D1B", ["Surface"] = "#292E2B", ["Ink"] = "#F4ECE1",
        ["Muted"] = "#C8BAAC", ["Line"] = "#494039", ["Accent"] = "#ACD2BB", ["Tint"] = "#35433C"
    };

    internal MainWindow(string root)
    {
        data = root;
        state = LibraryState.Load(data);
        foreach (var key in Night.Keys) lightBrushes[key] = (Brush)Application.Current.Resources[key];
        InitializeComponent();
        using (var icon = Application.GetResourceStream(new Uri("pack://application:,,,/Assets/bird.ico")).Stream)
            BrandIcon.Source = new System.Windows.Media.Imaging.IconBitmapDecoder(icon,
                System.Windows.Media.Imaging.BitmapCreateOptions.PreservePixelFormat,
                System.Windows.Media.Imaging.BitmapCacheOption.OnLoad).Frames.MaxBy(f => f.PixelWidth);
        Journal.Connect(this, data, () =>
        {
            var hidden = state.Trash.Select(t => t.Original).ToHashSet(StringComparer.OrdinalIgnoreCase);
            var current = index;
            return Task.Run(() => current.Items.Values.Select(e => e.Photo)
                .Where(p => !hidden.Contains(p.Path)).OrderByDescending(p => p.Date).Select(p => p.Path).ToArray());
        });
        Wall.Attach(WallScroll,state.PhotoDensity);
        Wall.Marked = count => {
            Batch.Visibility = count == 0 ? Visibility.Collapsed : Visibility.Visible;
            Batch.Content = $"取消选择 · {count}";
            if (count==1) Motion.Fade(Batch);
        };
        Batch.Click += (_,_) => Wall.ClearMarks();
        Wall.Open = i => OpenPath(tiles[i].Path);
        Wall.Menu = i => TileMenu(Wall, true, tiles[i]);
        Wall.Changed = n => { state.PhotoDensity=n; Save(); };
        Width = Math.Min(Width, SystemParameters.WorkArea.Width - 20);
        Height = Math.Min(Height, SystemParameters.WorkArea.Height - 20);
        ApplyMode(state.DarkMode ?? (Registry.GetValue(
            @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize",
            "AppsUseLightTheme", 1) is 0));
        StateChanged += (_, _) =>
        {
            bool max = WindowState == WindowState.Maximized;
            Layout.Margin = new Thickness(max ? 7 : 0);
            MaxButton.Content = max ? "\uE923" : "\uE922";
        };
        pulse.Tick += (_, _) => Report();
        Loaded += (_, _) => { ResumeReceiver(); StartScan(); Navigate(Page.Photos); };
        Closed += (_, _) =>
        {
            closed = true;
            Journal.Stop();
            StopReceiver();
            pulse.Stop();
            index?.Stop.Cancel();
            refreshStop?.Cancel();
            filterStop?.Cancel();
        };
    }

    private bool Save()
    {
        try { state.Save(data); return true; }
        catch (Exception e) { Warn("无法保存本机设置。\n" + e.Message); return false; }
    }

    private void Warn(string message) => Prompt.Show(this, message, "tagsprig",
        MessageBoxButton.OK, MessageBoxImage.Information);

    private static SolidColorBrush BrushOf(string hex) => new((Color)ColorConverter.ConvertFromString(hex));
    private static T SetBrush<T>(T element, DependencyProperty property, string name) where T : FrameworkElement
    {
        element.SetResourceReference(property, name);
        return element;
    }

    private Button ActionButton(string text, Action click, string glyph = "", string style = "Action")
    {
        var b = new Button { Style = (Style)FindResource(style) };
        var row = new StackPanel { Orientation = Orientation.Horizontal };
        if (glyph != "") row.Children.Add(new TextBlock { Text = glyph, Style = (Style)FindResource("Icon"),
            Margin = new Thickness(0, 0, text.Length > 0 ? 9 : 0, 0) });
        row.Children.Add(new TextBlock { Text = text, VerticalAlignment = VerticalAlignment.Center,
            TextTrimming = TextTrimming.CharacterEllipsis });
        b.Content = row;
        b.Click += (_, _) => click();
        return b;
    }

    private static ContextMenu MenuFor(FrameworkElement target) => new()
    {
        PlacementTarget = target, Placement = PlacementMode.Bottom, HorizontalOffset = -6, VerticalOffset = -2
    };

    private static void Option(ContextMenu menu, string label, Action select, bool active = false)
    {
        var item = new MenuItem { Header = label, IsChecked = active };
        item.Click += (_, _) => select();
        menu.Items.Add(item);
    }

    private Button NavButton(string text, string glyph, bool selected, Action click)
    {
        Button b = ActionButton(text, click, glyph);
        System.Windows.Automation.AutomationProperties.SetName(b, text);
        b.FontSize = 14;
        b.Height = 42;
        b.Margin = new Thickness(0, 1, 0, 1);
        b.HorizontalContentAlignment = HorizontalAlignment.Left;
        var row = (StackPanel)b.Content;
        var icon = (TextBlock)row.Children[0];
        icon.Margin = new Thickness(0, 0, 13, 0);
        icon.FontSize = 17;
        ((TextBlock)row.Children[1]).MaxWidth = 114;
        if (selected)
        {
            SetBrush(b, BackgroundProperty, "Tint");
            SetBrush(b, ForegroundProperty, "Accent");
            b.FontWeight = FontWeights.SemiBold;
        }
        return b;
    }

    private int activeRow = -1;

    private void Sidebar()
    {
        Sections.Children.Clear();
        Sources.Children.Clear();
        string[] names = ["照片", "日历", "手机同步", "最近访问", "最近回收"];
        string[] icons = ["\uEB9F", "\uE787", "\uE8EA", "\uE823", "\uE74D"];
        int row = page == Page.Photos && folder != "" ? -1 : (int)page;
        Marker.Visibility = row >= 0 ? Visibility.Visible : Visibility.Hidden;
        double from = SelectionShift.Y;
        SelectionShift.Y = Math.Max(0,row)*44;
        SelectionShift.BeginAnimation(TranslateTransform.YProperty,
            activeRow >= 0 && row >= 0 && row != activeRow && Motion.Enabled
            ? Motion.Curve(from,row*44,275) : null);
        foreach (Page p in Enum.GetValues<Page>())
        {
            var tab = NavButton(names[(int)p], icons[(int)p], row == (int)p, () => Navigate(p));
            if (row == (int)p)
            {
                tab.Background = Brushes.Transparent;
                if (row != activeRow)
                    Motion.Turn((FrameworkElement)((StackPanel)tab.Content).Children[0], p == Page.Recent ? -33 : 13);
            }
            Sections.Children.Add(tab);
        }
        activeRow = row;
        foreach (var (kind, name, glyph) in Collections)
        {
            if (kind == PhotoSource.Folder && !state.Folders.Any(d => FolderKind(d) == kind)) continue;
            var button = NavButton(name, glyph, page == Page.Photos && folder == Scope(kind),
                () => Navigate(Page.Photos, Scope(kind)));
            var actions = new ContextMenu();
            Option(actions, "为「" + name + "」添加文件夹…", () => PickFolder(kind));
            button.ContextMenu = actions;
            Sources.Children.Add(button);
        }
        if (state.Folders.Count > 0)
            Sources.Children.Add(new TextBlock { Text = "我的文件夹", Style = (Style)FindResource("Caption"), Margin = new Thickness(12,15,0,6) });
        foreach (var dir in state.Folders)
        {
            var link = NavButton(new DirectoryInfo(dir).Name, "\uE838", page == Page.Photos && folder == dir,
                () => Navigate(Page.Photos, dir));
            link.ToolTip = dir;
            var menu = new ContextMenu();
            foreach (var (kind, name, _) in Collections)
                Option(menu, "归入" + name, () => Include([dir], kind), FolderKind(dir) == kind);
            Option(menu, "取消手动添加", () =>
            {
                state.Folders.Remove(dir);
                state.FolderTypes.Remove(dir);
                Save(); StartScan(); Navigate(Page.Photos);
            });
            link.ContextMenu = menu;
            Sources.Children.Add(link);
        }
    }

    internal void OpenCalendar() => Navigate(Page.Calendar);

    private void Navigate(Page next, string dir = "")
    {
        if (page != next || folder != dir || next != Page.Photos)
        {
            EndFilter();
            FilterPanel.Visibility = Visibility.Collapsed;
        }
        allPhotos = false;
        WallScroll.Visibility = Visibility.Collapsed;
        if (Wall.HasPhotos) Wall.SetPhotos([], [], false, true);
        page = next;
        folder = dir;
        Sidebar();
        Panel.Children.Clear();
        bool grid = page is Page.Photos or Page.Recent or Page.Trash;
        LayoutTools.Visibility = page == Page.Photos ? Visibility.Visible : Visibility.Collapsed;
        Gallery.Visibility = grid ? Visibility.Visible : Visibility.Collapsed;
        bool calendar = page == Page.Calendar;
        PanelScroll.Visibility = page == Page.Sync ? Visibility.Visible : Visibility.Collapsed;
        PageHeading.Visibility = calendar ? Visibility.Collapsed : Visibility.Visible;
        AddButton.Visibility = calendar ? Visibility.Collapsed : Visibility.Visible;
        Journal.Visibility = calendar ? Visibility.Visible : Visibility.Collapsed;
        if (calendar) Journal.Open();
        Motion.Fade(calendar ? Journal : grid ? Gallery : PanelScroll);
        Empty.Visibility = Visibility.Collapsed;
        Counter.Text = "";
        Heading.Text = page switch
        {
            Page.Sync => "手机同步", Page.Recent => "最近访问", Page.Trash => "最近回收",
            _ => dir == "" ? "照片" : Category(dir) is { } kind ?
                CollectionName(kind) : new DirectoryInfo(dir).Name
        };
        if (page == Page.Sync) ShowReceiver();
        if (grid)
        {
            Gallery.ItemsSource = null;
            UpdateSortLabel();
            RefreshGallery();
        }
        PanelScroll.ScrollToTop();
    }

    private void StartScan()
    {
        index?.Stop.Cancel();
        index = new PhotoIndex(data);
        var current = index;
        var configured = state.Folders.ToDictionary(p => p, FolderKind, StringComparer.OrdinalIgnoreCase);
        var edits = new Dictionary<string, PhotoSource>(StringComparer.OrdinalIgnoreCase);
        foreach (var (path, value) in state.SourceEdits)
            if (Enum.TryParse<PhotoSource>(value, out var source)) edits[path] = source;
        var sourceSettings = new LibraryState { Folders = [..state.Folders], AllDrives = state.AllDrives };
        _ = Task.Run(async () =>
        {
            try
            {
                string[] roots = PhotoIndex.Roots(sourceSettings).ToArray();
                await current.ScanAsync(roots, configured, edits);
            }
            catch (Exception error)
            {
                current.Status = "无法打开照片来源 · " + error.Message;
                current.Finished = true;
            }
        });
        pulse.Start();
        Report();
    }

    private void Report()
    {
        if (closed) return;
        int total = index.Items.Count;
        bool finished = index.Finished;
        ProgressText.Text = index.Paused ? "已暂停" : finished ? index.Status : $"已找到 {total:N0} 张";
        StatusIcon.Visibility = finished ? Visibility.Collapsed : Visibility.Visible;
        StatusIcon.Text = index.Paused ? "\uE769" : finished ? "\uE73E" : "\uE895";
        ScanStatus.ToolTip = index.Status;
        Progress.Visibility = finished ? Visibility.Collapsed : Visibility.Visible;
        Progress.IsIndeterminate = !index.Paused && !finished;
        if (finished) pulse.Stop();
        if (!index.Paused && page == Page.Photos && !refreshing && (total != lastCount || finished))
            RefreshGallery(false);
    }

    private void SourceMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor((Button)sender);
        Option(menu, "自动查找截图、相机照片和游戏拍照", () =>
        {
            state.AllDrives = !state.AllDrives;
            Save(); StartScan(); Navigate(Page.Photos);
        }, state.AllDrives);
        foreach (var (kind, name, _) in Collections)
            CategoryOption(menu, kind, name, PickFolder);
        Option(menu, "重新扫描", () => { StartScan(); Navigate(Page.Photos); });
        menu.IsOpen = true;
    }

    private void StatusMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor((Button)sender);
        if (!index.Finished) Option(menu, index.Paused ? "继续扫描" : "暂停扫描", () => { index.Paused = !index.Paused; Report(); });
        Option(menu, "重新扫描", () => StartScan());
        menu.IsOpen = true;
    }

    private void AddFolder(object sender, RoutedEventArgs e)
    {
        ChooseCategory((Button)sender, PickFolder);
    }

    private void PickFolder(PhotoSource kind)
    {
        var dlg = new OpenFolderDialog { Title = "选择要归入「" + CollectionName(kind) + "」的文件夹", Multiselect = true };
        if (dlg.ShowDialog(this) == true) Include(dlg.FolderNames, kind);
    }

    private void FolderDrop(object sender, DragEventArgs e)
    {
        if (e.Data.GetData(DataFormats.FileDrop) is not string[] dropped) return;
        var dirs = dropped.Where(Directory.Exists).ToArray();
        if (dirs.Length != 0) ChooseCategory(AddButton, kind => Include(dirs, kind));
        else Warn("请拖入包含照片的文件夹。");
    }

    private void Include(string[] paths, PhotoSource kind)
    {
        foreach (string path in paths)
        {
            if (!state.Folders.Contains(path, StringComparer.OrdinalIgnoreCase)) state.Folders.Add(path);
            state.FolderTypes[path] = kind.ToString();
        }
        Save(); StartScan(); Navigate(Page.Photos, paths[0]);
    }

    private bool darkMode;
    private void ApplyMode(bool dark)
    {
        foreach (var (key, color) in Night)
        {
            var target = dark ? BrushOf(color) : (SolidColorBrush)lightBrushes[key];
            if (IsLoaded && Motion.Enabled && Application.Current.Resources[key] is SolidColorBrush before)
            {
                var brush = new SolidColorBrush(target.Color);
                brush.BeginAnimation(SolidColorBrush.ColorProperty,
                    new System.Windows.Media.Animation.ColorAnimation(before.Color, target.Color,
                        TimeSpan.FromMilliseconds(225))
                    { FillBehavior = System.Windows.Media.Animation.FillBehavior.Stop });
                Application.Current.Resources[key] = brush;
            }
            else Application.Current.Resources[key] = target;
        }
        Lens.Night = dark;
        Lens.InvalidateVisual();
        darkMode = dark;
        string hint = dark ? "切换到浅色模式" : "切换到深色模式";
        ModeButton.ToolTip = hint;
        System.Windows.Automation.AutomationProperties.SetName(ModeButton, hint);
    }

    private void ChooseMode(object sender, RoutedEventArgs e)
    {
        Lens.Switch(() =>
        {
            if (closed) return;
            bool dark = !darkMode;
            state.DarkMode = dark;
            ApplyMode(dark);
            Wall.InvalidateVisual();
            Save();
        });
    }

    private void Shortcut(object sender, KeyEventArgs e)
    {
        if (page == Page.Calendar) { Journal.HandleKey(e); return; }
        if (e.Key == Key.F5) { StartScan(); Navigate(Page.Photos, folder); }
    }

    private void Exit(object sender, RoutedEventArgs e) => Close();
    private void Minimize(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    private void Maximize(object sender, RoutedEventArgs e) =>
        WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
}
