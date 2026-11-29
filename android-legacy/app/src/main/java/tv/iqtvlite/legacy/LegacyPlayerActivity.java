package tv.iqtvlite.legacy;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Android 4.2 ~ 6.0 直播播放器（与主线 UI 风格统一，保留硬件支持的核心功能）：
 * - 顶部时钟 HUD、底部频道信息卡（台号/台名/分组/分辨率/多线路/收藏标记）、中间加载指示
 * - 左侧两栏选台抽屉（左分组含收藏/全部，右频道含多线路标记）
 * - 右侧设置抽屉（切换线路 / 收藏 / 画面比例 / 右上角时钟 / 刷新直播源 / 配源扫码 / 关于）
 * - 支持多线路出错自动回退、上下切台、数字直达、双击返回退出
 */
public final class LegacyPlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final int DRAWER_NONE = 0;
    private static final int DRAWER_CHANNELS = 1;
    private static final int DRAWER_SETTINGS = 2;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout rootContainer;
    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private MediaPlayer mediaPlayer;
    private boolean surfaceReady = false;

    private List<LegacyChannelGroup.Entry> allEntries = new ArrayList<LegacyChannelGroup.Entry>();
    private List<LegacyChannelGroup.Tab> groupTabs = new ArrayList<LegacyChannelGroup.Tab>();
    private Set<String> favorites;
    private int currentEntryIndex = 0;
    private int currentSourceIndex = 0;
    private int selectedTabIndex = 0;
    private int drawerState = DRAWER_NONE;

    private int aspectMode = LegacyPrefs.ASPECT_AUTO;
    private boolean showClock = true;
    private int videoWidth = 0;
    private int videoHeight = 0;
    private boolean refreshingPlaylist = false;

    // 浮层组件
    private TextView clockHud;
    private TextView digitBanner;
    private LinearLayout loadingBox;
    private TextView loadingText;

    private LinearLayout infoCard;
    private TextView infoNumberView;
    private TextView infoTitleView;
    private TextView infoGroupView;
    private TextView infoMetaView;

    private LinearLayout channelDrawer;
    private ListView groupListView;
    private ListView channelListView;
    private GroupAdapter groupAdapter;
    private ChannelAdapter channelAdapter;

    private LinearLayout settingsDrawer;
    private ListView settingsListView;
    private SettingsAdapter settingsAdapter;
    private final List<SettingsRow> settingsRows = new ArrayList<SettingsRow>();

    private final StringBuilder digitBuffer = new StringBuilder();
    private long lastBackMs = 0L;

    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private final Runnable hideInfoTask = new Runnable() {
        @Override
        public void run() {
            if (infoCard != null) infoCard.setVisibility(View.GONE);
        }
    };

    private final Runnable commitDigitsTask = new Runnable() {
        @Override
        public void run() {
            commitNumericJump();
        }
    };

    private final Runnable clockTickTask = new Runnable() {
        @Override
        public void run() {
            updateClockHud();
            handler.postDelayed(this, 30000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        aspectMode = LegacyPrefs.getAspectMode(this);
        showClock = LegacyPrefs.isShowClock(this);
        if (!reloadPlaylistModel()) {
            startActivity(new Intent(this, LegacySetupActivity.class));
            finish();
            return;
        }

        buildUi();
        handler.post(clockTickTask);
    }

    private boolean reloadPlaylistModel() {
        String raw = LegacyPrefs.readPlaylist(this);
        List<LegacyChannel> parsed = LegacyM3uParser.parse(raw);
        if (parsed.isEmpty()) return false;
        favorites = LegacyPrefs.getFavorites(this);
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(parsed, favorites);
        allEntries = new ArrayList<LegacyChannelGroup.Entry>(model.allEntries);
        groupTabs = new ArrayList<LegacyChannelGroup.Tab>(model.tabs);
        if (allEntries.isEmpty()) return false;

        int byTitle = LegacyChannelGroup.findEntryIndexByTitle(allEntries, LegacyPrefs.getLastTitle(this));
        if (byTitle >= 0) {
            currentEntryIndex = byTitle;
        } else {
            currentEntryIndex = Math.max(0, Math.min(LegacyPrefs.getLastIndex(this), allEntries.size() - 1));
        }
        currentSourceIndex = 0;
        if (selectedTabIndex >= groupTabs.size()) selectedTabIndex = 0;
        return true;
    }

    private void rebuildModelKeepingCurrent() {
        String currentTitle = currentEntry() != null ? currentEntry().title : LegacyPrefs.getLastTitle(this);
        favorites = LegacyPrefs.getFavorites(this);
        List<LegacyChannel> flat = new ArrayList<LegacyChannel>();
        for (LegacyChannelGroup.Entry e : allEntries) {
            flat.addAll(e.sources);
        }
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(flat, favorites);
        allEntries = new ArrayList<LegacyChannelGroup.Entry>(model.allEntries);
        groupTabs = new ArrayList<LegacyChannelGroup.Tab>(model.tabs);
        int idx = LegacyChannelGroup.findEntryIndexByTitle(allEntries, currentTitle);
        if (idx >= 0) currentEntryIndex = idx;
        if (selectedTabIndex >= groupTabs.size()) selectedTabIndex = 0;
        refreshAdapters();
    }

    private void buildUi() {
        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        rootContainer.addView(surfaceView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ));
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);

        // 右上角极简时钟 HUD
        clockHud = new TextView(this);
        clockHud.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        clockHud.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        clockHud.setTypeface(Typeface.DEFAULT_BOLD);
        clockHud.setPadding(dp(12), dp(6), dp(12), dp(6));
        clockHud.setBackground(LegacyUiTokens.pillPanel(this, LegacyUiTokens.SURFACE_DRAWER, 2));
        FrameLayout.LayoutParams clockLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        clockLp.topMargin = dp(20);
        clockLp.rightMargin = dp(24);
        rootContainer.addView(clockHud, clockLp);
        updateClockHud();

        // 数字换台角标（居中右侧上方）
        digitBanner = new TextView(this);
        digitBanner.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        digitBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        digitBanner.setTypeface(Typeface.DEFAULT_BOLD);
        digitBanner.setPadding(dp(20), dp(10), dp(20), dp(10));
        digitBanner.setBackground(LegacyUiTokens.pillPanel(this, LegacyUiTokens.SURFACE_SETTINGS, 2));
        digitBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams digLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        digLp.topMargin = dp(64);
        digLp.rightMargin = dp(24);
        rootContainer.addView(digitBanner, digLp);

        // 中央缓冲/错误提示胶囊
        loadingBox = new LinearLayout(this);
        loadingBox.setOrientation(LinearLayout.HORIZONTAL);
        loadingBox.setGravity(Gravity.CENTER_VERTICAL);
        loadingBox.setPadding(dp(18), dp(12), dp(18), dp(12));
        loadingBox.setBackground(LegacyUiTokens.pillPanel(this, LegacyUiTokens.SURFACE_DRAWER, 2));
        loadingBox.setVisibility(View.GONE);

        ProgressBar pb = new ProgressBar(this);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        pbLp.rightMargin = dp(10);
        loadingBox.addView(pb, pbLp);

        loadingText = new TextView(this);
        loadingText.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        loadingText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        loadingBox.addView(loadingText);

        rootContainer.addView(loadingBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ));

        // 底部信息卡（与主线 ChannelInfoBanner 同一视觉结构）
        infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackgroundColor(LegacyUiTokens.SURFACE_DRAWER);
        infoCard.setPadding(dp(24), dp(14), dp(24), dp(14));
        infoCard.setVisibility(View.GONE);

        LinearLayout infoTop = new LinearLayout(this);
        infoTop.setOrientation(LinearLayout.HORIZONTAL);
        infoTop.setGravity(Gravity.CENTER_VERTICAL);

        infoNumberView = new TextView(this);
        infoNumberView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        infoNumberView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        infoNumberView.setTypeface(Typeface.DEFAULT_BOLD);
        infoNumberView.setPadding(0, 0, dp(12), 0);
        infoTop.addView(infoNumberView);

        infoTitleView = new TextView(this);
        infoTitleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        infoTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        infoTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        infoTitleView.setSingleLine(true);
        infoTitleView.setEllipsize(TextUtils.TruncateAt.END);
        infoTop.addView(infoTitleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        infoMetaView = new TextView(this);
        infoMetaView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        infoMetaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        infoMetaView.setPadding(dp(12), 0, 0, 0);
        infoTop.addView(infoMetaView);
        infoCard.addView(infoTop);

        infoGroupView = new TextView(this);
        infoGroupView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        infoGroupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        infoGroupView.setPadding(0, dp(4), 0, 0);
        infoCard.addView(infoGroupView);

        FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        );
        infoLp.leftMargin = dp(28);
        infoLp.rightMargin = dp(28);
        infoLp.bottomMargin = dp(24);
        rootContainer.addView(infoCard, infoLp);

        buildChannelDrawer();
        buildSettingsDrawer();
        setContentView(rootContainer);
    }

    private void buildChannelDrawer() {
        channelDrawer = new LinearLayout(this);
        channelDrawer.setOrientation(LinearLayout.HORIZONTAL);
        channelDrawer.setBackgroundColor(LegacyUiTokens.SURFACE_DRAWER);
        channelDrawer.setVisibility(View.GONE);

        // 左列：分组
        LinearLayout groupPane = new LinearLayout(this);
        groupPane.setOrientation(LinearLayout.VERTICAL);
        groupPane.setBackgroundColor(LegacyUiTokens.SURFACE_EPG_PANE);
        groupPane.setPadding(dp(12), dp(18), dp(8), dp(18));

        TextView grpHeader = new TextView(this);
        grpHeader.setText("分组");
        grpHeader.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        grpHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        grpHeader.setTypeface(Typeface.DEFAULT_BOLD);
        grpHeader.setPadding(dp(10), 0, dp(10), dp(10));
        groupPane.addView(grpHeader);

        groupListView = createStyledListView();
        groupAdapter = new GroupAdapter();
        groupListView.setAdapter(groupAdapter);
        groupListView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                groupAdapter.notifyDataSetChanged();
            }
        });
        groupListView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < groupTabs.size() && selectedTabIndex != position) {
                    selectedTabIndex = position;
                    groupAdapter.notifyDataSetChanged();
                    channelAdapter.notifyDataSetChanged();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        groupListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                selectedTabIndex = position;
                groupAdapter.notifyDataSetChanged();
                channelAdapter.notifyDataSetChanged();
                focusChannelList();
            }
        });
        groupPane.addView(groupListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        channelDrawer.addView(groupPane, new LinearLayout.LayoutParams(dp(180), ViewGroup.LayoutParams.MATCH_PARENT));

        // 细分割线
        View divider = new View(this);
        divider.setBackgroundColor(LegacyUiTokens.DIVIDER);
        channelDrawer.addView(divider, new LinearLayout.LayoutParams(Math.max(1, dp(1)), ViewGroup.LayoutParams.MATCH_PARENT));

        // 右列：频道列表
        LinearLayout chPane = new LinearLayout(this);
        chPane.setOrientation(LinearLayout.VERTICAL);
        chPane.setPadding(dp(10), dp(18), dp(12), dp(18));

        TextView chHeader = new TextView(this);
        chHeader.setText("频道");
        chHeader.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        chHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        chHeader.setTypeface(Typeface.DEFAULT_BOLD);
        chHeader.setPadding(dp(10), 0, dp(10), dp(10));
        chPane.addView(chHeader);

        channelListView = createStyledListView();
        channelAdapter = new ChannelAdapter();
        channelListView.setAdapter(channelAdapter);
        channelListView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                channelAdapter.notifyDataSetChanged();
            }
        });
        channelListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                List<LegacyChannelGroup.Entry> tabEntries = currentTabEntries();
                if (position >= 0 && position < tabEntries.size()) {
                    LegacyChannelGroup.Entry picked = tabEntries.get(position);
                    int globalIdx = allEntries.indexOf(picked);
                    if (globalIdx >= 0) {
                        playChannel(globalIdx, 0);
                        closeDrawers();
                    }
                }
            }
        });
        chPane.addView(channelListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        channelDrawer.addView(chPane, new LinearLayout.LayoutParams(dp(330), ViewGroup.LayoutParams.MATCH_PARENT));

        rootContainer.addView(channelDrawer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.START
        ));
    }

    private void buildSettingsDrawer() {
        settingsDrawer = new LinearLayout(this);
        settingsDrawer.setOrientation(LinearLayout.VERTICAL);
        settingsDrawer.setBackgroundColor(LegacyUiTokens.SURFACE_SETTINGS);
        settingsDrawer.setPadding(dp(20), dp(22), dp(20), dp(18));
        settingsDrawer.setVisibility(View.GONE);

        TextView header = new TextView(this);
        header.setText("设置");
        header.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setPadding(dp(8), 0, dp(8), dp(12));
        settingsDrawer.addView(header);

        settingsListView = createStyledListView();
        settingsAdapter = new SettingsAdapter();
        settingsListView.setAdapter(settingsAdapter);
        settingsListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                onSettingsItemClicked(position);
            }
        });
        settingsDrawer.addView(settingsListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        TextView aboutFooter = new TextView(this);
        aboutFooter.setText(
            "IQTV Lite Legacy v" + BuildConfig.VERSION_NAME
                + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        );
        aboutFooter.setTextColor(LegacyUiTokens.TEXT_MUTED);
        aboutFooter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        aboutFooter.setPadding(dp(8), dp(10), dp(8), 0);
        settingsDrawer.addView(aboutFooter);

        rootContainer.addView(settingsDrawer, new FrameLayout.LayoutParams(
            dp(360),
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.END
        ));
    }

    private ListView createStyledListView() {
        ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(2));
        lv.setSelector(LegacyUiTokens.focusRowBg());
        lv.setDrawSelectorOnTop(false);
        lv.setCacheColorHint(Color.TRANSPARENT);
        lv.setVerticalScrollBarEnabled(false);
        return lv;
    }

    private void rebuildSettingsRows() {
        settingsRows.clear();
        LegacyChannelGroup.Entry entry = currentEntry();
        if (entry != null && entry.sources.size() > 1) {
            settingsRows.add(new SettingsRow(
                SettingsRow.ID_SOURCE,
                "切换频道线路",
                "线路 " + (currentSourceIndex + 1) + "/" + entry.sources.size()
            ));
        }
        boolean isFav = entry != null && favorites != null && favorites.contains(entry.title);
        settingsRows.add(new SettingsRow(
            SettingsRow.ID_FAVORITE,
            "收藏当前频道",
            isFav ? "已收藏 ★" : "未收藏"
        ));
        settingsRows.add(new SettingsRow(
            SettingsRow.ID_ASPECT,
            "画面比例",
            LegacyPrefs.aspectLabel(aspectMode)
        ));
        settingsRows.add(new SettingsRow(
            SettingsRow.ID_CLOCK,
            "右上角时钟",
            showClock ? "开启" : "关闭"
        ));
        String liveUrl = LegacyPrefs.getLiveUrl(this);
        if (liveUrl.startsWith("http://") || liveUrl.startsWith("https://")) {
            settingsRows.add(new SettingsRow(
                SettingsRow.ID_REFRESH,
                "刷新当前直播源",
                refreshingPlaylist ? "更新中…" : allEntries.size() + " 个频道"
            ));
        }
        settingsRows.add(new SettingsRow(
            SettingsRow.ID_SETUP,
            "播放源设置 / 扫码上传",
            "管理与导入"
        ));
        settingsAdapter.notifyDataSetChanged();
    }

    private void onSettingsItemClicked(int position) {
        if (position < 0 || position >= settingsRows.size()) return;
        SettingsRow row = settingsRows.get(position);
        LegacyChannelGroup.Entry entry = currentEntry();
        switch (row.id) {
            case SettingsRow.ID_SOURCE:
                if (entry != null && entry.sources.size() > 1) {
                    int nextSrc = (currentSourceIndex + 1) % entry.sources.size();
                    playChannel(currentEntryIndex, nextSrc);
                    rebuildSettingsRows();
                }
                break;
            case SettingsRow.ID_FAVORITE:
                if (entry != null) {
                    boolean nowFav = LegacyPrefs.toggleFavorite(this, entry.title);
                    rebuildModelKeepingCurrent();
                    rebuildSettingsRows();
                    refreshInfoCardContent();
                    Toast.makeText(this, nowFav ? "已收藏：" + entry.title : "已取消收藏", Toast.LENGTH_SHORT).show();
                }
                break;
            case SettingsRow.ID_ASPECT:
                aspectMode = (aspectMode + 1) % 4;
                LegacyPrefs.setAspectMode(this, aspectMode);
                applyAspectRatio();
                rebuildSettingsRows();
                break;
            case SettingsRow.ID_CLOCK:
                showClock = !showClock;
                LegacyPrefs.setShowClock(this, showClock);
                updateClockHud();
                rebuildSettingsRows();
                break;
            case SettingsRow.ID_REFRESH:
                refreshPlaylistFromNetwork();
                break;
            case SettingsRow.ID_SETUP:
                startActivity(new Intent(this, LegacySetupActivity.class));
                finish();
                break;
        }
    }

    private void refreshPlaylistFromNetwork() {
        final String url = LegacyPrefs.getLiveUrl(this);
        if (refreshingPlaylist || url.isEmpty()) return;
        refreshingPlaylist = true;
        rebuildSettingsRows();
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
                    final String body = resp.body().string();
                    final List<LegacyChannel> parsed = LegacyM3uParser.parse(body);
                    if (parsed.isEmpty()) {
                        throw new RuntimeException("未解析到频道");
                    }
                    LegacyPrefs.writePlaylist(LegacyPlayerActivity.this, body);
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshingPlaylist = false;
                            reloadPlaylistModel();
                            refreshAdapters();
                            rebuildSettingsRows();
                            Toast.makeText(LegacyPlayerActivity.this, "已刷新 " + allEntries.size() + " 个频道", Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshingPlaylist = false;
                            rebuildSettingsRows();
                            Toast.makeText(LegacyPlayerActivity.this, "刷新失败", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        playChannel(currentEntryIndex, currentSourceIndex);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        releasePlayer();
    }

    private LegacyChannelGroup.Entry currentEntry() {
        if (allEntries.isEmpty() || currentEntryIndex < 0 || currentEntryIndex >= allEntries.size()) return null;
        return allEntries.get(currentEntryIndex);
    }

    private void playChannel(int entryIndex, final int sourceIndex) {
        if (allEntries.isEmpty() || !surfaceReady) return;
        currentEntryIndex = ((entryIndex % allEntries.size()) + allEntries.size()) % allEntries.size();
        final LegacyChannelGroup.Entry entry = allEntries.get(currentEntryIndex);
        currentSourceIndex = ((sourceIndex % entry.sources.size()) + entry.sources.size()) % entry.sources.size();
        final LegacyChannel ch = entry.sourceAt(currentSourceIndex);

        LegacyPrefs.setLastIndex(this, currentEntryIndex);
        LegacyPrefs.setLastTitle(this, entry.title);
        videoWidth = 0;
        videoHeight = 0;
        refreshAdapters();
        showInfoCard();
        loadingText.setText("正在连接 " + entry.title + "…");
        loadingBox.setVisibility(View.VISIBLE);

        releasePlayer();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setDisplay(surfaceHolder);
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("User-Agent", ch.userAgent.isEmpty() ? "VLC/3.0.20 LibVLC/3.0.20" : ch.userAgent);
            if (!ch.referer.isEmpty()) headers.put("Referer", ch.referer);
            mp.setDataSource(this, Uri.parse(ch.url), headers);
            mp.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer player, int width, int height) {
                    videoWidth = width;
                    videoHeight = height;
                    applyAspectRatio();
                    refreshInfoCardContent();
                }
            });
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer player) {
                    loadingBox.setVisibility(View.GONE);
                    player.start();
                    applyAspectRatio();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer player, int what, int extra) {
                    int nextSrc = currentSourceIndex + 1;
                    if (nextSrc < entry.sources.size()) {
                        loadingText.setText("主线路不可用，切换线路 " + (nextSrc + 1) + "…");
                        playChannel(currentEntryIndex, nextSrc);
                        return true;
                    }
                    loadingText.setText("无法播放：" + entry.title);
                    return true;
                }
            });
            mp.prepareAsync();
            mediaPlayer = mp;
        } catch (Exception e) {
            loadingText.setText("播放异常：" + entry.title);
        }
    }

    private void applyAspectRatio() {
        if (rootContainer == null || surfaceView == null) return;
        int cw = rootContainer.getWidth();
        int ch = rootContainer.getHeight();
        if (cw <= 0 || ch <= 0) {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            cw = dm.widthPixels;
            ch = dm.heightPixels;
        }
        if (cw <= 0 || ch <= 0) return;

        FrameLayout.LayoutParams lp;
        if (aspectMode == LegacyPrefs.ASPECT_FILL) {
            lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            );
        } else {
            float targetRatio;
            if (aspectMode == LegacyPrefs.ASPECT_16_9) {
                targetRatio = 16f / 9f;
            } else if (aspectMode == LegacyPrefs.ASPECT_4_3) {
                targetRatio = 4f / 3f;
            } else {
                targetRatio = (videoWidth > 0 && videoHeight > 0) ? ((float) videoWidth / videoHeight) : (16f / 9f);
            }
            float screenRatio = (float) cw / ch;
            int outW = cw;
            int outH = ch;
            if (screenRatio > targetRatio) {
                outW = Math.round(ch * targetRatio);
            } else {
                outH = Math.round(cw / targetRatio);
            }
            lp = new FrameLayout.LayoutParams(outW, outH, Gravity.CENTER);
        }
        surfaceView.setLayoutParams(lp);
    }

    private void releasePlayer() {
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    private void updateClockHud() {
        if (clockHud == null) return;
        if (!showClock) {
            clockHud.setVisibility(View.GONE);
            return;
        }
        clockHud.setText(clockFormat.format(new Date()));
        clockHud.setVisibility(View.VISIBLE);
    }

    private void refreshInfoCardContent() {
        LegacyChannelGroup.Entry entry = currentEntry();
        if (entry == null || infoCard == null) return;
        String numStr = String.format(Locale.US, "%03d", entry.number);
        infoNumberView.setText(numStr);
        boolean isFav = favorites != null && favorites.contains(entry.title);
        infoTitleView.setText(isFav ? "★ " + entry.title : entry.title);
        infoGroupView.setText(entry.group);

        StringBuilder meta = new StringBuilder();
        if (videoWidth > 0 && videoHeight > 0) {
            meta.append(videoWidth).append("x").append(videoHeight);
        }
        if (entry.sources.size() > 1) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append("线路 ").append(currentSourceIndex + 1).append("/").append(entry.sources.size());
        }
        infoMetaView.setText(meta.toString());
    }

    private void showInfoCard() {
        handler.removeCallbacks(hideInfoTask);
        refreshInfoCardContent();
        infoCard.setVisibility(View.VISIBLE);
        handler.postDelayed(hideInfoTask, 4000L);
    }

    private List<LegacyChannelGroup.Entry> currentTabEntries() {
        if (groupTabs.isEmpty()) return allEntries;
        int safe = Math.max(0, Math.min(selectedTabIndex, groupTabs.size() - 1));
        return groupTabs.get(safe).entries;
    }

    private void refreshAdapters() {
        if (groupAdapter != null) groupAdapter.notifyDataSetChanged();
        if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
    }

    private void openChannelDrawer() {
        closeDrawers();
        drawerState = DRAWER_CHANNELS;
        // 优先定位到包含当前频道的分组（若收藏未选中则默认「全部频道」）
        LegacyChannelGroup.Entry current = currentEntry();
        if (current != null && !groupTabs.isEmpty()) {
            int tabPos = Math.max(0, Math.min(selectedTabIndex, groupTabs.size() - 1));
            int chPos = groupTabs.get(tabPos).entries.indexOf(current);
            if (chPos < 0) {
                for (int i = 0; i < groupTabs.size(); i++) {
                    int idx = groupTabs.get(i).entries.indexOf(current);
                    if (idx >= 0) {
                        selectedTabIndex = i;
                        chPos = idx;
                        break;
                    }
                }
            }
            refreshAdapters();
            groupListView.setSelection(selectedTabIndex);
            channelListView.setSelection(Math.max(0, chPos));
        }
        channelDrawer.setVisibility(View.VISIBLE);
        focusChannelList();
    }

    private void focusChannelList() {
        channelListView.requestFocus();
    }

    private void openSettingsDrawer() {
        closeDrawers();
        drawerState = DRAWER_SETTINGS;
        rebuildSettingsRows();
        settingsDrawer.setVisibility(View.VISIBLE);
        settingsListView.setSelection(0);
        settingsListView.requestFocus();
    }

    private void closeDrawers() {
        drawerState = DRAWER_NONE;
        if (channelDrawer != null) channelDrawer.setVisibility(View.GONE);
        if (settingsDrawer != null) settingsDrawer.setVisibility(View.GONE);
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
        if (num >= 1 && num <= allEntries.size()) {
            playChannel(num - 1, 0);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        int code = event.getKeyCode();

        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 && drawerState == DRAWER_NONE) {
            if (digitBuffer.length() < 4) {
                digitBuffer.append(code - KeyEvent.KEYCODE_0);
                digitBanner.setText(digitBuffer.toString());
                digitBanner.setVisibility(View.VISIBLE);
                handler.removeCallbacks(commitDigitsTask);
                handler.postDelayed(commitDigitsTask, 1400L);
            }
            return true;
        }

        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS) {
            if (drawerState == DRAWER_SETTINGS) {
                closeDrawers();
            } else {
                openSettingsDrawer();
            }
            return true;
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            if (digitBuffer.length() > 0) {
                handler.removeCallbacks(commitDigitsTask);
                digitBuffer.setLength(0);
                digitBanner.setVisibility(View.GONE);
                return true;
            }
            if (drawerState != DRAWER_NONE) {
                closeDrawers();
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

        if (drawerState == DRAWER_CHANNELS) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (channelListView.hasFocus()) {
                    groupListView.requestFocus();
                    groupListView.setSelection(selectedTabIndex);
                    return true;
                }
            } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (groupListView.hasFocus()) {
                    focusChannelList();
                    return true;
                }
                closeDrawers();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (drawerState == DRAWER_SETTINGS) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                closeDrawers();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_CHANNEL_UP) {
            playChannel(currentEntryIndex - 1, 0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            playChannel(currentEntryIndex + 1, 0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            openChannelDrawer();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            openSettingsDrawer();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (infoCard.getVisibility() == View.VISIBLE) {
                infoCard.setVisibility(View.GONE);
                handler.removeCallbacks(hideInfoTask);
            } else {
                showInfoCard();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
    }

    private int dp(float dp) {
        return LegacyUiTokens.dp(this, dp);
    }

    // ── 适配器：分组列 ────────────────────────────────────────────────────
    private final class GroupAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return groupTabs.size();
        }

        @Override
        public Object getItem(int position) {
            return groupTabs.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView tv = convertView instanceof TextView ? (TextView) convertView : new TextView(LegacyPlayerActivity.this);
            if (convertView == null) {
                tv.setPadding(dp(12), dp(10), dp(12), dp(10));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
            }
            LegacyChannelGroup.Tab tab = groupTabs.get(position);
            tv.setText(tab.title);
            boolean activeTab = position == selectedTabIndex;
            tv.setTextColor(activeTab ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_PRIMARY);
            tv.setTypeface(activeTab ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setBackgroundColor(activeTab && !groupListView.hasFocus() ? LegacyUiTokens.SURFACE_ELEVATED : Color.TRANSPARENT);
            return tv;
        }
    }

    // ── 适配器：频道列 ────────────────────────────────────────────────────
    private final class ChannelAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return currentTabEntries().size();
        }

        @Override
        public Object getItem(int position) {
            return currentTabEntries().get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView numView;
            TextView titleView;
            TextView badgeView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                row = (LinearLayout) convertView;
                TextView[] holder = (TextView[]) row.getTag();
                numView = holder[0];
                titleView = holder[1];
                badgeView = holder[2];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));

                numView = new TextView(LegacyPlayerActivity.this);
                numView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                numView.setPadding(0, 0, dp(10), 0);
                row.addView(numView);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                badgeView = new TextView(LegacyPlayerActivity.this);
                badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                badgeView.setPadding(dp(8), 0, 0, 0);
                row.addView(badgeView);

                row.setTag(new TextView[]{numView, titleView, badgeView});
            }

            LegacyChannelGroup.Entry entry = currentTabEntries().get(position);
            boolean playing = currentEntry() == entry;
            boolean fav = favorites != null && favorites.contains(entry.title);

            numView.setText(String.format(Locale.US, "%03d", entry.number));
            numView.setTextColor(playing ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_MUTED);

            titleView.setText(fav ? "★ " + entry.title : entry.title);
            titleView.setTextColor(playing ? LegacyUiTokens.ACCENT_PLAYING : LegacyUiTokens.TEXT_PRIMARY);
            titleView.setTypeface(playing ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

            if (entry.sources.size() > 1) {
                badgeView.setText(entry.sources.size() + " 源");
                badgeView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
                badgeView.setVisibility(View.VISIBLE);
            } else {
                badgeView.setVisibility(View.GONE);
            }
            return row;
        }
    }

    // ── 适配器：右侧设置列表 ──────────────────────────────────────────────
    private static final class SettingsRow {
        static final int ID_SOURCE = 1;
        static final int ID_FAVORITE = 2;
        static final int ID_ASPECT = 3;
        static final int ID_CLOCK = 4;
        static final int ID_REFRESH = 5;
        static final int ID_SETUP = 6;

        final int id;
        final String title;
        final String value;

        SettingsRow(int id, String title, String value) {
            this.id = id;
            this.title = title;
            this.value = value;
        }
    }

    private final class SettingsAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return settingsRows.size();
        }

        @Override
        public Object getItem(int position) {
            return settingsRows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return settingsRows.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView titleView;
            TextView valueView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                row = (LinearLayout) convertView;
                TextView[] holder = (TextView[]) row.getTag();
                titleView = holder[0];
                valueView = holder[1];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(13), dp(12), dp(13));

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                titleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
                row.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                valueView = new TextView(LegacyPlayerActivity.this);
                valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                valueView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                row.addView(valueView);

                row.setTag(new TextView[]{titleView, valueView});
            }
            SettingsRow item = settingsRows.get(position);
            titleView.setText(item.title);
            valueView.setText(item.value);
            return row;
        }
    }
}
