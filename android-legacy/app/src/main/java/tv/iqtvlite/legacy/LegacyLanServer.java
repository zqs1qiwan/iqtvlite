package tv.iqtvlite.legacy;

import android.content.Context;
import fi.iki.elonen.NanoHTTPD;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/**
 * 极简局域网配源服务端（兼容 Android 4.2）：支持 URL 推送与手机本地 .m3u/.txt 文件上传。
 */
public final class LegacyLanServer {
    public interface Listener {
        void onSourceUrlPushed(String url);
        void onPlaylistUploaded(int channelCount);
    }

    public interface HeaderListener {
        void onHeadersUpdated();
    }

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private final Context appContext;
    private final Listener listener;
    private final HeaderListener headerListener;
    private InternalServer server;

    public LegacyLanServer(Context ctx, Listener listener) {
        this(ctx, listener, null);
    }

    public LegacyLanServer(Context ctx, Listener listener, HeaderListener headerListener) {
        this.appContext = ctx.getApplicationContext();
        this.listener = listener;
        this.headerListener = headerListener;
    }

    public String start() throws Exception {
        String ip = findIpv4();
        int[] ports = new int[]{18088, 18089, 18090, 18091, 18092};
        Exception lastErr = null;
        for (int port : ports) {
            InternalServer s = new InternalServer(port, appContext, listener, headerListener);
            try {
                s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
                server = s;
                return "http://" + ip + ":" + port + "/";
            } catch (Exception e) {
                s.stop();
                lastErr = e;
            }
        }
        throw lastErr != null ? lastErr : new IllegalStateException("LAN Server failed");
    }

