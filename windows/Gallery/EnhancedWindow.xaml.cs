using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Microsoft.Win32;

namespace TagSprig;

internal sealed partial class MainWindow
{
    private EnhancementStore? enhancements;

    private void OpenSearch(object sender, RoutedEventArgs e) => ShowSearch();

    private void ShowSearch(string? reference = null)
    {
        // Snapshot only the displayed scope, after the current filter and recycle exclusions.
        if (page == Page.Photos && (refreshing || filterStop != null))
        {
            Warn("正在更新照片列表，请稍后再试。");
            return;
        }
        try
        {
            enhancements ??= new EnhancementStore(data);
            bool manageOnly = page == Page.Sync;
            var window = new EnhancedWindow(enhancements, manageOnly ? null :
                tiles.Select(t => t.Path).ToArray(), reference, state.PhotoDensity,
                path => OpenPath(path), Paired ? receiver : null) { Owner = this };
            window.ShowDialog();
        }
        catch (Exception ex) { Warn("暂时无法打开智能查找。\n" + ex.Message); }
    }
}

internal sealed partial class EnhancedWindow : Window
{
    private readonly EnhancementStore store;
    private readonly PhotoReceiver? receiver;
    private readonly string[] photos;
    private readonly bool manageOnly;
    private bool managing, closeRequested;
    private CancellationTokenSource? current;
    private const int BatchSize = 200, ResultLimit = 60;
    private int examined, skipped;
    private int shown;
    private bool expanded;
    private float[]? query;
    private string? reference;
    private List<(string Path, float Score)> matches = [];

    internal EnhancedWindow(EnhancementStore store, string[]? paths, string? reference, int density,
        Action<string> open, PhotoReceiver? receiver)
    {
        this.store = store;
        this.receiver = receiver;
        photos = paths ?? [];
        manageOnly = paths == null;
        managing = manageOnly || !store.Installed;
        InitializeComponent();
        Width = Math.Min(Width, SystemParameters.WorkArea.Width - 20);
        Height = Math.Min(Height, SystemParameters.WorkArea.Height - 20);
        Wall.Attach(Results, density);
        Wall.Open = i => open(matches[i].Path);
        Scope.Text = $"当前范围 {photos.Length:N0} 张　·　每批最多 {BatchSize} 张　·　仅在本机查找";
        ShareHint.Text = receiver == null ? "请先在「手机同步」中配对并开启接收。"
            : "在手机上选择从电脑获取。暂停接收、解除配对或退出电脑端后，共享会关闭。";
        Download.Content = $"下载增强模型 · {store.Size / 1e6:0.#} MB";
        RefreshControls();
        Loaded += async (_, _) =>
        {
            if (managing) return;
            if (reference != null) await StartSearch("", reference);
            else Description.Focus();
        };
        Closing += (_, e) =>
        {
            if (current == null) return;
            e.Cancel = true;
            closeRequested = true;
            RequestStop();
        };
    }

    private void RefreshControls()
    {
        bool busy = current != null, installed = store.Installed;
        if (!installed) managing = true;
        TitleLabel.Text = managing ? "识别模型" : "智能查找";
        SwitchView.Content = managing ? "进入智能查找" : "管理模型";
        SwitchView.Visibility = installed && !manageOnly ? Visibility.Visible : Visibility.Collapsed;
        SwitchView.IsEnabled = !busy;
        Manager.Visibility = managing ? Visibility.Visible : Visibility.Collapsed;
        Search.Visibility = managing ? Visibility.Collapsed : Visibility.Visible;
        ModelDetails.Text = $"Chinese-CLIP　·　{store.Size / 1e6:0.#} MB　·　" +
            (installed ? "已安装" : store.HasFiles ? "文件不完整，请移除后重新安装" : "可选增强模型");
        GetPanel.Visibility = store.HasFiles ? Visibility.Collapsed : Visibility.Visible;
        InstalledPanel.Visibility = store.HasFiles ? Visibility.Visible : Visibility.Collapsed;
        GetPanel.IsEnabled = InstalledPanel.IsEnabled = !busy;
        AllowSharing.IsEnabled = installed && receiver != null;
        AllowSharing.IsChecked = store.Share;
        Cancel.Visibility = ProgressBar.Visibility = busy ? Visibility.Visible : Visibility.Collapsed;
        Cancel.IsEnabled = busy;
        QueryControls.IsEnabled = !busy && photos.Length > 0;
        MoreMatches.IsEnabled = !busy;
        int remaining = photos.Length - examined;
        NextBatch.Visibility = !managing && !busy && query != null && remaining > 0 ? Visibility.Visible : Visibility.Collapsed;
        NextBatch.Content = $"继续查找 {Math.Min(BatchSize, remaining)} 张";
        if (!managing && photos.Length == 0) Status.Text = "当前范围没有照片。请添加照片或调整筛选条件。";
    }

