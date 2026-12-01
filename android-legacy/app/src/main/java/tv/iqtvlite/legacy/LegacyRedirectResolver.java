package tv.iqtvlite.legacy;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 极简版链式 301/302/303/307/308 重定向解析器（兼容 API 17 / Android 4.2+）。
 *
 * 老安卓系统原生 MediaPlayer 在面对 HTTP↔HTTPS 跨协议 302、多跳链式跳转、或依赖自定义 UA/Referer/Cookie 的
 * `.php` 代理地址时经常丢头或直接报错。本类使用 OkHttp 逐跳显式携带全部请求头并合并 Set-Cookie，
 * 追到最终真实播放地址后交由 MediaPlayer 播放。
 */
public final class LegacyRedirectResolver {
    public static final int MAX_HOPS = 8;

    public static final class Result {
        public final String url;
        public final Map<String, String> headers;
        public final int hops;

        public Result(String url, Map<String, String> headers, int hops) {
            this.url = url;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<String, String>(headers));
            this.hops = hops;
        }
    }

    private LegacyRedirectResolver() {}

    /** 对非标准媒体后缀的 HTTP/HTTPS 地址（如 `.php`、无后缀跳转代理）提前解析链式 302。 */
    public static boolean shouldPreResolve(String url) {
        if (url == null) return false;
        String low = url.trim().toLowerCase(Locale.US);
        if (!low.startsWith("http://") && !low.startsWith("https://")) {
            return false;
        }
        int q = low.indexOf('?');
        int h = low.indexOf('#');
        int end = low.length();
        if (q >= 0 && q < end) end = q;
        if (h >= 0 && h < end) end = h;
        String path = low.substring(0, end);
        return !(path.endsWith(".m3u8")
            || path.endsWith(".ts")
            || path.endsWith(".mp4")
            || path.endsWith(".flv")
            || path.endsWith(".mkv")
            || path.endsWith(".mp3")
            || path.endsWith(".aac"));
    }

    public static Result resolve(String initialUrl, Map<String, String> initialHeaders) {
        OkHttpClient client = Tls12SocketFactory.createHttpClient().newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build();
        return resolveWithClient(client, initialUrl, initialHeaders, MAX_HOPS);
    }

    /** 供单测注入自定义 OkHttpClient（如 MockWebServer）验证链式 302、相对 Location 与 Cookie 传递。 */
    static Result resolveWithClient(
        OkHttpClient client,
        String initialUrl,
        Map<String, String> initialHeaders,
        int maxHops
    ) {
        Map<String, String> workingHeaders = new LinkedHashMap<String, String>();
        if (initialHeaders != null) {
            for (Map.Entry<String, String> e : initialHeaders.entrySet()) {
                if (e.getKey() != null && !e.getKey().trim().isEmpty()
                    && e.getValue() != null && !e.getValue().trim().isEmpty()) {
                    workingHeaders.put(e.getKey().trim(), e.getValue().trim());
                }
            }
        }
        if (initialUrl == null || initialUrl.trim().isEmpty()) {
            return new Result("", workingHeaders, 0);
        }
        String currentUrl = initialUrl.trim();
        int hops = 0;
        int limit = Math.max(1, maxHops);

        for (int i = 0; i < limit; i++) {
            HttpUrl parsed = HttpUrl.parse(currentUrl);
            if (parsed == null) break;
            Request.Builder rb = new Request.Builder().url(parsed).get();
            for (Map.Entry<String, String> e : workingHeaders.entrySet()) {
                rb.header(e.getKey(), e.getValue());
            }
            Response resp = null;
            try {
                resp = client.newCall(rb.build()).execute();
                mergeSetCookies(resp.headers("Set-Cookie"), workingHeaders);
                int code = resp.code();
                if (!isRedirectCode(code)) {
                    break;
                }
                String loc = resp.header("Location");
                if (loc == null || loc.trim().isEmpty()) {
                    break;
                }
                HttpUrl next = parsed.resolve(loc.trim());
                if (next == null) {
                    break;
                }
                String nextStr = next.toString();
                if (nextStr.equals(currentUrl)) {
                    break;
                }
                currentUrl = nextStr;
                hops++;
            } catch (Exception ignored) {
                break;
            } finally {
                if (resp != null) {
                    try { resp.close(); } catch (Exception ignored) {}
                }
            }
        }
        return new Result(currentUrl, workingHeaders, hops);
    }

    private static boolean isRedirectCode(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static void mergeSetCookies(List<String> setCookies, Map<String, String> headers) {
        if (setCookies == null || setCookies.isEmpty()) return;
        Map<String, String> cookieMap = new LinkedHashMap<String, String>();
        String existing = headers.get("Cookie");
        if (existing != null && !existing.trim().isEmpty()) {
            for (String part : existing.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0) {
                    String k = part.substring(0, eq).trim();
                    String v = part.substring(eq + 1).trim();
                    if (!k.isEmpty()) cookieMap.put(k, v);
                }
            }
        }
        for (String sc : setCookies) {
            if (sc == null) continue;
            int semi = sc.indexOf(';');
            String pair = (semi >= 0 ? sc.substring(0, semi) : sc).trim();
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = pair.substring(0, eq).trim();
                String v = pair.substring(eq + 1).trim();
                if (!k.isEmpty()) cookieMap.put(k, v);
            }
        }
        if (!cookieMap.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : cookieMap.entrySet()) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            headers.put("Cookie", sb.toString());
        }
    }
}
