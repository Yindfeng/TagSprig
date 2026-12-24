using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Win32;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private ReferenceWindow? floating;
    private Button? retouchNotice;

    private void ShowRetouch()
    {
        if (retouchNotice != null) Body.Children.Remove(retouchNotice);
        bool active = floating != null;
        bool hasReference = state.Reference.Length > 0;
        int count = state.Queue.Count;
        if (active)
        {
            Counter.Text = "会话进行中";
            Tools.Children.Add(ActionButton("结束会话", () => floating?.Close(), "\uE71A", "Primary"));
        }
        else
        {
            if (hasReference || count > 0)
                Tools.Children.Add(ActionButton("清除选图", () =>
                {
                    state.Reference = "";
                    state.Queue.Clear();
                    SaveSelection();
                }));
            var start = ActionButton("开始会话", StartSession, "\uE768", "Primary");
            start.IsEnabled = hasReference && count is >= 1 and <= 10;
            Tools.Children.Add(start);
        }

        Panel.Children.Add(new TextBlock
        {
            Text = active ? "在置顶小窗里选择编辑器，再点一张待修图。修图和导出在编辑器中完成。"
                          : "固定一张参考图，再添加 1～10 张待修图。也可以在照片页右键选图。",
            Foreground = (Brush)FindResource("Muted"), TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 20)
        });
        var layout = new Grid();
        layout.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        layout.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1.1, GridUnitType.Star) });
        var reference = new StackPanel { Margin = new Thickness(0, 0, 13, 0) };
        var queue = new StackPanel { Margin = new Thickness(13, 0, 0, 0) };
        Grid.SetColumn(queue, 1);
        layout.Children.Add(reference);
        layout.Children.Add(queue);
        Panel.Children.Add(layout);

        reference.Children.Add(Section("参考图", hasReference ? "换参考图" : "", () => PickPhotos(false)));
        if (hasReference)
        {
            reference.Children.Add(PreviewPhoto(state.Reference, 268));
            reference.Children.Add(FileLabel(state.Reference));
        }
        else reference.Children.Add(ChooseCard("选择参考图", "\uE718", () => PickPhotos(false)));

        queue.Children.Add(Section($"待修队列 · {count}/10", !active && count is > 0 and < 10 ? "添加照片" : "",
                                   () => PickPhotos(true)));
        if (count == 0) queue.Children.Add(ChooseCard("添加待修图", "\uE8B9", () => PickPhotos(true)));
        for (int i = 0; i < count; i++)
        {
            int position = i;
            string path = state.Queue[i];
            var row = new DockPanel { Margin = new Thickness(0, 0, 0, 12) };
            row.Children.Add(new TextBlock { Text = $"{i + 1:00}", Width = 31, FontWeight = FontWeights.SemiBold,
                VerticalAlignment = VerticalAlignment.Center, Foreground = (Brush)FindResource("Muted") });
            row.Children.Add(PreviewPhoto(path, 56, 72));
            if (!active)
            {
                var more = new Button { Content = "\uE712", FontFamily = new FontFamily("Segoe MDL2 Assets"),
                    Style = (Style)FindResource("Action"), ToolTip = "调整顺序或移除", VerticalAlignment = VerticalAlignment.Center };
                var menu = MenuFor(more);
                if (i > 0) Option(menu, "向上移", () => MovePhoto(position, position - 1));
                if (i + 1 < count) Option(menu, "向下移", () => MovePhoto(position, position + 1));
                Option(menu, "移出队列", () => MovePhoto(position, -1));
                more.Click += (_, _) => menu.IsOpen = true;
                DockPanel.SetDock(more, Dock.Right);
                row.Children.Add(more);
            }
            var name = FileLabel(path);
            name.Margin = new Thickness(13, 0, 0, 0);
            row.Children.Add(name);
            queue.Children.Add(row);
        }
    }

    private DockPanel Section(string title, string action, Action click)
    {
        var row = new DockPanel { Height = 40, Margin = new Thickness(0, 0, 0, 10) };
        if (action.Length > 0)
        {
            var button = ActionButton(action, click);
            SetBrush(button, ForegroundProperty, "Accent");
            DockPanel.SetDock(button, Dock.Right);
            row.Children.Add(button);
        }
        row.Children.Add(new TextBlock { Text = title, FontSize = 17, FontWeight = FontWeights.SemiBold,
            VerticalAlignment = VerticalAlignment.Center });
        return row;
    }

    private Border ChooseCard(string label, string icon, Action click)
    {
        var button = ActionButton(label, click, icon);
        button.FontSize = 15;
        button.FontWeight = FontWeights.SemiBold;
        SetBrush(button, ForegroundProperty, "Accent");
        return new Border { Child = button, CornerRadius = new CornerRadius(14), Height = 268, Background = (Brush)Application.Current.FindResource("Surface") };
    }

    private static TextBlock FileLabel(string path) => new()
    {
        Text = Path.GetFileName(path), ToolTip = path, TextTrimming = TextTrimming.CharacterEllipsis,
        VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 10, 0, 0)
    };

    private static Border PreviewPhoto(string path, double height, double width = double.NaN)
    {
        bool full = double.IsNaN(width);
        var photo = new Border { CornerRadius = new CornerRadius(full ? 14 : 9) };
        photo.Loaded += async (_, _) =>
        {
            var image = await ReferenceWindow.ReadPhotoAsync(path, full ? 1000 : 170);
            if (image == null) photo.Child = new TextBlock { Text = "无法读取", FontSize = 12,
                HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            else photo.Background = new ImageBrush(image) { Stretch = full ? Stretch.Uniform : Stretch.UniformToFill };
        };
        return new Border { Child = photo, Background = (Brush)Application.Current.FindResource("Surface"), Height = height, Width = width,
            CornerRadius = photo.CornerRadius };
    }

    private void PickPhotos(bool queue)
    {
        var dialog = new OpenFileDialog { Title = queue ? $"添加待修图（还可选 {10 - state.Queue.Count} 张）" : "选择参考图",
            Filter = ReferenceWindow.PhotoFilter, Multiselect = queue };
        if (dialog.ShowDialog(this) != true) return;
        if (queue) AddPhotos(dialog.FileNames);
        else SetReference(dialog.FileName);
    }

    private void SetReference(string path)
    {
        if (!PhotoLibrary.IsPhoto(path) || !File.Exists(path)) { Warn("请选择可读取的照片。"); return; }
        if (state.Queue.Contains(path, StringComparer.OrdinalIgnoreCase))
        {
            Warn("这张照片已在待修队列里，请选择另一张参考图。");
            return;
        }
        if (floating != null) { _ = floating.ChangeReferenceAsync(path); return; }
        RememberReference(path);
    }

    private void RememberReference(string path)
    {
        state.Reference = path;
        SaveSelection("已设为参考图");
    }

    private void AddToQueue(string path) => AddPhotos([path]);

    private void AddPhotos(string[] paths)
    {
        if (floating != null) { Warn("请先结束当前会话，再调整待修队列。"); return; }
        if (paths.Any(path => !PhotoLibrary.IsPhoto(path) || !File.Exists(path)))
        {
            Warn("请选择可读取的照片。");
            return;
        }
        if (paths.Contains(state.Reference, StringComparer.OrdinalIgnoreCase))
        {
            Warn("参考图不能同时加入待修队列。");
            return;
        }
        var additions = paths.Except(state.Queue, StringComparer.OrdinalIgnoreCase).ToArray();
        if (additions.Length == 0) { Warn("选中的照片已在队列里。"); return; }
        if (additions.Length + state.Queue.Count > 10) { Warn("待修队列最多可放 10 张照片。"); return; }
        state.Queue.AddRange(additions);
        SaveSelection($"已加入待修队列 · {state.Queue.Count}/10");
    }

    private void MovePhoto(int from, int to)
    {
        string path = state.Queue[from];
        state.Queue.RemoveAt(from);
        if (to >= 0) state.Queue.Insert(to, path);
        SaveSelection();
    }

    private void SaveSelection(string notice = "")
    {
        Save();
        if (page == Page.Retouch) RefreshSession();
        else if (notice != "") ShowRetouchNotice(notice);
    }

    private async void ShowRetouchNotice(string text)
    {
        if (retouchNotice != null) Body.Children.Remove(retouchNotice);
        var link = ActionButton(text + "   ·   查看", () => Navigate(Page.Retouch), "\uE790", "Primary");
        retouchNotice = link;
        link.HorizontalAlignment = HorizontalAlignment.Center;
        link.VerticalAlignment = VerticalAlignment.Bottom;
        link.Margin = new Thickness(0, 0, 0, 20);
        Body.Children.Add(link);
        await Task.Delay(2400);
        Body.Children.Remove(link);
        if (retouchNotice == link) retouchNotice = null;
    }

    private void RefreshSession()
    {
        Tools.Children.Clear();
        Panel.Children.Clear();
        Counter.Text = "";
        ShowRetouch();
    }

    private void StartSession()
    {
        if (floating != null || state.Queue.Count is < 1 or > 10) return;
        if (state.Queue.Append(state.Reference).Any(p => !PhotoLibrary.IsPhoto(p) || !File.Exists(p)))
        {
            Warn("有照片已无法访问，请重新选择。");
            return;
        }
        floating = new ReferenceWindow(state.Reference, state.Queue, Track, RememberReference, state.Editor,
            editor => { state.Editor = editor; Save(); });
        floating.Closed += (_, _) =>
        {
            floating = null;
            if (!closed && page == Page.Retouch) RefreshSession();
        };
        floating.Show();
        RefreshSession();
    }
}
