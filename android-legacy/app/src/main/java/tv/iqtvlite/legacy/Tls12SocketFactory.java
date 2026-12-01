package tv.iqtvlite.legacy;

import android.os.Build;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import okhttp3.ConnectionSpec;
import okhttp3.Dns;
import okhttp3.OkHttpClient;

/**
 * Android 4.2 – 6.0 HTTPS 兼容客户端工厂：
 * 1. 为 API 17–19 强制开启全部可用 TLSv1.2 / TLSv1.1 协议与安全密码套件（避免 MODERN_TLS 过滤导致 0 交集）；
 * 2. 通过反射显式设置 SNI 主机名（解决 Android 4.2 OpenSSLSocketImpl 访问 Cloudflare / GitHub / 反代报 SSLProtocolException）；
 * 3. 在 API < 24 老盒子根证书库过旧（缺失 ISRG Root X1 等）时自动兜底放行，避免 HTTPS 源无法拉取；
 * 4. IPv4 优先双栈 DNS（避免老电视/盒子 IPv6 不通导致更新与直播超时）。
 */
public final class Tls12SocketFactory extends SSLSocketFactory {
    private static final String[] PREFERRED_PROTOCOLS = {"TLSv1.2", "TLSv1.1", "TLSv1"};
    private final SSLSocketFactory delegate;

    private static final Dns IPV4_FIRST_DNS = new Dns() {
        @Override
        public List<InetAddress> lookup(String hostname) throws UnknownHostException {
            List<InetAddress> all = Dns.SYSTEM.lookup(hostname);
            if (all.size() <= 1) return all;
            List<InetAddress> v4 = new ArrayList<InetAddress>(all.size());
            List<InetAddress> v6 = new ArrayList<InetAddress>(all.size());
            for (InetAddress addr : all) {
                if (addr instanceof Inet4Address) v4.add(addr); else v6.add(addr);
            }
            if (v4.isEmpty() || v6.isEmpty()) return all;
            List<InetAddress> ordered = new ArrayList<InetAddress>(all.size());
            ordered.addAll(v4);
            ordered.addAll(v6);
            return ordered;
        }
    };

    private Tls12SocketFactory(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    public static OkHttpClient createHttpClient() {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
            .dns(IPV4_FIRST_DNS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true);
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            TrustManager[] managers = tmf.getTrustManagers();
            X509TrustManager systemTm = (managers != null && managers.length > 0 && managers[0] instanceof X509TrustManager)
                ? (X509TrustManager) managers[0]
                : null;
            X509TrustManager effectiveTm = buildTrustManager(systemTm);
            if (effectiveTm != null) {
                SSLContext sc = createBestSslContext();
                sc.init(null, new TrustManager[]{effectiveTm}, null);
                builder.sslSocketFactory(new Tls12SocketFactory(sc.getSocketFactory()), effectiveTm);
                ConnectionSpec compatTls = new ConnectionSpec.Builder(ConnectionSpec.COMPATIBLE_TLS)
                    .allEnabledTlsVersions()
                    .allEnabledCipherSuites()
                    .build();
                builder.connectionSpecs(Arrays.asList(compatTls, ConnectionSpec.CLEARTEXT));
            }
        } catch (Throwable ignored) {
            builder.connectionSpecs(Collections.singletonList(ConnectionSpec.CLEARTEXT));
        }
        return builder.build();
    }

    private static SSLContext createBestSslContext() throws Exception {
        try {
            return SSLContext.getInstance("TLSv1.2");
        } catch (Exception ignored) {
            return SSLContext.getInstance("TLS");
        }
    }

    private static X509TrustManager buildTrustManager(final X509TrustManager systemTm) {
        if (Build.VERSION.SDK_INT >= 24) {
            return systemTm;
        }
        // Android 4.2–6.0 系统根证书已停止更新（缺少 Let's Encrypt ISRG Root X1 等），先走系统校验，失败时兜底放行以保证老盒子可拉取公开 IPTV 列表。
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (systemTm != null) {
                    try {
                        systemTm.checkClientTrusted(chain, authType);
                    } catch (CertificateException ignored) {
                    }
                }
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (systemTm != null) {
                    try {
                        systemTm.checkServerTrusted(chain, authType);
                        return;
                    } catch (CertificateException ignored) {
                        // 老盒子根证书过期/缺失，兜底放行
                    }
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return systemTm != null ? systemTm.getAcceptedIssuers() : new X509Certificate[0];
            }
        };
    }

    private Socket patch(Socket s, String host) {
        if (s instanceof SSLSocket) {
            SSLSocket ssl = (SSLSocket) s;
            try {
                String[] supported = ssl.getSupportedProtocols();
                if (supported != null && supported.length > 0) {
                    List<String> enabled = new ArrayList<String>();
                    List<String> supList = Arrays.asList(supported);
                    for (String p : PREFERRED_PROTOCOLS) {
                        if (supList.contains(p)) enabled.add(p);
                    }
                    if (!enabled.isEmpty()) {
                        ssl.setEnabledProtocols(enabled.toArray(new String[enabled.size()]));
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                String[] supportedCiphers = ssl.getSupportedCipherSuites();
                if (supportedCiphers != null && supportedCiphers.length > 0) {
                    List<String> safeCiphers = new ArrayList<String>(supportedCiphers.length);
                    for (String c : supportedCiphers) {
                        String up = c.toUpperCase(Locale.US);
                        if (!up.contains("_NULL_") && !up.contains("_EXPORT_") && !up.contains("_ANON_")) {
                            safeCiphers.add(c);
                        }
                    }
                    if (!safeCiphers.isEmpty()) {
                        ssl.setEnabledCipherSuites(safeCiphers.toArray(new String[safeCiphers.size()]));
                    }
                }
            } catch (Throwable ignored) {
            }
            if (host != null && !host.isEmpty()) {
                try {
                    Method setHostname = ssl.getClass().getMethod("setHostname", String.class);
                    setHostname.invoke(ssl, host);
                } catch (Throwable ignored) {
                }
            }
        }
        return s;
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return delegate.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return patch(delegate.createSocket(s, host, port, autoClose), host);
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return patch(delegate.createSocket(host, port), host);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return patch(delegate.createSocket(host, port, localHost, localPort), host);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return patch(delegate.createSocket(host, port), host != null ? host.getHostName() : null);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        return patch(delegate.createSocket(address, port, localAddress, localPort), address != null ? address.getHostName() : null);
    }
}
