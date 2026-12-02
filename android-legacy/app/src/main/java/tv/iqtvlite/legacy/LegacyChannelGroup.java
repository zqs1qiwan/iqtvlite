package tv.iqtvlite.legacy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 纯 Java 频道合并与三栏分组模型（同台名自动聚合多线路，支持收藏夹、最近观看与搜索）。
 */
public final class LegacyChannelGroup {
    public static final int TAB_FAVORITES = 0;
    public static final int TAB_ALL = 1;
    public static final int TAB_GROUP = 2;
    public static final int TAB_RECENT = 3;

    public static final class Entry {
        public final int number;
        public final String title;
        public final String group;
        public final String logo;
        public final String tvgId;
        public final String tvgName;
        public final List<LegacyChannel> sources;

        public Entry(int number, String title, String group, List<LegacyChannel> sources) {
            this.number = number;
            this.title = title;
            this.group = group;
            this.sources = Collections.unmodifiableList(sources);
            String foundLogo = "";
            String foundId = "";
            String foundName = "";
            for (LegacyChannel s : sources) {
                if (foundLogo.isEmpty() && !s.logo.isEmpty()) foundLogo = s.logo;
                if (foundId.isEmpty() && !s.tvgId.isEmpty()) foundId = s.tvgId;
                if (foundName.isEmpty() && !s.tvgName.isEmpty()) foundName = s.tvgName;
            }
            this.logo = foundLogo;
            this.tvgId = foundId;
            this.tvgName = foundName;
        }

        public LegacyChannel sourceAt(int idx) {
            if (sources.isEmpty()) return new LegacyChannel(title, "", group, "", "");
            int safe = ((idx % sources.size()) + sources.size()) % sources.size();
            return sources.get(safe);
        }
    }

    public static final class Tab {
        public final int type;
        public final String title;
        public final List<Entry> entries;

        public Tab(int type, String title, List<Entry> entries) {
            this.type = type;
            this.title = title;
            this.entries = Collections.unmodifiableList(entries);
        }
    }

    public static final class Model {
        public final List<Entry> allEntries;
        public final List<Tab> tabs;

        public Model(List<Entry> allEntries, List<Tab> tabs) {
            this.allEntries = Collections.unmodifiableList(allEntries);
            this.tabs = Collections.unmodifiableList(tabs);
        }
    }

    private LegacyChannelGroup() {}

    public static Model build(List<LegacyChannel> rawList, Set<String> favorites) {
        return build(rawList, favorites, Collections.<String>emptyList());
    }

    public static Model build(List<LegacyChannel> rawList, Set<String> favorites, List<String> recentTitles) {
        return build(rawList, favorites, recentTitles, true, true);
    }

