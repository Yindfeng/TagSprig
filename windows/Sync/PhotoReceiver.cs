using System;
using System.Buffers.Binary;
using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Threading;
using System.Threading.Tasks;

namespace TagSprig;

// One connection per file. No filename, filesystem path or delete command on the wire.
internal sealed class PhotoReceiver : IDisposable
{
    internal const int Port = 48561;
    internal const long Limit = 128L * 1024 * 1024;
    private readonly TcpListener listener;
    private readonly CancellationTokenSource stop = new();
    private readonly X509Certificate2 certificate;
    private readonly string trust, folder;
    private readonly Action<string> report;
    private readonly Func<string, Task<bool>> approve;
    private DateTime pairingUntil;
    private byte[]? tokenHash;
    private Task? serving;

    internal PhotoReceiver(string data, string folder, Action<string> report, Func<string,Task<bool>> approve,
        IPAddress? bind = null, int port = Port)
    {
        this.folder = folder;
        this.report = report;
        this.approve = approve;
        Directory.CreateDirectory(data);
        trust = Path.Combine(data, "phone.trust");
        if (File.Exists(trust)) tokenHash = File.ReadAllBytes(trust);
        string pfx = Path.Combine(data, "receiver.pfx");
        if (!File.Exists(pfx))
        {
            using var key = RSA.Create(3072);
            var request = new CertificateRequest("CN=TagSprig", key, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
            using var cert = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(5));
            File.WriteAllBytes(pfx, cert.Export(X509ContentType.Pfx));
        }
        certificate = X509CertificateLoader.LoadPkcs12FromFile(pfx, null, X509KeyStorageFlags.UserKeySet);
        listener = new TcpListener(bind ?? IPAddress.Any, port);
        listener.Server.ExclusiveAddressUse = true;
    }

    internal int BoundPort => ((IPEndPoint)listener.LocalEndpoint).Port;
    internal bool Paired => tokenHash != null;
    internal void AllowPairing() => pairingUntil = DateTime.UtcNow.AddMinutes(3);

    internal void Start()
    {
        listener.Start(8);
        serving = Task.Run(Listen);
    }

    internal static bool Local(IPAddress ip)
    {
        var b = ip.GetAddressBytes();
        return b.Length == 4 && (b[0] == 10 || b[0] == 192 && b[1] == 168 ||
            b[0] == 172 && b[1] is >= 16 and <= 31 || b[0] == 127);
    }

    private async Task Listen()
    {
        while (!stop.IsCancellationRequested)
        {
            try
            {
                using TcpClient peer = await listener.AcceptTcpClientAsync(stop.Token);
                if (!Local(((IPEndPoint)peer.Client.RemoteEndPoint!).Address)) continue;
                using var timeout = CancellationTokenSource.CreateLinkedTokenSource(stop.Token);
                timeout.CancelAfter(TimeSpan.FromSeconds(10));
                using var ssl = new SslStream(peer.GetStream());
                await ssl.AuthenticateAsServerAsync(new SslServerAuthenticationOptions { ServerCertificate = certificate }, timeout.Token);
                await Handle(ssl, timeout);
            }
            catch (Exception) when (stop.IsCancellationRequested) { break; }
            catch (Exception ex) when (ex is IOException or OperationCanceledException or SocketException
                or System.Security.Authentication.AuthenticationException or UnauthorizedAccessException or InvalidDataException)
            {
                report(ex is UnauthorizedAccessException ? "无法写入，请检查接收位置" : "连接中断或文件未通过校验，手机可重试");
            }
        }
    }

