using System;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using TagSprig;

static void Check(bool condition, string message)
{
    if (!condition) throw new Exception(message);
    Console.WriteLine("PASS " + message);
}
static string Digest(string file) => Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(file)));
var leap = new DateOnly(2024,2,29);
Check(CalendarDate.Range(leap, false) == (new DateOnly(2024,1,29),35), "Leap month");
Check(CalendarDate.Range(new(2026,12,31),true) == (new DateOnly(2026,12,28),7), "Week crossing year");
Check(CalendarDate.Range(new(2026,3,31),false).Days == 42, "Six week grid");
Check(CalendarDate.Describe(new(2026,2,16)).Holiday == "除夕"
    && CalendarDate.Describe(new(2026,2,17)).Lunar == "正月初一"
    && CalendarDate.Describe(new(2020,10,1)).Holiday == "国庆节 · 中秋节"
    && CalendarDate.Describe(new(2025,7,25)).Short == "闰六月", "Lunar holidays");
Check(CalendarDate.Limit(new(1899,12,31)) == CalendarDate.Min &&
    CalendarDate.Limit(new(2101,1,1)) == CalendarDate.Max, "Boundaries");
var temp = Directory.CreateTempSubdirectory("calendar-");
try
{
    var store = new CalendarStore(temp.FullName);
    string a = Path.Combine(AppContext.BaseDirectory,"a.jpg"), b = Path.Combine(AppContext.BaseDirectory,"b.jpg");
    string hashA = Digest(a), hashB = Digest(b);
    var next = leap.AddDays(1);
    store.SaveNote(leap, "春天\n第二行");
    store.Draft(leap, "草稿");
    store.SaveNote(next, "三月");
    store = new CalendarStore(temp.FullName);
    Check(store.Note(leap) == "春天\n第二行" && store.Draft(leap) == "草稿"
        && store.Note(next) == "三月" && !store.HasPhoto(leap), "Separate journal and draft after restart");
    store.Draft(leap,null);
    store.SaveNote(leap,"修改");
    store.Put(leap,a);
    string copy = Path.Combine(temp.FullName,"Calendar","2024-02-29.jpg");
    string first = Digest(copy);
    Check(store.Image(leap,120) is { PixelWidth: <=120, PixelHeight: <=120, IsFrozen:true }, "Bounded thumbnail");
    try { store.Put(leap,Path.Combine(temp.FullName,"missing.jpg")); throw new Exception(); } catch(IOException) {}
    Check(Digest(copy)==first,"Failed import preserves existing photo");
    using (File.Open(copy, FileMode.Open, FileAccess.Read, FileShare.Read))
    {
        try { store.Put(leap,b); throw new Exception(); }
        catch(Exception error) when (error is IOException or UnauthorizedAccessException) {}
        Check(Digest(copy)==first, "Locked destination preserves existing photo");
    }
    store.Put(leap,b);
    Check(Digest(copy)!=first && store.Note(leap)=="修改", "Replacement preserves entry");
    store.RemovePhoto(leap);
    Check(!store.HasPhoto(leap) && store.Note(leap)=="修改","Removing photo preserves entry");
    store.Put(leap,a);
    store.RemoveNote(leap);
    Check(store.HasPhoto(leap) && store.Note(leap)=="","Removing entry preserves photo");
    store.SaveNote(new(2020,2,29),"四年前");
    store.SaveNote(new(2027,2,28),"不同日期");
    Check(store.Memories(new(2028,2,29)).SequenceEqual(new DateOnly[]{leap,new(2020,2,29)}), "Exact anniversaries");
    Check(Digest(a)==hashA && Digest(b)==hashB,"Original hashes unchanged");
    DateTime now = leap.ToDateTime(new TimeOnly(12,0));
    try { store.Remind(leap,new(10,0),now); throw new Exception(); } catch(ArgumentException) {}
    store.Remind(next,new(9,0),now);
    store.Remind(next,new(15,45),now);
    store = new CalendarStore(temp.FullName);
    Check(store.Alarms().Single().Value == new TimeOnly(15,45), "Reminder persisted and changed");
    store.Remind(next,null,now);
    Check(store.Alarms().Count == 0 && store.Note(next)=="三月", "Cancel independently");
    Check(!Directory.EnumerateFiles(temp.FullName,"*.tmp",SearchOption.AllDirectories).Any(), "No write leftovers");
}
finally
{
    foreach (string path in Directory.EnumerateFiles(temp.FullName,"*",SearchOption.AllDirectories)) File.Delete(path);
    if (Directory.Exists(Path.Combine(temp.FullName,"Calendar"))) Directory.Delete(Path.Combine(temp.FullName,"Calendar"));
    temp.Delete();
}
