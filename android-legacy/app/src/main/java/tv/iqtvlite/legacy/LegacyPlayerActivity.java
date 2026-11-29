package tv.iqtvlite.legacy;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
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
 * Android 4.2 ~ 6.0 直播播放器（结构与视觉与主线 IQTV Lite 一致，剔除老系统不支持模块）：
 * - 三栏选台抽屉：分组（★ 收藏 / 全部 / 最近观看 / 分组）+ 频道（台标 / 当前节目 / 多源）+ 节目单详情列
 * - 二级设置抽屉：通用 / 节目列表 / 节目预告 / 外观 / 播放 / 关于与更新
 * - 居中搜索弹窗（KEYCODE_SEARCH 或 节目列表 → 搜索频道）
 * - 定时休眠倒计时、开机自启、界面缩放（小/中/大）、台标缓存、XMLTV/GZIP EPG、自动检查更新
 */
public final class LegacyPlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final int OVERLAY_NONE = 0;
    private static final int OVERLAY_CHANNELS = 1;
    private static final int OVERLAY_SETTINGS = 2;
    private static final int OVERLAY_SEARCH = 3;

    private static final int PAGE_ROOT = 0;
    private static final int PAGE_GENERAL = 1;
    private static final int PAGE_PLAYLISTS = 2;
    private static final int PAGE_EPG = 3;
    private static final int PAGE_APPEARANCE = 4;
    private static final int PAGE_PLAYBACK = 5;
    private static final int PAGE_ABOUT = 6;

    private static final int UPDATE_IDLE = 0;
    private static final int UPDATE_CHECKING = 1;
    private static final int UPDATE_LATEST = 2;
    private static final int UPDATE_AVAILABLE = 3;
    private static final int UPDATE_DOWNLOADING = 4;
    private static final int UPDATE_ERROR = 5;

    private static final long EPG_AUTO_REFRESH_MS = 6L * 3600L * 1000L;
    private static final int[] SLEEP_PRESETS_MIN = new int[]{0, 15, 30, 60, 90, 120};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout rootContainer;
    private SurfaceView surfaceView;
    private SurfaceHolder surfaceHolder;
    private MediaPlayer mediaPlayer;
    private boolean surfaceReady = false;

    private LegacyLogoLoader logoLoader;
    private volatile LegacyEpgStore epgStore = LegacyEpgStore.empty();
    private volatile boolean refreshingEpg = false;

    private List<LegacyChannelGroup.Entry> allEntries = new ArrayList<LegacyChannelGroup.Entry>();
    private List<LegacyChannelGroup.Tab> groupTabs = new ArrayList<LegacyChannelGroup.Tab>();
    private Set<String> favorites;
    private int currentEntryIndex = 0;
    private int currentSourceIndex = 0;
    private int selectedTabIndex = 0;
    private int overlayState = OVERLAY_NONE;

    private int aspectMode = LegacyPrefs.ASPECT_AUTO;
    private boolean showClock = true;
    private boolean autoStartOnBoot = false;
    private int uiScale = LegacyPrefs.UI_SCALE_MEDIUM;
    private int videoWidth = 0;
    private int videoHeight = 0;
    private boolean refreshingPlaylist = false;

    private long sleepDeadlineMs = 0L;
    private int sleepPresetIndex = 0;

    private int settingsPage = PAGE_ROOT;
    private int settingsRootFocus = 0;

    private int updateState = UPDATE_IDLE;
    private LegacyUpdater.ReleaseInfo pendingUpdate = null;
    private int updateProgress = 0;

    // 浮层组件
    private TextView clockHud;
    private TextView digitBanner;
    private LinearLayout loadingBox;
    private TextView loadingText;

    private LinearLayout infoCard;
    private ImageView infoLogoView;
    private TextView infoNumberView;
    private TextView infoTitleView;
    private TextView infoGroupView;
    private TextView infoMetaView;
    private TextView infoEpgView;

    // 左侧三栏选台抽屉
    private LinearLayout channelDrawer;
    private ListView groupListView;
    private ListView channelListView;
    private LinearLayout epgColumnPane;
    private ListView epgListView;
    private GroupAdapter groupAdapter;
    private ChannelAdapter channelAdapter;
    private EpgScheduleAdapter epgAdapter;
    private List<LegacyEpgStore.Program> focusedChannelPrograms = Collections.emptyList();

    // 右侧二级设置抽屉
    private LinearLayout settingsDrawer;
    private TextView settingsTitleView;
    private ListView settingsListView;
    private TextView settingsFooterView;
    private SettingsAdapter settingsAdapter;
    private final List<SettingsRow> settingsRows = new ArrayList<SettingsRow>();

    // 居中搜索弹窗
    private FrameLayout searchModalOverlay;
    private EditText searchInput;
    private ListView searchListView;
    private SearchAdapter searchAdapter;
    private List<LegacyChannelGroup.Entry> searchResults = Collections.emptyList();

    private final StringBuilder digitBuffer = new StringBuilder();
    private long lastBackMs = 0L;

    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat epgStartFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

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
            if (sleepDeadlineMs > 0L) {
                if (System.currentTimeMillis() >= sleepDeadlineMs) {
                    sleepDeadlineMs = 0L;
                    Toast.makeText(LegacyPlayerActivity.this, "定时休眠时间到，正在退出", Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                if (overlayState == OVERLAY_SETTINGS) {
                    rebuildSettingsRows();
                }
            }
            handler.postDelayed(this, 30000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        logoLoader = new LegacyLogoLoader(this);
        aspectMode = LegacyPrefs.getAspectMode(this);
        showClock = LegacyPrefs.isShowClock(this);
        autoStartOnBoot = LegacyPrefs.isAutoStartOnBoot(this);
        uiScale = LegacyPrefs.getUiScale(this);
        if (!reloadPlaylistModel()) {
            startActivity(new Intent(this, LegacySetupActivity.class));
            finish();
            return;
        }

        buildUi();
        handler.post(clockTickTask);
        initEpgAndUpdates();
    }

    private void initEpgAndUpdates() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final LegacyEpgStore cached = LegacyEpgStore.loadCache(
                    LegacyPrefs.getEpgCacheFile(LegacyPlayerActivity.this),
                    System.currentTimeMillis()
                );
                if (cached.channelCount() > 0) {
                    epgStore = cached;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshAdapters();
                            refreshInfoCardContent();
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                        }
                    });
                }
                String epgUrl = LegacyPrefs.getEpgUrl(LegacyPlayerActivity.this);
                long age = System.currentTimeMillis() - LegacyPrefs.getEpgUpdatedMs(LegacyPlayerActivity.this);
                if (!epgUrl.isEmpty() && (cached.channelCount() == 0 || age > EPG_AUTO_REFRESH_MS)) {
                    refreshEpgFromNetwork(false);
                }
            }
        }).start();

        checkForUpdates(true);
    }

    private boolean reloadPlaylistModel() {
        String raw = LegacyPrefs.readPlaylist(this);
        List<LegacyChannel> parsed = LegacyM3uParser.parse(raw);
        if (parsed.isEmpty()) return false;
        favorites = LegacyPrefs.getFavorites(this);
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(
            parsed,
            favorites,
            LegacyPrefs.getRecentTitles(this)
        );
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
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(
            flat,
            favorites,
            LegacyPrefs.getRecentTitles(this)
        );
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
        clockHud.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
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

        // 数字换台角标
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

        // 中央缓冲提示胶囊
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

        buildInfoCard();
        buildChannelDrawer();
        buildSettingsDrawer();
        buildSearchModal();
        setContentView(rootContainer);
    }

    private void buildInfoCard() {
        infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackgroundColor(LegacyUiTokens.SURFACE_DRAWER);
        infoCard.setPadding(dp(24), dp(14), dp(24), dp(14));
        infoCard.setVisibility(View.GONE);

        LinearLayout infoTop = new LinearLayout(this);
        infoTop.setOrientation(LinearLayout.HORIZONTAL);
        infoTop.setGravity(Gravity.CENTER_VERTICAL);

        infoLogoView = new ImageView(this);
        infoLogoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams infoLogoLp = new LinearLayout.LayoutParams(dp(46), dp(32));
        infoLogoLp.rightMargin = dp(12);
        infoLogoView.setVisibility(View.GONE);
        infoTop.addView(infoLogoView, infoLogoLp);

        infoNumberView = new TextView(this);
        infoNumberView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        infoNumberView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        infoNumberView.setTypeface(Typeface.DEFAULT_BOLD);
        infoNumberView.setPadding(0, 0, dp(12), 0);
        infoTop.addView(infoNumberView);

        infoTitleView = new TextView(this);
        infoTitleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        infoTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        infoTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        infoTitleView.setSingleLine(true);
        infoTitleView.setEllipsize(TextUtils.TruncateAt.END);
        infoTop.addView(infoTitleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        infoMetaView = new TextView(this);
        infoMetaView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        infoMetaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
        infoMetaView.setPadding(dp(12), 0, 0, 0);
        infoTop.addView(infoMetaView);
        infoCard.addView(infoTop);

        infoGroupView = new TextView(this);
        infoGroupView.setTextColor(LegacyUiTokens.TEXT_MUTED);
        infoGroupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        infoGroupView.setPadding(0, dp(4), 0, 0);
        infoCard.addView(infoGroupView);

        infoEpgView = new TextView(this);
        infoEpgView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        infoEpgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
        infoEpgView.setSingleLine(true);
        infoEpgView.setEllipsize(TextUtils.TruncateAt.END);
        infoEpgView.setPadding(0, dp(5), 0, 0);
        infoEpgView.setVisibility(View.GONE);
        infoCard.addView(infoEpgView);

        FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        );
        infoLp.leftMargin = dp(28);
        infoLp.rightMargin = dp(28);
        infoLp.bottomMargin = dp(24);
        rootContainer.addView(infoCard, infoLp);
    }

    private void buildChannelDrawer() {
        channelDrawer = new LinearLayout(this);
        channelDrawer.setOrientation(LinearLayout.HORIZONTAL);
        channelDrawer.setBackgroundColor(LegacyUiTokens.SURFACE_DRAWER);
        channelDrawer.setVisibility(View.GONE);

        // 左一栏：分组
        LinearLayout groupPane = new LinearLayout(this);
        groupPane.setOrientation(LinearLayout.VERTICAL);
        groupPane.setBackgroundColor(LegacyUiTokens.SURFACE_EPG_PANE);
        groupPane.setPadding(dp(10), dp(18), dp(8), dp(18));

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
                    updateEpgColumnForPosition(0);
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
                channelListView.requestFocus();
            }
        });
        groupPane.addView(groupListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        channelDrawer.addView(groupPane, new LinearLayout.LayoutParams(dp(165), ViewGroup.LayoutParams.MATCH_PARENT));

        View divider1 = new View(this);
        divider1.setBackgroundColor(LegacyUiTokens.DIVIDER);
        channelDrawer.addView(divider1, new LinearLayout.LayoutParams(Math.max(1, dp(1)), ViewGroup.LayoutParams.MATCH_PARENT));

        // 中二栏：频道列表
        LinearLayout chPane = new LinearLayout(this);
        chPane.setOrientation(LinearLayout.VERTICAL);
        chPane.setPadding(dp(10), dp(18), dp(10), dp(18));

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
        channelListView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateEpgColumnForPosition(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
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
                        closeOverlays();
                    }
                }
            }
        });
        chPane.addView(channelListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        channelDrawer.addView(chPane, new LinearLayout.LayoutParams(dp(310), ViewGroup.LayoutParams.MATCH_PARENT));

        // 右三栏：节目单详情列（有 EPG 数据时自动展开）
        epgColumnPane = new LinearLayout(this);
        epgColumnPane.setOrientation(LinearLayout.VERTICAL);
        epgColumnPane.setBackgroundColor(LegacyUiTokens.SURFACE_EPG_PANE);
        epgColumnPane.setPadding(dp(12), dp(18), dp(12), dp(18));
        epgColumnPane.setVisibility(View.GONE);

        TextView epgHeader = new TextView(this);
        epgHeader.setText("节目单");
        epgHeader.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
        epgHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        epgHeader.setTypeface(Typeface.DEFAULT_BOLD);
        epgHeader.setPadding(dp(8), 0, dp(8), dp(10));
        epgColumnPane.addView(epgHeader);

        epgListView = createStyledListView();
        epgAdapter = new EpgScheduleAdapter();
        epgListView.setAdapter(epgAdapter);
        epgColumnPane.addView(epgListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        channelDrawer.addView(epgColumnPane, new LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.MATCH_PARENT));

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

        settingsTitleView = new TextView(this);
        settingsTitleView.setText("设置");
        settingsTitleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        settingsTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        settingsTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        settingsTitleView.setPadding(dp(8), 0, dp(8), dp(12));
        settingsDrawer.addView(settingsTitleView);

        settingsListView = createStyledListView();
        settingsAdapter = new SettingsAdapter();
        settingsListView.setAdapter(settingsAdapter);
        settingsListView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (settingsPage == PAGE_ROOT && position >= 0) {
                    settingsRootFocus = position;
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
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

        settingsFooterView = new TextView(this);
        settingsFooterView.setText(
            "IQTV Lite Legacy v" + BuildConfig.VERSION_NAME
                + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        );
        settingsFooterView.setTextColor(LegacyUiTokens.TEXT_MUTED);
        settingsFooterView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        settingsFooterView.setPadding(dp(8), dp(10), dp(8), 0);
        settingsDrawer.addView(settingsFooterView);

        rootContainer.addView(settingsDrawer, new FrameLayout.LayoutParams(
            dp(360),
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.END
        ));
    }

    private void buildSearchModal() {
        searchModalOverlay = new FrameLayout(this);
        searchModalOverlay.setBackgroundColor(Color.parseColor("#8C000000"));
        searchModalOverlay.setVisibility(View.GONE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(LegacyUiTokens.cardPanel(this));
        box.setPadding(dp(22), dp(18), dp(22), dp(18));

        TextView title = new TextView(this);
        title.setText("搜索频道");
        title.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, dp(10));
        box.addView(title);

        searchInput = new EditText(this);
        searchInput.setHint("输入台名、拼音/英文简称或台号");
        searchInput.setSingleLine(true);
        searchInput.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        searchInput.setHintTextColor(LegacyUiTokens.TEXT_MUTED);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(LegacyUiTokens.SURFACE_INPUT);
        inputBg.setCornerRadius(dp(2));
        inputBg.setStroke(Math.max(1, dp(1)), LegacyUiTokens.DIVIDER);
        searchInput.setBackground(inputBg);
        searchInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateSearchResults(s == null ? "" : s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        inputLp.bottomMargin = dp(10);
        box.addView(searchInput, inputLp);

        searchListView = createStyledListView();
        searchAdapter = new SearchAdapter();
        searchListView.setAdapter(searchAdapter);
        searchListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < searchResults.size()) {
                    LegacyChannelGroup.Entry picked = searchResults.get(position);
                    int globalIdx = allEntries.indexOf(picked);
                    if (globalIdx >= 0) {
                        playChannel(globalIdx, 0);
                        closeOverlays();
                    }
                }
            }
        });
        box.addView(searchListView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        searchModalOverlay.addView(box, new FrameLayout.LayoutParams(dp(520), dp(420), Gravity.CENTER));
        rootContainer.addView(searchModalOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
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
        if (settingsPage == PAGE_ROOT) {
            settingsTitleView.setText("设置");
            String sleepSummary = sleepDeadlineMs > 0L
                ? ("剩余 " + Math.max(1L, (sleepDeadlineMs - System.currentTimeMillis() + 59999L) / 60000L) + " 分钟")
                : "关闭";
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_GENERAL, "通用", "休眠 " + sleepSummary));

            int recentCount = LegacyPrefs.getRecentTitles(this).size();
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_PLAYLISTS, "节目列表", allEntries.size() + " 台 · 最近 " + recentCount));

            String epgSummary = epgStore.channelCount() > 0 ? (epgStore.channelCount() + " 个频道") : "未加载";
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_EPG, "节目预告", epgSummary));

            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_APPEARANCE, "外观", "缩放 " + LegacyPrefs.uiScaleLabel(uiScale)));

            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_PLAYBACK, "播放", LegacyPrefs.aspectLabel(aspectMode)));

            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_ABOUT, "关于与更新", formatUpdateStatus()));
        } else if (settingsPage == PAGE_GENERAL) {
            settingsTitleView.setText("← 通用");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_AUTO_START, "开机自启", autoStartOnBoot ? "开启" : "关闭"));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SLEEP_TIMER, "定时休眠", formatSleepStatus()));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SETUP, "播放源设置 / 扫码上传", "管理与导入"));
        } else if (settingsPage == PAGE_PLAYLISTS) {
            settingsTitleView.setText("← 节目列表");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SEARCH, "搜索频道", "全频道检索"));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_RECENT, "最近观看", LegacyPrefs.getRecentTitles(this).size() + " 条记录"));
            String liveUrl = LegacyPrefs.getLiveUrl(this);
            if (liveUrl.startsWith("http://") || liveUrl.startsWith("https://")) {
                settingsRows.add(new SettingsRow(
                    SettingsRow.ACT_REFRESH_PLAYLIST,
                    "刷新当前直播源",
                    refreshingPlaylist ? "更新中…" : allEntries.size() + " 个频道"
                ));
            }
        } else if (settingsPage == PAGE_EPG) {
            settingsTitleView.setText("← 节目预告");
            String epgUrl = LegacyPrefs.getEpgUrl(this);
            String epgStatus = refreshingEpg
                ? "更新中…"
                : (epgStore.channelCount() > 0 ? epgStore.channelCount() + " 个频道" : (epgUrl.isEmpty() ? "未配置" : "点击刷新"));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_REFRESH_EPG, "刷新节目单 (EPG)", epgStatus));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SETUP, "配置 EPG 地址", epgUrl.isEmpty() ? "去设置" : "已配置"));
        } else if (settingsPage == PAGE_APPEARANCE) {
            settingsTitleView.setText("← 外观");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_UI_SCALE, "界面缩放", LegacyPrefs.uiScaleLabel(uiScale)));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_CLOCK, "右上角时钟", showClock ? "开启" : "关闭"));
        } else if (settingsPage == PAGE_PLAYBACK) {
            settingsTitleView.setText("← 播放");
            if (entry != null && entry.sources.size() > 1) {
                settingsRows.add(new SettingsRow(
                    SettingsRow.ACT_SOURCE,
                    "切换频道线路",
                    "线路 " + (currentSourceIndex + 1) + "/" + entry.sources.size()
                ));
            }
            boolean isFav = entry != null && favorites != null && favorites.contains(entry.title);
            settingsRows.add(new SettingsRow(SettingsRow.ACT_FAVORITE, "收藏当前频道", isFav ? "已收藏 ★" : "未收藏"));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_ASPECT, "画面比例", LegacyPrefs.aspectLabel(aspectMode)));
        } else if (settingsPage == PAGE_ABOUT) {
            settingsTitleView.setText("← 关于与更新");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_UPDATE, "检查更新", formatUpdateStatus()));
            settingsRows.add(new SettingsRow(
                SettingsRow.ACT_NONE,
                "系统环境",
                "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
            ));
        }
        settingsAdapter.notifyDataSetChanged();
    }

    private String formatSleepStatus() {
        if (sleepDeadlineMs <= 0L) return "关闭";
        long mins = Math.max(1L, (sleepDeadlineMs - System.currentTimeMillis() + 59999L) / 60000L);
        return "约 " + mins + " 分钟后关闭";
    }

    private String formatUpdateStatus() {
        switch (updateState) {
            case UPDATE_CHECKING:
                return "检查中…";
            case UPDATE_LATEST:
                return "v" + BuildConfig.VERSION_NAME + " 已最新";
            case UPDATE_AVAILABLE:
                return pendingUpdate != null ? ("发现 " + pendingUpdate.tag) : "有新版本";
            case UPDATE_DOWNLOADING:
                return "下载中 " + updateProgress + "%";
            case UPDATE_ERROR:
                return "检查失败";
            default:
                return "v" + BuildConfig.VERSION_NAME;
        }
    }

    private void openSettingsSubpage(int page) {
        settingsPage = page;
        rebuildSettingsRows();
        settingsListView.setSelection(0);
        settingsListView.requestFocus();
    }

    private void backToSettingsRoot() {
        settingsPage = PAGE_ROOT;
        rebuildSettingsRows();
        int idx = Math.max(0, Math.min(settingsRootFocus, settingsRows.size() - 1));
        settingsListView.setSelection(idx);
        settingsListView.requestFocus();
    }

    private void onSettingsItemClicked(int position) {
        if (position < 0 || position >= settingsRows.size()) return;
        SettingsRow row = settingsRows.get(position);
        LegacyChannelGroup.Entry entry = currentEntry();
        switch (row.id) {
            case SettingsRow.ACT_OPEN_GENERAL:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_GENERAL);
                break;
            case SettingsRow.ACT_OPEN_PLAYLISTS:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_PLAYLISTS);
                break;
            case SettingsRow.ACT_OPEN_EPG:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_EPG);
                break;
            case SettingsRow.ACT_OPEN_APPEARANCE:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_APPEARANCE);
                break;
            case SettingsRow.ACT_OPEN_PLAYBACK:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_PLAYBACK);
                break;
            case SettingsRow.ACT_OPEN_ABOUT:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_ABOUT);
                break;
            case SettingsRow.ACT_AUTO_START:
                autoStartOnBoot = !autoStartOnBoot;
                LegacyPrefs.setAutoStartOnBoot(this, autoStartOnBoot);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_SLEEP_TIMER:
                sleepPresetIndex = (sleepPresetIndex + 1) % SLEEP_PRESETS_MIN.length;
                int mins = SLEEP_PRESETS_MIN[sleepPresetIndex];
                sleepDeadlineMs = mins > 0 ? (System.currentTimeMillis() + mins * 60000L) : 0L;
                rebuildSettingsRows();
                Toast.makeText(this, mins > 0 ? ("已设置 " + mins + " 分钟后休眠") : "定时休眠已关闭", Toast.LENGTH_SHORT).show();
                break;
            case SettingsRow.ACT_SEARCH:
                openSearchModal();
                break;
            case SettingsRow.ACT_RECENT:
                openRecentTabInDrawer();
                break;
            case SettingsRow.ACT_SOURCE:
                if (entry != null && entry.sources.size() > 1) {
                    int nextSrc = (currentSourceIndex + 1) % entry.sources.size();
                    playChannel(currentEntryIndex, nextSrc);
                    rebuildSettingsRows();
                }
                break;
            case SettingsRow.ACT_FAVORITE:
                if (entry != null) {
                    boolean nowFav = LegacyPrefs.toggleFavorite(this, entry.title);
                    rebuildModelKeepingCurrent();
                    rebuildSettingsRows();
                    refreshInfoCardContent();
                    Toast.makeText(this, nowFav ? "已收藏：" + entry.title : "已取消收藏", Toast.LENGTH_SHORT).show();
                }
                break;
            case SettingsRow.ACT_ASPECT:
                aspectMode = (aspectMode + 1) % 4;
                LegacyPrefs.setAspectMode(this, aspectMode);
                applyAspectRatio();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_UI_SCALE:
                uiScale = (uiScale + 1) % 3;
                LegacyPrefs.setUiScale(this, uiScale);
                applyUiScaleTextSizes();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_CLOCK:
                showClock = !showClock;
                LegacyPrefs.setShowClock(this, showClock);
                updateClockHud();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_REFRESH_PLAYLIST:
                refreshPlaylistFromNetwork();
                break;
            case SettingsRow.ACT_REFRESH_EPG:
                if (LegacyPrefs.getEpgUrl(this).isEmpty()) {
                    Toast.makeText(this, "请先配置 EPG 节目单地址", Toast.LENGTH_SHORT).show();
                } else {
                    refreshEpgFromNetwork(true);
                }
                break;
            case SettingsRow.ACT_SETUP:
                startActivity(new Intent(this, LegacySetupActivity.class));
                finish();
                break;
            case SettingsRow.ACT_UPDATE:
                if (updateState == UPDATE_AVAILABLE && pendingUpdate != null) {
                    downloadAndInstallUpdate(pendingUpdate);
                } else if (updateState != UPDATE_CHECKING && updateState != UPDATE_DOWNLOADING) {
                    checkForUpdates(false);
                }
                break;
        }
    }

    private void applyUiScaleTextSizes() {
        clockHud.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
        infoNumberView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        infoTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        infoMetaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
        infoGroupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        infoEpgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
        refreshAdapters();
        if (epgAdapter != null) epgAdapter.notifyDataSetChanged();
    }

    private void openRecentTabInDrawer() {
        rebuildModelKeepingCurrent();
        int recentTab = -1;
        for (int i = 0; i < groupTabs.size(); i++) {
            if (groupTabs.get(i).type == LegacyChannelGroup.TAB_RECENT) {
                recentTab = i;
                break;
            }
        }
        if (recentTab < 0) {
            Toast.makeText(this, "暂无最近观看记录", Toast.LENGTH_SHORT).show();
            return;
        }
        selectedTabIndex = recentTab;
        openChannelDrawer(false);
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
                    String extractedEpg = LegacyM3uParser.extractEpgUrl(body);
                    if (!extractedEpg.isEmpty() && LegacyPrefs.getEpgUrl(LegacyPlayerActivity.this).isEmpty()) {
                        LegacyPrefs.setEpgUrl(LegacyPlayerActivity.this, extractedEpg);
                    }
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

    private void refreshEpgFromNetwork(final boolean userTriggered) {
        final String epgUrl = LegacyPrefs.getEpgUrl(this);
        if (refreshingEpg || epgUrl.isEmpty()) return;
        refreshingEpg = true;
        if (userTriggered && overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final LegacyEpgStore fetched = LegacyEpgStore.fetchFromUrl(
                        epgUrl,
                        System.currentTimeMillis(),
                        LegacyPrefs.getEpgCacheFile(LegacyPlayerActivity.this)
                    );
                    if (fetched.channelCount() > 0) {
                        epgStore = fetched;
                        LegacyPrefs.setEpgUpdatedMs(LegacyPlayerActivity.this, System.currentTimeMillis());
                    }
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshingEpg = false;
                            refreshAdapters();
                            refreshInfoCardContent();
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                            if (userTriggered) {
                                Toast.makeText(
                                    LegacyPlayerActivity.this,
                                    fetched.channelCount() > 0
                                        ? "已加载 " + fetched.channelCount() + " 个频道节目单"
                                        : "节目单暂无近期节目",
                                    Toast.LENGTH_SHORT
                                ).show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshingEpg = false;
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                            if (userTriggered) {
                                Toast.makeText(LegacyPlayerActivity.this, "节目单刷新失败", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private void checkForUpdates(final boolean silent) {
        if (updateState == UPDATE_CHECKING || updateState == UPDATE_DOWNLOADING) return;
        updateState = UPDATE_CHECKING;
        if (!silent && overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final LegacyUpdater.ReleaseInfo info = LegacyUpdater.checkLatest(BuildConfig.VERSION_NAME);
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (info != null) {
                                pendingUpdate = info;
                                updateState = UPDATE_AVAILABLE;
                                Toast.makeText(
                                    LegacyPlayerActivity.this,
                                    "发现新版本 " + info.tag + "（菜单 → 关于与更新 可安装）",
                                    Toast.LENGTH_LONG
                                ).show();
                            } else {
                                updateState = UPDATE_LATEST;
                                if (!silent) {
                                    Toast.makeText(LegacyPlayerActivity.this, "当前已是最新版本", Toast.LENGTH_SHORT).show();
                                }
                            }
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            updateState = UPDATE_ERROR;
                            if (!silent) {
                                Toast.makeText(LegacyPlayerActivity.this, "检查更新失败", Toast.LENGTH_SHORT).show();
                            }
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                        }
                    });
                }
            }
        }).start();
    }

    private void downloadAndInstallUpdate(final LegacyUpdater.ReleaseInfo info) {
        updateState = UPDATE_DOWNLOADING;
        updateProgress = 0;
        if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File apk = LegacyUpdater.downloadApk(
                        LegacyPlayerActivity.this,
                        info.downloadUrl,
                        new LegacyUpdater.DownloadCallback() {
                            @Override
                            public void onProgress(final int percent) {
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        updateProgress = percent;
                                        if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                                    }
                                });
                            }
                        }
                    );
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            updateState = UPDATE_AVAILABLE;
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                            try {
                                startActivity(LegacyUpdater.buildInstallIntent(LegacyPlayerActivity.this, apk));
                            } catch (Exception e) {
                                Toast.makeText(LegacyPlayerActivity.this, "无法调起安装器", Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            updateState = UPDATE_ERROR;
                            if (overlayState == OVERLAY_SETTINGS) rebuildSettingsRows();
                            Toast.makeText(LegacyPlayerActivity.this, "下载更新失败", Toast.LENGTH_SHORT).show();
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
        LegacyPrefs.recordRecentTitle(this, entry.title);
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
        logoLoader.load(infoLogoView, entry.logo);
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

        LegacyEpgStore.NowNext nn = epgStore.lookup(entry.tvgId, entry.tvgName, entry.title, System.currentTimeMillis());
        if (nn != null && (nn.current != null || nn.next != null)) {
            StringBuilder epgText = new StringBuilder();
            if (nn.current != null) {
                epgText.append("正在播放：")
                    .append(LegacyEpgStore.formatTimeRange(nn.current))
                    .append(' ')
                    .append(nn.current.title);
            }
            if (nn.next != null) {
                if (epgText.length() > 0) epgText.append("   ·   ");
                epgText.append("接下来：").append(nn.next.title);
            }
            infoEpgView.setText(epgText.toString());
            infoEpgView.setVisibility(View.VISIBLE);
        } else {
            infoEpgView.setVisibility(View.GONE);
        }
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

    private void updateEpgColumnForPosition(int chPos) {
        List<LegacyChannelGroup.Entry> list = currentTabEntries();
        if (chPos < 0 || chPos >= list.size()) {
            focusedChannelPrograms = Collections.emptyList();
            epgColumnPane.setVisibility(View.GONE);
            epgAdapter.notifyDataSetChanged();
            return;
        }
        LegacyChannelGroup.Entry entry = list.get(chPos);
        List<LegacyEpgStore.Program> progs = epgStore.programsFor(entry.tvgId, entry.tvgName, entry.title);
        focusedChannelPrograms = progs;
        if (progs.isEmpty()) {
            epgColumnPane.setVisibility(View.GONE);
        } else {
            epgColumnPane.setVisibility(View.VISIBLE);
            epgAdapter.notifyDataSetChanged();
            long now = System.currentTimeMillis();
            int curPos = 0;
            for (int i = 0; i < progs.size(); i++) {
                LegacyEpgStore.Program p = progs.get(i);
                if (p.startMs <= now && p.stopMs > now) {
                    curPos = i;
                    break;
                }
            }
            epgListView.setSelection(curPos);
        }
    }

    private void refreshAdapters() {
        if (groupAdapter != null) groupAdapter.notifyDataSetChanged();
        if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
    }

    private void openChannelDrawer(boolean autoLocateCurrent) {
        closeOverlays();
        rebuildModelKeepingCurrent();
        overlayState = OVERLAY_CHANNELS;
        int chPos = 0;
        LegacyChannelGroup.Entry current = currentEntry();
        if (autoLocateCurrent && current != null && !groupTabs.isEmpty()) {
            int tabPos = Math.max(0, Math.min(selectedTabIndex, groupTabs.size() - 1));
            chPos = groupTabs.get(tabPos).entries.indexOf(current);
            if (chPos < 0) {
                for (int i = 0; i < groupTabs.size(); i++) {
                    if (groupTabs.get(i).type == LegacyChannelGroup.TAB_RECENT) continue;
                    int idx = groupTabs.get(i).entries.indexOf(current);
                    if (idx >= 0) {
                        selectedTabIndex = i;
                        chPos = idx;
                        break;
                    }
                }
            }
        }
        refreshAdapters();
        groupListView.setSelection(selectedTabIndex);
        channelListView.setSelection(Math.max(0, chPos));
        updateEpgColumnForPosition(Math.max(0, chPos));
        channelDrawer.setVisibility(View.VISIBLE);
        channelListView.requestFocus();
    }

    private void openSettingsDrawer() {
        closeOverlays();
        overlayState = OVERLAY_SETTINGS;
        settingsPage = PAGE_ROOT;
        rebuildSettingsRows();
        settingsDrawer.setVisibility(View.VISIBLE);
        settingsListView.setSelection(Math.max(0, Math.min(settingsRootFocus, settingsRows.size() - 1)));
        settingsListView.requestFocus();
    }

    private void openSearchModal() {
        closeOverlays();
        overlayState = OVERLAY_SEARCH;
        searchInput.setText("");
        updateSearchResults("");
        searchModalOverlay.setVisibility(View.VISIBLE);
        searchInput.requestFocus();
    }

    private void updateSearchResults(String query) {
        searchResults = LegacyChannelGroup.search(allEntries, query);
        searchAdapter.notifyDataSetChanged();
    }

    private void closeOverlays() {
        overlayState = OVERLAY_NONE;
        if (channelDrawer != null) channelDrawer.setVisibility(View.GONE);
        if (settingsDrawer != null) settingsDrawer.setVisibility(View.GONE);
        if (searchModalOverlay != null) {
            searchModalOverlay.setVisibility(View.GONE);
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && searchInput != null) {
                imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            }
        }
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

        if (code == KeyEvent.KEYCODE_SEARCH && overlayState == OVERLAY_NONE) {
            openSearchModal();
            return true;
        }

        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 && overlayState == OVERLAY_NONE) {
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
            if (overlayState == OVERLAY_SETTINGS) {
                closeOverlays();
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
            if (overlayState == OVERLAY_SETTINGS) {
                if (settingsPage != PAGE_ROOT) {
                    backToSettingsRoot();
                } else {
                    closeOverlays();
                }
                return true;
            }
            if (overlayState != OVERLAY_NONE) {
                closeOverlays();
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

        if (overlayState == OVERLAY_SEARCH) {
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && searchInput.hasFocus() && !searchResults.isEmpty()) {
                searchListView.requestFocus();
                searchListView.setSelection(0);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP && searchListView.hasFocus() && searchListView.getSelectedItemPosition() == 0) {
                searchInput.requestFocus();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (overlayState == OVERLAY_CHANNELS) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (epgColumnPane.getVisibility() == View.VISIBLE && epgListView.hasFocus()) {
                    channelListView.requestFocus();
                    return true;
                }
                if (channelListView.hasFocus()) {
                    groupListView.requestFocus();
                    groupListView.setSelection(selectedTabIndex);
                    return true;
                }
            } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (groupListView.hasFocus()) {
                    channelListView.requestFocus();
                    return true;
                }
                if (channelListView.hasFocus() && epgColumnPane.getVisibility() == View.VISIBLE) {
                    epgListView.requestFocus();
                    return true;
                }
                closeOverlays();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (overlayState == OVERLAY_SETTINGS) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (settingsPage != PAGE_ROOT) {
                    backToSettingsRoot();
                } else {
                    closeOverlays();
                }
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
            openChannelDrawer(true);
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
        if (logoLoader != null) logoLoader.shutdown();
    }

    private int dp(float dp) {
        return LegacyUiTokens.dp(this, dp);
    }

    private float sp(float baseSp) {
        return baseSp * LegacyPrefs.uiScaleMultiplier(uiScale);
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
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
            }
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
            LegacyChannelGroup.Tab tab = groupTabs.get(position);
            tv.setText(tab.title);
            boolean activeTab = position == selectedTabIndex;
            tv.setTextColor(activeTab ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_PRIMARY);
            tv.setTypeface(activeTab ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setBackgroundColor(activeTab && !groupListView.hasFocus() ? LegacyUiTokens.SURFACE_ELEVATED : Color.TRANSPARENT);
            return tv;
        }
    }

    // ── 适配器：频道列（台标 + 频道名 + 当前 EPG + 多线路角标）────────────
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
            ImageView logoView;
            TextView titleView;
            TextView epgView;
            TextView badgeView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof Object[]) {
                row = (LinearLayout) convertView;
                Object[] holder = (Object[]) row.getTag();
                numView = (TextView) holder[0];
                logoView = (ImageView) holder[1];
                titleView = (TextView) holder[2];
                epgView = (TextView) holder[3];
                badgeView = (TextView) holder[4];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));

                numView = new TextView(LegacyPlayerActivity.this);
                numView.setPadding(0, 0, dp(8), 0);
                row.addView(numView);

                logoView = new ImageView(LegacyPlayerActivity.this);
                logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(30), dp(22));
                logoLp.rightMargin = dp(8);
                row.addView(logoView, logoLp);

                LinearLayout col = new LinearLayout(LegacyPlayerActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(titleView);

                epgView = new TextView(LegacyPlayerActivity.this);
                epgView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
                epgView.setSingleLine(true);
                epgView.setEllipsize(TextUtils.TruncateAt.END);
                epgView.setVisibility(View.GONE);
                col.addView(epgView);

                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                badgeView = new TextView(LegacyPlayerActivity.this);
                badgeView.setPadding(dp(8), 0, 0, 0);
                row.addView(badgeView);

                row.setTag(new Object[]{numView, logoView, titleView, epgView, badgeView});
            }

            LegacyChannelGroup.Entry entry = currentTabEntries().get(position);
            boolean playing = currentEntry() == entry;
            boolean fav = favorites != null && favorites.contains(entry.title);

            numView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
            epgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));

            numView.setText(String.format(Locale.US, "%03d", entry.number));
            numView.setTextColor(playing ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_MUTED);

            logoLoader.load(logoView, entry.logo);

            titleView.setText(fav ? "★ " + entry.title : entry.title);
            titleView.setTextColor(playing ? LegacyUiTokens.ACCENT_PLAYING : LegacyUiTokens.TEXT_PRIMARY);
            titleView.setTypeface(playing ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

            LegacyEpgStore.NowNext nn = epgStore.lookup(entry.tvgId, entry.tvgName, entry.title, System.currentTimeMillis());
            if (nn != null && nn.current != null) {
                epgView.setText(nn.current.title);
                epgView.setVisibility(View.VISIBLE);
            } else {
                epgView.setVisibility(View.GONE);
            }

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

    // ── 适配器：右三栏 EPG 节目单列 ───────────────────────────────────────
    private final class EpgScheduleAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return focusedChannelPrograms.size();
        }

        @Override
        public Object getItem(int position) {
            return focusedChannelPrograms.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView timeView;
            TextView titleView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                row = (LinearLayout) convertView;
                TextView[] holder = (TextView[]) row.getTag();
                timeView = holder[0];
                titleView = holder[1];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(8), dp(8), dp(8), dp(8));

                timeView = new TextView(LegacyPlayerActivity.this);
                row.addView(timeView);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView);

                row.setTag(new TextView[]{timeView, titleView});
            }
            LegacyEpgStore.Program p = focusedChannelPrograms.get(position);
            long now = System.currentTimeMillis();
            boolean live = p.startMs <= now && p.stopMs > now;
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
            timeView.setText(epgStartFormat.format(new Date(p.startMs)));
            timeView.setTextColor(live ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_MUTED);
            titleView.setText(live ? ("● " + p.title) : p.title);
            titleView.setTextColor(live ? LegacyUiTokens.ACCENT_PLAYING : LegacyUiTokens.TEXT_PRIMARY);
            titleView.setTypeface(live ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            return row;
        }
    }

    // ── 适配器：搜索弹窗列表 ─────────────────────────────────────────────
    private final class SearchAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return searchResults.size();
        }

        @Override
        public Object getItem(int position) {
            return searchResults.get(position);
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
            TextView groupView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                row = (LinearLayout) convertView;
                TextView[] holder = (TextView[]) row.getTag();
                numView = holder[0];
                titleView = holder[1];
                groupView = holder[2];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(10), dp(10), dp(10));

                numView = new TextView(LegacyPlayerActivity.this);
                numView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                numView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
                numView.setPadding(0, 0, dp(10), 0);
                row.addView(numView);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                groupView = new TextView(LegacyPlayerActivity.this);
                groupView.setTextColor(LegacyUiTokens.TEXT_MUTED);
                groupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12f));
                groupView.setPadding(dp(8), 0, 0, 0);
                row.addView(groupView);

                row.setTag(new TextView[]{numView, titleView, groupView});
            }
            LegacyChannelGroup.Entry e = searchResults.get(position);
            numView.setText(String.format(Locale.US, "%03d", e.number));
            titleView.setText(e.title);
            groupView.setText(e.group);
            return row;
        }
    }

    // ── 适配器：右侧二级设置列表 ──────────────────────────────────────────
    private static final class SettingsRow {
        static final int ACT_NONE = 0;
        static final int ACT_OPEN_GENERAL = 1;
        static final int ACT_OPEN_PLAYLISTS = 2;
        static final int ACT_OPEN_EPG = 3;
        static final int ACT_OPEN_APPEARANCE = 4;
        static final int ACT_OPEN_PLAYBACK = 5;
        static final int ACT_OPEN_ABOUT = 6;

        static final int ACT_AUTO_START = 10;
        static final int ACT_SLEEP_TIMER = 11;
        static final int ACT_SETUP = 12;
        static final int ACT_SEARCH = 13;
        static final int ACT_RECENT = 14;
        static final int ACT_REFRESH_PLAYLIST = 15;
        static final int ACT_REFRESH_EPG = 16;
        static final int ACT_UI_SCALE = 17;
        static final int ACT_CLOCK = 18;
        static final int ACT_SOURCE = 19;
        static final int ACT_FAVORITE = 20;
        static final int ACT_ASPECT = 21;
        static final int ACT_UPDATE = 22;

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
                row.setPadding(dp(12), dp(12), dp(12), dp(12));

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
                row.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                valueView = new TextView(LegacyPlayerActivity.this);
                valueView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                row.addView(valueView);

                row.setTag(new TextView[]{titleView, valueView});
            }
            SettingsRow item = settingsRows.get(position);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
            valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
            titleView.setText(item.title);
            valueView.setText(item.value);
            return row;
        }
    }
}
