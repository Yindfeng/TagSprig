using System.Net;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using TagSprig;

// Optional emulator check. Do not listen on a LAN interface or use the user's pairing or library.
internal static class ModelLoopback
{
    internal static async Task Run(string modelDir)
    {
        if (!Directory.Exists(modelDir)) throw new DirectoryNotFoundException(modelDir);
        var temp = Directory.CreateTempSubdirectory("tagsprig-model-loopback-");
        try
        {
            using var deadline = new CancellationTokenSource(TimeSpan.FromMinutes(10));
            var ct = deadline.Token;
            // Keep this protocol test independent of the optional inference runtime.
            using var manifest = new StreamReader(typeof(ModelLoopback).Assembly
                .GetManifestResourceStream("TagSprig.enhance.tsv")!);
            string[] names = ["model_quantized.onnx", "vocab.txt"];
            var expected = new List<(string path, long size, string hash)>();
            foreach (string name in names)
            {
                string[] fields = manifest.ReadLine()!.Split('\t');
                string path = Path.Combine(Path.GetFullPath(modelDir), name);
                if (fields[0] != name || !File.Exists(path) || File.GetAttributes(path).HasFlag(FileAttributes.ReparsePoint))
                    throw new InvalidDataException($"Missing or invalid model file: {name}");
                expected.Add((path,long.Parse(fields[1]),fields[2]));
            }
            int opened = 0;
            Stream? last = null;
            Stream? Provide(int id)
            {
                if ((uint)id >= expected.Count) return null;
                var info = expected[id];
                var part = File.OpenRead(info.path);
                try
                {
                    if (part.Length != info.size || !Convert.ToHexString(SHA256.HashData(part))
                            .Equals(info.hash, StringComparison.OrdinalIgnoreCase))
                        throw new InvalidDataException("Model checksum failed");
                    part.Position = 0;
                }
                catch { part.Dispose(); throw; }
                Volatile.Write(ref last, part);
                Interlocked.Or(ref opened, 1 << id);
                Console.WriteLine($"Streaming part {id} ({part.Length} bytes)");
                return part;
            }

            string state = Path.Combine(temp.FullName, "state");
            using var server = new PhotoReceiver(state, Path.Combine(temp.FullName, "inbox"),
                Console.WriteLine, _ => Task.FromResult(true), IPAddress.Loopback, modelSource: Provide);
            using var cert = X509CertificateLoader.LoadPkcs12FromFile(Path.Combine(state, "receiver.pfx"), null);
            server.Start();
            server.AllowPairing();
            Console.WriteLine("MODEL_PIN=" + Convert.ToHexString(SHA256.HashData(cert.RawData)));
            Console.Out.Flush();
            var pairingDeadline = DateTime.UtcNow.AddMinutes(3);
            while (Volatile.Read(ref opened) != 3 || Volatile.Read(ref last)?.CanRead != false)
            {
                if (!server.Paired && DateTime.UtcNow >= pairingDeadline)
                    throw new TimeoutException("Emulator did not pair within three minutes.");
                await Task.Delay(250, ct);
            }
            Console.WriteLine("Both model streams closed. Check the Android installation test for verification.");
        }
        finally { temp.Delete(true); }
    }
}
