using System;
using System.IO;
using System.Linq;
using System.Threading;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using TagSprig;
using static TagSprig.PhotoLibrary;

static void Check(bool condition, string description)
{
    if (!condition) throw new Exception(description);
    Console.WriteLine("PASS " + description);
}

var today = DateTime.Today;
var item = new Photo(@"D:\示例\昨天红色冰川.jpeg", today.AddDays(-6), ["蓝色", "白色"]);
Check(Matches(item, "我想看最近一周拍的蓝色冰川照片", ""), "spoken date, color and file name");
Check(!Matches(item, "最近六天", "") && !Matches(item, "近0天", ""), "rolling date boundary");
Check(Matches(item, "蓝色 白色 海边 .JPG", "海边") && !Matches(item, "海边 PNG", "海边"), "tag and extension");
Check(!Matches(item, "昨天红色", "") && Matches(item, "文件名：昨天 红色", ""), "explicit filename overrides filters");
Check(!Matches(item, "文字: 冰川", "") && Matches(item, "文字: 冰川", "冰 川"), "text-only search");
Check(Subject("请帮我找近 7 天的蓝色 山峰 JPG") == "山峰" && Subject("近7天的照片") == "" &&
    Subject("文字：冰川") == "" && Subject("文件名：冰川") == "", "semantic text excludes filters and literals");
Check(MatchesFilters(item, "近7天 蓝色 山峰 JPG") && !MatchesFilters(item, "红色 山峰"), "structured constraints");
Check(Matches(item with { Date = new(2024, 2, 29) }, "2024年2月29日", "") &&
    !Matches(item, "2025-02-29", ""), "calendar validation");
var screen = item with { Path = @"D:\Pictures\Screenshots\ABC.png" };
Check(Matches(screen, "近7天的截图", "") && !Matches(item, "截屏", "") &&
    Matches(item, "其他图片", "") && !Matches(screen, "其他图片", "") &&
    !Matches(screen, "其他图片 截图", ""), "screenshot and non-screenshot constraints");
Check(Subject("近7天的有文字的截图") == "" && Subject("含文字的冰川照片") == "冰川", "OCR presence excluded from subject");
Check(IsPhoto("sample.JFIF") && IsPhoto("sample.jpe") && Matches(item with { Path = "山.JFIF" }, "JPEG", ""),
    "JPEG extension aliases");

static bool Origin(PhotoSource expected, params string[] paths) =>
    paths.All(path => PhotoOrigins.Classify(path, 100) == expected);
Check(Origin(PhotoSource.Screenshot, @"D:\图片\屏幕截图 2026-01-20.png",
    @"D:\Pictures\Screenshots\capture.png", @"D:\桌面\Snipaste_2026-03-21_10-20.png",
    @"D:\DCIM\Screenshot_2024-01-01.jpg", @"D:\桌面\微信截图_20251021.png"), "desktop and phone screenshots");
Check(Origin(PhotoSource.Camera, @"D:\图片\DCIM\100APPLE\照片.jpg",
    @"D:\相机导入\001.heic", @"D:\照片\IMG_20250130_135600.jpg", @"D:\照片\DSC_0056.jpeg",
    @"D:\照片\PXL_20260101_002233123.jpg", @"D:\照片\20261201_050001.jpg",
    @"D:\照片\001.cr2", @"D:\照片\001.cr3", @"D:\照片\001.nef", @"D:\照片\001.arw",
    @"D:\照片\001.dng"), "camera directories, conventions and RAW extensions");
Check(Origin(PhotoSource.Game, @"C:\Program Files (x86)\Steam\userdata\123\760\remote\555\screenshots\1.jpg",
    @"C:\Users\user\AppData\Local\Example\Saved\Screenshots\Windows\shot.png",
    @"D:\原神\ScreenShot\1.png", @"D:\星穹铁道\StarRail_Data\ScreenShots\1.png",
    @"D:\Wuthering Waves Game\Client\Saved\ScreenShot\1.png", @"D:\VRChat\Photos\1.png",
    @"D:\Games\Example\Screenshot_002.png", @"D:\图片\游戏留影\001.png",
    @"D:\图片\PhotoMode\001.png", @"C:\Users\user\Videos\Captures\1.jpg"),
    "game album priority over generic screenshot folders");
Check(Origin(PhotoSource.Unknown, @"D:\Project\Docs\Screenshots\app.png", @"D:\Android\Sdk\Screenshot.png",
    @"D:\Project\.git\IMG_1000.jpg", @"D:\Project\src\ScreenShot.png", @"D:\Game\textures\IMG_1000.jpg",
    @"D:\Steam\userdata\123\760\remote\555\screenshots\thumbnails\1.jpg",
    @"C:\Program Files\App\Screenshots\example.png", @"D:\图片\other.png", @"D:\图片\image.jpg") &&
    PhotoOrigins.Classify(@"D:\图片\unrelated.png", 20_000_000) == PhotoSource.Unknown &&
    PhotoOrigins.Classify(@"D:\图片\IMG_1000.jpg", 0) == PhotoSource.Unknown,
    "software, caches and ambiguous files stay out of automatic groups");
