using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private void OpenPhoto(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).DataContext is not Tile tile) return;
        if (tile.Recovery != null) { Restore(tile.Recovery); return; }
        OpenPath(tile.Path);
    }

    private void OpenPath(string path, bool remember = true)
    {
        try
        {
            if (!PhotoLibrary.IsPhoto(path) || !File.Exists(path)) throw new IOException("原图不可访问。");
            Process.Start(new ProcessStartInfo(path) { UseShellExecute = true });
            if (remember) Track(path);
        }
        catch (Exception ex) { Warn("无法打开照片。\n" + ex.Message); }
    }

    private void Track(string path)
    {
        state.Record(path);
        Save();
        if (page == Page.Recent) RefreshGallery();
    }

    private void PhotoMenu(object sender, RoutedEventArgs e) => TileMenu((Button)sender, false);

    private void ContextPhoto(object sender, MouseButtonEventArgs e)
    {
        e.Handled = true;
        TileMenu((Button)sender, true);
    }

    private void TileMenu(Button target, bool pointer)
    {
        if (target.DataContext is not Tile tile) return;
        string path = tile.Path;
        var menu = MenuFor(target);
        if (pointer) menu.Placement = PlacementMode.MousePoint;
        if (tile.Recovery is Recycled recovery)
        {
            Option(menu, "还原", () => Restore(recovery));
            Option(menu, "查看恢复副本", () => OpenPath(path, false));
        }
        else
        {
            Option(menu, "设为参考图", () => SetReference(path));
            Option(menu, "加入待修队列", () => AddToQueue(path));
            menu.Items.Add(new Separator());
            if (index.Items.TryGetValue(path, out var entry))
            {
                var move = new MenuItem { Header = "更改照片分类", Padding = new Thickness(9,7,10,7) };
                foreach (var (kind, name, _) in Collections.Where(c => c.Source != PhotoSource.Folder))
                {
                    var choice = new MenuItem { Header = name, IsChecked = entry.Source == kind };
                    choice.Click += (_, _) =>
                    {
                        state.SourceEdits[path] = kind.ToString();
                        if (index.Items.TryGetValue(path, out var original))
                            index.Items[path] = original with { Source = kind };
                        Save(); RefreshGallery(false);
                    };
                    move.Items.Add(choice);
                }
                menu.Items.Add(move);
            }
            Option(menu, "编辑搜索词", () =>
            {
                var tags = Prompt("编辑搜索词", Path.GetFileName(path), state.Tags.GetValueOrDefault(path, ""));
                if (tags == null) return;
                if (tags == "") state.Tags.Remove(path);
                else state.Tags[path] = tags;
                Save(); RefreshGallery(false);
            });
            Option(menu, "在文件夹中显示", () =>
            {
                try { Process.Start("explorer.exe", "/select,\"" + path + "\""); }
                catch (Exception ex) { Warn(ex.Message); }
            });
            Option(menu, "移入最近回收", () => Recycle(path));
        }
        menu.IsOpen = true;
    }

    private bool changingTrash;
    private async void Recycle(string path)
    {
        if (changingTrash) return;
        if (MessageBox.Show(this, $"将「{Path.GetFileName(path)}」移入最近回收？\n\n仅在 TagSprig 中隐藏，并保留本机恢复副本。磁盘上的原图不变。",
            "最近回收", MessageBoxButton.OKCancel, MessageBoxImage.Question, MessageBoxResult.Cancel) != MessageBoxResult.OK) return;
        changingTrash = true;
        try
        {
            await state.RecycleAsync(path, data);
            Save(); RefreshGallery(false);
        }
        catch (Exception ex) { Warn("无法保存恢复副本。\n" + ex.Message); }
        finally { changingTrash = false; }
    }

    private async void Restore(Recycled item)
    {
        if (changingTrash) return;
        changingTrash = true;
        try
        {
            var restored = samples ? await state.RestoreAsync(item, Path.Combine(data, "Restored")) : await state.RestoreAsync(item);
            if (restored != item.Original)
            {
                var dir = Path.GetDirectoryName(restored)!;
                if (!state.Folders.Contains(dir, StringComparer.OrdinalIgnoreCase)) state.Folders.Add(dir);
                if (state.Tags.TryGetValue(item.Original, out var tags)) state.Tags[restored] = tags;
                Warn("已另存恢复副本，原位置的文件未改动。\n" + restored);
            }
            if (Save()) LibraryState.DiscardCopy(item, data);
            Sidebar();
            StartScan();
            RefreshGallery(false);
        }
        catch (Exception ex) { Warn("还原时遇到问题。\n" + ex.Message); }
        finally { changingTrash = false; }
    }

    private string? Prompt(string title, string description, string initial)
    {
        var dialog = new Window
        {
            Owner = this, Title = title, Width = 410, SizeToContent = SizeToContent.Height,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, ResizeMode = ResizeMode.NoResize,
            Background = Brushes.White, FontFamily = FontFamily, FontSize = 14, ShowInTaskbar = false
        };
        var panel = new StackPanel { Margin = new Thickness(24) };
        panel.Children.Add(new TextBlock { Text = description, TextWrapping = TextWrapping.Wrap, Margin = new Thickness(0, 0, 0, 14) });
        var box = new TextBox { Text = initial, Padding = new Thickness(10, 8, 10, 8), MaxLength = 250 };
        panel.Children.Add(box);
        var actions = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 18, 0, 0) };
        var cancel = ActionButton("取消", dialog.Close);
        cancel.IsCancel = true;
        var save = ActionButton("保存", () => dialog.DialogResult = true, "", "Primary");
        save.IsDefault = true;
        actions.Children.Add(cancel);
        actions.Children.Add(save);
        panel.Children.Add(actions);
        dialog.Content = panel;
        dialog.Loaded += (_, _) => { box.Focus(); box.SelectAll(); };
        return dialog.ShowDialog() == true ? box.Text.Trim() : null;
    }

    private void SaveGroup()
    {
        Filter preset = filter;
        if (preset.Full == "" && preset.Scope == "")
        {
            string? query = Prompt("新建筛选组", "输入搜索条件，例如「近7天的甜美系照片」", "");
            if (string.IsNullOrEmpty(query)) return;
            preset = new Filter(query);
        }
        var prefix = Category(preset.Scope) is { } source ? CollectionName(source) :
            preset.Scope == "" ? "" : new DirectoryInfo(preset.Scope).Name;
        if (preset.Location != "") prefix += " " + new DirectoryInfo(preset.Location).Name;
        string description = (prefix + " " + preset.Full).Trim();
        string? name = Prompt("保存筛选组", description, description);
        if (string.IsNullOrEmpty(name)) return;
        if (state.Groups.ContainsKey(name) && MessageBox.Show(this, $"更新已有筛选组「{name}」？", "保存筛选组",
            MessageBoxButton.YesNo) != MessageBoxResult.Yes) return;
        state.Groups[name] = preset;
        Save(); Navigate(Page.Groups);
    }

    private void ShowGroups()
    {
        Counter.Text = $"{state.Groups.Count} 组";
        Tools.Children.Add(ActionButton("新建筛选组", SaveGroup, "\uE710", "Primary"));
        if (state.Groups.Count == 0)
        {
            Empty.Visibility = Visibility.Visible;
            EmptyTitle.Text = "保存常用的搜索条件";
            EmptyDetail.Text = "选好时间、颜色或关键词后，点击「保存筛选」即可在这里复用。";
        }
        foreach (var (name, saved) in state.Groups)
        {
            var row = new DockPanel { Margin = new Thickness(0, 0, 0, 12) };
            var remove = ActionButton("", () =>
            {
                if (MessageBox.Show(this, $"移除筛选组「{name}」？", "筛选组", MessageBoxButton.OKCancel) != MessageBoxResult.OK) return;
                state.Groups.Remove(name); Save(); Navigate(Page.Groups);
            }, "\uE74D");
            remove.ToolTip = "移除筛选组";
            DockPanel.SetDock(remove, Dock.Right);
            row.Children.Add(remove);
            var open = ActionButton(name, () => Navigate(Page.Photos, saved.Scope, saved), "\uE8B7", "Chip");
            open.HorizontalContentAlignment = HorizontalAlignment.Left;
            open.Padding = new Thickness(18, 16, 18, 16);
            open.FontSize = 16;
            open.ToolTip = saved.Full;
            row.Children.Add(open);
            Panel.Children.Add(row);
        }
    }
}
