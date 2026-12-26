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
var dates = Enumerable.Range(0,10003).Select(i => today.AddDays(-i/47)).ToArray();
foreach (int n in new[]{3,5,8,12,18})
{
    var rows = new PhotoRows(dates,n,true,n>=12);
    foreach (double width in new[]{644,951,2186})
    {
        double cell=width/n;
        Check(Enumerable.Range(0,dates.Length).All(i =>
            rows.Hit((rows.Column(i)+.5)*cell,rows.Y(i,cell)+cell/2,cell,false)==i),
            $"photo hit targets at {width} / {n} columns");
        Check(rows.Hit(2,2,cell,false)==-1 && rows.Hit(0,rows.Height(cell)+10,cell,false)==-1,
            "date and trailing space are not photos");
    }
}
Check(new PhotoRows([],3,true,false).Hit(0,0,200,true)==-1,"empty grid");
Check(new PhotoRows(dates,5,false,false).Groups.Count==1,"filename order stays ungrouped");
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
    AlbumTests.Run(temp.FullName,jpg,png,Check);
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

var filter = new PhotoFilter(7, "JPG", 1, 2, "trip", Subject.Any, "");
Check(filter.Includes(new Photo(@"D:\Trip\sample.jpeg",today.AddDays(-6)),today) &&
    !filter.Includes(new Photo(@"D:\Trip\sample.jpeg",today.AddDays(-7)),today) &&
    !filter.Includes(new Photo(@"D:\Trip\sample.png",today),today) &&
    !filter.Includes(new Photo(@"D:\Other\sample.jpg",today),today), "compound date, extension and folder");
Check(filter.SizeMatches(1048576) && !filter.SizeMatches(5242880) && filter.ShapeMatches(640,480) &&
    !filter.ShapeMatches(20,20),"size and aspect boundaries");
Check(PhotoVision.Normalize(" 取 件 Ab ") == "取件AB", "OCR case and spacing");

if (args.Contains("--vision"))
{
    string sample = Path.Combine("app","src","androidTest","assets");
    using var vision = new PhotoVision();
    vision.Prepare(Subject.Landscape,"").GetAwaiter().GetResult();
    foreach (var name in new[]{"山湖倒影","冰川湖","湖畔秋色","林中瀑布","崖上的山羊","山间花甸","apple","formal-portrait"})
    {
        var pic = LoadPreview(Path.Combine(sample,name+".jpg"),640);
        Check(vision.Matches(pic,Subject.Landscape,"").Result == (name is not ("apple" or "formal-portrait" or "崖上的山羊")),name+" landscape");
        Check(vision.Matches(pic,Subject.Food,"").Result == (name == "apple"),name+" food");
    }
    AlbumTests.Vision(Path.Combine(sample,"崖上的山羊.jpg"),Check).GetAwaiter().GetResult();
    using var faces = new PhotoVision();
    faces.Prepare(Subject.Portrait,"").GetAwaiter().GetResult();
    Check(faces.Matches(LoadPreview(Path.Combine(sample,"formal-portrait.jpg"),640),Subject.Portrait,"").Result,"detected a face");
    using var ocr = new PhotoVision();
    ocr.Prepare(Subject.Any,"相册").GetAwaiter().GetResult();
    var drawing = new DrawingVisual();
    using(var dc = drawing.RenderOpen())
    {
        dc.DrawRectangle(Brushes.White,null,new System.Windows.Rect(0,0,800,200));
        dc.DrawText(new System.Windows.Media.FormattedText("相册  TagSprig  2026",
            System.Globalization.CultureInfo.GetCultureInfo("zh-CN"),System.Windows.FlowDirection.LeftToRight,
            new Typeface("Microsoft YaHei"),52,Brushes.Black,1),new System.Windows.Point(30,50));
    }
    var shot = new RenderTargetBitmap(800,200,96,96,PixelFormats.Pbgra32);
    shot.Render(drawing); shot.Freeze();
    Check(ocr.Matches(shot,Subject.Any,"相册").Result,"Chinese OCR");
    Check(!ocr.Matches(shot,Subject.Any,"取件通知").Result,"negative OCR");
    AlbumTests.Ocr(shot,Check).GetAwaiter().GetResult();
}
