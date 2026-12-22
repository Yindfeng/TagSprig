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
using System.Windows.Media.Imaging;
using Microsoft.Win32;

namespace TagSprig;

internal sealed partial class ReferenceWindow : Window
{
    private sealed record Tile(int Number, string Path, BitmapSource? Thumbnail)
    {
        public string Name => System.IO.Path.GetFileName(Path);
        public bool Available => Thumbnail != null;
    }

    private readonly string[] paths;
    private readonly Action<string> onOpened;
    private readonly Action<string> onReferenceChanged;
    private readonly Action<string>? onEditorChanged;
    private const string DefaultViewer = "default";
    private string editor = "";
    private int referenceRequest;
    private double imageHeight;
    private double frameHeight;

    internal ReferenceWindow(string referencePath, IReadOnlyList<string> queue, Action<string> onOpened,
                             Action<string> onReferenceChanged, string editorPath = "",
                             Action<string>? onEditorChanged = null)
    {
        InitializeComponent();
        paths = queue.ToArray();
        this.onOpened = onOpened;
        this.onReferenceChanged = onReferenceChanged;
        this.onEditorChanged = onEditorChanged;
        if (editorPath == DefaultViewer || ValidEditor(editorPath)) SetEditor(editorPath, false);
        QueueTitle.Text = $"待修队列 · {paths.Length}";
        var area = SystemParameters.WorkArea;
        Left = area.Right - Width - 24;
        Top = area.Top + 40;
        Loaded += async (_, _) =>
        {
            frameHeight = ActualHeight - Preview.ActualHeight - Preview.Margin.Top - Preview.Margin.Bottom - Rail.Height;
            MinHeight = frameHeight + Rail.Height + 120;
            var reference = LoadReferenceAsync(referencePath, false);
            for (int i = 0; i < paths.Length && IsLoaded; i++)
            {
                var thumbnail = await ReadPhotoAsync(paths[i], 180);
                if (IsLoaded) Queue.Items.Add(new Tile(i + 1, paths[i], thumbnail));
            }
            await reference;
        };
    }

    internal static async Task<BitmapSource?> ReadPhotoAsync(string path, int width)
    {
        if (!PhotoLibrary.IsPhoto(path)) return null;
        try { return await Task.Run(() => PhotoLibrary.LoadPreview(path, width)); }
        catch (Exception) { return null; } // Missing photo, invalid image or unavailable Windows codec.
    }

    internal Task ChangeReferenceAsync(string path) => LoadReferenceAsync(path, true);

    private async Task LoadReferenceAsync(string path, bool notify)
    {
        int request = ++referenceRequest;
        if (paths.Contains(path, StringComparer.OrdinalIgnoreCase))
        {
            Alert("这张照片已在待修队列里，请另选一张参考图。");
            return;
        }
        var image = await ReadPhotoAsync(path, 1600);
        if (request != referenceRequest || !IsLoaded) return;
        if (image == null)
        {
            Alert("无法读取这张参考图，请换一张照片。");
            return;
        }
        ReferenceImage.ImageSource = image;
        Preview.ToolTip = Path.GetFileName(path);
        if (notify) onReferenceChanged(path);
    }

    internal const string PhotoFilter = "照片|*.jpg;*.jpeg;*.jfif;*.jpe;*.png;*.bmp;*.gif;*.tif;*.tiff;*.webp;*.heic;*.heif;*.avif;*.cr2;*.cr3;*.nef;*.arw;*.dng";

    private async void PickReference(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFileDialog
        {
            Title = "更换参考图",
            Filter = PhotoFilter
        };
        if (dialog.ShowDialog(this) == true) await ChangeReferenceAsync(dialog.FileName);
    }

    private void ShowEditorMenu(object sender, RoutedEventArgs e)
    {
        var menu = EditorButton.ContextMenu!;
        menu.PlacementTarget = EditorButton;
        menu.Placement = PlacementMode.Bottom;
        menu.IsOpen = true;
    }

    private static bool ValidEditor(string path) => !string.IsNullOrEmpty(path) &&
        char.IsAsciiLetter(path[0]) && Path.IsPathFullyQualified(path) &&
        Path.GetExtension(path).Equals(".exe", StringComparison.OrdinalIgnoreCase) && File.Exists(path);

