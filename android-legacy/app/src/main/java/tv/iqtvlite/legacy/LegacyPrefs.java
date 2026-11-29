package tv.iqtvlite.legacy;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class LegacyPrefs {
    public static final int ASPECT_AUTO = 0;
    public static final int ASPECT_FILL = 1;
    public static final int ASPECT_16_9 = 2;
    public static final int ASPECT_4_3 = 3;

    public static final int UI_SCALE_SMALL = 0;
    public static final int UI_SCALE_MEDIUM = 1;
    public static final int UI_SCALE_LARGE = 2;

    private static final String PREF_NAME = "iqtvlite_legacy";
    private static final String KEY_LIVE_URL = "live_url";
    private static final String KEY_EPG_URL = "epg_url";
    private static final String KEY_EPG_UPDATED_MS = "epg_updated_ms";
    private static final String KEY_LAST_INDEX = "last_index";
    private static final String KEY_LAST_TITLE = "last_title";
    private static final String KEY_FAVORITES = "favorite_titles";
    private static final String KEY_RECENT_TITLES = "recent_titles";
    private static final String KEY_ASPECT_MODE = "aspect_mode";
    private static final String KEY_SHOW_CLOCK = "show_clock";
    private static final String KEY_AUTO_START = "auto_start_on_boot";
    private static final String KEY_UI_SCALE = "ui_scale";
    private static final String PLAYLIST_FILE = "legacy_playlist.m3u";
    private static final String EPG_CACHE_FILE = "legacy_epg_cache.txt";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private LegacyPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static String getLiveUrl(Context ctx) {
        return prefs(ctx).getString(KEY_LIVE_URL, "");
    }

    public static void setLiveUrl(Context ctx, String url) {
        prefs(ctx).edit().putString(KEY_LIVE_URL, url == null ? "" : url.trim()).apply();
    }

    public static String getEpgUrl(Context ctx) {
        return prefs(ctx).getString(KEY_EPG_URL, "");
    }

    public static void setEpgUrl(Context ctx, String url) {
        prefs(ctx).edit().putString(KEY_EPG_URL, url == null ? "" : url.trim()).apply();
    }

    public static long getEpgUpdatedMs(Context ctx) {
        return prefs(ctx).getLong(KEY_EPG_UPDATED_MS, 0L);
    }

    public static void setEpgUpdatedMs(Context ctx, long ms) {
        prefs(ctx).edit().putLong(KEY_EPG_UPDATED_MS, ms).apply();
    }

    public static File getEpgCacheFile(Context ctx) {
        return new File(ctx.getApplicationContext().getFilesDir(), EPG_CACHE_FILE);
    }

    public static int getLastIndex(Context ctx) {
        return prefs(ctx).getInt(KEY_LAST_INDEX, 0);
    }

    public static void setLastIndex(Context ctx, int idx) {
        prefs(ctx).edit().putInt(KEY_LAST_INDEX, Math.max(0, idx)).apply();
    }

    public static String getLastTitle(Context ctx) {
        return prefs(ctx).getString(KEY_LAST_TITLE, "");
    }

    public static void setLastTitle(Context ctx, String title) {
        prefs(ctx).edit().putString(KEY_LAST_TITLE, title == null ? "" : title).apply();
    }

    public static Set<String> getFavorites(Context ctx) {
        Set<String> stored = prefs(ctx).getStringSet(KEY_FAVORITES, null);
        return stored == null ? new HashSet<String>() : new HashSet<String>(stored);
    }

    public static boolean isFavorite(Context ctx, String title) {
        if (title == null || title.isEmpty()) return false;
        return getFavorites(ctx).contains(title);
    }

    public static boolean toggleFavorite(Context ctx, String title) {
        if (title == null || title.isEmpty()) return false;
        Set<String> next = getFavorites(ctx);
        boolean nowFav;
        if (next.contains(title)) {
            next.remove(title);
            nowFav = false;
        } else {
            next.add(title);
            nowFav = true;
        }
        prefs(ctx).edit().putStringSet(KEY_FAVORITES, next).apply();
        return nowFav;
    }

    public static int getAspectMode(Context ctx) {
        int raw = prefs(ctx).getInt(KEY_ASPECT_MODE, ASPECT_AUTO);
        return (raw < ASPECT_AUTO || raw > ASPECT_4_3) ? ASPECT_AUTO : raw;
    }

    public static void setAspectMode(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_ASPECT_MODE, Math.max(ASPECT_AUTO, Math.min(ASPECT_4_3, mode))).apply();
    }

    public static String aspectLabel(int mode) {
        switch (mode) {
            case ASPECT_FILL: return "全屏拉伸";
            case ASPECT_16_9: return "16:9";
            case ASPECT_4_3: return "4:3";
            default: return "自适应";
        }
    }

    public static boolean isShowClock(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SHOW_CLOCK, true);
    }

    public static void setShowClock(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_CLOCK, show).apply();
    }

    public static boolean isAutoStartOnBoot(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AUTO_START, false);
    }

    public static void setAutoStartOnBoot(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_START, enabled).apply();
    }

    public static int getUiScale(Context ctx) {
        int raw = prefs(ctx).getInt(KEY_UI_SCALE, UI_SCALE_MEDIUM);
        return (raw < UI_SCALE_SMALL || raw > UI_SCALE_LARGE) ? UI_SCALE_MEDIUM : raw;
    }

    public static void setUiScale(Context ctx, int scale) {
        prefs(ctx).edit().putInt(KEY_UI_SCALE, Math.max(UI_SCALE_SMALL, Math.min(UI_SCALE_LARGE, scale))).apply();
    }

    public static String uiScaleLabel(int scale) {
        switch (scale) {
            case UI_SCALE_SMALL: return "小";
            case UI_SCALE_LARGE: return "大";
            default: return "中";
        }
    }

    public static float uiScaleMultiplier(int scale) {
        switch (scale) {
            case UI_SCALE_SMALL: return 0.88f;
            case UI_SCALE_LARGE: return 1.15f;
            default: return 1.0f;
        }
    }

    public static List<String> getRecentTitles(Context ctx) {
        String raw = prefs(ctx).getString(KEY_RECENT_TITLES, "");
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.isEmpty()) return out;
        String[] lines = raw.split("\n");
        for (String s : lines) {
            String t = s.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public static void recordRecentTitle(Context ctx, String title) {
        if (title == null || title.trim().isEmpty()) return;
        String clean = title.trim();
        List<String> list = getRecentTitles(ctx);
        list.remove(clean);
        list.add(0, clean);
        while (list.size() > 15) {
            list.remove(list.size() - 1);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(list.get(i));
        }
        prefs(ctx).edit().putString(KEY_RECENT_TITLES, sb.toString()).apply();
    }

    public static boolean writePlaylist(Context ctx, String content) {
        if (content == null) return false;
        File dir = ctx.getApplicationContext().getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        File tmp = new File(dir, PLAYLIST_FILE + ".tmp");
        File target = new File(dir, PLAYLIST_FILE);
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tmp);
            fos.write(content.getBytes(UTF8));
            fos.getFD().sync();
            fos.close();
            fos = null;
            if (target.exists()) target.delete();
            return tmp.renameTo(target);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Exception ignored) {}
            }
        }
    }

    public static String readPlaylist(Context ctx) {
        File target = new File(ctx.getApplicationContext().getFilesDir(), PLAYLIST_FILE);
        if (!target.exists()) return null;
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(target);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) {
                baos.write(buf, 0, n);
            }
            return new String(baos.toByteArray(), UTF8);
        } catch (Exception ignored) {
            return null;
        } finally {
            if (fis != null) {
                try { fis.close(); } catch (Exception ignored) {}
            }
        }
    }
}