Check(!MatchesFilters(item with { Path = @"D:\游戏\Example\Screenshots\1.png" }, "截图") &&
    MatchesFilters(item with { Path = @"D:\图片\PixPin_001.png" }, "截图"), "screenshot filter respects capture source");

var temp = Directory.CreateTempSubdirectory("TagSprigTests-");
try
{
    var folder = temp.CreateSubdirectory("照片");
    var png = Path.Combine(folder.FullName, "蓝天.PNG");
    var jpg = Path.Combine(temp.FullName, "旋转.jpg");
    var corrupt = Path.Combine(folder.FullName, "损坏.jpg");
    var pixels = Enumerable.Repeat(unchecked((int)0xff0000ff), 800 * 400).ToArray();
    var bitmap = BitmapSource.Create(800, 400, 96, 96, PixelFormats.Bgra32, null, pixels, 800 * 4);
    var pngEncoder = new PngBitmapEncoder();
    pngEncoder.Frames.Add(BitmapFrame.Create(bitmap));
    using (var file = File.Create(png)) pngEncoder.Save(file);
    File.SetLastWriteTime(png, today.AddDays(-1));
    var metadata = new BitmapMetadata("jpg") { DateTaken = "2024-02-29 09:36:23",
        CameraManufacturer = "Test", CameraModel = "Demo" };
    metadata.SetQuery("/app1/ifd/{ushort=274}", (ushort)6);
    var jpgEncoder = new JpegBitmapEncoder();
    jpgEncoder.Frames.Add(BitmapFrame.Create(bitmap, null, metadata, null));
    using (var file = File.Create(jpg)) jpgEncoder.Save(file);
    File.WriteAllText(corrupt, "invalid image data");
    File.WriteAllText(Path.Combine(folder.FullName, "skip.txt"), "not a photo");
    File.Copy(png, Path.Combine(temp.CreateSubdirectory("Cache").FullName, "skip.png"));
    File.Copy(png, Path.Combine(temp.CreateSubdirectory(".venv").FullName, "skip.png"));
    var hidden = Path.Combine(folder.FullName, "hidden.png");
    File.Copy(png, hidden);
    File.SetAttributes(hidden, FileAttributes.Hidden);
    var files = EnumerateFiles(temp.FullName, default).ToArray();
    Check(files.Length == 3 && files.Contains(jpg) && files.Contains(png), "recursive discovery skips hidden, cache and non-photos");
    Check(IsPhoto("image.AVIF") && EnumerateFiles(temp.FullName, default, dir => dir != folder.FullName)
        .SequenceEqual([jpg]), "AVIF detection and excluded subtree");
    Check(Read(corrupt, out var bad) == null && bad == null, "corrupt image");
    Check(PhotoOrigins.Classify(jpg, new FileInfo(jpg).Length) == PhotoSource.Camera &&
        PhotoOrigins.Classify(corrupt, new FileInfo(corrupt).Length) == PhotoSource.Unknown,
        "renamed JPEG camera EXIF and malformed JPEG fallback");
    var photo = Read(png, out var thumb);
    Check(photo?.Date.Date == today.AddDays(-1) && photo.Colors.SequenceEqual(["蓝色"]) &&
        thumb is { IsFrozen: true, PixelWidth: 360, PixelHeight: 180 }, "WIC thumbnail, colors and last-write fallback");
    Check(Read(jpg, out var rotated)?.Date == new DateTime(2024, 2, 29, 9, 36, 23) &&
        rotated is { IsFrozen: true, PixelWidth: 180, PixelHeight: 360 }, "EXIF date and orientation");
    var preview = LoadPreview(jpg, 600);
    File.Delete(jpg);
    Check(preview.PixelHeight == 600 && preview.IsFrozen && !File.Exists(jpg), "preview size and unlocked file");
    using var cts = new CancellationTokenSource();
    using var scan = EnumerateFiles(temp.FullName, cts.Token).GetEnumerator();
    cts.Cancel();
    try { scan.MoveNext(); throw new Exception("missing scan cancellation"); }
    catch (OperationCanceledException) { Check(true, "cancellation"); }

    foreach (var (width, height) in new[] { (1, 4096), (4096, 1), (1, 1) })
    {
        var path = Path.Combine(folder.FullName, $"{width}x{height}.png");
        var encoder = new PngBitmapEncoder();
        encoder.Frames.Add(BitmapFrame.Create(BitmapSource.Create(width, height, 96, 96,
            PixelFormats.Bgra32, null, pixels, width * 4)));
        using (var file = File.Create(path)) encoder.Save(file);
        Check(Read(path, out var tiny) != null && tiny?.PixelWidth == Math.Min(360, width) &&
            tiny.PixelHeight == Math.Min(360, height), $"edge dimensions {width} x {height}");
    }
}
finally { temp.Delete(recursive: true); }
