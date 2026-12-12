using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using System.Windows.Media.Imaging;

namespace TagSprig;

internal enum PhotoSource { Unknown, Screenshot, Camera, Game, Folder }

internal static class PhotoOrigins
{
    private const RegexOptions Options = RegexOptions.IgnoreCase | RegexOptions.CultureInvariant;

    // Screenshots used in documentation, build outputs and game textures are not captures.
    private static readonly Regex Assets = new(
        @"/(?:\.git|\.gradle|\.nuget|\.cache|\.venv|\.idea|android/sdk|android/data|sdk|sdktools|gradle|nuget|node_modules|packages|vendor|repos|projects|src|obj|build|dist|docs|documentation|assets?|assetbundles|resources?|res|textures?|materials?|icons?|sprites?|plugins?|themes?|cache|thumbnails?|thumbs|previews?|webcache|shadercache|librarycache)/", Options);
    private static readonly Regex Software = new(
        @"/(?:windows|windowsapps|program files(?: \(x86\))?|programdata|appdata|programs|applications|software|软件|steamapps|steam|games?|游戏|bin|runtime|content)/", Options);
    private static readonly Regex CaptureFolder = new(
        @"/(?:screen[ _-]?shots?|screen[ _-]?captures?|screensnips|snipaste|sharex/screenshots|(?:屏幕)?截图|截屏|屏幕快照|微信截图|QQ截图)/", Options);
    private static readonly Regex CaptureName = new(
        @"^(?:screen[ _-]?shot|screen[ _-]?capture|snipaste|pixpin|snipping[ _-]?tool|(?:微信|QQ|企业微信|钉钉|飞书|屏幕|电脑)?(?:截图|截屏)|屏幕快照)(?:$|[\s_（(.-]|[0-9])", Options);
    private static readonly Regex CameraFolder = new(
        @"/(?:dcim|camera|camera roll|camera imports?|imported photos|相机|相机胶卷|相机导入|相机照片|手机照片|导入的照片|[1-9][0-9]{2}(?:canon|msdcf|nikon|apple|fuji|olymp))/", Options);
    private static readonly Regex CameraName = new(
        @"^(?:(?:IMG[ _-]?E?|_?DSC[FNO]?[ _-]?|_MG_|PXL_|DJI_|GOPR|SAM_|MVIMG_|RIMG|DSCF|MVI_)[0-9]{4,}|P[0-9]{7}|20[0-9]{6}_[0-9]{6})(?:$|[\s._(-])", Options);
    private static readonly Regex GameFolder = new(
        @"/(?:userdata/[0-9]+/760/remote/[0-9]+/screenshots|saved/screenshots?|(?:videos|视频)/(?:captures|捕获)|photo[ _-]?mode|gameplayphotos|game[ _-]?(?:screenshots?|captures?|photos?)|游戏(?:内)?(?:截图|截屏|拍照|照片|相册|摄影|留影)|拍照模式)/", Options);
    private static readonly Regex Game = new(
        @"/(?:games?|my games|saved games|游戏|steamapps/common|\.minecraft|minecraft|vrchat|原神|崩坏[^/]*|星穹铁道|鸣潮|绝区零|无限暖暖|逆水寒|燕云十六声|genshin impact(?: game)?|yuanshen|star ?rail|honkai[^/]*|zenless ?zone ?zero|wuthering waves(?: game)?|infinitynikki|cyberpunk 2077)(?:_data)?/", Options);
    private static readonly Regex GameAlbum = new(
        @"/(?:photos?|album|screen[ _-]?shots?|captures?|snapshots?|拍照|相册|照片|留影|截图|截屏)/", Options);

