package tv.iqtvlite.legacy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Android 4.2+ (API 17+) 极简全屏直播播放器。
 * 原生 SurfaceView + MediaPlayer，支持遥控上下切台、左键选台列表、数字直达、菜单重新配源与双击退出。
 */
public final class LegacyPlayerActivity extends Activity implements SurfaceHolder.Callback {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private MediaPlayer mediaPlayer;
    private boolean surfaceReady = false;

    private List<LegacyChannel> channels = new ArrayList<LegacyChannel>();
    private int currentIndex = 0;

    private LinearLayout drawerPanel;
    private ListView channelListView;
    private TextView osdBanner;
    private TextView digitBanner;
    private TextView loadingBanner;

    private final StringBuilder digitBuffer = new StringBuilder();
    private long lastBackMs = 0L;

    private final Runnable hideOsdTask = new Runnable() {
        @Override
        public void run() {
            if (osdBanner != null) osdBanner.setVisibility(View.GONE);
        }
    };

    private final Runnable commitDigitsTask = new Runnable() {
        @Override
        public void run() {
            commitNumericJump();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String raw = LegacyPrefs.readPlaylist(this);
        channels = LegacyM3uParser.parse(raw);
        if (channels.isEmpty()) {
            startActivity(new Intent(this, LegacySetupActivity.class));
            finish();
            return;
        }
        currentIndex = Math.max(0, Math.min(LegacyPrefs.getLastIndex(this), channels.size() - 1));

        buildUi();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        FrameLayout.LayoutParams svLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        );
        root.addView(surfaceView, svLp);
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);

        // 顶部数字换台提示
        digitBanner = new TextView(this);
        digitBanner.setTextColor(Color.WHITE);
        digitBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        digitBanner.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable digitBg = new GradientDrawable();
        digitBg.setColor(Color.parseColor("#CC111722"));
        digitBg.setCornerRadius(dp(10));
        digitBanner.setBackground(digitBg);
        digitBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams digLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        digLp.topMargin = dp(24);
        digLp.rightMargin = dp(28);
        root.addView(digitBanner, digLp);

