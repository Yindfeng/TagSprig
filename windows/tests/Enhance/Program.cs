using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using TagSprig;

string temp = Directory.CreateTempSubdirectory("enhance-").FullName;
try
{
    StoreTests.Run(temp);
    var store = new EnhancementStore(temp);
    if (store.Size != 190951944 || store.Installed || store.Share) throw new Exception("Unexpected pack defaults");
    if (!SemanticEngine.NearBest(.44f, .43f, false) || SemanticEngine.NearBest(.44f, .36f, false)
        || !SemanticEngine.NearBest(.9f, .83f, true) || SemanticEngine.NearBest(.9f, .70f, true))
        throw new Exception("Unexpected search display band");
    if (args.Length == 0) return; // The routine suite must never download or open personal files.
    string? source = args.Single() == "--download" ? null : args[0];
    var watch = Stopwatch.StartNew();
    store.InstallAsync(source, new Progress<long>(), default).GetAwaiter().GetResult();
    Console.WriteLine($"Verified {store.Size} bytes in {watch.ElapsedMilliseconds} ms");
    watch.Restart();
    using (store.OpenVerified(default))
    using (var engine = new SemanticEngine(store.ModelDirectory))
    {
        string[] paths = Directory.GetFiles(Path.Combine(AppContext.BaseDirectory, "Samples"), "*.jpg");
        var images = paths.ToDictionary(p => Path.GetFileName(p)!, engine.Image);
        Console.WriteLine($"Loaded model and embedded {images.Count} photos in {watch.ElapsedMilliseconds} ms");
        void Top(float[] vector, string expected)
        {
            var top = images.Select(x => (x.Key, Score: SemanticEngine.Similarity(vector, x.Value)))
                .OrderByDescending(x => x.Score).First();
            Console.WriteLine($"Expected {expected}, got {top.Key} ({top.Score:f3})");
            if (top.Key != expected || !float.IsFinite(top.Score)) throw new Exception("Unexpected search ranking");
        }
        Top(engine.Text("苹果"), "apple.jpg");
        Top(engine.Text("人物肖像"), "formal-portrait.jpg");
        Top(engine.Text("瀑布"), "林中瀑布.jpg");
        Top(engine.Text("山羊"), "崖上的山羊.jpg");
        Top(engine.Text("秋天"), "湖畔秋色.jpg");
        Top(engine.Text("冰川"), "冰川湖.jpg");
        Top(engine.Text("山间的花朵"), "山间花甸.jpg");
        Top(engine.Text("宇航员"), "formal-portrait.jpg");
        Top(engine.Image(paths.First(p => p.EndsWith("apple.jpg"))), "apple.jpg");
        if (engine.Text(new string('A', 4096)).Length != 512) throw new Exception("Unexpected vector size");
    }
    store.Remove();
    if (store.HasFiles) throw new Exception("Failed to release and remove pack");
}
finally { Directory.Delete(temp, true); }