    private void ToggleManager(object sender, RoutedEventArgs e)
    {
        managing = !managing;
        Status.Text = managing ? "" : Summary();
        RefreshControls();
        if (!managing) Description.Focus();
    }

    private void RequestStop()
    {
        Cancel.IsEnabled = false;
        Status.Text = "正在停止…";
        current?.Cancel();
    }
    private void Stop(object sender, RoutedEventArgs e) => RequestStop();

    // Keep all commands mutually exclusive. A close during a download or inference waits for cleanup.
    private async Task Run(string stage, long total, Func<IProgress<long>, CancellationToken, Task> operation)
    {
        if (current != null) return;
        using var request = current = new CancellationTokenSource();
        Status.Text = stage + "…";
        ProgressBar.Maximum = total;
        ProgressBar.Value = 0;
        RefreshControls();
        var progress = new Progress<long>(value =>
        {
            if (current != request || request.IsCancellationRequested) return;
            ProgressBar.Value = value;
            Status.Text = stage + (managing ? $"　{value / 1e6:0.#} / {total / 1e6:0.#} MB" :
                $"　{value:N0} / {total:N0} 张");
        });
        try { await operation(progress, request.Token); }
        catch (OperationCanceledException)
        {
            Status.Text = request.IsCancellationRequested ? "已停止。" + (managing ? "" : Summary()) : "连接超时，请重试或从本机导入。";
        }
        catch (HttpRequestException) { Status.Text = "下载失败。请检查网络后重试，或从本机导入。"; }
        catch (InvalidDataException ex) { Status.Text = ex.Message + (store.HasFiles ? " 可在「管理模型」中移除后重装。" : ""); }
        catch (Exception ex) { Status.Text = stage + "失败。" + ex.Message; }
        finally
        {
            current = null;
            RefreshControls();
            if (closeRequested) Close();
        }
    }

    private async void DownloadModel(object sender, RoutedEventArgs e) => await Install(null);
    private async void ImportModel(object sender, RoutedEventArgs e)
    {
        var picker = new OpenFolderDialog { Title = "选择含 model_quantized.onnx 与 vocab.txt 的文件夹" };
        if (picker.ShowDialog(this) == true) await Install(picker.FolderName);
    }

    private Task Install(string? source) => Run(source == null ? "下载并校验" : "导入并校验", store.Size,
        async (progress, token) =>
        {
            await Task.Run(() => store.InstallAsync(source, progress, token), token);
            managing = manageOnly;
            Status.Text = "增强模型校验通过，已可离线使用。";
        });

    private void ShareChanged(object sender, RoutedEventArgs e)
    {
        store.Share = receiver != null && AllowSharing.IsChecked == true;
        if (!store.Share) receiver?.CancelModel();
    }

    private void RemoveModel(object sender, RoutedEventArgs e)
    {
        if (MessageBox.Show(this, "移除本机增强模型并关闭共享？基础识别、原图和手机上的模型都会保留。",
            "移除增强模型", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) != MessageBoxResult.Yes)
            return;
        store.Share = false;
        receiver?.CancelModel();
        try
        {
            store.Remove();
            ClearResults();
            Description.Clear();
            Status.Text = "已移除本机增强模型。";
        }
        catch (Exception ex) { Status.Text = "移除失败，请等待文件释放后重试。" + ex.Message; }
        RefreshControls();
    }

