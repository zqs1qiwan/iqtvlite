package tv.iqtvlite.legacy;

import java.net.URI;

/**
 * Legacy 多播放源元数据（对齐主线 `PlaylistSource`）。
 */
public final class LegacySource {
    public final String id;
    public final String name;
    public final String url;
    public final String epgUrl;
    public final String fileName;

    public LegacySource(String id, String name, String url, String epgUrl, String fileName) {
        this.id = id == null ? "" : id.trim();
        this.url = url == null ? "" : url.trim();
        this.name = (name == null || name.trim().isEmpty()) ? defaultNameForUrl(this.url) : name.trim();
        this.epgUrl = epgUrl == null ? "" : epgUrl.trim();
        this.fileName = (fileName == null || fileName.trim().isEmpty())
            ? ("legacy_src_" + safeFilePart(this.id) + ".m3u")
            : fileName.trim();
    }

    public boolean isLocal() {
        return url.startsWith("local://");
    }

    public static String newId(String seed) {
        long h = 1125899906842597L;
        String s = seed == null ? "" : seed;
        for (int i = 0; i < s.length(); i++) {
            h = 31L * h + s.charAt(i);
        }
        return Long.toHexString(Math.abs(h == Long.MIN_VALUE ? 1L : h))
            + "_" + Long.toHexString(System.currentTimeMillis() & 0xFFFFFL);
    }

    public static String defaultNameForUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return "默认源";
        String u = rawUrl.trim();
        if (u.startsWith("local://")) return "本地导入源";
        try {
            URI uri = URI.create(u);
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) return host;
        } catch (Exception ignored) {
        }
        return u.length() > 24 ? u.substring(0, 24) : u;
    }

    private static String safeFilePart(String raw) {
        if (raw == null || raw.isEmpty()) return "default";
        return raw.replaceAll("[^a-zA-Z0-9_\\-]", "_");
    }
}
