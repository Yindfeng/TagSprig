using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using TagSprig;

internal static class StoreTests
{
    private sealed class Report(Action<long> onProgress) : IProgress<long>
    {
        void IProgress<long>.Report(long bytes) => onProgress(bytes);
    }

    internal static void Run(string temp)
    {
        static void Check(bool value, string name)
        {
            if (!value) throw new Exception(name);
            Console.WriteLine("PASS " + name);
        }

        string root = Directory.CreateDirectory(Path.Combine(temp, "model-store")).FullName;
        string source = Directory.CreateDirectory(Path.Combine(root, "source")).FullName;
        string model = Path.Combine(source, "model_quantized.onnx");
        string vocab = Path.Combine(source, "vocab.txt");
        var weights = new byte[660000];
        byte[] words = [3, 5, 7];
        string Row(string path, byte[] bytes) => Path.GetFileName(path) + "\t" + bytes.Length + "\t" +
            Convert.ToHexString(SHA256.HashData(bytes)).ToLowerInvariant() + "\thttps://example.invalid/model\n";
        string manifest = Row(model, weights) + Row(vocab, words);
        var store = new EnhancementStore(root, new MemoryStream(Encoding.UTF8.GetBytes(manifest)));
        bool Clean() => !store.HasFiles && !Directory.Exists(store.ModelDirectory + ".install");
        long progress = 0;
        void Install() => store.InstallAsync(source, new Report(bytes => progress = bytes), default).GetAwaiter().GetResult();

        Check(!store.Installed && !store.Share && store.OpenPart(0) == null, "optional models default off");
        File.WriteAllBytes(model, weights);
        File.WriteAllBytes(vocab, words);
        using (var stop = new CancellationTokenSource())
        {
            try
            {
                store.InstallAsync(source, new Report(_ => stop.Cancel()), stop.Token).GetAwaiter().GetResult();
                throw new Exception("install cancellation ignored");
            }
            catch (OperationCanceledException) { Check(Clean(), "cancellation removes partial files"); }
        }
        foreach (byte[] bad in new byte[][] { [3, 5], [3, 5, 7, 9], [3, 5, 8] })
        {
            File.WriteAllBytes(vocab, bad);
            try { Install(); throw new Exception("accepted invalid model"); }
            catch (InvalidDataException) { Check(Clean(), "wrong length or hash rejected atomically"); }
        }
        File.WriteAllBytes(vocab, words);
        Install();
        Check(store.Installed && progress == store.Size && store.OpenPart(0) == null, "verified install remains private");
        using (store.OpenVerified(default))
        {
            store.Share = true;
            Check(store.OpenPart(-1) == null && store.OpenPart(2) == null, "only manifest parts are available");
            using var first = store.OpenPart(0);
            using var second = store.OpenPart(1);
            Check(first?.Length == weights.Length && first.Position == 0 && second?.ReadByte() == words[0],
                "paired transfer reads verified files from byte zero during recognition");
        }
        string installed = Path.Combine(store.ModelDirectory, "vocab.txt");
        File.WriteAllBytes(installed, [3, 4, 7]);
        Check(store.OpenPart(1) == null, "replaced file blocked before transfer");
        try { using var lease = store.OpenVerified(default); throw new Exception("opened corrupt model"); }
        catch (InvalidDataException) { }
        store.Remove();
        Check(Clean() && !store.Share && File.Exists(model) && File.Exists(vocab),
            "removal clears sharing, releases handles and preserves import sources");
    }
}
