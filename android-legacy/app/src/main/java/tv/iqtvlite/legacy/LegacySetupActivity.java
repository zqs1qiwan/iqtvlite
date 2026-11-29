package tv.iqtvlite.legacy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Android 4.2+ 极简首次/重新配源页面（扫码直连 + 手动输入 M3U/TXT URL）。
 */
public final class LegacySetupActivity extends Activity {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private LegacyLanServer lanServer;
    private EditText urlInput;
    private TextView lanUrlView;
    private TextView statusView;
    private Button playBtn;
    private volatile boolean loading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0A0E14"));
        int pad = dp(36);
        root.setPadding(pad, dp(28), pad, dp(28));

        TextView title = new TextView(this);
        title.setText("IQTV Lite Legacy · 播放源设置");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Android 4.2+ 老旧机顶盒轻量兼容版 · 手机扫码或手动输入 M3U/TXT 即可播放");
        sub.setTextColor(Color.parseColor("#9AA9BF"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sub.setPadding(0, dp(4), 0, dp(20));
        root.addView(sub);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        );
        rowLp.weight = 1f;
        row.setLayoutParams(rowLp);

        // 左栏：扫码卡片
        LinearLayout left = cardBox();
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(300), LinearLayout.LayoutParams.MATCH_PARENT);
        leftLp.rightMargin = dp(20);
        left.setLayoutParams(leftLp);
        left.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView qrTitle = new TextView(this);
        qrTitle.setText("手机扫码配源 / 上传文件");
        qrTitle.setTextColor(Color.WHITE);
        qrTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        qrTitle.setPadding(0, 0, 0, dp(12));
        left.addView(qrTitle);

        final ImageView qrImg = new ImageView(this);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(dp(190), dp(190));
        qrImg.setLayoutParams(qrLp);
        qrImg.setBackgroundColor(Color.WHITE);
        qrImg.setPadding(dp(8), dp(8), dp(8), dp(8));
        left.addView(qrImg);

        lanUrlView = new TextView(this);
        lanUrlView.setText("正在启动局域网服务…");
        lanUrlView.setTextColor(Color.parseColor("#9AC2FF"));
        lanUrlView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        lanUrlView.setGravity(Gravity.CENTER);
        lanUrlView.setPadding(0, dp(12), 0, 0);
        left.addView(lanUrlView);

        // 右栏：手动 URL
        LinearLayout right = cardBox();
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        right.setLayoutParams(rightLp);

        TextView manualTitle = new TextView(this);
        manualTitle.setText("手动输入播放源 URL");
        manualTitle.setTextColor(Color.WHITE);
        manualTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        right.addView(manualTitle);

        statusView = new TextView(this);
        statusView.setTextColor(Color.parseColor("#7CB0FF"));
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusView.setPadding(0, dp(6), 0, dp(14));
        right.addView(statusView);

        urlInput = new EditText(this);
        urlInput.setHint("http://.../playlist.m3u");
        urlInput.setSingleLine(true);
        urlInput.setTextColor(Color.WHITE);
        urlInput.setHintTextColor(Color.parseColor("#6D7D94"));
        urlInput.setBackgroundColor(Color.parseColor("#1B2433"));
        urlInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        String savedUrl = LegacyPrefs.getLiveUrl(this);
        if (!"local://legacy".equals(savedUrl)) urlInput.setText(savedUrl);
        right.addView(urlInput);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        btnRowLp.topMargin = dp(20);
        btnRow.setLayoutParams(btnRowLp);

        playBtn = new Button(this);
        playBtn.setText("保存并开始播放");
        playBtn.setTextColor(Color.WHITE);
        playBtn.setBackground(focusButtonBg(Color.parseColor("#2F6BFF"), Color.parseColor("#548CFF")));
        playBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1.4f));
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetchAndPlay(urlInput.getText().toString().trim());
            }
        });
        btnRow.addView(playBtn);

        Button exitBtn = new Button(this);
        exitBtn.setText("退出");
        exitBtn.setTextColor(Color.WHITE);
        exitBtn.setBackground(focusButtonBg(Color.parseColor("#263042"), Color.parseColor("#3B4D6B")));
        LinearLayout.LayoutParams exitLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        exitLp.leftMargin = dp(12);
        exitBtn.setLayoutParams(exitLp);
        exitBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnRow.addView(exitBtn);

        right.addView(btnRow);
        row.addView(left);
        row.addView(right);
        root.addView(row);
        setContentView(root);

        startLanServer(qrImg);
    }

    private StateListDrawable focusButtonBg(int normalColor, int focusedColor) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(focusedColor);
        focused.setCornerRadius(dp(8));
        focused.setStroke(dp(2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(normalColor);
        normal.setCornerRadius(dp(8));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private LinearLayout cardBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#121822"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor("#253042"));
        box.setBackground(bg);
        box.setPadding(dp(20), dp(20), dp(20), dp(20));
        return box;
    }

    private void startLanServer(final ImageView qrImg) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                LegacyLanServer server = new LegacyLanServer(LegacySetupActivity.this, new LegacyLanServer.Listener() {
                    @Override
                    public void onSourceUrlPushed(final String url) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                urlInput.setText(url);
                                fetchAndPlay(url);
                            }
                        });
                    }

                    @Override
                    public void onPlaylistUploaded(final int channelCount) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                statusView.setText("已接收手机上传（" + channelCount + " 台），正在开播…");
                                openPlayer();
                            }
                        });
                    }
                });
                lanServer = server;
                try {
                    final String url = server.start();
                    final Bitmap bmp = LegacyQr.generate(url, 480);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            lanUrlView.setText(url);
                            if (bmp != null) qrImg.setImageBitmap(bmp);
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            lanUrlView.setText("局域网服务启动失败");
                        }
                    });
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private void fetchAndPlay(final String url) {
        if (loading) return;
        if (url.isEmpty()) {
            Toast.makeText(this, "请输入直播源地址", Toast.LENGTH_SHORT).show();
            return;
        }
        loading = true;
        playBtn.setEnabled(false);
        statusView.setText("正在加载播放列表…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    OkHttpClient client = Tls12SocketFactory.createHttpClient();
                    Request req = new Request.Builder()
                        .url(url)
                        .header("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
                        .build();
                    Response resp = client.newCall(req).execute();
                    if (!resp.isSuccessful() || resp.body() == null) {
                        throw new RuntimeException("HTTP " + resp.code());
                    }
                    String body = resp.body().string();
                    List<LegacyChannel> parsed = LegacyM3uParser.parse(body);
                    if (parsed.isEmpty()) {
                        throw new RuntimeException("未找到有效频道");
                    }
                    LegacyPrefs.writePlaylist(LegacySetupActivity.this, body);
                    LegacyPrefs.setLiveUrl(LegacySetupActivity.this, url);
                    LegacyPrefs.setLastIndex(LegacySetupActivity.this, 0);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            loading = false;
                            playBtn.setEnabled(true);
                            openPlayer();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            loading = false;
                            playBtn.setEnabled(true);
                            statusView.setText("加载失败：" + (e.getMessage() == null ? "请检查网络" : e.getMessage()));
                        }
                    });
                }
            }
        }).start();
    }

    private void openPlayer() {
        startActivity(new Intent(this, LegacyPlayerActivity.class));
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (lanServer != null) {
            lanServer.stop();
            lanServer = null;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