    public static Model build(
        List<LegacyChannel> rawList,
        Set<String> favorites,
        List<String> recentTitles,
        boolean showFavorites,
        boolean showAll
    ) {
        if (rawList == null || rawList.isEmpty()) {
            return new Model(Collections.<Entry>emptyList(), Collections.<Tab>emptyList());
        }

        // 严格对齐主线 entryIndex 契约：一个条目就是一个独立频道，仅同一条目下的多条 URL 归属为备用线路，绝不跨条目合并
        Map<String, List<LegacyChannel>> byEntry = new LinkedHashMap<String, List<LegacyChannel>>();
        Map<String, String> primaryTitle = new LinkedHashMap<String, String>();
        Map<String, String> primaryGroup = new LinkedHashMap<String, String>();
        int soloSeq = 0;
        for (LegacyChannel ch : rawList) {
            if (ch == null || ch.url.trim().isEmpty()) continue;
            String bucketKey = ch.entryIndex >= 0
                ? ("entry:" + ch.entryIndex)
                : ("solo:" + (soloSeq++));
            String title = ch.title.trim().isEmpty() ? ch.url : ch.title.trim();
            List<LegacyChannel> bucket = byEntry.get(bucketKey);
            if (bucket == null) {
                bucket = new ArrayList<LegacyChannel>();
                byEntry.put(bucketKey, bucket);
                primaryTitle.put(bucketKey, title);
                primaryGroup.put(bucketKey, ch.group.trim().isEmpty() ? "未分组" : ch.group.trim());
            }
            bucket.add(ch);
        }

        List<Entry> allEntries = new ArrayList<Entry>(byEntry.size());
        Map<String, Entry> entryByTitle = new LinkedHashMap<String, Entry>(byEntry.size());
        Map<String, List<Entry>> byGroup = new LinkedHashMap<String, List<Entry>>();
        List<Entry> favEntries = new ArrayList<Entry>();

        int num = 1;
        for (Map.Entry<String, List<LegacyChannel>> item : byEntry.entrySet()) {
            String key = item.getKey();
            String title = primaryTitle.get(key);
            String grp = primaryGroup.get(key);
            Entry entry = new Entry(num++, title, grp, item.getValue());
            allEntries.add(entry);
            if (!entryByTitle.containsKey(title)) {
                entryByTitle.put(title, entry);
            }

            List<Entry> grpList = byGroup.get(grp);
            if (grpList == null) {
                grpList = new ArrayList<Entry>();
                byGroup.put(grp, grpList);
            }
            grpList.add(entry);

            if (favorites != null && favorites.contains(title)) {
                favEntries.add(entry);
            }
        }

        List<Entry> recentEntries = new ArrayList<Entry>();
        if (recentTitles != null) {
            for (String t : recentTitles) {
                Entry found = entryByTitle.get(t);
                if (found != null) recentEntries.add(found);
            }
        }

        List<Tab> tabs = new ArrayList<Tab>(byGroup.size() + 3);
        if (showFavorites && !favEntries.isEmpty()) {
            tabs.add(new Tab(TAB_FAVORITES, "★ 收藏", favEntries));
        }
        if (showAll) {
            tabs.add(new Tab(TAB_ALL, "全部频道", allEntries));
        }
        if (!recentEntries.isEmpty()) {
            tabs.add(new Tab(TAB_RECENT, "最近观看", recentEntries));
        }
        for (Map.Entry<String, List<Entry>> g : byGroup.entrySet()) {
            tabs.add(new Tab(TAB_GROUP, g.getKey(), g.getValue()));
        }
        if (tabs.isEmpty()) {
            tabs.add(new Tab(TAB_ALL, "全部频道", allEntries));
        }
        return new Model(allEntries, tabs);
    }

    /** 数字跳台实时匹配（与主线 DigitOsdPolicy.matchChannels 一致：精确号优先，其次前缀匹配）。 */
    public static List<Entry> matchDigits(List<Entry> entries, String digits, int limit) {
        if (entries == null || entries.isEmpty() || digits == null || limit <= 0) {
            return Collections.emptyList();
        }
        String clean = digits.trim();
        if (clean.isEmpty()) return Collections.emptyList();
        List<Entry> exact = new ArrayList<Entry>(1);
        List<Entry> prefix = new ArrayList<Entry>(limit);
        for (Entry e : entries) {
            String numStr = Integer.toString(e.number);
            if (numStr.equals(clean)) {
                exact.add(e);
            } else if (numStr.startsWith(clean) && prefix.size() < limit) {
                prefix.add(e);
            }
        }
        List<Entry> out = new ArrayList<Entry>(Math.min(limit, exact.size() + prefix.size()));
        out.addAll(exact);
        for (Entry p : prefix) {
            if (out.size() >= limit) break;
            out.add(p);
        }
        return out;
    }

    public static List<Entry> search(List<Entry> entries, String query) {
        if (entries == null || entries.isEmpty()) return Collections.emptyList();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        if (q.isEmpty()) return entries;
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : entries) {
            String numStr = Integer.toString(e.number);
            String titleLow = e.title.toLowerCase(Locale.US);
            String grpLow = e.group.toLowerCase(Locale.US);
            if (numStr.contains(q) || titleLow.contains(q) || grpLow.contains(q) || asciiInitials(e.title).contains(q)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String asciiInitials(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        boolean wordStart = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                if (wordStart) {
                    sb.append(Character.toLowerCase(c));
                    wordStart = false;
                }
            } else {
                wordStart = true;
            }
        }
        return sb.toString();
    }

    public static int findEntryIndexByTitle(List<Entry> entries, String title) {
        if (entries == null || title == null || title.isEmpty()) return -1;
        for (int i = 0; i < entries.size(); i++) {
            if (title.equals(entries.get(i).title)) return i;
        }
        return -1;
    }
}
