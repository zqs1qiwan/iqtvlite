package tv.iqtvlite.legacy;

import fi.iki.elonen.NanoHTTPD;
import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 本地回环 HTTPS → HTTP 透明流式代理（兼容 Android 4.2+）。
 *
 * 老安卓系统原生 MediaPlayer 底层 C++ OpenSSL 不支持 TLS 1.3/现代套件/SNI，
 * 通过本代理将 `https://` 视频流（含 HLS .m3u8 子清单与分片重写）统一经由
 * `LegacyHttpClient`（Conscrypt TLS 1.3）拉取后以本地 HTTP 流喂给 MediaPlayer。
 */
public final class LegacyStreamProxy {
    private static final int MAX_ENTRIES = 256;
    private static final Pattern URI_ATTR_PATTERN = Pattern.compile("URI=\"([^\"]+)\"");
    private static final LegacyStreamProxy INSTANCE = new LegacyStreamProxy();

    private static final class Target {
        final String url;
        final Map<String, String> headers;

        Target(String url, Map<String, String> headers) {
            this.url = url;
            this.headers = headers == null || headers.isEmpty()
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<String, String>(headers));
        }
    }

    private final AtomicLong seq = new AtomicLong(1L);
    private final Map<String, Target> targets = Collections.synchronizedMap(
        new LinkedHashMap<String, Target>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Target> eldest) {
                return size() > MAX_ENTRIES;
            }
        }
    );

    private ProxyServer server;
    private int boundPort = -1;

    private LegacyStreamProxy() {}

    public static LegacyStreamProxy getInstance() {
        return INSTANCE;
    }

    public static boolean isHttpsUrl(String url) {
        return url != null && url.regionMatches(true, 0, "https://", 0, 8);
    }

    /** 若为 HTTPS 地址则启动本地代理并返回 `http://127.0.0.1:<port>/s?k=...`，否则返回原 URL。 */
    public synchronized String wrapIfHttps(String url, Map<String, String> headers) {
        if (!isHttpsUrl(url)) return url;
        if (!ensureStarted()) return url;
        String token = register(url, headers);
        return "http://127.0.0.1:" + boundPort + "/s?k=" + token;
    }

    private String register(String url, Map<String, String> headers) {
        String token = Long.toHexString(seq.getAndIncrement());
        targets.put(token, new Target(url, headers));
        return token;
    }

    private boolean ensureStarted() {
        if (server != null && boundPort > 0) return true;
        for (int port = 18188; port <= 18198; port++) {
            ProxyServer candidate = new ProxyServer(port);
            try {
                candidate.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
                server = candidate;
                boundPort = port;
                return true;
            } catch (Exception e) {
                try {
                    candidate.stop();
                } catch (Exception ignored) {
                }
            }
        }
        return false;
    }

    private final class ProxyServer extends NanoHTTPD {
        ProxyServer(int port) {
            super("127.0.0.1", port);
        }

        @Override
        public Response serve(IHTTPSession session) {
            if (!"/s".equals(session.getUri())) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found");
            }
            Map<String, String> parms = session.getParms();
            String token = parms == null ? null : parms.get("k");
            Target target = token == null ? null : targets.get(token);
            if (target == null) {
                return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Expired");
            }
            try {
                Request.Builder reqBuilder = new Request.Builder().url(target.url);
                for (Map.Entry<String, String> h : target.headers.entrySet()) {
                    if (h.getKey() != null && h.getValue() != null) {
                        reqBuilder.header(h.getKey(), h.getValue());
                    }
                }
                Map<String, String> clientHeaders = session.getHeaders();
                if (clientHeaders != null) {
                    String range = clientHeaders.get("range");
                    if (range != null && !range.trim().isEmpty()) {
                        reqBuilder.header("Range", range.trim());
                    }
                }
                okhttp3.Response upstream = LegacyHttpClient.get().newCall(reqBuilder.build()).execute();
                ResponseBody body = upstream.body();
                if (!upstream.isSuccessful() || body == null) {
                    int code = upstream.code();
                    upstream.close();
                    return newFixedLengthResponse(Response.Status.lookup(code) != null ? Response.Status.lookup(code) : Response.Status.INTERNAL_ERROR, "text/plain", "Upstream HTTP " + code);
                }

                String contentType = upstream.header("Content-Type", "application/octet-stream");
                HttpUrl finalUrl = upstream.request().url();
                if (isHlsPlaylist(finalUrl.toString(), contentType, body.contentLength())) {
                    String rawM3u8;
                    try {
                        rawM3u8 = body.string();
                    } finally {
                        upstream.close();
                    }
                    String rewritten = rewriteM3u8(rawM3u8, finalUrl, target.headers);
                    return newFixedLengthResponse(Response.Status.OK, "application/vnd.apple.mpegurl", rewritten);
                }

                final okhttp3.Response closingResp = upstream;
                InputStream wrappedStream = new FilterInputStream(body.byteStream()) {
                    @Override
                    public void close() throws IOException {
                        try {
                            super.close();
                        } finally {
                            closingResp.close();
                        }
                    }
                };
                Response.IStatus status = upstream.code() == 206 ? Response.Status.PARTIAL_CONTENT : Response.Status.OK;
                long contentLen = body.contentLength();
                Response proxyResp = contentLen >= 0
                    ? newFixedLengthResponse(status, contentType, wrappedStream, contentLen)
                    : newChunkedResponse(status, contentType, wrappedStream);
                String contentRange = upstream.header("Content-Range");
                if (contentRange != null) proxyResp.addHeader("Content-Range", contentRange);
                String acceptRanges = upstream.header("Accept-Ranges");
                if (acceptRanges != null) proxyResp.addHeader("Accept-Ranges", acceptRanges);
                return proxyResp;
            } catch (Exception e) {
                return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Proxy error: " + e.getMessage());
            }
        }
    }

    private boolean isHlsPlaylist(String url, String contentType, long contentLength) {
        if (contentLength > 2 * 1024 * 1024L) return false;
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.US);
        if (ct.contains("mpegurl")) return true;
        String lowerUrl = url == null ? "" : url.toLowerCase(Locale.US);
        int q = lowerUrl.indexOf('?');
        if (q >= 0) lowerUrl = lowerUrl.substring(0, q);
        return lowerUrl.endsWith(".m3u8") || lowerUrl.endsWith(".m3u");
    }

    private String rewriteM3u8(String content, HttpUrl baseUrl, Map<String, String> headers) {
        StringBuilder out = new StringBuilder(content.length() + 512);
        BufferedReader reader = new BufferedReader(new StringReader(content));
        String line;
        try {
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    out.append('\n');
                    continue;
                }
                if (trimmed.startsWith("#")) {
                    if (trimmed.contains("URI=\"")) {
                        Matcher m = URI_ATTR_PATTERN.matcher(line);
                        StringBuffer sb = new StringBuffer();
                        while (m.find()) {
                            String rawUri = m.group(1);
                            String proxied = resolveAndProxy(baseUrl, rawUri, headers);
                            m.appendReplacement(sb, Matcher.quoteReplacement("URI=\"" + proxied + "\""));
                        }
                        m.appendTail(sb);
                        out.append(sb).append('\n');
                    } else {
                        out.append(line).append('\n');
                    }
                    continue;
                }
                out.append(resolveAndProxy(baseUrl, trimmed, headers)).append('\n');
            }
        } catch (IOException ignored) {
        }
        return out.toString();
    }

    private String resolveAndProxy(HttpUrl baseUrl, String rawRef, Map<String, String> headers) {
        HttpUrl resolved = baseUrl.resolve(rawRef);
        if (resolved == null) return rawRef;
        String abs = resolved.toString();
        if (isHttpsUrl(abs) || (headers != null && !headers.isEmpty())) {
            String token = register(abs, headers);
            return "http://127.0.0.1:" + boundPort + "/s?k=" + token;
        }
        return abs;
    }
}
