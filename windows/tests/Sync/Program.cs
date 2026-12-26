using System.Buffers.Binary;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Cryptography.X509Certificates;
using System.Security.Cryptography;
using TagSprig;

if (args is ["--serve-model", var modelDir])
{
    await ModelLoopback.Run(modelDir);
    return;
}

static void Check(bool ok) { if (!ok) throw new InvalidOperationException(); }
Check(PhotoReceiver.Local(IPAddress.Parse("192.168.1.20")));
Check(!PhotoReceiver.Local(IPAddress.Parse("172.32.1.1")));
Check(!PhotoReceiver.Local(IPAddress.Parse("203.0.113.5")));
var temp = Directory.CreateTempSubdirectory("receiver-");
try
{
    string folder = temp.FullName;
    byte[] photo = [255,216,255, ..RandomNumberGenerator.GetBytes(102400)];
    var digest = SHA256.HashData(photo);
    Task<string> Save(byte[] data, long length, byte[] expected) =>
        PhotoReceiver.Save(new MemoryStream(data), folder, length, expected, CancellationToken.None);
    async Task Reject(byte[] bytes,long size,byte[] hash)
    {
        try { await Save(bytes,size,hash); throw new InvalidOperationException("Unexpected acceptance"); }
        catch (Exception ex) when (ex is InvalidDataException or EndOfStreamException) { }
        Check(Directory.GetFiles(folder).Length == 0);
    }
    await Reject(photo,PhotoReceiver.Limit+1,digest);
    await Reject(photo[..42],photo.Length,digest);
    await Reject(photo,photo.Length,new byte[32]);
    await Reject(new byte[12],12,SHA256.HashData(new byte[12]));
    string file = await Save(photo,photo.Length,digest);
    Check(file == await Save(photo,photo.Length,digest));
    Check(Directory.GetFiles(folder).Length == 1);
    string path = Path.Combine(folder,file);
    Check(File.ReadAllBytes(path).SequenceEqual(photo));
    File.WriteAllText(path,"user copy");
    string other = await Save(photo,photo.Length,digest);
    Check(file != other && File.ReadAllText(path) == "user copy");
    Check(File.ReadAllBytes(Path.Combine(folder,other)).SequenceEqual(photo));
    Check(Directory.GetFiles(folder).Length == 2);
    // Exercise the real OS TLS provider, including certificate loading on Windows.
    using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(30));
    var ct = timeout.Token;
    var state = Path.Combine(folder,"state");
    byte[] nonce = RandomNumberGenerator.GetBytes(32);
    string? code = null;
    var modelBytes = RandomNumberGenerator.GetBytes(2 * 65536 + 19);
    int requests = 0;
    var paused = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
    var resume = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
    var closing = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
    var cancelled = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
    Stream? Model(int id)
    {
        Interlocked.Increment(ref requests);
        return id switch
        {
            0 => new MemoryStream(modelBytes, false),
            1 => new MemoryStream(),
            2 => new OversizeStream(),
            3 => new PausedStream(modelBytes, paused, resume.Task),
            4 => new PausedStream(modelBytes, closing, Task.Delay(Timeout.Infinite, ct), cancelled),
            7 => new MemoryStream([99]),
            _ => null
        };
    }
    using var receiver = new PhotoReceiver(state,folder,_ => {}, number => Task.FromResult(number == code),
        IPAddress.Loopback,0,modelSource: Model);
    receiver.Start();
    using var cert = X509CertificateLoader.LoadPkcs12FromFile(Path.Combine(state,"receiver.pfx"),null);
    byte[] pin = SHA256.HashData(cert.RawData);
    code = Convert.ToHexString(SHA256.HashData([..pin,..nonce]))[..10];
    async Task<byte[]> Exchange(byte command, byte[] value, Func<SslStream, Task<byte[]>> read)
    {
        using var tcp = new TcpClient();
        await tcp.ConnectAsync(IPAddress.Loopback,receiver.BoundPort,ct);
        using var ssl = new SslStream(tcp.GetStream(),false,(_,peer,_,_) =>
            peer != null && SHA256.HashData(peer.GetRawCertData()).SequenceEqual(pin));
        await ssl.AuthenticateAsClientAsync(new SslClientAuthenticationOptions { TargetHost = "TagSprig" },ct);
        byte[] header = [.. "TSP1"u8, command, ..value];
        await ssl.WriteAsync(header,ct);
        return await read(ssl);
    }
    Task<byte[]> Request(byte command, byte[] value, int length) => Exchange(command,value,async ssl =>
    {
        byte[] result = new byte[length];
        if (length == 0) Check(await ssl.ReadAsync(new byte[1],ct) == 0);
        else await ssl.ReadExactlyAsync(result,ct);
        return result;
    });
    async Task Ack(Stream stream)
    {
        byte[] ok = new byte[1];
        await stream.ReadExactlyAsync(ok,ct);
        Check(ok[0] == 1);
    }
    await Request(1,nonce,0);
    receiver.AllowPairing();
    await Request(3,nonce,0);
    await Request(1,new byte[32],0);
    Check(!receiver.Paired);
    var response = await Request(1,nonce,33);
    Check(response[0] == 1 && receiver.Paired);
    await Request(2,new byte[32],0);
    Check((await Request(2,response[1..],1))[0] == 1);
    await Request(3,new byte[32],0);
    await Request(4,response[1..],0);
    Check(requests == 0);

    Task<byte[]> Fetch(byte id, int expected) => Exchange(3,response[1..],async ssl =>
    {
        await Ack(ssl);
        await ssl.WriteAsync(new byte[]{id},ct);
        byte[] size = new byte[8];
        await ssl.ReadExactlyAsync(size,ct);
        Check(BinaryPrimitives.ReadInt64BigEndian(size) == expected);
        byte[] bytes = new byte[expected];
        await ssl.ReadExactlyAsync(bytes,ct);
        Check(await ssl.ReadAsync(new byte[1],ct) == 0);
        return bytes;
    });
    await Fetch(8,0);
    await Fetch(255,0);
    Check(requests == 0);
    await Fetch(6,0);
    await Fetch(1,0);
    await Fetch(2,0);
    Check((await Fetch(0,modelBytes.Length)).SequenceEqual(modelBytes));
    Check((await Fetch(7,1))[0] == 99);
    Check(requests == 5 && Directory.GetFiles(folder).Length == 2);

    // A slow authorized model download must neither accept a second nor stall photo delivery.
    var download = Fetch(3,modelBytes.Length);
    await paused.Task.WaitAsync(ct);
    await Fetch(0,0);
    Check(requests == 6);
    await Exchange(2,response[1..],async ssl =>
    {
        await Ack(ssl);
        byte[] size = new byte[8];
        BinaryPrimitives.WriteInt64BigEndian(size,photo.Length);
        await ssl.WriteAsync(size,ct);
        await ssl.WriteAsync(digest,ct);
        await ssl.WriteAsync(photo,ct);
        await Ack(ssl);
        return [];
    });
    resume.SetResult();
    Check((await download).SequenceEqual(modelBytes));
    Check(Directory.GetFiles(folder).Length == 2);

    await Exchange(3,response[1..],async ssl =>
    {
        await Ack(ssl);
        await ssl.WriteAsync(new byte[]{4},ct);
        await closing.Task.WaitAsync(ct);
        receiver.CancelModel();
        await cancelled.Task.WaitAsync(ct);
        byte[] length = new byte[8];
        await ssl.ReadExactlyAsync(length,ct);
        Check(BinaryPrimitives.ReadInt64BigEndian(length) == modelBytes.Length);
        Check(await ssl.ReadAsync(new byte[1],ct) == 0);
        return [];
    });
    Check((await Fetch(7,1))[0] == 99);
    Console.WriteLine("Receiver checks passed");
}
finally { temp.Delete(true); }

sealed class OversizeStream : MemoryStream
{
    public override long Length => PhotoReceiver.ModelLimit + 1;
}

sealed class PausedStream(byte[] bytes, TaskCompletionSource ready, Task release,
    TaskCompletionSource? cancelled = null) : MemoryStream(bytes, false)
{
    public override async ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken token = default)
    {
        ready.TrySetResult();
        try { await release.WaitAsync(token); }
        catch (OperationCanceledException) { cancelled?.TrySetResult(); throw; }
        return await base.ReadAsync(buffer,token);
    }
}
