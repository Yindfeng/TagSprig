using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Media.Imaging;
using TagSprig;

internal static class AlbumTests
{
    internal static void Run(string root, string jpg, string png, Action<bool,string> check)
    {
        var store = Directory.CreateDirectory(Path.Combine(root, "state")).FullName;
        var source = Directory.CreateDirectory(Path.Combine(root, "鸣潮")).FullName;
        var file = Path.Combine(source,"截图_001.jpg");
        File.Copy(jpg,file);
        var hash = SHA256.HashData(File.ReadAllBytes(file));
        var config = new LibraryState { AllDrives = false, Folders = [source] };
        var path = Path.Combine(store,"library.json");
        File.WriteAllText(path, """{"AllDrives":false,"Folders":["old"],"FolderTypes":{"old":"Camera"},"SourceEdits":{"old.jpg":"Game"}}""");
        var previous = LibraryState.Load(store);
        check(previous.Albums.Count == 0 && previous.Folders.SequenceEqual(["old"])
            && previous.FolderTypes["old"] == "Camera" && previous.SourceEdits["old.jpg"] == "Game","legacy source settings, no seeded albums");
        config.SourceEdits = previous.SourceEdits;
        config.FolderTypes = previous.FolderTypes;
        Entry[] Scan()
        {
            var catalog = new PhotoIndex(store);
            catalog.ScanAsync([source],new Dictionary<string, PhotoSource> { [source]=PhotoSource.Folder }).GetAwaiter().GetResult();
            return catalog.Items.Values.ToArray();
        }
        var first = Scan().Single();
        check(first.Source == PhotoSource.Game,"manually connected directory retains source inference");
        var overrides = new PhotoIndex(store);
        overrides.ScanAsync([source],new Dictionary<string, PhotoSource> { [source]=PhotoSource.Camera },
            new Dictionary<string, PhotoSource> { [file]=PhotoSource.Screenshot }).GetAwaiter().GetResult();
        check(overrides.Items[file].Source == PhotoSource.Screenshot,"manual edits override legacy folder assignments");
        var album = new SmartAlbum { Name = "关键词", Rules = [
            new(AlbumField.Name,"图_001"),
            new(AlbumField.Folder,"绝区零，鸣潮"),
            new(AlbumField.Format,".jpeg, PNG"),
            new(AlbumField.Taken,"2024-02-29",Until:"2024-02-29"),
            new(AlbumField.Shape,"2"),
            new(AlbumField.Size,"1"),
            new(AlbumField.Source,"Game"),
            new(AlbumField.Name,"练习",true)] };
        check(new AlbumQuery(album).Evaluate(first) == true,"all fields, alternatives and EXIF capture date + rotated shape");
        var second = new SmartAlbum { Name="另一册", Any=true, Rules=[
            new(AlbumField.Name,"001"), new(AlbumField.Format,"png"), new(AlbumField.Name,"练习",true)] };
        var any = new AlbumQuery(second);
        check(any.Evaluate(first) == true,"same photo belongs to multiple albums");
        var another = Path.Combine(source,"作业.png");
        File.Copy(png,another);
        File.Copy(png,Path.Combine(source,"练习.png"));
        var expanded = Scan();
        check(expanded.Length == 3 && expanded.Count(f => any.Evaluate(f) == true) == 2,"new photo, any match and exclusion veto");
        File.Delete(another);
        check(Scan().Count(f => any.Evaluate(f) == true) == 1,"removed file leaves album");
        var ocr = new SmartAlbum { Name="作业", Rules=[new(AlbumField.Source,"Game"),new(AlbumField.Text,"实验|作业")] };
        check(new AlbumQuery(ocr).Evaluate(first) == null && new AlbumQuery(ocr).Evaluate(first with {Source=PhotoSource.Camera}) == false,
            "OCR remains pending until enabled, source condition can reject without OCR");
        var excludedOcr = second with {Rules=[.. second.Rules,new(AlbumField.Text,"实验",true)]};
        check(new AlbumQuery(excludedOcr).Evaluate(first)==null,"pending excluded criteria cannot leak photos");
        var withKnown = second with {Rules=[.. second.Rules,new(AlbumField.Subject,"Portrait")]};
        check(new AlbumQuery(withKnown).Evaluate(first) == true, "any can match without a scan");
        album = album with { Excluded=[file.ToUpperInvariant()] };
        config.Albums = [second,album];
        config.AlbumsCollapsed = true;
        config.Save(store);
        var restored = LibraryState.Load(store);
        check(restored.AlbumsCollapsed && restored.Albums.Select(a => a.Id).SequenceEqual(new[]{second.Id,album.Id}) &&
            restored.Albums[1].Name == "关键词" && restored.Albums[1].Rules.SequenceEqual(album.Rules) &&
            new AlbumQuery(restored.Albums[1]).Evaluate(first) == false && new AlbumQuery(restored.Albums[0]).Evaluate(first) == true,
            "album order, name, rules, independent exclusions and collapse survive restart");
        var changed = second.Edit("已改名",false,[new(AlbumField.Name,"missing")]);
        check(changed.Id == second.Id && changed.Name == "已改名" && new AlbumQuery(changed).Evaluate(first) == false,"rename and edit rules");
        restored.Albums.Clear();
        restored.Save(store);
        var final = LibraryState.Load(store);
        check(final.Albums.Count == 0 && hash.SequenceEqual(SHA256.HashData(File.ReadAllBytes(file))) &&
            final.Folders.Single() == source && final.FolderTypes["old"] == "Camera" && final.SourceEdits["old.jpg"] == "Game",
            "deleting albums preserves original SHA-256, sources and previous assignments");
    }

