package tv.iqtvlite.legacy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 轻量 M3U / TXT 播放列表解析器（纯 Java 7+，兼容 Android 4.2）。
 * 支持 `#EXTINF` 属性（`group-title` / `http-user-agent` / `http-referrer` / `http-origin` / `http-cookie`）、
 * `#EXTVLCOPT`、`#EXTGRP`、`#KODIPROP:inputstream.adaptive.stream_headers=`、
 * TXT 列表 `分组,#genre#` 与 URL `|User-Agent=...&Referer=...` 参数（URL 优先）。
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
        Map<String, String> currentHeaders = new LinkedHashMap<String, String>();
        int nextEntryIndex = 0;
        int activeEntryIndex = -1;
        boolean inExtinfEntry = false;

        BufferedReader reader = new BufferedReader(new StringReader(content));
        String rawLine;
        try {
            while ((rawLine = reader.readLine()) != null) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;

                if (line.startsWith("#EXTGRP:") || line.startsWith("#extgrp:")) {
                    String grp = line.substring("#EXTGRP:".length()).trim();
                    if (!grp.isEmpty()) currentGroup = grp;
                    continue;
                }

                if (line.startsWith("#EXTINF")) {
                    activeEntryIndex = nextEntryIndex++;
                    inExtinfEntry = true;
                    currentTitle = null;
                    currentUa = "";
                    currentRef = "";
                    currentLogo = "";
                    currentTvgId = "";
                    currentTvgName = "";
                    currentHeaders.clear();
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
                            String ua = LegacyHeaders.normalizeUserAgent(v);
                            currentUa = ua;
                            if (!ua.isEmpty()) currentHeaders.put("User-Agent", ua);
                        } else if (("http-referrer".equals(k) || "http-referer".equals(k) || "referer".equals(k) || "referrer".equals(k)) && !v.isEmpty()) {
                            currentRef = v;
                            currentHeaders.put("Referer", v);
                        } else if (("http-origin".equals(k) || "origin".equals(k)) && !v.isEmpty()) {
                            currentHeaders.put("Origin", v);
                        } else if (("http-cookie".equals(k) || "cookie".equals(k)) && !v.isEmpty()) {
                            currentHeaders.put("Cookie", v);
                        } else if (("http-header".equals(k) || "http-headers".equals(k)) && !v.isEmpty()) {
                            parseExtinfHeaderBlob(v, currentHeaders);
                            if (currentHeaders.containsKey("User-Agent")) {
                                currentUa = currentHeaders.get("User-Agent");
                            }
                            if (currentHeaders.containsKey("Referer")) {
                                currentRef = currentHeaders.get("Referer");
                            }
                        }
                    }
                    int comma = line.lastIndexOf(',');
                    if (comma >= 0 && comma + 1 < line.length()) {
                        currentTitle = line.substring(comma + 1).trim();
                    }
                    continue;
                }

                if (line.startsWith("#EXTVLCOPT:") || line.startsWith("#extvlcopt:")) {
                    String opt = line.substring("#EXTVLCOPT:".length()).trim();
                    int eq = opt.indexOf('=');
                    if (eq > 0) {
                        String k = opt.substring(0, eq).trim().toLowerCase(Locale.US);
                        String v = LegacyHeaders.stripOuterQuotes(opt.substring(eq + 1));
                        if (!v.isEmpty()) {
                            if ("http-user-agent".equals(k) || "user-agent".equals(k)) {
                                String ua = LegacyHeaders.normalizeUserAgent(v);
                                currentUa = ua;
                                currentHeaders.put("User-Agent", ua);
                            } else if ("http-referrer".equals(k) || "http-referer".equals(k)) {
                                currentRef = v;
                                currentHeaders.put("Referer", v);
                            } else if ("http-origin".equals(k)) {
                                currentHeaders.put("Origin", v);
                            } else if ("http-cookie".equals(k)) {
                                currentHeaders.put("Cookie", v);
                            }
                        }
                    }
                    continue;
                }

                if (line.toLowerCase(Locale.US).startsWith("#kodiprop:inputstream.adaptive.stream_headers=")) {
                    String hdrStr = line.substring("#kodiprop:inputstream.adaptive.stream_headers=".length()).trim();
                    String[] segs = hdrStr.split("[&;]");
                    for (String seg : segs) {
                        int eq = seg.indexOf('=');
                        if (eq <= 0) continue;
                        String ck = LegacyHeaders.canonicalHeaderName(urlDecode(seg.substring(0, eq)));
                        String cv = LegacyHeaders.stripOuterQuotes(urlDecode(seg.substring(eq + 1)));
                        if (ck.isEmpty() || cv.isEmpty()) continue;
                        if ("User-Agent".equals(ck)) {
                            cv = LegacyHeaders.normalizeUserAgent(cv);
                            currentUa = cv;
                        } else if ("Referer".equals(ck)) {
                            currentRef = cv;
                        }
                        currentHeaders.put(ck, cv);
                    }
                    continue;
                }

                if (line.startsWith("#")) {
                    continue;
                }

                // TXT 列表支持：分组名,#genre# 或 频道名,http://...（支持同一条目内用 # 分隔多线路）
                if (!isStreamUrl(line) && line.indexOf(',') > 0) {
                    int comma = line.indexOf(',');
                    String left = line.substring(0, comma).trim();
                    String right = line.substring(comma + 1).trim();
                    if ("#genre#".equalsIgnoreCase(right)) {
                        inExtinfEntry = false;
                        activeEntryIndex = -1;
                        if (!left.isEmpty()) currentGroup = left;
                        continue;
                    }
                    String[] multiUrls = right.split("#");
                    boolean anyValid = false;
                    int txtEntryIdx = -1;
                    for (String candidate : multiUrls) {
                        String cand = candidate.trim();
                        if (isStreamUrl(cand)) {
                            if (txtEntryIdx < 0) txtEntryIdx = nextEntryIndex++;
                            addStream(out, left.isEmpty() ? "未命名频道" : left, cand, currentGroup, currentUa, currentRef, currentLogo, currentTvgId, currentTvgName, currentHeaders, txtEntryIdx);
                            anyValid = true;
                        }
                    }
                    if (anyValid) {
                        inExtinfEntry = false;
                        activeEntryIndex = -1;
                        currentTitle = null;
                        currentUa = "";
                        currentRef = "";
                        currentLogo = "";
                        currentTvgId = "";
                        currentTvgName = "";
                        currentHeaders.clear();
                        continue;
                    }
                }

                if (isStreamUrl(line)) {
                    int entryIdx = inExtinfEntry && activeEntryIndex >= 0 ? activeEntryIndex : nextEntryIndex++;
                    String title = (inExtinfEntry && currentTitle != null && !currentTitle.isEmpty())
                        ? currentTitle
                        : "频道 " + (entryIdx + 1);
                    addStream(out, title, line, currentGroup, currentUa, currentRef, currentLogo, currentTvgId, currentTvgName, currentHeaders, entryIdx);
                    if (!inExtinfEntry) {
                        currentTitle = null;
                        currentUa = "";
                        currentRef = "";
                        currentLogo = "";
                        currentTvgId = "";
                        currentTvgName = "";
                        currentHeaders.clear();
                    }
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
        String tvgName,
        Map<String, String> extHeaders,
        int entryIndex
    ) {
        String cleanUrl = rawUrl;
        Map<String, String> merged = new LinkedHashMap<String, String>();
        if (extHeaders != null) {
            merged.putAll(extHeaders);
        }
        String ua = LegacyHeaders.normalizeUserAgent(extUa);
        String ref = extRef == null ? "" : extRef.trim();
        if (!ua.isEmpty()) merged.put("User-Agent", ua);
        if (!ref.isEmpty()) merged.put("Referer", ref);

        int pipe = rawUrl.indexOf('|');
        if (pipe > 0) {
            cleanUrl = rawUrl.substring(0, pipe).trim();
            String query = rawUrl.substring(pipe + 1);
            String[] pairs = query.split("[&;]");
            for (String pair : pairs) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String ck = LegacyHeaders.canonicalHeaderName(urlDecode(pair.substring(0, eq)));
                String cv = LegacyHeaders.stripOuterQuotes(urlDecode(pair.substring(eq + 1)));
                if (ck.isEmpty() || cv.isEmpty()) continue;
                if ("User-Agent".equals(ck)) {
                    cv = LegacyHeaders.normalizeUserAgent(cv);
                    if (!cv.isEmpty()) {
                        ua = cv;
                        merged.put(ck, cv);
                    }
                } else {
                    if ("Referer".equals(ck)) ref = cv;
                    merged.put(ck, cv);
                }
            }
        }
        if (!cleanUrl.isEmpty()) {
            out.add(new LegacyChannel(title, cleanUrl, group, ua, ref, logo, tvgId, tvgName, merged, entryIndex));
        }
    }

    /** 解析 APTV 等 M3U `#EXTINF` 中的 `http-header="Referer=https://..."` 写法。 */
    private static void parseExtinfHeaderBlob(String raw, Map<String, String> out) {
        if (raw == null || raw.trim().isEmpty()) return;
        String[] segments = raw.trim().split("[&;\\n]");
        for (String seg : segments) {
            String part = seg.trim();
            if (part.isEmpty()) continue;
            int eq = part.indexOf('=');
            int colon = part.indexOf(':');
            int sep;
            if (eq > 0 && (colon <= 0 || eq < colon)) {
                sep = eq;
            } else if (colon > 0) {
                sep = colon;
            } else {
                continue;
            }
            String rawKey = part.substring(0, sep).trim();
            String rawVal = part.substring(sep + 1).trim();
            if (rawKey.isEmpty() || rawVal.isEmpty()) continue;
            String val = rawVal.indexOf('%') >= 0 ? urlDecode(rawVal) : rawVal;
            val = LegacyHeaders.stripOuterQuotes(val);
            if (val.isEmpty()) continue;
            String ck = LegacyHeaders.canonicalHeaderName(rawKey);
            if (ck.isEmpty()) continue;
            if ("User-Agent".equals(ck)) {
                val = LegacyHeaders.normalizeUserAgent(val);
            }
            if (!val.isEmpty()) {
                out.put(ck, val);
            }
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
