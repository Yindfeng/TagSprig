using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Reflection;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;

namespace TagSprig;

// The model is optional. No HTTP client, network request or file is created at app startup.
internal sealed class EnhancementStore
{
    private sealed record Part(string Name, long Size, string Sha256, Uri Source);
    private readonly Part[] parts;
    internal string ModelDirectory { get; }
    private string Staging => ModelDirectory + ".install";
    internal long Size => parts.Sum(part => part.Size);
    internal bool HasFiles => Directory.Exists(ModelDirectory);
    internal bool Installed => HasFiles && parts.All(part =>
        new FileInfo(Path.Combine(ModelDirectory, part.Name)) is { Exists: true } file && file.Length == part.Size);
    // Deliberately session-only, cleared on disconnect, unpair and removal.
    internal volatile bool Share;

    internal EnhancementStore(string data) : this(data, Assembly.GetExecutingAssembly()
        .GetManifestResourceStream("TagSprig.enhance.tsv") ?? throw new InvalidDataException("缺少增强模型清单。")) { }

    internal EnhancementStore(string data, Stream manifest)
    {
        ModelDirectory = Path.Combine(data, "Models", "Chinese-CLIP-v1");
        using var reader = new StreamReader(manifest);
        var entries = new List<Part>();
        foreach (string name in new[] { "model_quantized.onnx", "vocab.txt" })
        {
            var fields = reader.ReadLine()?.Split('\t');
            if (fields is not [_, _, _, _] || fields[0] != name ||
                !long.TryParse(fields[1], out long size) || size <= 0 ||
                fields[2].Length != 64 || !fields[2].All(Uri.IsHexDigit) ||
                !Uri.TryCreate(fields[3], UriKind.Absolute, out var url) || url.Scheme != Uri.UriSchemeHttps)
                throw new InvalidDataException("增强模型清单无效。");
            entries.Add(new(name, size, fields[2], url));
        }
        parts = entries.ToArray();
    }

    private static void RejectLink(string path)
    {
        if (File.GetAttributes(path).HasFlag(FileAttributes.ReparsePoint))
            throw new IOException("模型目录和文件不能使用链接。");
    }

    private void ClearFolder(string directory)
    {
        if (!Directory.Exists(directory)) return;
        RejectLink(Path.GetDirectoryName(directory)!);
        RejectLink(directory);
        // Never recursively delete anything the user may have copied here.
        foreach (var part in parts) File.Delete(Path.Combine(directory, part.Name));
        Directory.Delete(directory);
    }

    internal void Remove()
    {
        Share = false;
        SemanticEngine.ClearCache();
        ClearFolder(ModelDirectory);
        ClearFolder(Staging);
    }

    internal async Task InstallAsync(string? sourceFolder, IProgress<long> progress, CancellationToken token)
    {
        if (HasFiles) throw new IOException("请先移除现有增强模型。");
        token.ThrowIfCancellationRequested();
        Directory.CreateDirectory(Path.GetDirectoryName(ModelDirectory)!);
        RejectLink(Path.GetDirectoryName(ModelDirectory)!);
        ClearFolder(Staging);
        Directory.CreateDirectory(Staging);
        try
        {
            RejectLink(Staging);
            using var client = sourceFolder == null ? new HttpClient { Timeout = TimeSpan.FromSeconds(60) } : null;
            long completed = 0;
            foreach (var part in parts)
            {
                using var response = client == null ? null :
                    await client.GetAsync(part.Source, HttpCompletionOption.ResponseHeadersRead, token);
                response?.EnsureSuccessStatusCode();
                if (response?.Content.Headers.ContentLength is long size && size != part.Size)
                    throw new InvalidDataException("下载文件大小不符。");
                using Stream source = response == null
                    ? File.OpenRead(Path.Combine(sourceFolder!, part.Name))
                    : await response.Content.ReadAsStreamAsync(token);
                using var target = new FileStream(Path.Combine(Staging, part.Name), FileMode.CreateNew,
                    FileAccess.Write, FileShare.None, 81920, FileOptions.Asynchronous);
                using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
                using var idle = CancellationTokenSource.CreateLinkedTokenSource(token);
                var buffer = new byte[81920];
                long count = 0, reported = 0;
                while (true)
                {
                    idle.CancelAfter(TimeSpan.FromSeconds(60));
                    int read = await source.ReadAsync(buffer, idle.Token);
                    if (read == 0) break;
                    count += read;
                    if (count > part.Size) throw new InvalidDataException("模型文件过大。");
                    hash.AppendData(buffer, 0, read);
                    await target.WriteAsync(buffer.AsMemory(0, read), token);
                    if (count - reported >= 512 * 1024)
                    {
                        progress.Report(completed + count);
                        reported = count;
                    }
                }
                Verify(part, count, hash.GetHashAndReset());
                progress.Report(completed += count);
            }
            token.ThrowIfCancellationRequested();
            Directory.Move(Staging, ModelDirectory);
        }
        finally { ClearFolder(Staging); }
    }

    private static void Verify(Part part, long size, byte[] hash)
    {
        if (size != part.Size || !Convert.ToHexString(hash).Equals(part.Sha256, StringComparison.OrdinalIgnoreCase))
            throw new InvalidDataException($"文件 {part.Name} 校验失败，请重新获取。");
    }

    private FileStream VerifiedFile(Part part, CancellationToken token)
    {
        string path = Path.Combine(ModelDirectory, part.Name);
        RejectLink(Path.GetDirectoryName(ModelDirectory)!);
        RejectLink(ModelDirectory);
        RejectLink(path);
        var file = File.OpenRead(path);
        try
        {
            if (file.Length != part.Size) throw new InvalidDataException("模型文件大小不符。");
            using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
            var buffer = new byte[81920];
            int read;
            while ((read = file.Read(buffer)) > 0)
            {
                token.ThrowIfCancellationRequested();
                hash.AppendData(buffer, 0, read);
            }
            Verify(part, file.Length, hash.GetHashAndReset());
            file.Position = 0;
            return file;
        }
        catch { file.Dispose(); throw; }
    }

    private sealed class Lease(FileStream model, FileStream vocab) : IDisposable
    {
        public void Dispose() { model.Dispose(); vocab.Dispose(); }
    }

    // Keep read-only handles open until the engine is disposed, preventing replacement after verification.
    internal IDisposable OpenVerified(CancellationToken token)
    {
        var model = VerifiedFile(parts[0], token);
        try { return new Lease(model, VerifiedFile(parts[1], token)); }
        catch { model.Dispose(); throw; }
    }

    // Called only by PhotoReceiver after authenticating the paired phone.
    internal Stream? OpenPart(int index)
    {
        if (!Share || (uint)index >= parts.Length) return null;
        try
        {
            if (!Installed) return null;
            var file = VerifiedFile(parts[index], CancellationToken.None);
            if (Share) return file;
            file.Dispose();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or InvalidDataException) { }
        return null;
    }
}