    private void SetEditor(string path, bool remember = true)
    {
        editor = path;
        EditorName.Text = path switch
        {
            "" => "选择编辑器",
            DefaultViewer => "系统默认应用",
            _ => Path.GetFileNameWithoutExtension(path)
        };
        EditorButton.ToolTip = path is "" or DefaultViewer ? "选择打开待修图的应用" : path;
        if (remember) onEditorChanged?.Invoke(path);
    }

    private void UseDefault(object sender, RoutedEventArgs e) => SetEditor(DefaultViewer);

    private void PickEditor(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFileDialog
        {
            Title = "选取已安装的修图应用",
            Filter = "应用程序|*.exe",
            InitialDirectory = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles)
        };
        if (dialog.ShowDialog(this) != true) return;
        if (!ValidEditor(dialog.FileName))
        {
            Alert("请选择本机修图应用的 .exe 文件。");
            return;
        }
        SetEditor(dialog.FileName);
    }

    private void OpenPhoto(object sender, RoutedEventArgs e)
    {
        var button = (RadioButton)sender;
        if (editor != DefaultViewer && !ValidEditor(editor))
        {
            button.IsChecked = false;
            if (editor.Length > 0) SetEditor("");
            ShowEditorMenu(sender, e);
            return;
        }
        var tile = (Tile)button.DataContext;
        if (!tile.Available || !Path.IsPathFullyQualified(tile.Path) || !File.Exists(tile.Path))
        {
            Alert("找不到这张待修图，请检查原文件。");
            return;
        }
        try
        {
            bool shell = editor == DefaultViewer;
            var start = new ProcessStartInfo(shell ? tile.Path : editor) { UseShellExecute = shell };
            if (!shell) start.ArgumentList.Add(tile.Path);
            using var process = Process.Start(start);
        }
        catch (Exception)
        {
            Alert("无法打开这张照片，请检查应用或更换编辑器。");
            return;
        }
        onOpened(tile.Path);
        if (Rail.IsVisible) ToggleQueue(sender, e);
    }

    private void ToggleQueue(object sender, RoutedEventArgs e)
    {
        bool show = Rail.Visibility == Visibility.Collapsed;
        Rail.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
        Chevron.Text = show ? "\uE70E" : "\uE70D";
        ResizePanel(show ? Rail.Height : -Rail.Height);
    }

    private void ToggleReference(object sender, RoutedEventArgs e)
    {
        bool show = Preview.Visibility == Visibility.Collapsed;
        if (!show) imageHeight = Preview.ActualHeight + Preview.Margin.Top + Preview.Margin.Bottom;
        Preview.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
        VisibilityButton.Content = show ? "隐藏" : "显示";
        ResizePanel(show ? imageHeight : -imageHeight);
    }

    // Keep the reference at the same scale as the queue folds and unfolds.
    private void ResizePanel(double delta)
    {
        bool hidden = Preview.Visibility == Visibility.Collapsed;
        double controls = frameHeight + (Rail.Visibility == Visibility.Visible ? Rail.Height : 0);
        double height = hidden ? controls : ActualHeight + delta;
        MaxHeight = double.PositiveInfinity;
        MinHeight = hidden ? controls : controls + 120;
        Height = height;
        if (hidden) MaxHeight = height;
        var area = SystemParameters.WorkArea;
        if (area.Contains(new Point(Left, Top)) && Top + height > area.Bottom)
            Top = Math.Max(area.Top, area.Bottom - height);
    }

    private void ScrollQueue(object sender, MouseWheelEventArgs e)
    {
        Rail.ScrollToHorizontalOffset(Rail.HorizontalOffset - Math.Sign(e.Delta) * 85);
        e.Handled = true;
    }

    private void Alert(string message) => MessageBox.Show(this, message, "TagSprig", MessageBoxButton.OK,
                                                          MessageBoxImage.Information);

    private void DragWindow(object sender, MouseButtonEventArgs e)
    {
        if (e.LeftButton == MouseButtonState.Pressed) DragMove();
    }

    private void EndSession(object sender, RoutedEventArgs e) => Close();
}
