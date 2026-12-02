package tv.iqtvlite.legacy;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 极简频道模型（兼容 Android 4.2+，无第三方依赖）。
 *
 * 与主线 `Channel` 保持一致的 `entryIndex` 契约：
 * 同一个 `#EXTINF` 条目下的多条流地址共享同一个 `entryIndex`，不同条目绝不跨条目合并。
 */
public final class LegacyChannel {
    public final String title;
    public final String url;
    public final String group;
    public final String userAgent;
    public final String referer;
    public final String logo;
    public final String tvgId;
    public final String tvgName;
    public final Map<String, String> headers;
    public final int entryIndex;

    public LegacyChannel(String title, String url, String group, String userAgent, String referer) {
        this(title, url, group, userAgent, referer, "", "", "", Collections.<String, String>emptyMap(), -1);
    }

    public LegacyChannel(
        String title,
        String url,
        String group,
        String userAgent,
        String referer,
        String logo,
        String tvgId,
        String tvgName
    ) {
        this(title, url, group, userAgent, referer, logo, tvgId, tvgName, Collections.<String, String>emptyMap(), -1);
    }

    public LegacyChannel(
        String title,
        String url,
        String group,
        String userAgent,
        String referer,
        String logo,
        String tvgId,
        String tvgName,
        Map<String, String> headers
    ) {
        this(title, url, group, userAgent, referer, logo, tvgId, tvgName, headers, -1);
    }

    public LegacyChannel(
        String title,
        String url,
        String group,
        String userAgent,
        String referer,
        String logo,
        String tvgId,
        String tvgName,
        Map<String, String> headers,
        int entryIndex
    ) {
        this.title = title == null ? "" : title;
        this.url = url == null ? "" : url;
        this.group = group == null ? "" : group;
        this.userAgent = userAgent == null ? "" : userAgent;
        this.referer = referer == null ? "" : referer;
        this.logo = logo == null ? "" : logo;
        this.tvgId = tvgId == null ? "" : tvgId;
        this.tvgName = tvgName == null ? "" : tvgName;
        this.headers = (headers == null || headers.isEmpty())
            ? Collections.<String, String>emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<String, String>(headers));
        this.entryIndex = entryIndex;
    }
}