    private async Task Handle(Stream wire, CancellationTokenSource timeout)
    {
        var ct = timeout.Token;
        byte[] header = new byte[37];
        await wire.ReadExactlyAsync(header, ct);
        if (!header.AsSpan(0,4).SequenceEqual("TSP1"u8)) return;
        byte[] key = header[5..];
        if (header[4] == 1 && !Paired && DateTime.UtcNow < pairingUntil)
        {
            timeout.CancelAfter(TimeSpan.FromSeconds(90));
            byte[] pin = SHA256.HashData(certificate.RawData);
            // Both screens must show the same code for this TLS certificate and this request.
            string code = Convert.ToHexString(SHA256.HashData([..pin, ..key]))[..10];
            if (!await approve(code).WaitAsync(ct) || DateTime.UtcNow >= pairingUntil) return;
            ct.ThrowIfCancellationRequested();
            byte[] secret = RandomNumberGenerator.GetBytes(32);
            byte[] hash = SHA256.HashData(secret);
            await File.WriteAllBytesAsync(trust + ".new", hash, ct);
            ct.ThrowIfCancellationRequested();
            File.Move(trust + ".new", trust, true);
            tokenHash = hash;
            await wire.WriteAsync(new byte[]{1}, ct);
            await wire.WriteAsync(secret, ct);
            report("已配对，等待手机发送成片");
            return;
        }
        if (header[4] != 2 || tokenHash == null ||
            !CryptographicOperations.FixedTimeEquals(tokenHash, SHA256.HashData(key))) return;
        await wire.WriteAsync(new byte[]{1}, ct);
        timeout.CancelAfter(TimeSpan.FromMinutes(3));
        byte[] metadata = new byte[40];
        await wire.ReadExactlyAsync(metadata, ct);
        long size = BinaryPrimitives.ReadInt64BigEndian(metadata);
        string name = await Save(wire, folder, size, metadata[8..], ct);
        await wire.WriteAsync(new byte[]{1}, ct);
        report($"已收到  {name}    {DateTime.Now:HH:mm}");
    }

    private static string Extension(ReadOnlySpan<byte> head)
    {
        if (head.StartsWith(new byte[]{255,216,255})) return ".jpg";
        if (head.StartsWith(new byte[]{137,80,78,71,13,10,26,10})) return ".png";
        if (head.StartsWith("RIFF"u8) && head[8..].StartsWith("WEBP"u8)) return ".webp";
        if (head[4..].StartsWith("ftyp"u8))
        {
            if (head[8..].StartsWith("avif"u8)) return ".avif";
            if (head[8..].StartsWith("heic"u8) || head[8..].StartsWith("heix"u8) ||
                head[8..].StartsWith("mif1"u8)) return ".heic";
        }
        throw new InvalidDataException();
    }

    internal static async Task<string> Save(Stream input, string folder, long size, byte[] expected, CancellationToken ct)
    {
        if (size is < 12 or > Limit || expected.Length != 32) throw new InvalidDataException();
        byte[] head = new byte[12];
        await input.ReadExactlyAsync(head, ct);
        string ext = Extension(head);
        Directory.CreateDirectory(folder);
        string temp = Path.Combine(folder, ".tagsprig-" + Guid.NewGuid().ToString("N") + ".part");
        try
        {
            using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
            await using (var output = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, FileShare.None, 65536, true))
            {
                hash.AppendData(head);
                await output.WriteAsync(head, ct);
                byte[] buf = new byte[65536];
                for (long left = size - head.Length; left > 0;)
                {
                    int n = await input.ReadAsync(buf.AsMemory(0, (int)Math.Min(left, buf.Length)), ct);
                    if (n == 0) throw new EndOfStreamException();
                    hash.AppendData(buf, 0, n);
                    await output.WriteAsync(buf.AsMemory(0, n), ct);
                    left -= n;
                }
                if (!CryptographicOperations.FixedTimeEquals(hash.GetHashAndReset(), expected)) throw new InvalidDataException();
                output.Flush(true);
            }
            string stem = "成片-" + Convert.ToHexString(expected)[..24];
            for (int i = 0; ; i++)
            {
                string name = stem + (i == 0 ? "" : "-" + i) + ext;
                string path = Path.Combine(folder, name);
                ct.ThrowIfCancellationRequested();
                if (!File.Exists(path)) { File.Move(temp, path); return name; }
                using var prior = File.OpenRead(path);
                if (prior.Length == size && (await SHA256.HashDataAsync(prior, ct)).AsSpan().SequenceEqual(expected)) return name;
            }
        }
        finally { File.Delete(temp); }
    }

    public void Dispose()
    {
        stop.Cancel();
        listener.Stop();
        if (serving == null) certificate.Dispose();
        else _ = serving.ContinueWith(_ => certificate.Dispose(), TaskScheduler.Default);
    }
}
