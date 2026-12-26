package app.tagsprig.sync;

import android.content.Context;
import android.net.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;
import javax.net.ssl.*;

final class PhoneLink implements Closeable {
    private final Socket raw = new Socket();
    private SSLSocket ssl;
    private DataInputStream input;
    private DataOutputStream output;
    private byte[] certificateHash;
    private boolean pinned;

    static String hex(byte[] data) {
        StringBuilder s = new StringBuilder();
        for (byte b : data) s.append(String.format(Locale.ROOT,"%02X", b & 255));
        return s.toString();
    }

    static byte[] digest(byte[] bytes) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    static String normalize(String input) {
        return input.trim().replace('。','.').replace('．','.').replace(" ","").replace("　","");
    }

    static InetAddress address(String host) throws IOException {
        if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IOException("地址格式错误");
        InetAddress ip = InetAddress.getByName(host);
        if (!ip.isSiteLocalAddress()) throw new IOException("请选择局域网地址");
        return ip;
    }

    void open(Context context, String host, String pin) throws IOException, GeneralSecurityException {
        InetAddress ip = address(host);
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        Network net = cm.getActiveNetwork();
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        if (net == null || caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
            throw new IOException("请连接 Wi-Fi");
        net.bindSocket(raw);
        raw.connect(new InetSocketAddress(ip,48561), 5000);
        raw.setSoTimeout(10000);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[]{new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] chain,String type) throws CertificateException {
                throw new CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain,String type) throws CertificateException {
                if (chain == null || chain.length != 1) throw new CertificateException();
                try {
                    X509Certificate cert = chain[0];
                    cert.checkValidity();
                    cert.verify(cert.getPublicKey());
                    certificateHash = digest(cert.getEncoded());
                    // First contact carries a random challenge only. The user verifies both screens.
                    if (pin != null && !pin.equals(hex(certificateHash))) throw new CertificateException("电脑身份已变化");
                } catch (GeneralSecurityException e) { throw new CertificateException(e); }
            }
        }}, null);
        ssl = (SSLSocket)tls.getSocketFactory().createSocket(raw, host,48561,true);
        ssl.setSoTimeout(15000);
        ssl.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});
        ssl.startHandshake();
        if (certificateHash == null) throw new SSLHandshakeException("无电脑证书");
        pinned = pin != null && pin.equals(hex(certificateHash));
        input = new DataInputStream(ssl.getInputStream());
        output = new DataOutputStream(ssl.getOutputStream());
    }

    private void header(int command, byte[] key) throws IOException {
        if (key.length != 32) throw new IOException();
        output.writeBytes("TSP1");
        output.writeByte(command);
        output.write(key);
        output.flush();
        if (input.read() != 1) throw new IOException("电脑未确认连接");
    }

    String[] pair(Consumer<String> show) throws IOException, GeneralSecurityException {
        byte[] nonce = new byte[32];
        new SecureRandom().nextBytes(nonce);
        byte[] check = Arrays.copyOf(certificateHash,64);
        System.arraycopy(nonce,0,check,32,32);
        String code = hex(digest(check));
        show.accept(code.substring(0,5) + "  " + code.substring(5,10));
        ssl.setSoTimeout(95000);
        header(1, nonce);
        byte[] secret = new byte[32];
        input.readFully(secret);
        return new String[]{hex(certificateHash),android.util.Base64.encodeToString(secret, android.util.Base64.NO_WRAP)};
    }

    void send(byte[] secret, InputStream data, long size, byte[] hash, java.util.function.BooleanSupplier active)
            throws IOException {
        if (!pinned || !active.getAsBoolean()) throw new IOException();
        header(2, secret);
        output.writeLong(size);
        output.write(hash);
        byte[] buf = new byte[65536];
        for (long left = size; left > 0;) {
            if (!active.getAsBoolean()) throw new InterruptedIOException();
            int n = data.read(buf,0,(int)Math.min(left,buf.length));
            if (n <= 0) throw new EOFException();
            output.write(buf,0,n);
            left -= n;
        }
        output.flush();
        if (input.read() != 1) throw new IOException("文件未确认");
    }

    DataInputStream model(byte[] secret, int part) throws IOException {
        if (!pinned || part < 0 || part >= 8) throw new IOException("请先配对电脑");
        header(3, secret);
        output.writeByte(part);
        output.flush();
        ssl.setSoTimeout(30000);
        return input;
    }

    @Override public void close() {
        try { raw.close(); } catch (IOException ignored) { }
    }
}
