package tv.iqtvlite.legacy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 轻量 M3U / TXT 播放列表解析器（纯 Java 7+，兼容 Android 4.2）。
 * 支持 `#EXTINF` 属性（`group-title` / `http-user-agent` / `http-referrer`）、
 * `#EXTVLCOPT`、TXT 列表 `分组,#genre#` 与 URL `|User-Agent=...&Referer=...` 参数。
 */
public final class LegacyM3uParser {
    private static final Pattern ATTR_PATTERN = Pattern.compile("([a-zA-Z0-9_\\-]+)\\s*=\\s*\"([^\"]*)\"");

    private LegacyM3uParser() {}

    public static List<LegacyChannel> parse(String content) {
        List<LegacyChannel> out = new ArrayList<LegacyChannel>();
        if (content == null || content.trim().isEmpty()) {
            return out;
        }
        String currentTitle = null;
        String currentGroup = "默认频道";
        String currentUa = "";
        String currentRef = "";
        String currentLogo = "";
        String currentTvgId = "";
        String currentTvgName = "";

        BufferedReader reader = new BufferedReader(new StringReader(content));
        String rawLine;
        try {
            while ((rawLine = reader.readLine()) != null) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;

                if (line.startsWith("#EXTINF")) {
                    currentUa = "";
                    currentRef = "";
                    currentLogo = "";
                    currentTvgId = "";
                    currentTvgName = "";
                    Matcher m = ATTR_PATTERN.matcher(line);
                    while (m.find()) {
                        String k = m.group(1).toLowerCase(Locale.US);
                        String v = m.group(2).trim();
                        if ("group-title".equals(k) && !v.isEmpty()) {
                            currentGroup = v;
                        } else if ("tvg-logo".equals(k) && !v.isEmpty()) {
                            currentLogo = v;
                        } else if ("tvg-id".equals(k) && !v.isEmpty()) {
                            currentTvgId = v;
                        } else if ("tvg-name".equals(k) && !v.isEmpty()) {
                            currentTvgName = v;
                        } else if (("http-user-agent".equals(k) || "user-agent".equals(k)) && !v.isEmpty()) {
                            currentUa = v;
                        } else if (("http-referrer".equals(k) || "http-referer".equals(k) || "referer".equals(k)) && !v.isEmpty()) {
                            currentRef = v;
                        }
                    }
                    int comma = line.lastIndexOf(',');
                    if (comma >= 0 && comma + 1 < line.length()) {
                        currentTitle = line.substring(comma + 1).trim();
                    }
                    continue;
                }

                if (line.startsWith("#EXTVLCOPT:")) {
                    String opt = line.substring("#EXTVLCOPT:".length()).trim();
                    int eq = opt.indexOf('=');
                    if (eq > 0) {
                        String k = opt.substring(0, eq).trim().toLowerCase(Locale.US);
                        String v = opt.substring(eq + 1).trim();
                        if ("http-user-agent".equals(k) && !v.isEmpty()) currentUa = v;
                        if (("http-referrer".equals(k) || "http-referer".equals(k)) && !v.isEmpty()) currentRef = v;
                    }
                    continue;
                }

                if (line.startsWith("#")) {
                    continue;
                }

                // TXT 列表支持：分组名,#genre# 或 频道名,http://...
                if (!isStreamUrl(line) && line.indexOf(',') > 0) {
                    int comma = line.indexOf(',');
                    String left = line.substring(0, comma).trim();
                    String right = line.substring(comma + 1).trim();
                    if ("#genre#".equalsIgnoreCase(right)) {
                        if (!left.isEmpty()) currentGroup = left;
                        continue;
                    }
                    if (isStreamUrl(right)) {
                        addStream(out, left.isEmpty() ? "未命名频道" : left, right, currentGroup, currentUa, currentRef, currentLogo, currentTvgId, currentTvgName);
                        currentTitle = null;
                        currentUa = "";
                        currentRef = "";
                        currentLogo = "";
                        currentTvgId = "";
                        currentTvgName = "";
                        continue;
                    }
                }

                if (isStreamUrl(line)) {
                    String title = (currentTitle != null && !currentTitle.isEmpty()) ? currentTitle : "频道 " + (out.size() + 1);
                    addStream(out, title, line, currentGroup, currentUa, currentRef, currentLogo, currentTvgId, currentTvgName);
                    currentTitle = null;
                    currentUa = "";
                    currentRef = "";
                    currentLogo = "";
                    currentTvgId = "";
                    currentTvgName = "";
                }
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    /** 从 `#EXTM3U` 头部提取 `url-tvg` / `x-tvg-url` 节目单地址。 */
    public static String extractEpgUrl(String content) {
        if (content == null || content.isEmpty()) return "";
        BufferedReader reader = new BufferedReader(new StringReader(content));
        String line;
        try {
            int checked = 0;
            while ((line = reader.readLine()) != null && checked < 6) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                checked++;
                if (trimmed.startsWith("#EXTM3U")) {
                    Matcher m = ATTR_PATTERN.matcher(trimmed);
                    while (m.find()) {
                        String k = m.group(1).toLowerCase(Locale.US);
                        if ("url-tvg".equals(k) || "x-tvg-url".equals(k) || "tvg-url".equals(k)) {
                            String raw = m.group(2).trim();
                            if (!raw.isEmpty()) {
                                int comma = raw.indexOf(',');
                                return comma > 0 ? raw.substring(0, comma).trim() : raw;
                            }
                        }
                    }
                    break;
                }
            }
        } catch (IOException ignored) {
        }
        return "";
    }

    private static void addStream(
        List<LegacyChannel> out,
        String title,
        String rawUrl,
        String group,
        String extUa,
        String extRef,
        String logo,
        String tvgId,
        String tvgName
    ) {
        String cleanUrl = rawUrl;
        String ua = extUa == null ? "" : extUa;
        String ref = extRef == null ? "" : extRef;
        int pipe = rawUrl.indexOf('|');
        if (pipe > 0) {
            cleanUrl = rawUrl.substring(0, pipe).trim();
            String query = rawUrl.substring(pipe + 1);
            String[] pairs = query.split("&");
            for (String pair : pairs) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String k = urlDecode(pair.substring(0, eq)).trim().toLowerCase(Locale.US);
                String v = urlDecode(pair.substring(eq + 1)).trim();
                if (("user-agent".equals(k) || "http-user-agent".equals(k)) && !v.isEmpty()) {
                    ua = v;
                } else if (("referer".equals(k) || "referrer".equals(k)) && !v.isEmpty()) {
                    ref = v;
                }
            }
        }
        if (!cleanUrl.isEmpty()) {
            out.add(new LegacyChannel(title, cleanUrl, group, ua, ref, logo, tvgId, tvgName));
        }
    }

    private static boolean isStreamUrl(String line) {
        String low = line.toLowerCase(Locale.US);
        return low.startsWith("http://") || low.startsWith("https://")
            || low.startsWith("rtsp://") || low.startsWith("rtp://") || low.startsWith("udp://");
    }

    private static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception ignored) {
            return s;
        }
    }
}
