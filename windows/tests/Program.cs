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
Check(IsPhoto("sample.JFIF") && IsPhoto("sample.jpe"), "JPEG extension aliases");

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
    bool rejected = false;
    try { LoadPreview(corrupt); }
    catch (Exception ex) when (ex is FileFormatException or NotSupportedException or IOException) { rejected = true; }
    Check(rejected, "corrupt image");
    Check(PhotoOrigins.Classify(jpg, new FileInfo(jpg).Length) == PhotoSource.Unknown,
        "unknown JPEG is not opened for EXIF classification");
    Check(LoadPreview(png, 360) is { IsFrozen: true, PixelWidth: 360, PixelHeight: 180 }, "WIC thumbnail");
    Check(LoadPreview(jpg, 360) is { IsFrozen: true, PixelWidth: 180, PixelHeight: 360 }, "EXIF orientation");
    var preview = LoadPreview(jpg, 600);
    File.Delete(jpg);
    Check(preview.PixelHeight == 600 && preview.IsFrozen && !File.Exists(jpg), "preview size and unlocked file");
    // A file held with FileShare.None must still be listed without decoding its pixels.
    using (var locked = File.Open(png, FileMode.Open, FileAccess.Read, FileShare.None))
    {
        var catalog = new PhotoIndex(Path.Combine(temp.FullName, "private"));
        var sources = new System.Collections.Generic.Dictionary<string, PhotoSource> { [folder.FullName] = PhotoSource.Folder };
        catalog.ScanAsync([folder.FullName], assignments: sources).GetAwaiter().GetResult();
        Check(catalog.Items.ContainsKey(png) && !Directory.Exists(Path.Combine(temp.FullName, "private")),
            "folder browsing needs no image reads or recognition cache");
    }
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
        var tiny = LoadPreview(path, 360);
        Check(tiny.PixelWidth == Math.Min(360, width) &&
            tiny.PixelHeight == Math.Min(360, height), $"edge dimensions {width} x {height}");
    }
}
finally { temp.Delete(recursive: true); }
