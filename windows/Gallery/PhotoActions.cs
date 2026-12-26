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
        TileMenu(target, pointer, tile);
    }

    private void TileMenu(FrameworkElement target, bool pointer, Tile tile)
    {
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
            if (page == Page.Photos && filterStop == null)
                Option(menu, "查找相似照片", () => ShowSearch(path));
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
            Motion.Turn(Sections.Children[(int)Page.Trash] as Button ?? AddButton, 4);
                    };
                    move.Items.Add(choice);
                }
                menu.Items.Add(move);
            }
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
        if (Prompt.Show(this, $"将「{Path.GetFileName(path)}」移入最近回收？\n\n仅在 tagsprig 中隐藏，并保留本机恢复副本。磁盘上的原图不变。",
            "最近回收", MessageBoxButton.OKCancel, MessageBoxImage.Question, MessageBoxResult.Cancel) != MessageBoxResult.OK) return;
        changingTrash = true;
        try
        {
            await state.RecycleAsync(path, data);
            Save(); RefreshGallery(false);
            Motion.Turn(Sections.Children[(int)Page.Trash] as Button ?? AddButton, 4);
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
            var restored = await state.RestoreAsync(item);
            if (restored != item.Original)
            {
                var dir = Path.GetDirectoryName(restored)!;
                if (!state.Folders.Contains(dir, StringComparer.OrdinalIgnoreCase)) state.Folders.Add(dir);
                Warn("已另存恢复副本，原位置的文件未改动。\n" + restored);
            }
            if (Save()) LibraryState.DiscardCopy(item, data);
            Motion.Fade(Gallery);
            Sidebar();
            StartScan();
            RefreshGallery(false);
        }
        catch (Exception ex) { Warn("还原时遇到问题。\n" + ex.Message); }
        finally { changingTrash = false; }
    }
}
