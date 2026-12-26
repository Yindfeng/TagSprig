using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Windows.Media.Imaging;

namespace TagSprig;

// Only a date and a fixed extension identify a record. Never store the source path.
internal sealed class CalendarStore(string root)
{
    private readonly string folder = Path.Combine(root, "Calendar");
    private string FileFor(DateOnly day, string ext) => Path.Combine(folder, day.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) + ext);

    private void Write(string target, Action<Stream> encode)
    {
        Directory.CreateDirectory(folder);
        string temp = target + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            using (var file = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                encode(file);
                file.Flush(true);
            }
            File.Move(temp, target, true);
        }
        finally { File.Delete(temp); }
    }

    internal bool HasPhoto(DateOnly day) => File.Exists(FileFor(day, ".jpg"));
    internal bool HasNote(DateOnly day) => File.Exists(FileFor(day, ".txt"));
    internal string Note(DateOnly day) => HasNote(day) ? File.ReadAllText(FileFor(day, ".txt"), new UTF8Encoding(false, true)) : "";
    internal bool HasDraft(DateOnly day) => File.Exists(FileFor(day, ".draft"));
    internal string? Draft(DateOnly day) => File.Exists(FileFor(day, ".draft")) ? File.ReadAllText(FileFor(day, ".draft")) : null;
    internal void Draft(DateOnly day, string? text)
    {
        if (text == null) File.Delete(FileFor(day, ".draft"));
        else Write(FileFor(day, ".draft"), s => s.Write(Encoding.UTF8.GetBytes(text)));
    }
    internal void SaveNote(DateOnly day, string text)
    {
        if (string.IsNullOrWhiteSpace(text)) throw new ArgumentException("日记不能为空");
        Write(FileFor(day, ".txt"), s => s.Write(Encoding.UTF8.GetBytes(text)));
    }
    internal void RemoveNote(DateOnly day) => File.Delete(FileFor(day, ".txt"));
    internal void RemovePhoto(DateOnly day) => File.Delete(FileFor(day, ".jpg"));

    internal void Put(DateOnly day, string source)
    {
        string target = FileFor(day, ".jpg");
        if (Path.GetFullPath(source).StartsWith(folder + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase)) throw new IOException("请选择日历外的原图");
        var photo = PhotoLibrary.LoadPreview(source, 1440);
        var encoder = new JpegBitmapEncoder { QualityLevel = 90 };
        encoder.Frames.Add(BitmapFrame.Create(photo));
        Write(target, encoder.Save);
    }

    internal BitmapSource? Image(DateOnly day, int edge)
    {
        if (!HasPhoto(day)) return null;
        try { return PhotoLibrary.LoadPreview(FileFor(day, ".jpg"), edge); }
        catch (Exception) { return null; } // Retain the record so it can be replaced or removed.
    }

    internal IEnumerable<DateOnly> Memories(DateOnly day) =>
        CalendarDate.Earlier(day).Where(d => HasPhoto(d) || HasNote(d));

    internal void Remind(DateOnly day, TimeOnly? time, DateTime now)
    {
        string file = FileFor(day, ".alarm");
        if (time is null) { File.Delete(file); return; }
        var at = day.ToDateTime(time.Value);
        if (at <= now || TimeZoneInfo.Local.IsInvalidTime(at)) throw new ArgumentException("请选择未来的有效时间");
        Write(file, s => s.Write(Encoding.ASCII.GetBytes(time.Value.ToString("HH:mm", CultureInfo.InvariantCulture))));
    }

    internal Dictionary<DateOnly,TimeOnly> Alarms()
    {
        Dictionary<DateOnly,TimeOnly> result = [];
        if (Directory.Exists(folder))
            foreach (string file in Directory.EnumerateFiles(folder, "*.alarm"))
                if (DateOnly.TryParseExact(Path.GetFileNameWithoutExtension(file), "yyyy-MM-dd", CultureInfo.InvariantCulture,
                        DateTimeStyles.None, out var day)
                    && TimeOnly.TryParseExact(File.ReadAllText(file), "HH:mm", CultureInfo.InvariantCulture,
                        DateTimeStyles.None, out var time)) result[day] = time;
        return result;
    }
}
