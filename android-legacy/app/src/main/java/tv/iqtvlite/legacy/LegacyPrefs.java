package tv.iqtvlite.legacy;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.Charset;

public final class LegacyPrefs {
    private static final String PREF_NAME = "iqtvlite_legacy";
    private static final String KEY_LIVE_URL = "live_url";
    private static final String KEY_LAST_INDEX = "last_index";
    private static final String PLAYLIST_FILE = "legacy_playlist.m3u";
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

    public static int getLastIndex(Context ctx) {
        return prefs(ctx).getInt(KEY_LAST_INDEX, 0);
    }

    public static void setLastIndex(Context ctx, int idx) {
        prefs(ctx).edit().putInt(KEY_LAST_INDEX, Math.max(0, idx)).apply();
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
