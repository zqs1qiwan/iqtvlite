package tv.iqtvlite.legacy;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * GitHub Releases 自更新检查与 APK 下载安装器（对齐主线 UpdateChecker，含 Web 302 跳转回退）。
 */
public final class LegacyUpdater {
    private static final String LATEST_RELEASE_API = "https://api.github.com/repos/zqs1qiwan/iqtvlite/releases/latest";
    private static final String LATEST_RELEASE_WEB = "https://github.com/zqs1qiwan/iqtvlite/releases/latest";
    private static final Pattern TAG_IN_HTML = Pattern.compile("/releases/tag/([^\\s\"'/?#]+)");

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
        String ua = "IQTV-Lite-Legacy/" + (localVersion == null ? "0.3.4" : localVersion) + " (Android)";

        Exception apiError = null;
        try {
            Request apiReq = new Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", ua)
                .build();
            Response apiResp = client.newCall(apiReq).execute();
            try {
                if (apiResp.isSuccessful() && apiResp.body() != null) {
                    JSONObject obj = new JSONObject(apiResp.body().string());
                    String tag = obj.optString("tag_name", "").trim();
                    if (!tag.isEmpty()) {
                        if (!isNewer(tag, localVersion)) return null;
                        String chosen = pickLegacyApkUrl(obj.optJSONArray("assets"));
                        if (chosen.isEmpty()) {
                            chosen = defaultLegacyUrlForTag(tag);
                        }
                        return new ReleaseInfo(tag, chosen);
                    }
                } else {
                    apiError = new RuntimeException("API HTTP " + apiResp.code());
                }
            } finally {
                apiResp.close();
            }
        } catch (Exception e) {
            apiError = e;
        }

        // 回退：跟随 GitHub /releases/latest 302 跳转解析正式 Tag（避免 API 403 限流报错）
        Request webReq = new Request.Builder()
            .url(LATEST_RELEASE_WEB)
            .header("User-Agent", ua)
            .build();
        Response webResp = client.newCall(webReq).execute();
        try {
            if (!webResp.isSuccessful()) {
                throw apiError != null ? apiError : new RuntimeException("HTTP " + webResp.code());
            }
            String finalUrl = webResp.request().url().toString();
            String body = webResp.body() != null ? webResp.body().string() : "";
            String tag = extractTagFromRedirectOrHtml(finalUrl, body);
            if (tag == null || tag.isEmpty()) {
                throw apiError != null ? apiError : new RuntimeException("未找到最新版本标签");
            }
            if (!isNewer(tag, localVersion)) {
                return null;
            }
            return new ReleaseInfo(tag, defaultLegacyUrlForTag(tag));
        } finally {
            webResp.close();
        }
    }

    private static String pickLegacyApkUrl(JSONArray assets) {
        if (assets == null) return "";
        String fallbackUrl = "";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name", "");
            String url = a.optString("browser_download_url", "");
            if ("IQTV-Lite-android4-legacy-latest.apk".equals(name) && !url.isEmpty()) {
                return url;
            }
            if (name.startsWith("IQTV-Lite-android4-legacy-") && name.endsWith(".apk") && fallbackUrl.isEmpty()) {
                fallbackUrl = url;
            }
        }
        return fallbackUrl;
    }

    static String defaultLegacyUrlForTag(String tag) {
        return "https://github.com/zqs1qiwan/iqtvlite/releases/download/"
            + tag
            + "/IQTV-Lite-android4-legacy-latest.apk";
    }

    static String extractTagFromRedirectOrHtml(String finalUrl, String html) {
        if (finalUrl != null) {
            String marker = "/releases/tag/";
            int idx = finalUrl.indexOf(marker);
            if (idx >= 0) {
                String tag = finalUrl.substring(idx + marker.length());
                int q = tag.indexOf('?');
                if (q >= 0) tag = tag.substring(0, q);
                int h = tag.indexOf('#');
                if (h >= 0) tag = tag.substring(0, h);
                tag = tag.trim();
                if (!tag.isEmpty()) return tag;
            }
        }
        if (html != null && !html.isEmpty()) {
            Matcher m = TAG_IN_HTML.matcher(html);
            if (m.find()) {
                String tag = m.group(1);
                if (tag != null && !tag.trim().isEmpty()) return tag.trim();
            }
        }
        return null;
    }

    public static File downloadApk(Context ctx, String downloadUrl, DownloadCallback callback) throws Exception {
        File dir = new File(ctx.getApplicationContext().getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        File target = new File(dir, "iqtvlite-legacy-update.apk");
        File tmp = new File(dir, "iqtvlite-legacy-update.apk.tmp");

        OkHttpClient client = Tls12SocketFactory.createHttpClient();
        Request req = new Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "IQTV-Lite-Legacy/1.0")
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
