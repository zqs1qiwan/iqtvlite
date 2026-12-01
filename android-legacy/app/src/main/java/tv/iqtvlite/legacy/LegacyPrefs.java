package tv.iqtvlite.legacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.File;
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

    public static final int REMOTE_UPDOWN_ZAP = 0;
    public static final int REMOTE_UPDOWN_DRAWER = 1;
    public static final int REMOTE_OK_INFO = 0;
    public static final int REMOTE_OK_DRAWER = 1;
    public static final int REMOTE_DIGITS_DIRECT = 0;
    public static final int REMOTE_DIGITS_CONFIRM = 1;

    private static final String PREF_NAME = "iqtvlite_legacy";
    private static final String KEY_LIVE_URL = "live_url";
    private static final String KEY_EPG_URL = "epg_url";
    private static final String KEY_EPG_UPDATED_MS = "epg_updated_ms";
    private static final String KEY_EPG_OFFSET_HOURS = "epg_offset_hours";
    private static final String KEY_LAST_INDEX = "last_index";
    private static final String KEY_LAST_TITLE = "last_title";
    private static final String KEY_FAVORITES = "favorite_titles";
    private static final String KEY_RECENT_TITLES = "recent_titles";
    private static final String KEY_ASPECT_MODE = "aspect_mode";
    private static final String KEY_SHOW_CLOCK = "show_clock";
    private static final String KEY_AUTO_START = "auto_start_on_boot";
    private static final String KEY_RESUME_LAST = "resume_last_channel";
    private static final String KEY_DOUBLE_BACK_EXIT = "double_back_exit";
    private static final String KEY_SHOW_INFO_ON_ZAP = "show_info_on_zap";
    private static final String KEY_INFO_TIMEOUT_SEC = "info_timeout_sec";
    private static final String KEY_SHOW_FAV_GROUP = "show_favorites_group";
    private static final String KEY_SHOW_ALL_GROUP = "show_all_group";
    private static final String KEY_AUTO_CHECK_UPDATE = "auto_check_update";
    private static final String KEY_REMOTE_UPDOWN = "remote_updown";
    private static final String KEY_REMOTE_OK = "remote_ok";
    private static final String KEY_REMOTE_DIGITS = "remote_digits";
    private static final String KEY_REMOTE_CHANNEL_KEYS = "remote_channel_keys";
    private static final String KEY_GLOBAL_UA = "global_user_agent";
    private static final String KEY_GLOBAL_HEADERS = "global_custom_headers";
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

    public static final String DEFAULT_FALLBACK_EPG_URL = "https://epg.laobaitv.net";

    public static String getEpgUrl(Context ctx) {
        return prefs(ctx).getString(KEY_EPG_URL, "").trim();
    }

    /** 优先级：用户手动配置 > 播放列表头识别 > 内置默认兜底（epg.laobaitv.net）。 */
    public static String selectEffectiveEpgUrl(String configured, String detected) {
        if (configured != null && !configured.trim().isEmpty()) return configured.trim();
        if (detected != null && !detected.trim().isEmpty()) return detected.trim();
        return DEFAULT_FALLBACK_EPG_URL;
    }

    public static String getEffectiveEpgUrl(Context ctx) {
        String configured = getEpgUrl(ctx);
        if (!configured.isEmpty()) return configured;
        String cached = readPlaylist(ctx);
        String detected = (cached != null && !cached.trim().isEmpty())
            ? LegacyM3uParser.extractEpgUrl(cached)
            : "";
        if (!detected.isEmpty()) {
            setEpgUrl(ctx, detected);
            return detected;
        }
        return DEFAULT_FALLBACK_EPG_URL;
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

    public static void clearRecentTitles(Context ctx) {
        prefs(ctx).edit().remove(KEY_RECENT_TITLES).apply();
    }

    public static boolean isResumeLastChannel(Context ctx) {
        return prefs(ctx).getBoolean(KEY_RESUME_LAST, true);
    }

    public static void setResumeLastChannel(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_RESUME_LAST, enabled).apply();
    }

    public static boolean isDoubleBackExit(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DOUBLE_BACK_EXIT, true);
    }

    public static void setDoubleBackExit(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_DOUBLE_BACK_EXIT, enabled).apply();
    }

    public static boolean isShowInfoOnZap(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SHOW_INFO_ON_ZAP, true);
    }

    public static void setShowInfoOnZap(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_INFO_ON_ZAP, enabled).apply();
    }

    public static int getInfoTimeoutSec(Context ctx) {
        int raw = prefs(ctx).getInt(KEY_INFO_TIMEOUT_SEC, 7);
        return (raw == 4 || raw == 7 || raw == 10) ? raw : 7;
    }

    public static void setInfoTimeoutSec(Context ctx, int sec) {
        int normalized = (sec == 4 || sec == 7 || sec == 10) ? sec : 7;
        prefs(ctx).edit().putInt(KEY_INFO_TIMEOUT_SEC, normalized).apply();
    }

    public static boolean isShowFavoritesGroup(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SHOW_FAV_GROUP, true);
    }

    public static void setShowFavoritesGroup(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_FAV_GROUP, show).apply();
    }

    public static boolean isShowAllGroup(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SHOW_ALL_GROUP, true);
    }

    public static void setShowAllGroup(Context ctx, boolean show) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_ALL_GROUP, show).apply();
    }

    public static boolean isAutoCheckUpdate(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AUTO_CHECK_UPDATE, true);
    }

    public static void setAutoCheckUpdate(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_CHECK_UPDATE, enabled).apply();
    }

    public static int getEpgOffsetHours(Context ctx) {
        int raw = prefs(ctx).getInt(KEY_EPG_OFFSET_HOURS, 0);
        return Math.max(-12, Math.min(12, raw));
    }

    public static void setEpgOffsetHours(Context ctx, int hours) {
        prefs(ctx).edit().putInt(KEY_EPG_OFFSET_HOURS, Math.max(-12, Math.min(12, hours))).apply();
    }

    public static String epgOffsetLabel(int hours) {
        if (hours == 0) return "0 小时";
        return (hours > 0 ? "+" : "") + hours + " 小时";
    }

    public static int getRemoteUpDown(Context ctx) {
        int v = prefs(ctx).getInt(KEY_REMOTE_UPDOWN, REMOTE_UPDOWN_ZAP);
        return v == REMOTE_UPDOWN_DRAWER ? REMOTE_UPDOWN_DRAWER : REMOTE_UPDOWN_ZAP;
    }

    public static void setRemoteUpDown(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_REMOTE_UPDOWN, mode == REMOTE_UPDOWN_DRAWER ? REMOTE_UPDOWN_DRAWER : REMOTE_UPDOWN_ZAP).apply();
    }

    public static int getRemoteOk(Context ctx) {
        int v = prefs(ctx).getInt(KEY_REMOTE_OK, REMOTE_OK_INFO);
        return v == REMOTE_OK_DRAWER ? REMOTE_OK_DRAWER : REMOTE_OK_INFO;
    }

    public static void setRemoteOk(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_REMOTE_OK, mode == REMOTE_OK_DRAWER ? REMOTE_OK_DRAWER : REMOTE_OK_INFO).apply();
    }

    public static int getRemoteDigits(Context ctx) {
        int v = prefs(ctx).getInt(KEY_REMOTE_DIGITS, REMOTE_DIGITS_DIRECT);
        return v == REMOTE_DIGITS_CONFIRM ? REMOTE_DIGITS_CONFIRM : REMOTE_DIGITS_DIRECT;
    }

    public static void setRemoteDigits(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_REMOTE_DIGITS, mode == REMOTE_DIGITS_CONFIRM ? REMOTE_DIGITS_CONFIRM : REMOTE_DIGITS_DIRECT).apply();
    }

    public static boolean isRemoteChannelKeysEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_REMOTE_CHANNEL_KEYS, true);
    }

    public static void setRemoteChannelKeysEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_REMOTE_CHANNEL_KEYS, enabled).apply();
    }

    public static void resetRemoteHabits(Context ctx) {
        prefs(ctx).edit()
            .remove(KEY_REMOTE_UPDOWN)
            .remove(KEY_REMOTE_OK)
            .remove(KEY_REMOTE_DIGITS)
            .remove(KEY_REMOTE_CHANNEL_KEYS)
            .apply();
    }

    public static String getGlobalUserAgent(Context ctx) {
        return prefs(ctx).getString(KEY_GLOBAL_UA, "");
    }

    public static void setGlobalUserAgent(Context ctx, String ua) {
        prefs(ctx).edit().putString(KEY_GLOBAL_UA, ua == null ? "" : ua.trim()).apply();
    }

    public static String getGlobalCustomHeaders(Context ctx) {
        return prefs(ctx).getString(KEY_GLOBAL_HEADERS, "");
    }

    public static void setGlobalCustomHeaders(Context ctx, String headers) {
        prefs(ctx).edit().putString(KEY_GLOBAL_HEADERS, headers == null ? "" : headers.trim()).apply();
    }

    public static void resetAllDefaults(Context ctx) {
        prefs(ctx).edit()
            .remove(KEY_ASPECT_MODE)
            .remove(KEY_SHOW_CLOCK)
            .remove(KEY_AUTO_START)
            .remove(KEY_RESUME_LAST)
            .remove(KEY_DOUBLE_BACK_EXIT)
            .remove(KEY_SHOW_INFO_ON_ZAP)
            .remove(KEY_INFO_TIMEOUT_SEC)
            .remove(KEY_SHOW_FAV_GROUP)
            .remove(KEY_SHOW_ALL_GROUP)
            .remove(KEY_AUTO_CHECK_UPDATE)
            .remove(KEY_EPG_OFFSET_HOURS)
            .remove(KEY_GLOBAL_UA)
            .remove(KEY_GLOBAL_HEADERS)
            .remove(KEY_UI_SCALE)
            .remove(KEY_REMOTE_UPDOWN)
            .remove(KEY_REMOTE_OK)
            .remove(KEY_REMOTE_DIGITS)
            .remove(KEY_REMOTE_CHANNEL_KEYS)
            .apply();
    }

    private static final Object PLAYLIST_IO_LOCK = new Object();

    public static boolean writePlaylist(Context ctx, String content) {
        if (content == null) return false;
        synchronized (PLAYLIST_IO_LOCK) {
            File dir = ctx.getApplicationContext().getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            AtomicFile atomicFile = new AtomicFile(new File(dir, PLAYLIST_FILE));
            FileOutputStream fos = null;
            try {
                fos = atomicFile.startWrite();
                fos.write(content.getBytes(UTF8));
                atomicFile.finishWrite(fos);
                fos = null;
                return true;
            } catch (Exception ignored) {
                if (fos != null) {
                    atomicFile.failWrite(fos);
                }
                return false;
            }
        }
    }

    /** 仅当当前活跃 live_url 与刷新发起时一致才原子提交，防止慢网络刷新覆盖较新的扫码上传/推送源。 */
    public static boolean writePlaylistIfLiveUrlMatches(Context ctx, String expectedLiveUrl, String content) {
        if (content == null) return false;
        synchronized (PLAYLIST_IO_LOCK) {
            String currentUrl = getLiveUrl(ctx);
            if (expectedLiveUrl != null && !expectedLiveUrl.equals(currentUrl)) {
                return false;
            }
            return writePlaylist(ctx, content);
        }
    }

    public static String readPlaylist(Context ctx) {
        synchronized (PLAYLIST_IO_LOCK) {
            File target = new File(ctx.getApplicationContext().getFilesDir(), PLAYLIST_FILE);
            AtomicFile atomicFile = new AtomicFile(target);
            if (!target.exists() && !new File(target.getPath() + ".bak").exists()) {
                return null;
            }
            try {
                byte[] data = atomicFile.readFully();
                return new String(data, UTF8);
            } catch (Exception ignored) {
                return null;
            }
        }
    }
}
