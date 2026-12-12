using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Windows.Media.FaceAnalysis;
using Windows.Media.Ocr;

namespace TagSprig;

internal static class Program
{
    [STAThread]
    private static async Task Main()
    {
        // Scan a disposable folder of project fixtures only. Never use the machine's default roots.
        var root = Directory.CreateTempSubdirectory("TagSprig-recognition-");
        try
        {
            string photos = root.CreateSubdirectory("测试照片").FullName;
            string cache = root.CreateSubdirectory("Cache").FullName;
            string assets = Path.Combine(AppContext.BaseDirectory, "Fixtures");
            string rose = Path.Combine(photos, "1.jpg");
            string portrait = Path.Combine(photos, "2.jpg");
            File.Copy(Path.Combine(assets, "17158274118_00ec99a23c.jpg"), rose);
            File.Copy(Path.Combine(assets, "formal-portrait.jpg"), portrait);
            string ticket = Path.Combine(photos, "3.png");
            MakePng(ticket, 920, 320, "周末车票\nTRAIN 2026");
            MakePng(Path.Combine(photos, "tiny.png"), 1, 1);
            MakePng(Path.Combine(photos, "tall.png"), 1, 4096);
            MakePng(Path.Combine(photos, "wide.png"), 4096, 1);
            File.WriteAllText(Path.Combine(photos, "broken.jpg"), "not a jpeg");
            File.WriteAllBytes(Path.Combine(photos, "empty.png"), []);

            using var engine = new Recognition();
            Check(engine.HasModel, "缺少 Chinese-CLIP，请先生成 app/build/generated/visualModel。");
            var folders = new Dictionary<string, PhotoSource> { [photos] = PhotoSource.Folder };
            var paused = new PhotoIndex(engine, cache) { Paused = true };
            var pending = paused.ScanAsync([photos], assignments: folders);
            Check(!pending.IsCompleted && paused.Items.IsEmpty, "暂停后仍在录入照片");
            paused.Stop.Cancel();
            await pending;
            Check(paused.Finished && paused.Items.IsEmpty, "未能在暂停时取消索引");
            var index = new PhotoIndex(engine, cache);
            var scan = Task.Run(() => index.ScanAsync([photos, photos], assignments: folders));
            var roseQuery = await Task.Run(() => engine.EncodeText("玫瑰花特写"));
            await scan;
            Check(index.Finished && index.Done == 6 && index.Items.Count == 6, $"索引不完整 {index.Status} ({index.Done})");
            Check(index.Items.Values.All(e => e.Analyzed && e.Vector?.Length == 512
                && MathF.Abs(1 - Recognition.Similarity(e.Vector, e.Vector)) < 0.001f), "照片向量无效");
            var flower = index.Items[rose];
            var person = index.Items[portrait];
            var document = index.Items[ticket];
            var coffee = engine.EncodeText("一杯咖啡");
            var astronaut = engine.EncodeText("身穿宇航服的人");
            Check(roseQuery != null && coffee != null && astronaut != null, "文字向量无效");
            Check(Recognition.Similarity(flower.Vector!, roseQuery!) >
                Recognition.Similarity(flower.Vector!, coffee!) + 0.03f, "玫瑰检索失败");
            Check(Recognition.Similarity(person.Vector!, astronaut!) >
                Recognition.Similarity(person.Vector!, coffee!), "宇航员检索失败");
            if (FaceDetector.IsSupported)
                Check(person.Face && !flower.Face && !document.Face, "人像检测失败");
            else Console.WriteLine("本机不支持 Windows 人脸检测，跳过人像断言。");

            var languages = OcrEngine.AvailableRecognizerLanguages.Select(l => l.LanguageTag).ToArray();
            if (languages.Any(s => s.StartsWith("zh", StringComparison.OrdinalIgnoreCase)))
            {
                Check(document.Text.Contains("车票") && document.Text.Contains("TRAIN", StringComparison.OrdinalIgnoreCase),
                    "中英文 OCR 失败 " + document.Text);
                Check(PhotoLibrary.Matches(document.Photo, "文字：车票", document.Text), "图中文字检索失败");
            }
            else Console.WriteLine("本机未安装中文 OCR，跳过中英文断言。");

            await CheckSearch(engine, flower, person, document, assets);

            using (var db = new IndexCache(cache))
            {
                var hit = db.Find(ticket, document.Stamp, document.Size, true, engine.HasOcr);
                Check(hit != null && hit.Analyzed && hit.Text == document.Text && hit.Vector!.SequenceEqual(document.Vector!)
                    && hit.Photo.Colors.SequenceEqual(document.Photo.Colors), "缓存内容不一致");
                Check(db.Find(ticket, document.Stamp + 1, document.Size, false, false) == null, "修改时间失效失败");
                Check(db.Find(ticket, document.Stamp, document.Size + 1, false, false) == null, "文件大小失效失败");
                db.Store(document with { Vector = null }, false);
                Check(db.Find(ticket, document.Stamp, document.Size, true, false) == null, "模型补识别失败");
                Check(db.Find(ticket, document.Stamp, document.Size, false, true) == null, "OCR 补识别失败");
            }

            File.Delete(rose);
            var second = new PhotoIndex(engine, cache);
            await second.ScanAsync([photos], assignments: folders);
            Check(second.Done == 5 && !second.Items.ContainsKey(rose) && second.Items[ticket].Vector != null,
                "重扫后出现已移除照片或未重新识别");
            await CheckSources(engine, photos, cache, ticket);
            Console.WriteLine("通过本机语义、OCR、人像、极端尺寸、损坏文件、暂停与取消、重复目录、缓存与重扫测试。");
        }
        finally { root.Delete(recursive: true); }
    }