    internal static async Task Ocr(BitmapSource image, Action<bool,string> check)
    {
        var directory = Directory.CreateTempSubdirectory("AlbumOcr-");
        try
        {
            string file = Path.Combine(directory.FullName,"截图.png");
            var encoder = new PngBitmapEncoder();
            encoder.Frames.Add(BitmapFrame.Create(image));
            using (var stream = File.Create(file)) encoder.Save(stream);
            var entry = new Entry(new Photo(file,File.GetLastWriteTime(file)), PhotoSource.Screenshot, new FileInfo(file).Length);
            var album = new SmartAlbum { Name = "资料", Rules = [new(AlbumField.Source, "Screenshot"),
                new(AlbumField.Text,"实验,相册"),new(AlbumField.Text,"作业",true)] };
            var (result,skipped) = await new AlbumQuery(album).Analyze([entry],new Progress<int>(),CancellationToken.None);
            var store = new LibraryState { Albums = [result] };
            store.Save(directory.FullName);
            var restored = LibraryState.Load(directory.FullName).Albums.Single();
            check(skipped == 0 && new AlbumQuery(restored).Evaluate(entry) == true,
                "source + multiple OCR terms + exclusion persist after reload");
            check(!File.ReadAllText(Path.Combine(directory.FullName,"library.json")).Contains("TAGSPRIG"),
                "OCR result text is not copied to settings");
            var veto = restored.Edit("资料",false,[..restored.Rules,new(AlbumField.Text,"相册",true)]);
            var (filtered,_) = await new AlbumQuery(veto).Analyze([entry],new Progress<int>(),CancellationToken.None);
            check(new AlbumQuery(filtered).Evaluate(entry) == false, "negative OCR veto");
        }
        finally { directory.Delete(true); }
    }

    internal static async Task Vision(string file, Action<bool,string> check)
    {
        var photo = new Entry(new Photo(file,File.GetLastWriteTime(file)),PhotoSource.Camera,new FileInfo(file).Length);
        var album = new SmartAlbum { Rules = [new(AlbumField.Subject,"Animal")] };
        var query = new AlbumQuery(album);
        check(query.Evaluate(photo) == null,"animal detection remains pending before explicit scan");
        var (updated,skipped) = await query.Analyze([photo],new Progress<int>(),CancellationToken.None);
        var result = new AlbumQuery(updated);
        check(skipped == 0 && result.Evaluate(photo) == true,"local animal recognition on public goat");
        check(result.Evaluate(photo with { Bytes = photo.Bytes+1 }) == null,"changed photo invalidates decision");
        check(updated.Edit("新相册",false,[new(AlbumField.Subject,"Food")]).Results.Count == 0,"rule edits invalidate old answers");
    }
}