    public void stop() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    private static String findIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return "127.0.0.1";
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String host = addr.getHostAddress();
                        if (host != null && !host.startsWith("127.")) return host;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private static final class InternalServer extends NanoHTTPD {
        private final Context appContext;
        private final Listener listener;
        private final HeaderListener headerListener;

        InternalServer(int port, Context ctx, Listener listener, HeaderListener headerListener) {
            super(port);
            this.appContext = ctx;
            this.listener = listener;
            this.headerListener = headerListener;
        }

        @Override
        public Response serve(IHTTPSession session) {
            String path = session.getUri() == null ? "/" : session.getUri().toLowerCase(Locale.US);
            if (Method.GET.equals(session.getMethod()) && ("/".equals(path) || "/index.html".equals(path))) {
                return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", htmlPage());
            }
            if (Method.GET.equals(session.getMethod()) && "/api/ping".equals(path)) {
                return jsonOk("{\"ok\":true,\"legacy\":true,\"version\":\"" + BuildConfig.VERSION_NAME + "\"}");
            }
            if (Method.GET.equals(session.getMethod()) && "/api/headers".equals(path)) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("ok", true);
                    obj.put("globalUserAgent", LegacyPrefs.getGlobalUserAgent(appContext));
                    obj.put("globalCustomHeaders", LegacyPrefs.getGlobalCustomHeaders(appContext));
                    return jsonOk(obj.toString());
                } catch (Exception e) {
                    return jsonErr("读取失败");
                }
            }
            if (Method.POST.equals(session.getMethod()) && "/api/headers".equals(path)) {
                JSONObject body = readJson(session);
                String ua = body.optString("globalUserAgent", "").trim();
                String rawHeaders = body.optString("globalCustomHeaders", "");
                String normalizedHeaders = LegacyHeaders.formatCustomHeaders(LegacyHeaders.parseCustomHeaders(rawHeaders));
                LegacyPrefs.setGlobalUserAgent(appContext, ua);
                LegacyPrefs.setGlobalCustomHeaders(appContext, normalizedHeaders);
                if (headerListener != null) headerListener.onHeadersUpdated();
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("ok", true);
                    obj.put("count", LegacyHeaders.parseCustomHeaders(normalizedHeaders).size());
                    return jsonOk(obj.toString());
                } catch (Exception e) {
                    return jsonOk("{\"ok\":true}");
                }
            }
            if (Method.POST.equals(session.getMethod()) && "/api/push".equals(path)) {
                JSONObject body = readJson(session);
                String url = body.optString("liveSource", "").trim();
                String epgUrl = body.optString("epgSource", "").trim();
                if (url.isEmpty()) return jsonErr("请输入直播源 URL");
                LegacyPrefs.setLiveUrl(appContext, url);
                if (!epgUrl.isEmpty()) LegacyPrefs.setEpgUrl(appContext, epgUrl);
                if (listener != null) listener.onSourceUrlPushed(url);
                return jsonOk("{\"ok\":true}");
            }
            if (Method.POST.equals(session.getMethod()) && "/api/upload".equals(path)) {
                JSONObject body = readJson(session);
                String content = body.optString("content", "");
                if (content.trim().isEmpty()) return jsonErr("上传文件为空");
                List<LegacyChannel> parsed = LegacyM3uParser.parse(content);
                if (parsed.isEmpty()) return jsonErr("未识别到有效频道");
                if (!LegacyPrefs.writePlaylist(appContext, content)) {
                    return jsonErr("保存本地播放列表失败");
                }
                String extractedEpg = LegacyM3uParser.extractEpgUrl(content);
                if (!extractedEpg.isEmpty()) {
                    LegacyPrefs.setEpgUrl(appContext, extractedEpg);
                }
                LegacyPrefs.setLiveUrl(appContext, "local://legacy");
                LegacyPrefs.setLastIndex(appContext, 0);
                LegacyPrefs.setLastTitle(appContext, parsed.get(0).title);
                if (listener != null) listener.onPlaylistUploaded(parsed.size());
                return jsonOk("{\"ok\":true,\"channelCount\":" + parsed.size() + "}");
            }
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found");
        }

        private JSONObject readJson(IHTTPSession session) {
            try {
                String cl = session.getHeaders().get("content-length");
                int len = cl == null ? 0 : Integer.parseInt(cl.trim());
                if (len > 0 && len <= 6 * 1024 * 1024) {
                    byte[] buf = new byte[len];
                    int read = 0;
                    InputStream is = session.getInputStream();
                    while (read < len) {
                        int n = is.read(buf, read, len - read);
                        if (n <= 0) break;
                        read += n;
                    }
                    String raw = new String(buf, 0, read, UTF8).trim();
                    if (raw.startsWith("{")) return new JSONObject(raw);
                }
            } catch (Exception ignored) {
            }
            return new JSONObject();
        }

        private Response jsonOk(String json) {
            return newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", json);
        }

        private Response jsonErr(String msg) {
            try {
                return newFixedLengthResponse(
                    Response.Status.BAD_REQUEST,
                    "application/json; charset=utf-8",
                    new JSONObject().put("ok", false).put("error", msg).toString()
                );
            } catch (Exception e) {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", msg);
            }
        }

        private static String htmlPage() {
            return "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>IQTV Lite · 网页配源</title>"
                + "<style>body{margin:0;padding:18px;font-family:sans-serif;background:linear-gradient(180deg,#0A0E14,#0E141E);color:#F3F6FA;min-height:100vh}"
                + ".brand{display:flex;align-items:center;justify-content:space-between;margin-bottom:14px}"
                + ".brand h1{margin:0;font-size:20px;letter-spacing:.4px}.badge{font-size:12px;color:#9AC2FF;background:#1E2F6BFF;border:1px solid #405C98FF;padding:3px 9px;border-radius:999px}"
                + ".card{background:#121822;border:1px solid rgba(255,255,255,.1);border-radius:14px;padding:16px;margin-bottom:14px}"
                + "h2{margin:0 0 8px;font-size:16px}input,textarea,button{width:100%;box-sizing:border-box;padding:10px;border-radius:8px;margin-top:8px;font-size:15px}"
                + "input,textarea{background:#1A2230;color:#F3F6FA;border:1px solid #2A3550}button{background:#2F6BFF;color:#fff;border:0;font-weight:600}"
                + ".hint{color:#A8B3C4;font-size:12px;margin-top:6px}#msg{margin-top:10px;color:#7AA7FF;font-size:14px}</style></head><body>"
                + "<div class='brand'><h1>IQTV Lite</h1><span class='badge'>Legacy 配源</span></div>"
                + "<div class='card'><h2>推送在线源 URL（M3U / TXT）</h2>"
                + "<input id='url' type='url' placeholder='直播源 http://.../playlist.m3u' />"
                + "<input id='epg' type='url' placeholder='EPG 节目单 XMLTV URL（可选）' />"
                + "<button onclick='pushUrl()'>推送并立即播放</button></div>"
                + "<div class='card'><h2>直接上传本地 .m3u / .txt 文件</h2>"
                + "<input id='file' type='file' accept='.m3u,.m3u8,.txt,text/plain' />"
                + "<button onclick='uploadFile()'>上传并开播</button></div>"
                + "<div class='card'><h2>全局 User-Agent 与自定义 HTTP Header</h2>"
                + "<input id='ua' type='text' placeholder='全局 User-Agent（留空默认 VLC/3.0.20）' />"
                + "<textarea id='hdrs' rows='3' placeholder='每行一条，如 Referer: https://...&#10;Origin: https://...'></textarea>"
                + "<div class='hint'>优先级：URL | 参数 &gt; #EXTINF/#EXTVLCOPT &gt; 全局设置</div>"
                + "<button onclick='saveHeaders()'>保存 Header 设置</button></div>"
                + "<div id='msg'></div>"
                + "<script>function show(t){document.getElementById('msg').textContent=t}"
                + "(async function(){try{var r=await fetch('/api/headers');var d=await r.json();if(d.ok){document.getElementById('ua').value=d.globalUserAgent||'';document.getElementById('hdrs').value=d.globalCustomHeaders||'';}}catch(e){}})();"
                + "async function pushUrl(){var u=document.getElementById('url').value.trim();if(!u)return show('请输入 URL');"
                + "var e=document.getElementById('epg').value.trim();"
                + "var r=await fetch('/api/push',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({liveSource:u,epgSource:e})});"
                + "var d=await r.json();show(d.ok?'已推送到电视正在开播':'失败: '+(d.error||''))}"
                + "function uploadFile(){var f=document.getElementById('file').files[0];if(!f)return show('请先选择文件');"
                + "var rd=new FileReader();rd.onload=async function(){"
                + "var r=await fetch('/api/upload',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({content:rd.result||''})});"
                + "var d=await r.json();show(d.ok?'已上传 '+d.channelCount+' 个频道正在播放':'失败: '+(d.error||''))};rd.readAsText(f);}"
                + "async function saveHeaders(){var ua=document.getElementById('ua').value.trim();var h=document.getElementById('hdrs').value;"
                + "var r=await fetch('/api/headers',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({globalUserAgent:ua,globalCustomHeaders:h})});"
                + "var d=await r.json();show(d.ok?'已保存 Header 设置（'+d.count+' 条）':'保存失败')}</script></body></html>";
        }
    }
}