    private void DescriptionChanged(object sender, TextChangedEventArgs e)
    {
        Placeholder.Visibility = Description.Text.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
    }
    private void SubmitDescription(object sender, KeyEventArgs e)
    {
        if (e.Key != Key.Enter) return;
        e.Handled = true;
        FindText(sender, e);
    }
    private async void FindText(object sender, RoutedEventArgs e)
    {
        string text = Description.Text.Trim();
        if (text.Length == 0) { Status.Text = "请输入画面描述，或选择「以图搜图」。"; return; }
        await StartSearch(text, null);
    }
    private async void ChooseImage(object sender, RoutedEventArgs e)
    {
        var picker = new OpenFileDialog { Title = "选择参考照片",
            Filter = "照片|*.jpg;*.jpeg;*.jfif;*.jpe;*.png;*.gif;*.bmp;*.webp;*.heic;*.heif;*.avif;*.tif;*.tiff;*.dng;*.cr2;*.cr3;*.nef;*.arw" };
        if (picker.ShowDialog(this) != true) return;
        Description.Clear();
        await StartSearch("", picker.FileName);
    }
    private void ClearResults()
    {
        examined = skipped = 0;
        shown = 0;
        expanded = false;
        MoreMatches.Visibility = Visibility.Collapsed;
        matches.Clear();
        query = null;
        reference = null;
        ResultTitle.Text = "";
        Wall.SetPhotos([], [], false, true);
    }

    private Task StartSearch(string text, string? image)
    {
        ClearResults();
        reference = image;
        ResultTitle.Text = image == null ? $"「{text}」" : "相似照片　·　" + Path.GetFileName(image);
        return Analyze(text);
    }

    private async void Continue(object sender, RoutedEventArgs e) => await Analyze("");

    private string Summary() => examined == 0 ? "" : $"已查找 {examined:N0} / {photos.Length:N0} 张" +
        (skipped == 0 ? "" : $"，跳过 {skipped:N0} 张无法读取的照片") +
        (shown == 0 ? "。没有可比较的照片。" : $"。按相似度显示前 {shown} 张。");

    private void ToggleMatches(object sender, RoutedEventArgs e)
    {
        expanded = !expanded;
        ShowMatches();
        Status.Text = Summary();
    }

    private void ShowMatches()
    {
        int near = matches.TakeWhile(m => SemanticEngine.NearBest(matches[0].Score, m.Score, reference != null)).Count();
        shown = expanded ? matches.Count : near;
        MoreMatches.Visibility = near < matches.Count ? Visibility.Visible : Visibility.Collapsed;
        MoreMatches.Content = expanded ? "收起" : $"展开其余 {matches.Count - near} 张";
        Wall.SetPhotos(matches.Take(shown).Select(m => m.Path).ToArray(), new DateTime[shown], false, true);
    }

    private Task Analyze(string text)
    {
        int end = Math.Min(examined + BatchSize, photos.Length);
        return Run("本机查找", end, async (progress, token) =>
        {
            var batch = new List<(string Path, float Score)>();
            int position = examined, failed = 0;
            float[]? vector = query;
            await Task.Run(() =>
            {
                using var files = store.OpenVerified(token);
                token.ThrowIfCancellationRequested();
                using var engine = new SemanticEngine(store.ModelDirectory);
                token.ThrowIfCancellationRequested();
                vector ??= reference == null ? engine.Text(text) : engine.Image(reference);
                for (; position < end && !token.IsCancellationRequested; position++)
                {
                    string path = photos[position];
                    if (string.Equals(reference, path, StringComparison.OrdinalIgnoreCase)) continue;
                    try
                    {
                        float score = SemanticEngine.Similarity(vector, engine.Image(path));
                        if (float.IsFinite(score)) batch.Add((path, score));
                        else failed++;
                    }
                    catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or
                        NotSupportedException or FormatException or ArgumentException or InvalidDataException or
                        InvalidOperationException or System.Runtime.InteropServices.COMException or OverflowException)
                    { failed++; }
                    progress.Report(position + 1);
                }
            }, token);
            query = vector;
            examined = position;
            skipped += failed;
            matches = matches.Concat(batch).OrderByDescending(m => m.Score).Take(ResultLimit).ToList();
            ShowMatches();
            Status.Text = (token.IsCancellationRequested ? "已停止。" : "") + Summary();
        });
    }
}
