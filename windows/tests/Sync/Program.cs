using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Cryptography.X509Certificates;
using System.Security.Cryptography;
using TagSprig;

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
    using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(15));
    var ct = timeout.Token;
    var state = Path.Combine(folder,"state");
    byte[] nonce = RandomNumberGenerator.GetBytes(32);
    string? code = null;
    using var receiver = new PhotoReceiver(state,folder,_ => {}, number => Task.FromResult(number == code),
        IPAddress.Loopback,0);
    receiver.Start();
    using var cert = X509CertificateLoader.LoadPkcs12FromFile(Path.Combine(state,"receiver.pfx"),null);
    byte[] pin = SHA256.HashData(cert.RawData);
    code = Convert.ToHexString(SHA256.HashData([..pin,..nonce]))[..10];
    async Task<byte[]> Request(byte command, byte[] value, int length)
    {
        using var tcp = new TcpClient();
        await tcp.ConnectAsync(IPAddress.Loopback,receiver.BoundPort,ct);
        using var ssl = new SslStream(tcp.GetStream(),false,(_,peer,_,_) =>
            peer != null && SHA256.HashData(peer.GetRawCertData()).SequenceEqual(pin));
        await ssl.AuthenticateAsClientAsync(new SslClientAuthenticationOptions { TargetHost = "TagSprig" },ct);
        byte[] header = [.. "TSP1"u8, command, ..value];
        await ssl.WriteAsync(header,ct);
        byte[] result = new byte[length];
        if (length == 0) Check(await ssl.ReadAsync(new byte[1],ct) == 0);
        else await ssl.ReadExactlyAsync(result,ct);
        return result;
    }
    await Request(1,nonce,0);
    receiver.AllowPairing();
    await Request(1,new byte[32],0);
    Check(!receiver.Paired);
    var response = await Request(1,nonce,33);
    Check(response[0] == 1 && receiver.Paired);
    await Request(2,new byte[32],0);
    Check((await Request(2,response[1..],1))[0] == 1);
    Console.WriteLine("Receiver checks passed");
}
finally { temp.Delete(true); }