    // Never infer provenance from file size. A tiny cropped screenshot can be
    // genuine and a large texture can dwarf a camera photo.
    public static PhotoSource Classify(string path, long size)
    {
        if (size <= 0 || !PhotoLibrary.IsPhoto(path)) return PhotoSource.Unknown;
        string directory = "/" + Path.GetDirectoryName(path)?.Replace('\\', '/') + "/";
        if (Assets.IsMatch(directory)) return PhotoSource.Unknown;
        string name = Path.GetFileNameWithoutExtension(path);
        if (GameFolder.IsMatch(directory) ||
            (Game.IsMatch(directory) && (GameAlbum.IsMatch(directory) || CaptureName.IsMatch(name))))
            return PhotoSource.Game;
        if (Software.IsMatch(directory)) return PhotoSource.Unknown;
        if (CaptureFolder.IsMatch(directory) || CaptureName.IsMatch(name)) return PhotoSource.Screenshot;
        if (CameraFolder.IsMatch(directory)) return PhotoSource.Camera;
        var kind = Photo.NormalizeKind(Path.GetExtension(path));
        if (kind is "CR2" or "CR3" or "NEF" or "ARW" or "DNG") return PhotoSource.Camera;
        if (kind is "JPG" or "HEIC" or "HEIF" or "TIFF" or "AVIF" && CameraName.IsMatch(name))
            return PhotoSource.Camera;
        return kind == "JPG" && HasCameraMetadata(path) ? PhotoSource.Camera : PhotoSource.Unknown;
    }

    // Use the same screenshot rules in the search filter without ever opening a file.
    internal static bool IsScreenshot(string path)
    {
        string directory = "/" + Path.GetDirectoryName(path)?.Replace('\\', '/') + "/";
        return !GameFolder.IsMatch(directory) && !Game.IsMatch(directory) &&
            (CaptureFolder.IsMatch(directory) || CaptureName.IsMatch(Path.GetFileNameWithoutExtension(path)));
    }

    private static bool HasCameraMetadata(string path)
    {
        try
        {
            using var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            var decoder = new JpegBitmapDecoder(stream, BitmapCreateOptions.DelayCreation, BitmapCacheOption.None);
            return decoder.Frames[0].Metadata is BitmapMetadata metadata &&
                !string.IsNullOrWhiteSpace(metadata.CameraManufacturer) && !string.IsNullOrWhiteSpace(metadata.CameraModel);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or NotSupportedException
            or FormatException or COMException or InvalidOperationException or ArgumentException or OverflowException)
        {
            return false;
        }
    }

    public static IEnumerable<string> ExtraCaptureRoots()
    {
        // General album discovery skips AppData and Program Files. Open only
        // known capture locations, never an entire application or roaming profile.
        var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        var roaming = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
        var roots = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        if (roaming.Length != 0) roots.Add(Path.Combine(roaming, @".minecraft\screenshots"));
        foreach (var game in Children(local))
            roots.Add(Path.Combine(game, @"Saved\Screenshots"));
        foreach (var location in new[] { Environment.SpecialFolder.ProgramFiles, Environment.SpecialFolder.ProgramFilesX86 })
        {
            string folder = Environment.GetFolderPath(location);
            if (folder.Length == 0) continue;
            foreach (var user in Children(Path.Combine(folder, @"Steam\userdata")))
            foreach (var game in Children(Path.Combine(user, @"760\remote")))
                roots.Add(Path.Combine(game, "screenshots"));
            foreach (var game in Children(Path.Combine(folder, @"HoYoPlay\games")))
            {
                roots.Add(Path.Combine(game, "ScreenShot"));
                roots.Add(Path.Combine(game, @"StarRail_Data\ScreenShots"));
                roots.Add(Path.Combine(game, @"ZenlessZoneZero_Data\ScreenShot"));
            }
            roots.Add(Path.Combine(folder, @"Genshin Impact\Genshin Impact Game\ScreenShot"));
            roots.Add(Path.Combine(folder, @"Star Rail\Games\StarRail_Data\ScreenShots"));
            roots.Add(Path.Combine(folder, @"Wuthering Waves\Wuthering Waves Game\Client\Saved\ScreenShot"));
        }
        foreach (var root in roots)
            if (Directory.Exists(root) && LocalDirectory(root)) yield return root;
    }

    private static IEnumerable<string> Children(string folder)
    {
        if (folder.Length == 0 || !Directory.Exists(folder) || !LocalDirectory(folder)) return [];
        try
        {
            return Directory.GetDirectories(folder, "*", new EnumerationOptions
            {
                IgnoreInaccessible = true,
                AttributesToSkip = FileAttributes.System | FileAttributes.Hidden | FileAttributes.ReparsePoint | FileAttributes.Offline
            });
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return []; }
    }

    private static bool LocalDirectory(string path)
    {
        try { return (File.GetAttributes(path) & (FileAttributes.ReparsePoint | FileAttributes.Offline)) == 0; }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return false; }
    }
}
