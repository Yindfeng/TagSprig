using System;
using System.IO;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Threading;
using Microsoft.Win32;

namespace TagSprig;

internal sealed partial class CalendarPage
{
    private Button Action(string title, Action run, bool primary = false)
    {
        var button = new Button { Style = (Style)FindResource(primary ? "Primary" : "Action"), Content = title };
        button.Click += (_, _) => run();
        return button;
    }

    private Window Dialog(string title, int width, int height, UIElement content)
    {
        var window = new Window { Owner = host, Title = title, Content = content,
            Width = Math.Min(width, host.ActualWidth), Height = Math.Min(height, host.ActualHeight),
            MinWidth = 340, MinHeight = Math.Min(height, 240), FontFamily = host.FontFamily,
            Icon = host.Icon, ShowInTaskbar = false, WindowStartupLocation = WindowStartupLocation.CenterOwner };
        window.SetResourceReference(BackgroundProperty, "Paper");
        window.SetResourceReference(ForegroundProperty, "Ink");
        Prompt.Frame(window);
        return window;
    }

    private async Task<bool> Change(Action action)
    {
        if (writing) return false;
        writing = true;
        try
        {
            await Task.Run(action);
            if (!stopped && IsVisible) Select(selected);
            return true;
        }
        catch (Exception ex)
        {
            if (!stopped) Error(ex is ArgumentException ? ex.Message : "未能保存修改，请检查文件或可用空间。");
            return false;
        }
        finally { writing = false; }
    }

