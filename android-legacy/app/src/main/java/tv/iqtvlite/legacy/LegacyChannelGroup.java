package tv.iqtvlite.legacy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 纯 Java 频道合并与两栏分组模型（同台名自动聚合多线路，支持收藏夹与全部分组）。
 */
public final class LegacyChannelGroup {
    public static final int TAB_FAVORITES = 0;
    public static final int TAB_ALL = 1;
    public static final int TAB_GROUP = 2;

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
        if (rawList == null || rawList.isEmpty()) {
            return new Model(Collections.<Entry>emptyList(), Collections.<Tab>emptyList());
        }

        // 按台名合并多线路，保持原始出现顺序
        Map<String, List<LegacyChannel>> byTitle = new LinkedHashMap<String, List<LegacyChannel>>();
        Map<String, String> primaryGroup = new LinkedHashMap<String, String>();
        for (LegacyChannel ch : rawList) {
            if (ch == null || ch.url.trim().isEmpty()) continue;
            String titleKey = ch.title.trim().isEmpty() ? ch.url : ch.title.trim();
            List<LegacyChannel> bucket = byTitle.get(titleKey);
            if (bucket == null) {
                bucket = new ArrayList<LegacyChannel>();
                byTitle.put(titleKey, bucket);
                primaryGroup.put(titleKey, ch.group.trim().isEmpty() ? "未分组" : ch.group.trim());
            }
            bucket.add(ch);
        }

        List<Entry> allEntries = new ArrayList<Entry>(byTitle.size());
        Map<String, List<Entry>> byGroup = new LinkedHashMap<String, List<Entry>>();
        List<Entry> favEntries = new ArrayList<Entry>();

        int num = 1;
        for (Map.Entry<String, List<LegacyChannel>> item : byTitle.entrySet()) {
            String title = item.getKey();
            String grp = primaryGroup.get(title);
            Entry entry = new Entry(num++, title, grp, item.getValue());
            allEntries.add(entry);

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

        List<Tab> tabs = new ArrayList<Tab>(byGroup.size() + 2);
        if (!favEntries.isEmpty()) {
            tabs.add(new Tab(TAB_FAVORITES, "★ 收藏", favEntries));
        }
        tabs.add(new Tab(TAB_ALL, "全部频道", allEntries));
        for (Map.Entry<String, List<Entry>> g : byGroup.entrySet()) {
            tabs.add(new Tab(TAB_GROUP, g.getKey(), g.getValue()));
        }
        return new Model(allEntries, tabs);
    }

    public static int findEntryIndexByTitle(List<Entry> entries, String title) {
        if (entries == null || title == null || title.isEmpty()) return -1;
        for (int i = 0; i < entries.size(); i++) {
            if (title.equals(entries.get(i).title)) return i;
        }
        return -1;
    }
}
