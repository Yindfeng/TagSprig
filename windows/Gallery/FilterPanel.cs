using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private PhotoFilter? applied;
    private readonly HashSet<string> matches = new(StringComparer.OrdinalIgnoreCase);
    private CancellationTokenSource? filterStop;
    private List<string> candidates = [];
    private int examined, unreadable;
    private Subject draftSubject;
    private static readonly int[] Days = [0,1,7,30,365];
    private static readonly string[] Times = ["时间","今天","近 7 天","近 30 天","近一年"];
    private static readonly string[] Shapes = ["画幅","横向","竖向","方形"];
    private static readonly string[] Sizes = ["大小","小于 1 MB","1 至 5 MB","5 MB 及以上"];

    private void ToggleFilters(object sender, RoutedEventArgs e)
    {
        FilterPanel.Visibility = FilterPanel.IsVisible ? Visibility.Collapsed : Visibility.Visible;
        if (FilterPanel.IsVisible && filterStop == null) ResetDraft();
    }

    private void ResetDraft()
    {
        TimeChoice.Content = Times[Array.IndexOf(Days,applied?.Days ?? 0)];
        ShapeChoice.Content = Shapes[applied?.Shape ?? 0];
        SizeChoice.Content = Sizes[applied?.Size ?? 0];
        FormatChoice.Content = applied?.Format is { Length: > 0 } kind ? kind : "格式";
        FolderText.Text = applied?.DirectoryText ?? "";
        PictureText.Text = applied?.Words ?? "";
        SelectSubject(applied?.Content ?? Subject.Any);
    }

    private void ChooseFilter(object sender, RoutedEventArgs e)
    {
        var button = (Button)sender;
        string[] values = button == TimeChoice ? Times : button == ShapeChoice ? Shapes : button == SizeChoice ? Sizes :
            ["格式", ..index.Items.Values.Select(x => x.Photo.Kind).Distinct().Order()];
        var menu = MenuFor(button);
        foreach (string value in values)
        {
            string label = value == values[0] ? "全部" : value;
            Option(menu,label,() => button.Content = value, Equals(button.Content,value));
        }
        menu.IsOpen = true;
    }

    private void SelectSubject(Subject subject)
    {
        draftSubject = subject;
        foreach (Button b in SubjectChoices.Children)
        {
            bool active = (Subject)b.Tag == subject;
            if (active) SetBrush(b, BackgroundProperty, "Tint");
            else b.ClearValue(BackgroundProperty);
            SetBrush(b, ForegroundProperty, active ? "Accent" : "Ink");
            System.Windows.Automation.AutomationProperties.SetItemStatus(b,active ? "已选中" : "");
        }
    }

    private void ChooseSubject(object sender, RoutedEventArgs e) => SelectSubject((Subject)((Button)sender).Tag);

    private void ClearFilters(object sender, RoutedEventArgs e)
    {
        EndFilter();
        ResetDraft();
        RefreshGallery();
    }

    private void EndFilter()
    {
        filterStop?.Cancel();
        filterStop = null;
        applied = null;
        matches.Clear();
        candidates = [];
        examined = unreadable = 0;
        FilterButton.Content = "筛选";
        FilterProgress.Text = "";
        MoreMatches.Visibility = FilterProgress.Visibility = Visibility.Collapsed;
        BusyFilter(false);
    }

    private void BusyFilter(bool busy)
    {
        Criteria.IsEnabled = !busy;
        ApplyButton.IsEnabled = !busy;
        StopFilter.Visibility = busy ? Visibility.Visible : Visibility.Collapsed;
        FilterButton.IsEnabled = !busy;
        EnhanceButton.IsEnabled = !busy;
    }

    private void StopFiltering(object sender, RoutedEventArgs e) => filterStop?.Cancel();

    private void ApplyFilters(object sender, RoutedEventArgs e)
    {
        var query = new PhotoFilter(Days[Array.IndexOf(Times,(string)TimeChoice.Content)],
            Equals(FormatChoice.Content,"格式") ? "" : (string)FormatChoice.Content,
            Array.IndexOf(Shapes,(string)ShapeChoice.Content),Array.IndexOf(Sizes,(string)SizeChoice.Content),
            FolderText.Text.Trim(),draftSubject,PictureText.Text.Trim());
        if (query.Empty) { ClearFilters(sender,e); return; }
        RunFilter(query,false);
    }

    private void NextBatch(object sender, RoutedEventArgs e) => RunFilter(applied!,true);

    private async void RunFilter(PhotoFilter query, bool next)
    {
        if (page != Page.Photos || filterStop != null || (album != null && albumPaths == null)) return;
        using var request = filterStop = new CancellationTokenSource();
        var token = request.Token;
        BusyFilter(true);
        MoreMatches.Visibility = Visibility.Collapsed;
        FilterProgress.Visibility = Visibility.Visible;
        FilterProgress.Text = "正在筛选…";
        try
        {
            var files = candidates;
            int start = next ? examined : 0;
            if (!next)
            {
                var hidden = state.Trash.Select(t => t.Original).ToHashSet(StringComparer.OrdinalIgnoreCase);
                var source = index;
                var scope = folder;
                var subset = albumPaths;
                int sorting = order;
                files = await Task.Run(() =>
                {
                    var today = DateTime.Today;
                    var photos = source.Items.Values.Where(entry =>
                    {
                        token.ThrowIfCancellationRequested();
                        return !hidden.Contains(entry.Photo.Path) && query.Includes(entry.Photo,today) &&
                            (scope == "" || PhotoIndex.Under(entry.Photo.Path,scope)) &&
                            (subset == null || subset.Contains(entry.Photo.Path));
                    }).Select(entry => entry.Photo);
                    var sorted = sorting switch
                    {
                        2 => photos.OrderBy(x => x.Name,StringComparer.CurrentCultureIgnoreCase),
                        1 => photos.OrderBy(x => x.Date),
                        _ => photos.OrderByDescending(x => x.Date)
                    };
                    return sorted.ThenBy(x => x.Path).Select(x => x.Path).ToList();
                },token);
            }
            token.ThrowIfCancellationRequested();
            int take = Math.Min(files.Count - start,query.Analyze ? PhotoFilter.Batch : int.MaxValue);
            var progress = new Progress<int>(done =>
            {
                if (filterStop == request) FilterProgress.Text = $"正在筛选  {start+done:N0} / {files.Count:N0}";
            });
            var (results,skipped) = await Task.Run(() => query.MatchBatch(files.GetRange(start,take),progress,token),token);
            if (filterStop != request || token.IsCancellationRequested) throw new OperationCanceledException();
            if (!next) { matches.Clear(); unreadable = 0; }
            matches.UnionWith(results);
            unreadable += skipped;
            applied = query;
            candidates = files;
            examined = start + take;
            FilterButton.Content = "已筛选";
            FilterProgress.Text = $"已检查 {examined:N0} / {files.Count:N0}" +
                (unreadable > 0 ? $"　跳过 {unreadable} 张无法读取的照片" : "");
            RefreshGallery(!next);
        }
        catch (OperationCanceledException)
        {
            if (filterStop == request) FilterProgress.Text = "已停止，原有结果保留";
        }
        catch (Exception ex)
        {
            if (filterStop == request) Warn("未能完成筛选。"+ex.Message);
            if (filterStop == request) FilterProgress.Text = "请调整条件后重试";
        }
        finally
        {
            if (filterStop == request)
            {
                filterStop = null;
                BusyFilter(false);
                MoreMatches.Visibility = examined < candidates.Count ? Visibility.Visible : Visibility.Collapsed;
            }
        }
    }
}