        // 加载提示
        loadingBanner = new TextView(this);
        loadingBanner.setTextColor(Color.parseColor("#D8E2F0"));
        loadingBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        loadingBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams loadLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        );
        root.addView(loadingBanner, loadLp);

        // 底部频道名 OSD 条
        osdBanner = new TextView(this);
        osdBanner.setTextColor(Color.WHITE);
        osdBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        osdBanner.setPadding(dp(24), dp(14), dp(24), dp(14));
        GradientDrawable osdBg = new GradientDrawable();
        osdBg.setColor(Color.parseColor("#CC0F1520"));
        osdBg.setCornerRadius(dp(10));
        osdBanner.setBackground(osdBg);
        osdBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams osdLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        );
        osdLp.leftMargin = dp(32);
        osdLp.rightMargin = dp(32);
        osdLp.bottomMargin = dp(28);
        root.addView(osdBanner, osdLp);

        // 左侧选台抽屉
        drawerPanel = new LinearLayout(this);
        drawerPanel.setOrientation(LinearLayout.VERTICAL);
        drawerPanel.setBackgroundColor(Color.parseColor("#E6101622"));
        drawerPanel.setPadding(dp(14), dp(18), dp(14), dp(18));
        drawerPanel.setVisibility(View.GONE);

        TextView drawerTitle = new TextView(this);
        drawerTitle.setText("频道列表 (" + channels.size() + ") · 菜单键重新配源");
        drawerTitle.setTextColor(Color.parseColor("#8FB8FF"));
        drawerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        drawerTitle.setPadding(dp(8), 0, dp(8), dp(10));
        drawerPanel.addView(drawerTitle);

        channelListView = new ListView(this);
        channelListView.setDividerHeight(dp(2));
        List<String> labels = new ArrayList<String>(channels.size());
        for (int i = 0; i < channels.size(); i++) {
            LegacyChannel ch = channels.get(i);
            labels.add((i + 1) + ". " + ch.title);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(position == currentIndex ? Color.parseColor("#6CA8FF") : Color.WHITE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                return tv;
            }
        };
        channelListView.setAdapter(adapter);
        channelListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                playChannel(position);
                closeDrawer();
            }
        });
        drawerPanel.addView(channelListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(dp(360), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START);
        root.addView(drawerPanel, drawerLp);

        setContentView(root);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        playChannel(currentIndex);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        releasePlayer();
    }

    private void playChannel(int index) {
        if (channels.isEmpty() || !surfaceReady) return;
        currentIndex = ((index % channels.size()) + channels.size()) % channels.size();
        LegacyPrefs.setLastIndex(this, currentIndex);
        final LegacyChannel ch = channels.get(currentIndex);

        showOsd((currentIndex + 1) + ". " + ch.title);
        loadingBanner.setText("正在连接 " + ch.title + "…");
        loadingBanner.setVisibility(View.VISIBLE);

        releasePlayer();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDisplay(surfaceHolder);
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("User-Agent", ch.userAgent.isEmpty() ? "VLC/3.0.20 LibVLC/3.0.20" : ch.userAgent);
            if (!ch.referer.isEmpty()) headers.put("Referer", ch.referer);
            mp.setDataSource(this, Uri.parse(ch.url), headers);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer player) {
                    loadingBanner.setVisibility(View.GONE);
                    player.start();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer player, int what, int extra) {
                    loadingBanner.setText("无法播放：" + ch.title + " (" + what + ")");
                    return true;
                }
            });
            mp.prepareAsync();
            mediaPlayer = mp;
        } catch (Exception e) {
            loadingBanner.setText("播放异常：" + ch.title);
        }
    }

    private void releasePlayer() {
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    private void showOsd(String text) {
        handler.removeCallbacks(hideOsdTask);
        osdBanner.setText(text);
        osdBanner.setVisibility(View.VISIBLE);
        handler.postDelayed(hideOsdTask, 3500L);
    }

    private void openDrawer() {
        drawerPanel.setVisibility(View.VISIBLE);
        channelListView.setSelection(currentIndex);
        channelListView.requestFocus();
    }

    private void closeDrawer() {
        drawerPanel.setVisibility(View.GONE);
    }

    private void commitNumericJump() {
        if (digitBuffer.length() == 0) return;
        int num;
        try {
            num = Integer.parseInt(digitBuffer.toString());
        } catch (NumberFormatException e) {
            num = -1;
        }
        digitBuffer.setLength(0);
        digitBanner.setVisibility(View.GONE);
        if (num >= 1 && num <= channels.size()) {
            playChannel(num - 1);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        int code = event.getKeyCode();

        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 && drawerPanel.getVisibility() != View.VISIBLE) {
            if (digitBuffer.length() < 4) {
                digitBuffer.append(code - KeyEvent.KEYCODE_0);
                digitBanner.setText(digitBuffer.toString());
                digitBanner.setVisibility(View.VISIBLE);
                handler.removeCallbacks(commitDigitsTask);
                handler.postDelayed(commitDigitsTask, 1400L);
            }
            return true;
        }

        if (code == KeyEvent.KEYCODE_MENU) {
            startActivity(new Intent(this, LegacySetupActivity.class));
            finish();
            return true;
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            if (digitBuffer.length() > 0) {
                handler.removeCallbacks(commitDigitsTask);
                digitBuffer.setLength(0);
                digitBanner.setVisibility(View.GONE);
                return true;
            }
            if (drawerPanel.getVisibility() == View.VISIBLE) {
                closeDrawer();
                return true;
            }
            long now = System.currentTimeMillis();
            if (now - lastBackMs <= 2000L) {
                finish();
            } else {
                lastBackMs = now;
                Toast.makeText(this, "再按一次退出应用", Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        if (drawerPanel.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                closeDrawer();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_CHANNEL_UP) {
            playChannel(currentIndex - 1);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            playChannel(currentIndex + 1);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_CENTER
            || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            openDrawer();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        releasePlayer();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