    private void ChoosePhoto(object sender, RoutedEventArgs e)
    {
        var date = selected;
        var menu = new ContextMenu { PlacementTarget = (Button)sender, Placement = PlacementMode.Bottom };
        var browse = new MenuItem { Header = "从照片库选择" };
        var file = new MenuItem { Header = "从电脑选择…" };
        browse.Click += async (_, _) =>
        {
            string[] paths = await library();
            if (stopped) return;
            if (paths.Length == 0) { Error("照片库暂无照片，可从电脑选择。"); return; }
            var wall = new PhotoWall { VerticalAlignment = VerticalAlignment.Top };
            var scroll = new ScrollViewer { Content = wall, Margin = new Thickness(16),
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
            var picker = Dialog("从照片库选择", 720, 540, scroll);
            wall.Attach(scroll, 1);
            scroll.SizeChanged += (_, _) => wall.MinHeight = Math.Max(0,scroll.ViewportHeight);
            wall.Open = i => { picker.Close(); AttachFile(date, paths[i]); };
            picker.Loaded += (_, _) => wall.SetPhotos(paths, new DateTime[paths.Length], false, true);
            picker.ShowDialog();
        };
        file.Click += (_, _) =>
        {
            var picker = new OpenFileDialog { Filter = "照片|*.jpg;*.jpeg;*.png;*.bmp;*.webp;*.tif;*.tiff;*.heic;*.gif;*.avif|所有文件|*.*" };
            if (picker.ShowDialog(host) == true) AttachFile(date, picker.FileName);
        };
        menu.Items.Add(browse);
        menu.Items.Add(file);
        menu.IsOpen = true;
    }

    private async void AttachFile(DateOnly date, string path)
    {
        if (writing) { Error("上一项修改正在保存，请稍后再试。"); return; }
        if (await Change(() => store.Put(date, path)) && date != selected && IsVisible) Select(date);
    }

    private static string? SinglePhoto(IDataObject data) =>
        data.GetData(DataFormats.FileDrop) is string[] { Length: 1 } paths && PhotoLibrary.IsPhoto(paths[0]) ? paths[0] : null;

    private void DragPhoto(object sender, DragEventArgs e)
    {
        e.Handled = true;
        e.Effects = SinglePhoto(e.Data) != null && e.AllowedEffects.HasFlag(DragDropEffects.Copy)
            ? DragDropEffects.Copy : DragDropEffects.None;
        if (sender is Button b && e.Effects == DragDropEffects.Copy && b.Opacity == 1)
        {
            b.Opacity = .72;
            b.DragLeave += EndDrag;
        }
    }

    private void EndDrag(object sender, DragEventArgs e)
    {
        if (sender is not Button b) return;
        b.DragLeave -= EndDrag;
        b.ClearValue(OpacityProperty);
    }

    private void DropPhoto(object sender, DragEventArgs e)
    {
        DragPhoto(sender,e);
        EndDrag(sender,e);
        if (e.Effects == DragDropEffects.Copy && SinglePhoto(e.Data) is string path)
            AttachFile((sender as Button)?.Tag is DateOnly day ? day : selected, path);
    }

    private async void RemovePhoto(object sender, RoutedEventArgs e)
    {
        var date = selected;
        await Change(() => store.RemovePhoto(date));
    }

    private void Enlarge(object sender, RoutedEventArgs e)
    {
        if (large == null) return;
        var photo = new Image { Source = large, Stretch = Stretch.Uniform };
        var window = Dialog(DateTitle.Text, 1050, 800, photo);
        photo.MouseDown += (_, _) => window.Close();
        window.ContentRendered += (_,_) => Motion.From(Cover,photo);
        window.ShowDialog();
    }

    private async void WriteJournal(object sender, RoutedEventArgs e)
    {
        if (writing) return;
        var date = selected;
        string original = journal;
        string? draft;
        try { draft = await Task.Run(() => store.Draft(date)); }
        catch (Exception) { Error("暂时无法读取草稿"); return; }
        if (stopped || date != selected || !IsVisible || !host.IsEnabled) return;
        var panel = new DockPanel { Margin = new Thickness(22) };
        var dialog = Dialog(DateTitle.Text + "  ·  日记", 540, 440, panel);
        var actions = new DockPanel { Margin = new Thickness(0,16,0,0) };
        DockPanel.SetDock(actions, Dock.Bottom);
        panel.Children.Add(actions);
        var status = new TextBlock { Text = draft != null ? "已恢复草稿" : "", Style = (Style)FindResource("Caption") };
        var input = new TextBox { AcceptsReturn = true, TextWrapping = TextWrapping.Wrap, FontSize = 16,
            BorderThickness = new Thickness(0), Padding = new Thickness(15), VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            Text = draft ?? original, MaxLength = 20000 };
        input.SetResourceReference(ForegroundProperty,"Ink");
        input.SetResourceReference(TextBox.CaretBrushProperty,"Ink");
        input.Background = System.Windows.Media.Brushes.Transparent;
        var paper = new Border { CornerRadius = new CornerRadius(12), Child = input };
        paper.SetResourceReference(Border.BackgroundProperty, "Surface");
        panel.Children.Add(paper);
        var debounce = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(450) };
        Task pending = Task.CompletedTask;
        bool finished = false, busy = false;
        void FlushDraft()
        {
            debounce.Stop();
            string text = input.Text;
            // Serialize edits for this date even when a disk write outlasts the next keystroke.
            pending = pending.ContinueWith(_ => store.Draft(date, text == original ? null : text),
                TaskScheduler.Default);
        }
        debounce.Tick += async (_, _) =>
        {
            FlushDraft();
            try { await pending; status.Text = input.Text == original ? "" : "草稿已保留"; }
            catch (Exception) { status.Text = "草稿保存失败"; }
        };
        input.TextChanged += (_, _) => { debounce.Stop(); debounce.Start(); status.Text = ""; };
        dialog.Closing += (_, args) =>
        {
            if (finished) return;
            if (busy) { args.Cancel = true; return; }
            try
            {
                if (debounce.IsEnabled) FlushDraft();
                pending.GetAwaiter().GetResult();
            }
            catch (Exception) { status.Text = "草稿保存失败"; args.Cancel = true; }
        };
        async void Commit(bool remove)
        {
            string text = input.Text;
            if (!remove && string.IsNullOrWhiteSpace(text)) { status.Text = "请先写下内容"; return; }
            if (remove && Prompt.Show(dialog, "删除这篇日记？照片和提醒将保留。", "日记",
                MessageBoxButton.OKCancel) != MessageBoxResult.OK) return;
            debounce.Stop();
            busy = true;
            panel.IsEnabled = false;
            try { await pending; } catch (Exception) { /* Save the live text directly. */ }
            finished = await Change(() => {
                if (remove) store.RemoveNote(date);
                else store.SaveNote(date,text);
                store.Draft(date,null);
            });
            busy = false;
            panel.IsEnabled = true;
            if (finished) dialog.Close();
            else debounce.Start();
        }
        var save = Action("保存", () => Commit(false), true);
        DockPanel.SetDock(save, Dock.Right);
        actions.Children.Add(save);
        var discard = Action("放弃修改", async () =>
        {
            debounce.Stop();
            busy = true;
            panel.IsEnabled = false;
            try { await pending; } catch (Exception) { }
            try { await Task.Run(() => store.Draft(date,null)); finished = true; dialog.Close(); }
            catch (Exception) { status.Text = "暂时无法放弃草稿"; }
            finally { busy = false; panel.IsEnabled = true; }
        });
        DockPanel.SetDock(discard, Dock.Right);
        actions.Children.Add(discard);
        if (original != "") actions.Children.Add(Action("删除", () => Commit(true)));
        actions.Children.Add(status);
        dialog.Loaded += (_, _) => { input.Focus(); input.CaretIndex = input.Text.Length; };
        Motion.Turn(Book,-12);
        dialog.ShowDialog();
        if (!stopped && IsVisible && date == selected) LoadDay(date);
    }
}
