package tv.iqtvlite.legacy;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * GitHub Releases 自更新检查与 APK 下载安装器（兼容 Android 4.2 ~ 16）。
 */
public final class LegacyUpdater {
    private static final String LATEST_RELEASE_API = "https://api.github.com/repos/zqs1qiwan/iqtvlite/releases/latest";

    public static final class ReleaseInfo {
        public final String tag;
        public final String downloadUrl;

        public ReleaseInfo(String tag, String downloadUrl) {
            this.tag = tag;
            this.downloadUrl = downloadUrl;
        }
    }

    public interface DownloadCallback {
        void onProgress(int percent);
    }

    private LegacyUpdater() {}

    public static ReleaseInfo checkLatest(String localVersion) throws Exception {
        OkHttpClient client = Tls12SocketFactory.createHttpClient();
        Request req = new Request.Builder()
            .url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "IQTVLiteLegacy/1.0")
            .build();
        Response resp = client.newCall(req).execute();
        try {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new RuntimeException("HTTP " + resp.code());
            }
            JSONObject obj = new JSONObject(resp.body().string());
            String tag = obj.optString("tag_name", "").trim();
            if (tag.isEmpty() || !isNewer(tag, localVersion)) {
                return null;
            }
            JSONArray assets = obj.optJSONArray("assets");
            if (assets == null) return null;
            String preferredUrl = "";
            String fallbackUrl = "";
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String name = a.optString("name", "");
                String url = a.optString("browser_download_url", "");
                if ("IQTV-Lite-android4-legacy-latest.apk".equals(name)) {
                    preferredUrl = url;
                    break;
                }
                if (name.startsWith("IQTV-Lite-android4-legacy-") && name.endsWith(".apk") && fallbackUrl.isEmpty()) {
                    fallbackUrl = url;
                }
            }
            String chosen = preferredUrl.isEmpty() ? fallbackUrl : preferredUrl;
            return chosen.isEmpty() ? null : new ReleaseInfo(tag, chosen);
        } finally {
            resp.close();
        }
    }

    public static File downloadApk(Context ctx, String downloadUrl, DownloadCallback callback) throws Exception {
        File dir = new File(ctx.getApplicationContext().getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        File target = new File(dir, "iqtvlite-legacy-update.apk");
        File tmp = new File(dir, "iqtvlite-legacy-update.apk.tmp");

        OkHttpClient client = Tls12SocketFactory.createHttpClient();
        Request req = new Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "IQTVLiteLegacy/1.0")
            .build();
        Response resp = client.newCall(req).execute();
        try {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new RuntimeException("HTTP " + resp.code());
            }
            long total = resp.body().contentLength();
            InputStream is = resp.body().byteStream();
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[16384];
                long downloaded = 0L;
                int lastPct = -1;
                int n;
                while ((n = is.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    downloaded += n;
                    if (total > 0 && callback != null) {
                        int pct = (int) Math.min(100L, (downloaded * 100L) / total);
                        if (pct != lastPct) {
                            lastPct = pct;
                            callback.onProgress(pct);
                        }
                    }
                }
                fos.getFD().sync();
            } finally {
                fos.close();
            }
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                throw new RuntimeException("保存安装包失败");
            }
            // Android 4.2 ~ 6.0 使用 file:// 安装包时，系统安装器需要可读权限
            target.setReadable(true, false);
            return target;
        } finally {
            resp.close();
        }
    }

    public static Intent buildInstallIntent(Context ctx, File apkFile) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 24) {
            Uri contentUri = LegacyApkProvider.uriForApk(apkFile);
            intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            intent.setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive");
        }
        return intent;
    }

    public static boolean isNewer(String remoteTag, String localVersion) {
        int[] r = parseParts(remoteTag);
        int[] l = parseParts(localVersion);
        int len = Math.max(r.length, l.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) return rv > lv;
        }
        return false;
    }

    private static int[] parseParts(String raw) {
        if (raw == null) return new int[]{0};
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.startsWith("v")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] segs = s.split("\\.");
        int[] nums = new int[segs.length];
        for (int i = 0; i < segs.length; i++) {
            try {
                nums[i] = Integer.parseInt(segs[i].replaceAll("[^0-9]", ""));
            } catch (Exception ignored) {
                nums[i] = 0;
            }
        }
        return nums;
    }
}
