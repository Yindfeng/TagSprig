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
    private enum Page { Photos, Groups, Retouch, Recent, Trash }
    private Page page;
    private readonly bool samples;
    private readonly LibraryState state;
    private readonly Recognition engine = new();
    private readonly DispatcherTimer pulse = new() { Interval = TimeSpan.FromMilliseconds(1250) };
    private PhotoIndex index = null!;
    private string folder = "";
    private bool compact;
    private int order;
    private Filter filter = new();
    private readonly string data;
    private bool closed;
    private static readonly (string Name, string Accent, string Tint)[] Themes =
    [
        ("鸢尾紫", "#514BB6", "#ECEBFA"), ("海蓝", "#245E99", "#E7F0FA"),
        ("松绿", "#28705B", "#E4F3EC"), ("玫瑰红", "#994062", "#FAEAF0"),
        ("琥珀棕", "#85541E", "#F7EFDF")
    ];

    internal MainWindow(bool samples)
    {
        this.samples = samples;
        data = samples ? Path.Combine(Path.GetTempPath(), "TagSprig-SampleIndex") : LibraryState.Data;
        state = samples ? new LibraryState { AllDrives = false } : LibraryState.Load();
        InitializeComponent();
        Width = Math.Min(Width, SystemParameters.WorkArea.Width - 20);
        Height = Math.Min(Height, SystemParameters.WorkArea.Height - 20);
        ApplyTheme(state.Theme);
        StateChanged += (_, _) =>
        {
            bool max = WindowState == WindowState.Maximized;
            Layout.Margin = new Thickness(max ? 7 : 0);
            MaxButton.Content = max ? "\uE923" : "\uE922";
        };
        pulse.Tick += (_, _) => Report();
        Loaded += (_, _) => { StartScan(); Navigate(Page.Photos, samples ? Scope(PhotoSource.Camera) : ""); };
        Closed += (_, _) =>
        {
            closed = true;
            pulse.Stop();
            index?.Stop.Cancel();
            searchStop?.Cancel();
            floating?.Close();
            engine.Dispose();
        };
    }

    private bool Save()
    {
        if (samples) return true;
        try { state.Save(); return true; }
        catch (Exception e) { Warn("无法保存本机设置。\n" + e.Message); return false; }
    }

    private void Warn(string message) => MessageBox.Show(this, message, "TagSprig",
        MessageBoxButton.OK, MessageBoxImage.Information);

    private static SolidColorBrush BrushOf(string hex) => new((Color)ColorConverter.ConvertFromString(hex));
    private static void SetBrush(Control control, DependencyProperty property, string name) =>
        control.SetResourceReference(property, name);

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
        PlacementTarget = target, Placement = PlacementMode.Bottom, FontFamily = new FontFamily("Microsoft YaHei UI"),
        FontSize = 13, MinWidth = 156, Padding = new Thickness(5), Background = Brushes.White
    };

    private static void Option(ContextMenu menu, string label, Action select, bool active = false)
    {
        var item = new MenuItem { Header = new TextBlock { Text = label }, Padding = new Thickness(9, 7, 10, 7), IsChecked = active };
        item.Click += (_, _) => select();
        menu.Items.Add(item);
    }

    private Button NavButton(string text, string glyph, bool selected, Action click)
    {
        Button b = ActionButton(text, click, glyph);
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

    private void Sidebar()
    {
        Sections.Children.Clear();
        Sources.Children.Clear();
        string[] names = ["照片", "筛选组", "修图助手", "最近访问", "最近回收"];
        string[] icons = ["\uEB9F", "\uE8B7", "\uE790", "\uE823", "\uE74D"];
        foreach (Page p in Enum.GetValues<Page>())
            Sections.Children.Add(NavButton(names[(int)p], icons[(int)p],
                page == p && (p != Page.Photos || folder == ""), () => Navigate(p)));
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
            menu.Items.Add(new Separator());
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

    private void Navigate(Page next, string dir = "", Filter? preset = null)
    {
        page = next;
        folder = dir;
        filter = (preset ?? new Filter()) with { Scope = dir };
        Search.Text = filter.Query;
        Sidebar();
        Tools.Children.Clear();
        Panel.Children.Clear();
        bool grid = page is Page.Photos or Page.Recent or Page.Trash;
        Filters.Visibility = page == Page.Photos ? Visibility.Visible : Visibility.Collapsed;
        Gallery.Visibility = grid ? Visibility.Visible : Visibility.Collapsed;
        PanelScroll.Visibility = grid ? Visibility.Collapsed : Visibility.Visible;
        Empty.Visibility = Visibility.Collapsed;
        Counter.Text = "";
        Heading.Text = page switch
        {
            Page.Groups => "筛选组", Page.Retouch => "修图助手", Page.Recent => "最近访问", Page.Trash => "最近回收",
            _ => dir == "" ? "照片" : Category(dir) is { } kind ?
                (samples && kind == PhotoSource.Camera ? "示例相册" : CollectionName(kind)) : new DirectoryInfo(dir).Name
        };
        if (page == Page.Groups) ShowGroups();
        if (page == Page.Retouch) ShowRetouch();
        if (grid)
        {
            Gallery.ItemsSource = null;
            BuildChips();
            RefreshGallery();
        }
        PanelScroll.ScrollToTop();
    }

    private void StartScan()
    {
        index?.Stop.Cancel();
        index = new PhotoIndex(engine, data);
        var current = index;
        var configured = state.Folders.ToDictionary(p => p, FolderKind, StringComparer.OrdinalIgnoreCase);
        if (samples) configured[LibraryState.Samples] = PhotoSource.Camera;
        var edits = new Dictionary<string, PhotoSource>(StringComparer.OrdinalIgnoreCase);
        foreach (var (path, value) in state.SourceEdits)
            if (Enum.TryParse<PhotoSource>(value, out var source)) edits[path] = source;
        var sourceSettings = new LibraryState { Folders = [..state.Folders], AllDrives = state.AllDrives };
        _ = Task.Run(async () =>
        {
            try
            {
                string[] roots = samples ? [..configured.Keys] : PhotoIndex.Roots(sourceSettings).ToArray();
                await current.ScanAsync(roots, samples, configured, edits);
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
        ProgressText.Text = index.Paused ? "已暂停扫描" : finished ? index.Status :
            index.Enumerating ? $"已找到 {total:N0} 张" : $"识别 {index.Done:N0} / {total:N0}";
        StatusIcon.Text = index.Paused ? "\uE769" : finished ? "\uE73E" : "\uE895";
        ScanStatus.ToolTip = index.Status + $"\n画面识别{(engine.HasModel ? "可用" : "不可用")} · 文字识别{(engine.HasOcr ? "可用" : "不可用")}";
        Progress.Visibility = finished ? Visibility.Collapsed : Visibility.Visible;
        Progress.IsIndeterminate = !index.Paused && index.Enumerating;
        Progress.Maximum = Math.Max(1, total);
        Progress.Value = index.Done;
        if (finished) pulse.Stop();
        if (!index.Paused && page == Page.Photos && !searchRunning &&
            (total != lastCount || finished || (filter.Full != "" && index.Done != lastDone) || index.Done - lastDone >= 50))
            RefreshGallery(false);
    }

    private void SourceMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor((Button)sender);
        if (!samples) Option(menu, "自动查找截图、相机照片和游戏拍照", () =>
        {
            state.AllDrives = !state.AllDrives;
            Save(); StartScan(); Navigate(Page.Photos);
        }, state.AllDrives);
        foreach (var (kind, name, _) in Collections)
            Option(menu, "添加到" + name + "…", () => PickFolder(kind));
        Option(menu, "重新扫描", () => { StartScan(); Navigate(Page.Photos); });
        menu.IsOpen = true;
    }

    private void StatusMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor((Button)sender);
        if (!index.Finished) Option(menu, index.Paused ? "继续扫描" : "暂停扫描", () => { index.Paused = !index.Paused; Report(); });
        Option(menu, "重新扫描", () => StartScan());
        Option(menu, "本机识别详情", () => Warn($"{index.Status}\n已识别 {index.Done:N0} / {index.Items.Count:N0} 张\n" +
            $"画面识别  {(engine.HasModel ? "可用" : "未加载模型")}\n文字识别  {(engine.HasOcr ? "可用" : "未安装识别语言")}\n\n照片和索引仅在本机使用。\n{data}"));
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

    private void ApplyTheme(int theme)
    {
        state.Theme = (uint)theme < Themes.Length ? theme : 0;
        var choice = Themes[state.Theme];
        Application.Current.Resources["Accent"] = BrushOf(choice.Accent);
        Application.Current.Resources["Tint"] = BrushOf(choice.Tint);
    }

    private void ThemeMenu(object sender, RoutedEventArgs e)
    {
        var menu = MenuFor((Button)sender);
        foreach (var (theme, i) in Themes.Select((t, i) => (t, i)))
            Option(menu, theme.Name, () => { ApplyTheme(i); Save(); }, state.Theme == i);
        menu.IsOpen = true;
    }

    private void Shortcut(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.F && Keyboard.Modifiers == ModifierKeys.Control) { Search.Focus(); Search.SelectAll(); e.Handled = true; }
        if (e.Key == Key.Escape && page == Page.Photos) Navigate(Page.Photos, folder);
        if (e.Key == Key.F5) { StartScan(); Navigate(Page.Photos, folder, filter); }
    }

    private void Exit(object sender, RoutedEventArgs e) => Close();
    private void Minimize(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    private void Maximize(object sender, RoutedEventArgs e) =>
        WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
}
