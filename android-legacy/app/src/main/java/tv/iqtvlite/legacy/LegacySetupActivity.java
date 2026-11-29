package tv.iqtvlite.legacy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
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
 * Android 4.2 ~ 6.0 首次使用 / 播放源设置页面（与主线首次引导视觉风格对齐）。
 */
public final class LegacySetupActivity extends Activity {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private LegacyLanServer lanServer;
    private EditText urlInput;
    private EditText epgInput;
    private TextView lanUrlView;
    private TextView statusView;
    private Button playBtn;
    private volatile boolean loading = false;
    private boolean hasExistingPlaylist = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String existing = LegacyPrefs.readPlaylist(this);
        hasExistingPlaylist = existing != null && !LegacyM3uParser.parse(existing).isEmpty();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(LegacyUiTokens.BG_DEEP);
        root.setPadding(dp(40), dp(28), dp(40), dp(28));

        // 顶部品牌标题行（Logo + IQTV Lite + 页面标题）
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        headerLp.bottomMargin = dp(20);
        header.setLayoutParams(headerLp);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        logoLp.rightMargin = dp(14);
        logo.setLayoutParams(logoLp);
        header.addView(logo);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(hasExistingPlaylist ? "IQTV Lite · 播放源设置" : "IQTV Lite · 首次使用设置");
        title.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        TextView sub = new TextView(this);
        sub.setText("手机扫码推送直播源或上传本地 M3U / TXT，推送后自动开播");
        sub.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sub.setPadding(0, dp(2), 0, 0);
        titleCol.addView(sub);
        header.addView(titleCol);
        root.addView(header);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        // 左栏：手机扫码配源卡片
        LinearLayout left = cardBox();
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(320), LinearLayout.LayoutParams.MATCH_PARENT);
        leftLp.rightMargin = dp(20);
        left.setLayoutParams(leftLp);
        left.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView qrTitle = new TextView(this);
        qrTitle.setText("手机扫码配源");
        qrTitle.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        qrTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        qrTitle.setTypeface(Typeface.DEFAULT_BOLD);
        qrTitle.setPadding(0, 0, 0, dp(10));
        left.addView(qrTitle);

        final ImageView qrImg = new ImageView(this);
        qrImg.setLayoutParams(new LinearLayout.LayoutParams(dp(184), dp(184)));
        qrImg.setBackgroundColor(Color.WHITE);
        qrImg.setPadding(dp(8), dp(8), dp(8), dp(8));
        left.addView(qrImg);

        lanUrlView = new TextView(this);
        lanUrlView.setText("正在启动局域网服务…");
        lanUrlView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        lanUrlView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        lanUrlView.setGravity(Gravity.CENTER);
        lanUrlView.setPadding(0, dp(10), 0, dp(8));
        left.addView(lanUrlView);

        TextView qrSteps = new TextView(this);
        qrSteps.setText("1. 手机与设备连接同一 Wi-Fi\n2. 扫码输入网址或上传本地文件\n3. 推送完成后自动保存并开播");
        qrSteps.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        qrSteps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        qrSteps.setLineSpacing(dp(3), 1f);
        left.addView(qrSteps);

        // 右栏：手动 URL 配置卡片
        LinearLayout right = cardBox();
        right.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        TextView manualTitle = new TextView(this);
        manualTitle.setText("手动输入播放源");
        manualTitle.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        manualTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        manualTitle.setTypeface(Typeface.DEFAULT_BOLD);
        right.addView(manualTitle);

        TextView manualDesc = new TextView(this);
        manualDesc.setText("输入 M3U / M3U8 / TXT 播放列表地址即可开始观看");
        manualDesc.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        manualDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        manualDesc.setPadding(0, dp(4), 0, dp(14));
        right.addView(manualDesc);

        urlInput = new EditText(this);
        urlInput.setHint("http://.../playlist.m3u");
        urlInput.setSingleLine(true);
        urlInput.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        urlInput.setHintTextColor(LegacyUiTokens.TEXT_MUTED);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(LegacyUiTokens.SURFACE_INPUT);
        inputBg.setCornerRadius(dp(2));
        inputBg.setStroke(Math.max(1, dp(1)), LegacyUiTokens.DIVIDER);
        urlInput.setBackground(inputBg);
        urlInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        String savedUrl = LegacyPrefs.getLiveUrl(this);
        if (!"local://legacy".equals(savedUrl)) urlInput.setText(savedUrl);
        right.addView(urlInput);

        epgInput = new EditText(this);
        epgInput.setHint("EPG 节目单 XMLTV URL（可选，支持 M3U 自动识别）");
        epgInput.setSingleLine(true);
        epgInput.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        epgInput.setHintTextColor(LegacyUiTokens.TEXT_MUTED);
        GradientDrawable epgBg = new GradientDrawable();
        epgBg.setColor(LegacyUiTokens.SURFACE_INPUT);
        epgBg.setCornerRadius(dp(2));
        epgBg.setStroke(Math.max(1, dp(1)), LegacyUiTokens.DIVIDER);
        epgInput.setBackground(epgBg);
        epgInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams epgLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        epgLp.topMargin = dp(10);
        epgInput.setLayoutParams(epgLp);
        epgInput.setText(LegacyPrefs.getEpgUrl(this));
        right.addView(epgInput);

        statusView = new TextView(this);
        statusView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusView.setPadding(0, dp(12), 0, dp(6));
        right.addView(statusView);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        btnRowLp.topMargin = dp(14);
        btnRow.setLayoutParams(btnRowLp);

        playBtn = new Button(this);
        playBtn.setText("保存并开始播放");
        playBtn.setTextColor(Color.WHITE);
        playBtn.setTypeface(Typeface.DEFAULT_BOLD);
        playBtn.setBackground(LegacyUiTokens.focusButtonBg(this, LegacyUiTokens.ACCENT_PLAYING, Color.parseColor("#4C82FF")));
        playBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(46), 1.4f));
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetchAndPlay(urlInput.getText().toString().trim());
            }
        });
        btnRow.addView(playBtn);

        if (hasExistingPlaylist) {
            Button backBtn = new Button(this);
            backBtn.setText("返回播放");
            backBtn.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
            backBtn.setBackground(LegacyUiTokens.focusButtonBg(this, Color.parseColor("#242D3C"), Color.parseColor("#38475F")));
            LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
            backLp.leftMargin = dp(12);
            backBtn.setLayoutParams(backLp);
            backBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPlayer();
                }
            });
            btnRow.addView(backBtn);
        }

        Button exitBtn = new Button(this);
        exitBtn.setText("退出");
        exitBtn.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        exitBtn.setBackground(LegacyUiTokens.focusButtonBg(this, Color.parseColor("#202835"), Color.parseColor("#364359")));
        LinearLayout.LayoutParams exitLp = new LinearLayout.LayoutParams(0, dp(46), 0.9f);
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

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_BACK && hasExistingPlaylist) {
            openPlayer();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private LinearLayout cardBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(LegacyUiTokens.cardPanel(this));
        box.setPadding(dp(22), dp(20), dp(22), dp(20));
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
                    String manualEpg = epgInput != null ? epgInput.getText().toString().trim() : "";
                    String effectiveEpg = manualEpg.isEmpty() ? LegacyM3uParser.extractEpgUrl(body) : manualEpg;
                    if (!effectiveEpg.isEmpty()) {
                        LegacyPrefs.setEpgUrl(LegacySetupActivity.this, effectiveEpg);
                    }
                    LegacyPrefs.setLastIndex(LegacySetupActivity.this, 0);
                    LegacyPrefs.setLastTitle(LegacySetupActivity.this, parsed.get(0).title);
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
            try { lanServer.stop(); } catch (Exception ignored) {}
            lanServer = null;
        }
    }

    private int dp(float dp) {
        return LegacyUiTokens.dp(this, dp);
    }
}