    private static async Task CheckSources(Recognition engine, string photos, string cache, string ticket)
    {
        var automatic = new PhotoIndex(engine, cache);
        await automatic.ScanAsync([photos]);
        Check(automatic.Finished && !automatic.Items.ContainsKey(ticket), "来源不明的 PNG 从缓存进入自动扫描");
        var assigned = new PhotoIndex(engine, cache);
        var folders = new Dictionary<string, PhotoSource> { [photos] = PhotoSource.Camera };
        var edits = new Dictionary<string, PhotoSource> { [ticket] = PhotoSource.Game };
        await assigned.ScanAsync([photos], assignments: folders, edits: edits);
        Check(assigned.Items[ticket].Source == PhotoSource.Game && assigned.Items[ticket].Vector != null
            && assigned.Items[Path.Combine(photos, "tiny.png")].Source == PhotoSource.Camera,
            "从缓存读取时没有优先采用用户指定的照片或目录来源");
        Console.WriteLine("通过默认来源限制、缓存和手工指定来源优先级测试。");
    }

    private static async Task CheckSearch(Recognition engine, Entry flower, Entry person, Entry document, string assets)
    {
        var search = new PhotoSearch(engine);
        var today = DateTime.Today;
        flower = flower with { Photo = flower.Photo with { Date = today }, Source = PhotoSource.Camera };
        person = person with { Photo = person.Photo with { Date = today }, Face = true };
        document = document with
        {
            Photo = new Photo("4.png", today.AddDays(-1), ["白色"]),
            Text = "车 票 TRAIN 2026 相机导入",
            Source = PhotoSource.Screenshot
        };
        var named = new Entry(new Photo("昨天的蓝色人像-玫瑰花特写.jpg", today, []), 0, 0);
        var tagged = new Entry(new Photo("标签.jpg", today, []), 0, 0);
        var old = flower with { Photo = flower.Photo with { Date = today.AddDays(-20), Path = "old.jpg" } };
        var tags = new Dictionary<string, string> { [tagged.Photo.Path] = "玫瑰花特写 车票" };
        Entry[] entries = [flower, person, named, tagged, old, document];
        List<(Entry Entry, string Reason)> Find(string q) => search.Find(entries, q, tags, CancellationToken.None);

        Check(Find("").Select(r => r.Entry).SequenceEqual(entries) && Find(" ").All(r => r.Reason == ""), "空查询改变了顺序");
        Check(Find("文件名：昨天的蓝色人像").Single() == (named, "文件名命中"), "文件名被作为筛选条件");
        Check(Find("文字：车票").Single() == (document, "图中文字"), "自定义词混入文字搜索");
        Check(Find("昨天 有文字").Single().Entry == document &&
            Find("昨天 含文字").Single().Entry == document, "有文字查询失败");
        Check(Find("帮我找昨天写着“车票”的截图").Single().Entry == document, "引号搜索失败");
        var game = new Entry(new Photo("游戏截图.png", today, ["白色"]), 0, 0, Source: PhotoSource.Game);
        var misleading = new Entry(new Photo("屏幕截图.jpg", today, []), 0, 0, Source: PhotoSource.Folder);
        Entry[] mixed = [game, misleading, document, flower];
        List<(Entry Entry, string Reason)> From(string query) => search.Find(mixed, query, tags, default);
        foreach (var term in new[] { "截图", "截屏", "屏幕截图", "昨天的白色截图", "截图 文字：相机导入" })
            Check(From(term).Single().Entry == document, "截图来源筛选失败 " + term);
        foreach (var term in new[] { "相机", "相机照片", "相机导入的照片", "今天从相机导入的照片" })
            Check(From(term).Single().Entry == flower, "相机来源筛选失败 " + term);
        foreach (var term in new[] { "游戏截图", "游戏内拍照", "游戏拍照", "游戏照片", "在游戏里拍的照片" })
            Check(From(term).Single().Entry == game, "游戏来源筛选失败 " + term);
        Check(From("自选相册").Single().Entry == misleading, "自选相册来源筛选失败");
        Check(From("文件名：截图").Select(h => h.Entry).SequenceEqual([game, misleading]), "文件名截图被错误拆分");
        Check(From("写着“相机导入”的屏幕截图").Single().Entry == document, "引号中的来源被错误拆分");
        Check(From("截图 其他图片").Count == 0 && From("游戏截图 相机照片").Count == 0, "来源条件冲突");
        Check(Find("人像").Single().Entry == person, "人像筛选误认了文件名");
        Check(Find("近7天的甜美系照片").Single().Entry == flower, "甜美风格检索失败");
        Check(Find("我想看最近一周拍的甜甜的人像").Count == 0, "正式肖像不应被判为甜美人像");
        var styled = person with { Vector = engine.EncodeText("清新甜美的生活人像写真") };
        Check(search.Find([styled, person, flower], "我想看最近一周拍的甜甜的人像", tags, default)
            .Single().Entry == styled, "复合人像风格条件失败");
        var tasks = Enumerable.Range(0, 4).Select(_ => Task.Run(() => Find("最近一周拍的玫瑰花特写")));
        foreach (var results in await Task.WhenAll(tasks))
            Check(results.SequenceEqual([(named, "文件名命中"), (tagged, "自定义词"), (flower, "画面相似")]),
                "文件名、自定义词、相似度顺序或日期过滤失败");

        // Controlled dot products check the absolute threshold, proximity cutoff, and stable ties.
        var direction = engine.EncodeText("风景摄影")!;
        Entry Candidate(int n, float score) => new(new Photo($"{n}.jpg", today, []), 0, 0,
            Vector: direction.Select(v => v * score).ToArray());
        var near = Candidate(1, .42f);
        var best = Candidate(2, .45f);
        var tied = Candidate(3, .42f);
        var far = Candidate(4, .40f);
        var low = Candidate(5, .37f);
        Check(search.Find([near, far, best, tied, low], "风景摄影", tags, default).Select(r => r.Entry)
            .SequenceEqual([best, near, tied]), "相似度排序或邻近阈值失败");
        Check(search.Find([low], "风景摄影", tags, default).Count == 0, "相似度下限失效");
        var exact = best with { Photo = new Photo("风景摄影.jpg", today, []) };
        Check(search.Find([far, near, exact], "风景摄影", tags, default)
            .SequenceEqual([(exact, "文件名命中"), (near, "画面相似")]), "文字命中未参与最佳相似度计算");
        Entry Scene(string name)
        {
            var path = Path.Combine(assets, name);
            return new Entry(new Photo(path, today, []), 0, 0, Vector: engine.EncodeImage(PhotoLibrary.LoadPreview(path, 360)));
        }
        var waterfall = Scene("林中瀑布.jpg");
        var glacier = Scene("冰川湖.jpg");
        Check(search.Find([glacier, waterfall], "瀑布", tags, default).Single().Entry == waterfall,
            "瀑布照片被较弱的冰川湖相似度干扰");
        using var cancel = new CancellationTokenSource();
        cancel.Cancel();
        try
        {
            search.Find(entries, "风景摄影", tags, cancel.Token);
            throw new InvalidOperationException("未取消过期查询");
        }
        catch (OperationCanceledException) when (cancel.IsCancellationRequested) { }
        Console.WriteLine("通过文字、文件名、自定义词、风格检索、并发排序和取消测试。");
    }

    private static void Check(bool ok, string message)
    {
        if (!ok) throw new InvalidOperationException(message);
    }

    private static void MakePng(string path, int width, int height, string text = "")
    {
        var visual = new DrawingVisual();
        using (var dc = visual.RenderOpen())
        {
            dc.DrawRectangle(Brushes.White, null, new Rect(0, 0, width, height));
            if (text.Length > 0)
                dc.DrawText(new FormattedText(text, CultureInfo.InvariantCulture, FlowDirection.LeftToRight,
                    new Typeface("Microsoft YaHei UI"), 82, Brushes.Black, 1), new Point(50, 10));
        }
        var bitmap = new RenderTargetBitmap(width, height, 96, 96, PixelFormats.Pbgra32);
        bitmap.Render(visual);
        var png = new PngBitmapEncoder();
        png.Frames.Add(BitmapFrame.Create(bitmap));
        using var file = File.Create(path);
        png.Save(file);
    }
}
