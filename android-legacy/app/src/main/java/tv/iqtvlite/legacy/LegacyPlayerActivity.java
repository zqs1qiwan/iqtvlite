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
 * Android 4.2 ~ 6.0 直播播放器（UI/UX 1:1 对齐主线 IQTV Lite）：
 * - 右上角无边框时钟 HUD（带投影，与 PlayerTimeHud 一致）
 * - 底部贴边全宽信息卡（固定尺寸台标 + 台号台名 + 分组/分辨率/线路胶囊 + EPG 双栏当前/下一档与 3dp 实时进度条）
 * - 渐进式左抽屉（默认「频道 + 节目单」，在频道列按左展开「分组」并自动收起节目单，按右回到「频道 + 节目单」）
 * - 右侧六大类二级设置抽屉 + 搜索弹窗 + 定时休眠 + 开机自启 + 界面缩放 + 自更新
 */
public final class LegacyPlayerActivity extends Activity implements SurfaceHolder.Callback {
    private static final int OVERLAY_NONE = 0;
    private static final int OVERLAY_CHANNELS = 1;
    private static final int OVERLAY_SETTINGS = 2;
    private static final int OVERLAY_SEARCH = 3;
    private static final int OVERLAY_RECENT = 4;

    private static final int COL_GROUPS = 0;
    private static final int COL_CHANNELS = 1;
    private static final int COL_PROGRAMS = 2;

    private static final int PAGE_ROOT = 0;
    private static final int PAGE_GENERAL = 1;
    private static final int PAGE_PLAYLISTS = 2;
    private static final int PAGE_EPG = 3;
    private static final int PAGE_APPEARANCE = 4;
    private static final int PAGE_PLAYBACK = 5;
    private static final int PAGE_REMOTE = 6;
    private static final int PAGE_ABOUT = 7;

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
    private int hoveredChannelPos = 0;
    private int overlayState = OVERLAY_NONE;
    private int activeColumn = COL_CHANNELS;

    private int aspectMode = LegacyPrefs.ASPECT_AUTO;
    private boolean showClock = true;
    private boolean autoStartOnBoot = false;
    private boolean resumeLastChannel = true;
    private boolean doubleBackExit = true;
    private boolean showInfoOnZap = true;
    private int infoTimeoutSec = 7;
    private boolean showFavoritesGroup = true;
    private boolean showAllGroup = true;
    private boolean autoCheckUpdate = true;
    private int epgOffsetHours = 0;
    private int remoteUpDown = LegacyPrefs.REMOTE_UPDOWN_ZAP;
    private int remoteOk = LegacyPrefs.REMOTE_OK_INFO;
    private int remoteDigits = LegacyPrefs.REMOTE_DIGITS_DIRECT;
    private boolean remoteChannelKeysEnabled = true;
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
    private LinearLayout digitOsdBox;
    private TextView digitBanner;
    private LinearLayout digitMatchList;
    private List<LegacyChannelGroup.Entry> digitMatches = Collections.emptyList();
    private int digitSelectedMatch = 0;
    private LinearLayout loadingBox;
    private ProgressBar loadingSpinner;
    private TextView loadingText;

    // 底部贴边信息卡（1:1 对齐主线 ChannelInfoBanner）
    private LinearLayout infoCard;
    private TextView infoMonogramView;
    private ImageView infoLogoView;
    private TextView infoTitleView;
    private TextView infoGroupView;
    private LinearLayout infoBadgesRow;
    private TextView infoCurProgramView;
    private TextView infoCurTimeView;
    private FrameLayout infoProgressTrack;
    private View infoProgressFill;
    private LinearLayout infoNextCol;
    private TextView infoNextLabelView;
    private TextView infoNextProgramView;

    // 左侧渐进式选台抽屉（对齐 NativeChannelDrawerView）
    private LinearLayout channelDrawer;
    private LinearLayout groupsPane;
    private LinearLayout channelsPane;
    private LinearLayout programsPane;
    private TextView groupsHeaderTitle;
    private TextView channelsHeaderTitle;
    private TextView channelsHeaderCount;
    private TextView programsChannelTitleView;
    private TextView programsSubtitleView;
    private TextView programsEmptyView;
    private ListView groupListView;
    private ListView channelListView;
    private ListView epgListView;
    private GroupAdapter groupAdapter;
    private ChannelAdapter channelAdapter;
    private EpgScheduleAdapter epgAdapter;
    private List<LegacyEpgStore.Program> focusedChannelPrograms = Collections.emptyList();

    // 右侧七大类二级设置抽屉
    private LinearLayout settingsDrawer;
    private TextView settingsTitleView;
    private LinearLayout settingsAboutHeader;
    private TextView settingsAboutVersionView;
    private ListView settingsListView;
    private LinearLayout settingsBottomHint;
    private TextView settingsFooterView;
    private SettingsAdapter settingsAdapter;
    private final List<SettingsRow> settingsRows = new ArrayList<SettingsRow>();

    // 居中双栏电视搜索弹窗（对齐主线 ChannelSearchDialog）
    private FrameLayout searchModalOverlay;
    private EditText searchInput;
    private TextView searchHeaderView;
    private View firstSearchKeyView;
    private ListView searchListView;
    private SearchAdapter searchAdapter;
    private List<LegacyChannelGroup.Entry> searchResults = Collections.emptyList();

    // 居中最近观看弹窗（对齐主线 RecentChannelsDialog）
    private FrameLayout recentModalOverlay;
    private ListView recentListView;
    private TextView recentEmptyView;
    private View recentClearBtn;
    private RecentAdapter recentAdapter;
    private List<LegacyChannelGroup.Entry> recentModalItems = Collections.emptyList();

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

    private final Runnable hideLoadingTask = new Runnable() {
        @Override
        public void run() {
            if (loadingBox != null && loadingSpinner != null && loadingSpinner.getVisibility() == View.VISIBLE) {
                loadingBox.setVisibility(View.GONE);
            }
        }
    };

    private final Runnable digitTimeoutTask = new Runnable() {
        @Override
        public void run() {
            if (remoteDigits == LegacyPrefs.REMOTE_DIGITS_DIRECT) {
                commitNumericJump();
            } else {
                clearDigitOsd();
            }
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
        loadPreferencesFromDisk();
        if (!reloadPlaylistModel()) {
            startActivity(new Intent(this, LegacySetupActivity.class));
            finish();
            return;
        }

        buildUi();
        handler.post(clockTickTask);
        initEpgAndUpdates();
    }

    private void loadPreferencesFromDisk() {
        aspectMode = LegacyPrefs.getAspectMode(this);
        showClock = LegacyPrefs.isShowClock(this);
        autoStartOnBoot = LegacyPrefs.isAutoStartOnBoot(this);
        resumeLastChannel = LegacyPrefs.isResumeLastChannel(this);
        doubleBackExit = LegacyPrefs.isDoubleBackExit(this);
        showInfoOnZap = LegacyPrefs.isShowInfoOnZap(this);
        infoTimeoutSec = LegacyPrefs.getInfoTimeoutSec(this);
        showFavoritesGroup = LegacyPrefs.isShowFavoritesGroup(this);
        showAllGroup = LegacyPrefs.isShowAllGroup(this);
        autoCheckUpdate = LegacyPrefs.isAutoCheckUpdate(this);
        epgOffsetHours = LegacyPrefs.getEpgOffsetHours(this);
        remoteUpDown = LegacyPrefs.getRemoteUpDown(this);
        remoteOk = LegacyPrefs.getRemoteOk(this);
        remoteDigits = LegacyPrefs.getRemoteDigits(this);
        remoteChannelKeysEnabled = LegacyPrefs.isRemoteChannelKeysEnabled(this);
        uiScale = LegacyPrefs.getUiScale(this);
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
                            if (overlayState == OVERLAY_CHANNELS) {
                                updateProgramsForPosition(hoveredChannelPos);
                            } else if (overlayState == OVERLAY_SETTINGS) {
                                rebuildSettingsRows();
                            }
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

        if (autoCheckUpdate) {
            checkForUpdates(true);
        }
    }

    private boolean reloadPlaylistModel() {
        String raw = LegacyPrefs.readPlaylist(this);
        List<LegacyChannel> parsed = LegacyM3uParser.parse(raw);
        if (parsed.isEmpty()) return false;
        favorites = LegacyPrefs.getFavorites(this);
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(
            parsed,
            favorites,
            LegacyPrefs.getRecentTitles(this),
            showFavoritesGroup,
            showAllGroup
        );
        allEntries = new ArrayList<LegacyChannelGroup.Entry>(model.allEntries);
        groupTabs = new ArrayList<LegacyChannelGroup.Tab>(model.tabs);
        if (allEntries.isEmpty()) return false;

        if (resumeLastChannel) {
            int byTitle = LegacyChannelGroup.findEntryIndexByTitle(allEntries, LegacyPrefs.getLastTitle(this));
            if (byTitle >= 0) {
                currentEntryIndex = byTitle;
            } else {
                currentEntryIndex = Math.max(0, Math.min(LegacyPrefs.getLastIndex(this), allEntries.size() - 1));
            }
        } else {
            currentEntryIndex = 0;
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
            LegacyPrefs.getRecentTitles(this),
            showFavoritesGroup,
            showAllGroup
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
        rootContainer.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(
                View v, int l, int t, int r, int b, int ol, int ot, int or, int ob
            ) {
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                    applyAspectRatio();
                }
            }
        });

        surfaceView = new SurfaceView(this);
        rootContainer.addView(surfaceView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER
        ));
        surfaceHolder = surfaceView.getHolder();
        surfaceHolder.addCallback(this);

        // 右上角无边框极简时钟 HUD（对齐主线 PlayerTimeHud）
        clockHud = new TextView(this);
        clockHud.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        clockHud.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        clockHud.setTypeface(Typeface.DEFAULT_BOLD);
        clockHud.setShadowLayer(8f, 0f, 0f, Color.parseColor("#B8000000"));
        FrameLayout.LayoutParams clockLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        clockLp.topMargin = dp(20);
        clockLp.rightMargin = dp(28);
        rootContainer.addView(clockHud, clockLp);
        updateClockHud();

        // 数字换台浮层（对齐主线 DigitOsdPolicy：右上角数字 + 实时匹配频道列表）
        digitOsdBox = new LinearLayout(this);
        digitOsdBox.setOrientation(LinearLayout.VERTICAL);
        digitOsdBox.setBackground(LegacyUiTokens.roundedCard(
            this,
            LegacyUiTokens.SURFACE_SETTINGS,
            Color.parseColor("#26FFFFFF"),
            6
        ));
        digitOsdBox.setPadding(dp(16), dp(10), dp(16), dp(10));
        digitOsdBox.setVisibility(View.GONE);

        digitBanner = new TextView(this);
        digitBanner.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        digitBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        digitBanner.setTypeface(Typeface.DEFAULT_BOLD);
        digitBanner.setGravity(Gravity.END);
        digitOsdBox.addView(digitBanner);

        digitMatchList = new LinearLayout(this);
        digitMatchList.setOrientation(LinearLayout.VERTICAL);
        digitMatchList.setPadding(0, dp(4), 0, 0);
        digitOsdBox.addView(digitMatchList);

        FrameLayout.LayoutParams digLp = new FrameLayout.LayoutParams(
            dp(260),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        digLp.topMargin = dp(56);
        digLp.rightMargin = dp(28);
        rootContainer.addView(digitOsdBox, digLp);

        // 切台加载提示（对齐主线 ChannelSwitchOverlay：浅蓝细转圈 + 带阴影文字，出错时显示底框）
        loadingBox = new LinearLayout(this);
        loadingBox.setOrientation(LinearLayout.HORIZONTAL);
        loadingBox.setGravity(Gravity.CENTER_VERTICAL);
        loadingBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        loadingBox.setVisibility(View.GONE);

        loadingSpinner = new ProgressBar(this);
        if (Build.VERSION.SDK_INT >= 21) {
            loadingSpinner.setIndeterminateTintList(
                android.content.res.ColorStateList.valueOf(LegacyUiTokens.BRAND_LITE_BLUE)
            );
        }
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        pbLp.rightMargin = dp(8);
        loadingBox.addView(loadingSpinner, pbLp);

        loadingText = new TextView(this);
        loadingText.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        loadingText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        loadingText.setShadowLayer(6f, 0f, 0f, Color.parseColor("#C0000000"));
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
        buildRecentModal();
        setContentView(rootContainer);
    }

    /** 底部贴边全宽信息卡（1:1 复刻主线 ChannelInfoBanner 布局）。 */
    private void buildInfoCard() {
        infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackgroundColor(LegacyUiTokens.SURFACE_BANNER_ZAP);
        infoCard.setPadding(dp(28), dp(14), dp(28), dp(16));
        infoCard.setVisibility(View.GONE);

        // 第一行：统一大小台标槽 + 台号台名 + 分组 + 紧凑信息胶囊
        LinearLayout infoTop = new LinearLayout(this);
        infoTop.setOrientation(LinearLayout.HORIZONTAL);
        infoTop.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout infoLogoSlot = new FrameLayout(this);
        LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(dp(58), dp(36));
        slotLp.rightMargin = dp(14);
        infoLogoSlot.setLayoutParams(slotLp);

        infoMonogramView = new TextView(this);
        infoMonogramView.setGravity(Gravity.CENTER);
        infoMonogramView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        infoMonogramView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        infoMonogramView.setTypeface(Typeface.DEFAULT_BOLD);
        infoMonogramView.setBackground(LegacyUiTokens.pillPanel(this, LegacyUiTokens.SURFACE_INPUT, 3));
        infoLogoSlot.addView(infoMonogramView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        infoLogoView = new ImageView(this);
        infoLogoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        infoLogoSlot.addView(infoLogoView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        infoTop.addView(infoLogoSlot);

        infoTitleView = new TextView(this);
        infoTitleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        infoTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(21));
        infoTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        infoTitleView.setSingleLine(true);
        infoTitleView.setEllipsize(TextUtils.TruncateAt.END);
        infoTop.addView(infoTitleView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        infoGroupView = new TextView(this);
        infoGroupView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        infoGroupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        infoGroupView.setPadding(dp(10), 0, 0, 0);
        infoGroupView.setSingleLine(true);
        infoTop.addView(infoGroupView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        infoBadgesRow = new LinearLayout(this);
        infoBadgesRow.setOrientation(LinearLayout.HORIZONTAL);
        infoBadgesRow.setGravity(Gravity.CENTER_VERTICAL);
        infoTop.addView(infoBadgesRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        infoCard.addView(infoTop);

        // 第二行：56% 当前节目与 3dp 进度条 | 1dp 竖分割线 | 44% 接下来节目
        LinearLayout epgSplit = new LinearLayout(this);
        epgSplit.setOrientation(LinearLayout.HORIZONTAL);
        epgSplit.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        splitLp.topMargin = dp(8);
        epgSplit.setLayoutParams(splitLp);

        LinearLayout curCol = new LinearLayout(this);
        curCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout curTopRow = new LinearLayout(this);
        curTopRow.setOrientation(LinearLayout.HORIZONTAL);
        curTopRow.setGravity(Gravity.CENTER_VERTICAL);

        infoCurProgramView = new TextView(this);
        infoCurProgramView.setTextColor(Color.parseColor("#E4EAF4"));
        infoCurProgramView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16));
        infoCurProgramView.setSingleLine(true);
        infoCurProgramView.setEllipsize(TextUtils.TruncateAt.END);
        curTopRow.addView(infoCurProgramView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        infoCurTimeView = new TextView(this);
        infoCurTimeView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        infoCurTimeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        infoCurTimeView.setPadding(dp(12), 0, 0, 0);
        curTopRow.addView(infoCurTimeView);
        curCol.addView(curTopRow);

        infoProgressTrack = new FrameLayout(this);
        infoProgressTrack.setBackgroundColor(LegacyUiTokens.TRACK_BG);
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
        trackLp.topMargin = dp(6);
        infoProgressTrack.setLayoutParams(trackLp);
        infoProgressFill = new View(this);
        infoProgressFill.setBackgroundColor(LegacyUiTokens.ACCENT_PLAYING);
        infoProgressTrack.addView(infoProgressFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        curCol.addView(infoProgressTrack);

        epgSplit.addView(curCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.56f));

        infoNextCol = new LinearLayout(this);
        infoNextCol.setOrientation(LinearLayout.HORIZONTAL);
        infoNextCol.setGravity(Gravity.CENTER_VERTICAL);

        View vDiv = new View(this);
        vDiv.setBackgroundColor(Color.parseColor("#1FFFFFFF"));
        LinearLayout.LayoutParams vDivLp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(26));
        vDivLp.leftMargin = dp(14);
        vDivLp.rightMargin = dp(14);
        infoNextCol.addView(vDiv, vDivLp);

        LinearLayout nextTexts = new LinearLayout(this);
        nextTexts.setOrientation(LinearLayout.VERTICAL);

        infoNextLabelView = new TextView(this);
        infoNextLabelView.setTextColor(LegacyUiTokens.TEXT_MUTED);
        infoNextLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        nextTexts.addView(infoNextLabelView);

        infoNextProgramView = new TextView(this);
        infoNextProgramView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        infoNextProgramView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        infoNextProgramView.setSingleLine(true);
        infoNextProgramView.setEllipsize(TextUtils.TruncateAt.END);
        nextTexts.addView(infoNextProgramView);

        infoNextCol.addView(nextTexts, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        epgSplit.addView(infoNextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f));

        infoCard.addView(epgSplit);

        rootContainer.addView(infoCard, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ));
    }

    /** 左侧渐进式选台抽屉（1:1 对齐 NativeChannelDrawerView 展开/收起逻辑）。 */
    private void buildChannelDrawer() {
        channelDrawer = new LinearLayout(this);
        channelDrawer.setOrientation(LinearLayout.HORIZONTAL);
        channelDrawer.setVisibility(View.GONE);

        // 1. 分组列（默认隐藏；频道列按左时展开并同时收起节目单列）
        groupsPane = new LinearLayout(this);
        groupsPane.setOrientation(LinearLayout.VERTICAL);
        groupsPane.setBackgroundColor(LegacyUiTokens.SURFACE_DRAWER);
        groupsPane.setVisibility(View.GONE);

        LinearLayout grpHeader = new LinearLayout(this);
        grpHeader.setOrientation(LinearLayout.HORIZONTAL);
        grpHeader.setGravity(Gravity.CENTER_VERTICAL);
        grpHeader.setPadding(dp(14), dp(10), dp(12), dp(6));
        groupsHeaderTitle = new TextView(this);
        groupsHeaderTitle.setText("分组");
        groupsHeaderTitle.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        groupsHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
        groupsHeaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        grpHeader.addView(groupsHeaderTitle);
        groupsPane.addView(grpHeader, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        groupListView = createStyledListView(true);
        groupAdapter = new GroupAdapter();
        groupListView.setAdapter(groupAdapter);
        groupListView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < groupTabs.size() && selectedTabIndex != position) {
                    selectedTabIndex = position;
                    hoveredChannelPos = 0;
                    groupAdapter.notifyDataSetChanged();
                    channelAdapter.notifyDataSetChanged();
                    updateChannelsHeader();
                    updateProgramsForPosition(0);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        groupListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                selectedTabIndex = position;
                hoveredChannelPos = 0;
                collapseGroupsShowPrograms();
            }
        });
        groupsPane.addView(groupListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));
        channelDrawer.addView(groupsPane, new LinearLayout.LayoutParams(dp(158), ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. 频道列（278dp，紧靠屏幕左侧或分组列右侧）
        channelsPane = new LinearLayout(this);
        channelsPane.setOrientation(LinearLayout.VERTICAL);
        channelsPane.setBackgroundColor(LegacyUiTokens.SURFACE_DRAWER);

        LinearLayout chHeader = new LinearLayout(this);
        chHeader.setOrientation(LinearLayout.HORIZONTAL);
        chHeader.setGravity(Gravity.CENTER_VERTICAL);
        chHeader.setPadding(dp(14), dp(10), dp(12), dp(6));

        channelsHeaderTitle = new TextView(this);
        channelsHeaderTitle.setText("全部频道");
        channelsHeaderTitle.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        channelsHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
        channelsHeaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        channelsHeaderTitle.setSingleLine(true);
        channelsHeaderTitle.setEllipsize(TextUtils.TruncateAt.END);
        chHeader.addView(channelsHeaderTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        channelsHeaderCount = new TextView(this);
        channelsHeaderCount.setTextColor(LegacyUiTokens.TEXT_MUTED);
        channelsHeaderCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        chHeader.addView(channelsHeaderCount);
        channelsPane.addView(chHeader, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        channelListView = createStyledListView(true);
        channelAdapter = new ChannelAdapter();
        channelListView.setAdapter(channelAdapter);
        channelListView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                hoveredChannelPos = position;
                updateChannelsHeader();
                updateProgramsForPosition(position);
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
        channelsPane.addView(channelListView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));
        channelDrawer.addView(channelsPane, new LinearLayout.LayoutParams(dp(278), ViewGroup.LayoutParams.MATCH_PARENT));

        // 3. 节目单列（220dp 半透深黑，随频道列默认显示，按左开分组时收起）
        programsPane = new LinearLayout(this);
        programsPane.setOrientation(LinearLayout.VERTICAL);
        programsPane.setBackgroundColor(LegacyUiTokens.SURFACE_EPG_PANE);

        LinearLayout progHeader = new LinearLayout(this);
        progHeader.setOrientation(LinearLayout.VERTICAL);
        progHeader.setGravity(Gravity.CENTER_VERTICAL);
        progHeader.setPadding(dp(12), dp(10), dp(12), dp(6));

        programsChannelTitleView = new TextView(this);
        programsChannelTitleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        programsChannelTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
        programsChannelTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        programsChannelTitleView.setSingleLine(true);
        programsChannelTitleView.setEllipsize(TextUtils.TruncateAt.END);
        progHeader.addView(programsChannelTitleView);

        programsSubtitleView = new TextView(this);
        programsSubtitleView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        programsSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        programsSubtitleView.setPadding(0, dp(2), 0, 0);
        progHeader.addView(programsSubtitleView);
        programsPane.addView(progHeader, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        FrameLayout progBox = new FrameLayout(this);
        epgListView = createStyledListView(true);
        epgAdapter = new EpgScheduleAdapter();
        epgListView.setAdapter(epgAdapter);
        progBox.addView(epgListView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        programsEmptyView = new TextView(this);
        programsEmptyView.setText("暂无节目单");
        programsEmptyView.setTextColor(LegacyUiTokens.TEXT_MUTED);
        programsEmptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
        programsEmptyView.setGravity(Gravity.CENTER);
        programsEmptyView.setVisibility(View.GONE);
        progBox.addView(programsEmptyView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        programsPane.addView(progBox, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));
        channelDrawer.addView(programsPane, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.MATCH_PARENT));

        rootContainer.addView(channelDrawer, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.START
        ));
        applyDrawerColumnWidths();
    }

    private void buildSettingsDrawer() {
        settingsDrawer = new LinearLayout(this);
        settingsDrawer.setOrientation(LinearLayout.VERTICAL);
        settingsDrawer.setBackgroundColor(LegacyUiTokens.SURFACE_SETTINGS);
        settingsDrawer.setPadding(dp(20), dp(22), dp(20), dp(16));
        settingsDrawer.setVisibility(View.GONE);

        settingsTitleView = new TextView(this);
        settingsTitleView.setText("设置");
        settingsTitleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        settingsTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        settingsTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        settingsTitleView.setPadding(dp(8), 0, dp(8), dp(12));
        settingsDrawer.addView(settingsTitleView);

        // 「关于与更新」顶部官方字标（对齐 SettingsAboutBrandHeader）
        settingsAboutHeader = new LinearLayout(this);
        settingsAboutHeader.setOrientation(LinearLayout.VERTICAL);
        settingsAboutHeader.setGravity(Gravity.CENTER_HORIZONTAL);
        settingsAboutHeader.setPadding(dp(8), dp(4), dp(8), dp(10));
        settingsAboutHeader.setVisibility(View.GONE);

        ImageView aboutMark = new ImageView(this);
        aboutMark.setImageResource(R.drawable.brand_wordmark_white);
        aboutMark.setAdjustViewBounds(true);
        aboutMark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        settingsAboutHeader.addView(aboutMark, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(64)
        ));

        TextView aboutAppName = new TextView(this);
        aboutAppName.setText("IQTV Lite");
        aboutAppName.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        aboutAppName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        aboutAppName.setTypeface(Typeface.DEFAULT_BOLD);
        aboutAppName.setPadding(0, dp(4), 0, dp(2));
        settingsAboutHeader.addView(aboutAppName);

        settingsAboutVersionView = new TextView(this);
        settingsAboutVersionView.setText("版本 v" + BuildConfig.VERSION_NAME);
        settingsAboutVersionView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        settingsAboutVersionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        settingsAboutHeader.addView(settingsAboutVersionView);
        settingsDrawer.addView(settingsAboutHeader);

        settingsListView = createStyledListView(true);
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

        // 根目录底部按键提示栏（对齐主线 SettingsBottomKeyHint）
        settingsBottomHint = new LinearLayout(this);
        settingsBottomHint.setOrientation(LinearLayout.HORIZONTAL);
        settingsBottomHint.setGravity(Gravity.CENTER_VERTICAL);
        settingsBottomHint.setPadding(dp(4), dp(12), dp(4), dp(2));

        settingsBottomHint.addView(makeKeyHintPill("←", "频道列表"));
        settingsBottomHint.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        settingsBottomHint.addView(makeKeyHintPill("→", "设置 / 收起"));
        settingsDrawer.addView(settingsBottomHint);

        rootContainer.addView(settingsDrawer, new FrameLayout.LayoutParams(
            dp(360),
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.END
        ));
    }

    private LinearLayout makeKeyHintPill(String keyLabel, String actionText) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setGravity(Gravity.CENTER_VERTICAL);

        TextView cap = new TextView(this);
        cap.setText(keyLabel);
        cap.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        cap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        cap.setTypeface(Typeface.DEFAULT_BOLD);
        cap.setGravity(Gravity.CENTER);
        cap.setBackground(LegacyUiTokens.keycapBg(this));
        cap.setPadding(dp(10), dp(4), dp(10), dp(4));
        group.addView(cap);

        TextView label = new TextView(this);
        label.setText(actionText);
        label.setTextColor(Color.parseColor("#CBD4E3"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        label.setPadding(dp(8), 0, 0, 0);
        group.addView(label);
        return group;
    }

    /** 双栏遥控器友好搜索弹窗（1:1 对齐主线 ChannelSearchDialog）。 */
    private void buildSearchModal() {
        searchModalOverlay = new FrameLayout(this);
        searchModalOverlay.setBackgroundColor(Color.parseColor("#B3070A10"));
        searchModalOverlay.setVisibility(View.GONE);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int modalW = Math.min(dp(860), Math.round(dm.widthPixels * 0.86f));
        int modalH = Math.min(dp(540), Math.round(dm.heightPixels * 0.78f));

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setBackground(LegacyUiTokens.roundedCard(
            this,
            Color.parseColor("#F5111722"),
            Color.parseColor("#26FFFFFF"),
            16
        ));
        container.setPadding(dp(20), dp(18), dp(20), dp(18));

        // 左栏：输入框 + 6x6 遥控器键盘矩阵 + 操作按钮
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams leftColLp = new LinearLayout.LayoutParams(dp(356), ViewGroup.LayoutParams.MATCH_PARENT);
        leftColLp.rightMargin = dp(18);
        container.addView(leftCol, leftColLp);

        TextView title = new TextView(this);
        title.setText("搜索频道（简称 / 台号 / 台名）");
        title.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, dp(8));
        leftCol.addView(title);

        searchInput = new EditText(this);
        searchInput.setHint("例如：CCTV5、WS、16");
        searchInput.setSingleLine(true);
        searchInput.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        searchInput.setHintTextColor(LegacyUiTokens.TEXT_MUTED);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        searchInput.setBackground(LegacyUiTokens.roundedCard(
            this,
            Color.parseColor("#1A2230"),
            Color.parseColor("#455C98FF"),
            10
        ));
        searchInput.setPadding(dp(14), dp(8), dp(14), dp(8));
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
            dp(42)
        );
        inputLp.bottomMargin = dp(10);
        leftCol.addView(searchInput, inputLp);

        LinearLayout keypadWrap = new LinearLayout(this);
        keypadWrap.setOrientation(LinearLayout.VERTICAL);
        final String[][] keypadRows = new String[][]{
            {"A", "B", "C", "D", "E", "F"},
            {"G", "H", "I", "J", "K", "L"},
            {"M", "N", "O", "P", "Q", "R"},
            {"S", "T", "U", "V", "W", "X"},
            {"Y", "Z", "1", "2", "3", "4"},
            {"5", "6", "7", "8", "9", "0"}
        };
        firstSearchKeyView = null;
        for (int r = 0; r < keypadRows.length; r++) {
            LinearLayout keyRow = new LinearLayout(this);
            keyRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams krLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            );
            if (r < keypadRows.length - 1) krLp.bottomMargin = dp(5);
            for (int c = 0; c < keypadRows[r].length; c++) {
                final String ch = keypadRows[r][c];
                android.widget.Button keyBtn = makeSearchKeyButton(ch, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String cur = searchInput.getText().toString();
                        if (cur.length() < 24) {
                            searchInput.setText(cur + ch);
                            searchInput.setSelection(searchInput.getText().length());
                        }
                    }
                });
                if (firstSearchKeyView == null) firstSearchKeyView = keyBtn;
                LinearLayout.LayoutParams kbLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                if (c < keypadRows[r].length - 1) kbLp.rightMargin = dp(5);
                keyRow.addView(keyBtn, kbLp);
            }
            keypadWrap.addView(keyRow, krLp);
        }
        leftCol.addView(keypadWrap, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actRowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(38)
        );
        actRowLp.topMargin = dp(8);
        leftCol.addView(actionRow, actRowLp);

        android.widget.Button delBtn = makeSearchKeyButton("退格", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String cur = searchInput.getText().toString();
                if (!cur.isEmpty()) {
                    searchInput.setText(cur.substring(0, cur.length() - 1));
                    searchInput.setSelection(searchInput.getText().length());
                }
            }
        });
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        delLp.rightMargin = dp(6);
        actionRow.addView(delBtn, delLp);

        android.widget.Button clrBtn = makeSearchKeyButton("清空", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchInput.setText("");
            }
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        clrLp.rightMargin = dp(6);
        actionRow.addView(clrBtn, clrLp);

        android.widget.Button closeBtn = makeSearchKeyButton("关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeOverlays();
            }
        });
        actionRow.addView(closeBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // 右栏：实时搜索结果面板
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setBackground(LegacyUiTokens.roundedCard(
            this,
            Color.parseColor("#800B1018"),
            Color.parseColor("#14FFFFFF"),
            12
        ));
        rightCol.setPadding(dp(14), dp(12), dp(14), dp(12));

        searchHeaderView = new TextView(this);
        searchHeaderView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
        searchHeaderView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
        searchHeaderView.setTypeface(Typeface.DEFAULT_BOLD);
        searchHeaderView.setPadding(dp(4), 0, dp(4), dp(8));
        rightCol.addView(searchHeaderView);

        searchListView = createStyledListView(true);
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
        rightCol.addView(searchListView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));
        container.addView(rightCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        searchModalOverlay.addView(container, new FrameLayout.LayoutParams(modalW, modalH, Gravity.CENTER));
        rootContainer.addView(searchModalOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
    }

    private android.widget.Button makeSearchKeyButton(String label, View.OnClickListener onClick) {
        android.widget.Button btn = new android.widget.Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setPadding(0, 0, 0, 0);
        btn.setBackground(LegacyUiTokens.searchKeyBg(this));
        btn.setFocusable(true);
        btn.setOnClickListener(onClick);
        return btn;
    }

    /** 独立「最近观看」居中弹窗（对齐主线 RecentChannelsDialog）。 */
    private void buildRecentModal() {
        recentModalOverlay = new FrameLayout(this);
        recentModalOverlay.setBackgroundColor(Color.parseColor("#8C000000"));
        recentModalOverlay.setVisibility(View.GONE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(LegacyUiTokens.roundedCard(
            this,
            Color.parseColor("#F50F131A"),
            Color.parseColor("#1FFFFFFF"),
            2
        ));
        box.setPadding(dp(24), dp(20), dp(24), dp(20));

        TextView title = new TextView(this);
        title.setText("最近观看");
        title.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(21));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, dp(10));
        box.addView(title);

        recentEmptyView = new TextView(this);
        recentEmptyView.setText("暂无最近观看");
        recentEmptyView.setTextColor(LegacyUiTokens.TEXT_MUTED);
        recentEmptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14));
        recentEmptyView.setPadding(dp(4), dp(14), dp(4), dp(14));
        recentEmptyView.setVisibility(View.GONE);
        box.addView(recentEmptyView);

        recentListView = createStyledListView(true);
        recentAdapter = new RecentAdapter();
        recentListView.setAdapter(recentAdapter);
        recentListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < recentModalItems.size()) {
                    LegacyChannelGroup.Entry picked = recentModalItems.get(position);
                    int globalIdx = allEntries.indexOf(picked);
                    if (globalIdx >= 0) {
                        playChannel(globalIdx, 0);
                        closeOverlays();
                    }
                }
            }
        });
        box.addView(recentListView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ));

        TextView clearRow = makeRecentActionRow("清空最近观看", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LegacyPrefs.clearRecentTitles(LegacyPlayerActivity.this);
                rebuildModelKeepingCurrent();
                recentModalItems = Collections.emptyList();
                recentAdapter.notifyDataSetChanged();
                recentListView.setVisibility(View.GONE);
                recentEmptyView.setVisibility(View.VISIBLE);
                Toast.makeText(LegacyPlayerActivity.this, "已清空最近观看", Toast.LENGTH_SHORT).show();
            }
        });
        recentClearBtn = clearRow;
        box.addView(clearRow);

        TextView closeRow = makeRecentActionRow("关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeOverlays();
            }
        });
        box.addView(closeRow);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int recW = Math.min(dp(520), Math.round(dm.widthPixels * 0.72f));
        int recH = Math.min(dp(460), Math.round(dm.heightPixels * 0.78f));
        recentModalOverlay.addView(box, new FrameLayout.LayoutParams(recW, recH, Gravity.CENTER));
        rootContainer.addView(recentModalOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
    }

    private TextView makeRecentActionRow(String label, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
        tv.setBackground(LegacyUiTokens.focusRowBg());
        tv.setFocusable(true);
        tv.setClickable(true);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private ListView createStyledListView(boolean roundedSelector) {
        ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(0);
        lv.setSelector(roundedSelector ? LegacyUiTokens.focusRowRoundedBg(this) : LegacyUiTokens.focusRowBg());
        lv.setDrawSelectorOnTop(false);
        lv.setCacheColorHint(Color.TRANSPARENT);
        lv.setVerticalScrollBarEnabled(false);
        return lv;
    }

    private void rebuildSettingsRows() {
        settingsRows.clear();
        LegacyChannelGroup.Entry entry = currentEntry();
        if (settingsAboutHeader != null) {
            settingsAboutHeader.setVisibility(settingsPage == PAGE_ABOUT ? View.VISIBLE : View.GONE);
        }
        if (settingsBottomHint != null) {
            settingsBottomHint.setVisibility(settingsPage == PAGE_ROOT ? View.VISIBLE : View.GONE);
        }
        if (settingsPage == PAGE_ROOT) {
            settingsTitleView.setText("设置");
            String sleepSummary = sleepDeadlineMs > 0L
                ? ("休眠 " + Math.max(1L, (sleepDeadlineMs - System.currentTimeMillis() + 59999L) / 60000L) + "分")
                : (resumeLastChannel ? "续播上次 · 休眠关" : "休眠关");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_GENERAL, "通用", sleepSummary, null, SettingsRow.TYPE_ROOT, false));

            int recentCount = LegacyPrefs.getRecentTitles(this).size();
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_PLAYLISTS, "节目列表", allEntries.size() + " 台 · 最近 " + recentCount, null, SettingsRow.TYPE_ROOT, false));

            String epgSummary = epgStore.channelCount() > 0 ? (epgStore.channelCount() + " 个频道") : "未加载";
            if (epgOffsetHours != 0) epgSummary += " · " + LegacyPrefs.epgOffsetLabel(epgOffsetHours);
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_EPG, "节目预告", epgSummary, null, SettingsRow.TYPE_ROOT, false));

            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_APPEARANCE, "外观", "缩放 " + LegacyPrefs.uiScaleLabel(uiScale) + " · 信息卡 " + infoTimeoutSec + "秒", null, SettingsRow.TYPE_ROOT, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_PLAYBACK, "播放", LegacyPrefs.aspectLabel(aspectMode), null, SettingsRow.TYPE_ROOT, false));
            String remoteSummary = (remoteUpDown == LegacyPrefs.REMOTE_UPDOWN_ZAP ? "上下换台" : "上下选台")
                + " · " + (remoteOk == LegacyPrefs.REMOTE_OK_INFO ? "OK信息卡" : "OK列表");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_OPEN_REMOTE, "遥控设置", remoteSummary, null, SettingsRow.TYPE_ROOT, false));
            SettingsRow aboutRow = new SettingsRow(SettingsRow.ACT_OPEN_ABOUT, "关于与更新", formatUpdateStatus(), null, SettingsRow.TYPE_ROOT, false);
            aboutRow.accentSummary = (updateState == UPDATE_AVAILABLE);
            settingsRows.add(aboutRow);
        } else if (settingsPage == PAGE_GENERAL) {
            settingsTitleView.setText("← 通用");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_AUTO_START, "开机自启", null, null, SettingsRow.TYPE_TOGGLE, autoStartOnBoot));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_RESUME_LAST, "启动恢复上次频道", null, null, SettingsRow.TYPE_TOGGLE, resumeLastChannel));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SLEEP_TIMER, "定时休眠", null, formatSleepStatus(), SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_DOUBLE_BACK_EXIT, "双按返回退出", null, null, SettingsRow.TYPE_TOGGLE, doubleBackExit));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SETUP, "播放源设置 / 扫码上传", null, "管理与导入 ›", SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_RESET_DEFAULTS, "恢复默认设置", null, "重置偏好的配置 ›", SettingsRow.TYPE_CHOICE, false));
        } else if (settingsPage == PAGE_PLAYLISTS) {
            settingsTitleView.setText("← 节目列表");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SEARCH, "搜索频道", null, "全频道检索 ›", SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_RECENT, "最近观看", null, LegacyPrefs.getRecentTitles(this).size() + " 条记录 ›", SettingsRow.TYPE_CHOICE, false));
            String liveUrl = LegacyPrefs.getLiveUrl(this);
            if (liveUrl.startsWith("http://") || liveUrl.startsWith("https://")) {
                settingsRows.add(new SettingsRow(
                    SettingsRow.ACT_REFRESH_PLAYLIST,
                    "刷新当前直播源",
                    null,
                    refreshingPlaylist ? "更新中…" : allEntries.size() + " 个频道",
                    SettingsRow.TYPE_CHOICE,
                    false
                ));
            }
        } else if (settingsPage == PAGE_EPG) {
            settingsTitleView.setText("← 节目预告");
            String epgUrl = LegacyPrefs.getEpgUrl(this);
            String epgStatus = refreshingEpg
                ? "更新中…"
                : (epgStore.channelCount() > 0 ? epgStore.channelCount() + " 个频道" : (epgUrl.isEmpty() ? "未配置" : "点击刷新"));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_REFRESH_EPG, "刷新节目单 (EPG)", null, epgStatus, SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_EPG_OFFSET, "EPG 时间偏移", null, LegacyPrefs.epgOffsetLabel(epgOffsetHours), SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SETUP, "配置 EPG 地址", null, epgUrl.isEmpty() ? "去设置 ›" : "已配置 ›", SettingsRow.TYPE_CHOICE, false));
        } else if (settingsPage == PAGE_APPEARANCE) {
            settingsTitleView.setText("← 外观");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_UI_SCALE, "界面缩放", null, LegacyPrefs.uiScaleLabel(uiScale), SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_INFO_TIMEOUT, "信息卡显示时长", null, infoTimeoutSec + " 秒", SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SHOW_INFO_ON_ZAP, "换台时显示信息卡", null, null, SettingsRow.TYPE_TOGGLE, showInfoOnZap));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_CLOCK, "右上角时钟", null, null, SettingsRow.TYPE_TOGGLE, showClock));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SHOW_FAV_GROUP, "显示「收藏」分组", null, null, SettingsRow.TYPE_TOGGLE, showFavoritesGroup));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_SHOW_ALL_GROUP, "显示「全部频道」分组", null, null, SettingsRow.TYPE_TOGGLE, showAllGroup));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_CLEAR_LOGOS, "清空台标缓存", null, "立即清理", SettingsRow.TYPE_CHOICE, false));
        } else if (settingsPage == PAGE_PLAYBACK) {
            settingsTitleView.setText("← 播放");
            if (entry != null && entry.sources.size() > 1) {
                settingsRows.add(new SettingsRow(
                    SettingsRow.ACT_SOURCE,
                    "切换频道线路",
                    null,
                    "线路 " + (currentSourceIndex + 1) + "/" + entry.sources.size(),
                    SettingsRow.TYPE_CHOICE,
                    false
                ));
            }
            boolean isFav = entry != null && favorites != null && favorites.contains(entry.title);
            settingsRows.add(new SettingsRow(SettingsRow.ACT_FAVORITE, "收藏当前频道", null, null, SettingsRow.TYPE_TOGGLE, isFav));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_ASPECT, "画面比例", null, LegacyPrefs.aspectLabel(aspectMode), SettingsRow.TYPE_CHOICE, false));
        } else if (settingsPage == PAGE_REMOTE) {
            settingsTitleView.setText("← 遥控设置");
            settingsRows.add(new SettingsRow(
                SettingsRow.ACT_REMOTE_UPDOWN,
                "方向上/下键",
                null,
                remoteUpDown == LegacyPrefs.REMOTE_UPDOWN_ZAP ? "换台" : "呼出频道列表",
                SettingsRow.TYPE_CHOICE,
                false
            ));
            settingsRows.add(new SettingsRow(
                SettingsRow.ACT_REMOTE_OK,
                "确认 (OK) 键",
                null,
                remoteOk == LegacyPrefs.REMOTE_OK_INFO ? "显示信息卡" : "打开频道列表",
                SettingsRow.TYPE_CHOICE,
                false
            ));
            settingsRows.add(new SettingsRow(
                SettingsRow.ACT_REMOTE_DIGITS,
                "数字键切台",
                null,
                remoteDigits == LegacyPrefs.REMOTE_DIGITS_DIRECT ? "直接跳台" : "先显示输入条需OK",
                SettingsRow.TYPE_CHOICE,
                false
            ));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_REMOTE_CHANNEL_KEYS, "频道 +/- 键换台", null, null, SettingsRow.TYPE_TOGGLE, remoteChannelKeysEnabled));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_REMOTE_RESET, "恢复默认遥控设置", null, "一键重置", SettingsRow.TYPE_CHOICE, false));
        } else if (settingsPage == PAGE_ABOUT) {
            settingsTitleView.setText("← 关于与更新");
            settingsRows.add(new SettingsRow(SettingsRow.ACT_AUTO_CHECK_UPDATE, "启动时自动检查更新", null, null, SettingsRow.TYPE_TOGGLE, autoCheckUpdate));
            settingsRows.add(new SettingsRow(SettingsRow.ACT_UPDATE, "检查更新", null, formatUpdateStatus(), SettingsRow.TYPE_CHOICE, false));
            settingsRows.add(new SettingsRow(
                SettingsRow.ACT_NONE,
                "系统环境",
                null,
                "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                SettingsRow.TYPE_CHOICE,
                false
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
                return "点击重试";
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
            case SettingsRow.ACT_OPEN_REMOTE:
                settingsRootFocus = position;
                openSettingsSubpage(PAGE_REMOTE);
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
            case SettingsRow.ACT_RESUME_LAST:
                resumeLastChannel = !resumeLastChannel;
                LegacyPrefs.setResumeLastChannel(this, resumeLastChannel);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_SLEEP_TIMER:
                sleepPresetIndex = (sleepPresetIndex + 1) % SLEEP_PRESETS_MIN.length;
                int mins = SLEEP_PRESETS_MIN[sleepPresetIndex];
                sleepDeadlineMs = mins > 0 ? (System.currentTimeMillis() + mins * 60000L) : 0L;
                rebuildSettingsRows();
                Toast.makeText(this, mins > 0 ? ("已设置 " + mins + " 分钟后休眠") : "定时休眠已关闭", Toast.LENGTH_SHORT).show();
                break;
            case SettingsRow.ACT_DOUBLE_BACK_EXIT:
                doubleBackExit = !doubleBackExit;
                LegacyPrefs.setDoubleBackExit(this, doubleBackExit);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_RESET_DEFAULTS:
                LegacyPrefs.resetAllDefaults(this);
                loadPreferencesFromDisk();
                rebuildModelKeepingCurrent();
                applyUiScaleChanges();
                applyAspectRatio();
                updateClockHud();
                rebuildSettingsRows();
                Toast.makeText(this, "已恢复默认设置（保留当前直播源与收藏）", Toast.LENGTH_SHORT).show();
                break;
            case SettingsRow.ACT_SEARCH:
                openSearchModal();
                break;
            case SettingsRow.ACT_RECENT:
                openRecentModal();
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
                applyUiScaleChanges();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_INFO_TIMEOUT:
                infoTimeoutSec = infoTimeoutSec == 4 ? 7 : (infoTimeoutSec == 7 ? 10 : 4);
                LegacyPrefs.setInfoTimeoutSec(this, infoTimeoutSec);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_SHOW_INFO_ON_ZAP:
                showInfoOnZap = !showInfoOnZap;
                LegacyPrefs.setShowInfoOnZap(this, showInfoOnZap);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_CLOCK:
                showClock = !showClock;
                LegacyPrefs.setShowClock(this, showClock);
                updateClockHud();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_SHOW_FAV_GROUP:
                showFavoritesGroup = !showFavoritesGroup;
                LegacyPrefs.setShowFavoritesGroup(this, showFavoritesGroup);
                rebuildModelKeepingCurrent();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_SHOW_ALL_GROUP:
                showAllGroup = !showAllGroup;
                LegacyPrefs.setShowAllGroup(this, showAllGroup);
                rebuildModelKeepingCurrent();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_CLEAR_LOGOS:
                if (logoLoader != null) logoLoader.clearCache();
                refreshAdapters();
                refreshInfoCardContent();
                Toast.makeText(this, "已清空台标缓存", Toast.LENGTH_SHORT).show();
                break;
            case SettingsRow.ACT_EPG_OFFSET:
                epgOffsetHours = (epgOffsetHours >= 12) ? -12 : (epgOffsetHours + 1);
                LegacyPrefs.setEpgOffsetHours(this, epgOffsetHours);
                refreshInfoCardContent();
                refreshAdapters();
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_REMOTE_UPDOWN:
                remoteUpDown = (remoteUpDown == LegacyPrefs.REMOTE_UPDOWN_ZAP)
                    ? LegacyPrefs.REMOTE_UPDOWN_DRAWER : LegacyPrefs.REMOTE_UPDOWN_ZAP;
                LegacyPrefs.setRemoteUpDown(this, remoteUpDown);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_REMOTE_OK:
                remoteOk = (remoteOk == LegacyPrefs.REMOTE_OK_INFO)
                    ? LegacyPrefs.REMOTE_OK_DRAWER : LegacyPrefs.REMOTE_OK_INFO;
                LegacyPrefs.setRemoteOk(this, remoteOk);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_REMOTE_DIGITS:
                remoteDigits = (remoteDigits == LegacyPrefs.REMOTE_DIGITS_DIRECT)
                    ? LegacyPrefs.REMOTE_DIGITS_CONFIRM : LegacyPrefs.REMOTE_DIGITS_DIRECT;
                LegacyPrefs.setRemoteDigits(this, remoteDigits);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_REMOTE_CHANNEL_KEYS:
                remoteChannelKeysEnabled = !remoteChannelKeysEnabled;
                LegacyPrefs.setRemoteChannelKeysEnabled(this, remoteChannelKeysEnabled);
                rebuildSettingsRows();
                break;
            case SettingsRow.ACT_REMOTE_RESET:
                LegacyPrefs.resetRemoteHabits(this);
                loadPreferencesFromDisk();
                rebuildSettingsRows();
                Toast.makeText(this, "已恢复默认遥控习惯", Toast.LENGTH_SHORT).show();
                break;
            case SettingsRow.ACT_AUTO_CHECK_UPDATE:
                autoCheckUpdate = !autoCheckUpdate;
                LegacyPrefs.setAutoCheckUpdate(this, autoCheckUpdate);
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

    private void applyDrawerColumnWidths() {
        int grpW;
        int chW;
        int progW;
        if (uiScale == LegacyPrefs.UI_SCALE_SMALL) {
            grpW = dp(148);
            chW = dp(254);
            progW = dp(204);
        } else if (uiScale == LegacyPrefs.UI_SCALE_LARGE) {
            grpW = dp(178);
            chW = dp(312);
            progW = dp(248);
        } else {
            grpW = dp(158);
            chW = dp(278);
            progW = dp(220);
        }
        groupsPane.getLayoutParams().width = grpW;
        channelsPane.getLayoutParams().width = chW;
        programsPane.getLayoutParams().width = progW;
        groupsHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
        channelsHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15));
        channelsHeaderCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        programsChannelTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
        programsSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        programsEmptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
    }

    private void applyUiScaleChanges() {
        clockHud.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(20));
        infoTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(21));
        infoGroupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
        infoCurProgramView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(16));
        infoCurTimeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        infoNextLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
        infoNextProgramView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
        applyDrawerColumnWidths();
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
                            if (overlayState == OVERLAY_CHANNELS) {
                                updateProgramsForPosition(hoveredChannelPos);
                            } else if (overlayState == OVERLAY_SETTINGS) {
                                rebuildSettingsRows();
                            }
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
                            if (silent) {
                                updateState = UPDATE_IDLE;
                            } else {
                                updateState = UPDATE_ERROR;
                                String msg = e.getMessage() == null ? "网络异常" : e.getMessage();
                                Toast.makeText(LegacyPlayerActivity.this, "检查更新失败：" + msg, Toast.LENGTH_LONG).show();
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

    private void showLoadingMessage(String msg, boolean isError) {
        handler.removeCallbacks(hideLoadingTask);
        if (isError) {
            loadingSpinner.setVisibility(View.GONE);
            loadingBox.setBackground(LegacyUiTokens.pillPanel(this, LegacyUiTokens.SURFACE_DRAWER, 6));
        } else {
            loadingSpinner.setVisibility(View.VISIBLE);
            loadingBox.setBackground(null);
            handler.postDelayed(hideLoadingTask, 12000L);
        }
        loadingText.setText(msg);
        loadingBox.setVisibility(View.VISIBLE);
    }

    private void hideLoadingIndicator() {
        handler.removeCallbacks(hideLoadingTask);
        if (loadingBox != null) loadingBox.setVisibility(View.GONE);
    }

    private long epgNowMs() {
        return System.currentTimeMillis() + epgOffsetHours * 3600L * 1000L;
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
        applyAspectRatio();
        refreshAdapters();
        if (showInfoOnZap) {
            showInfoCard(false);
        }
        showLoadingMessage("加载中…", false);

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
            mp.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer mp, int what, int extra) {
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        hideLoadingIndicator();
                    } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                        showLoadingMessage("缓冲中…", false);
                    } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                        hideLoadingIndicator();
                    }
                    return false;
                }
            });
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer player) {
                    hideLoadingIndicator();
                    player.start();
                    applyAspectRatio();
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer player, int what, int extra) {
                    int nextSrc = currentSourceIndex + 1;
                    if (nextSrc < entry.sources.size()) {
                        showLoadingMessage("主线路不可用，切换线路 " + (nextSrc + 1) + "…", false);
                        playChannel(currentEntryIndex, nextSrc);
                        return true;
                    }
                    showLoadingMessage("无法播放：" + entry.title, true);
                    return true;
                }
            });
            mp.prepareAsync();
            mediaPlayer = mp;
        } catch (Exception e) {
            showLoadingMessage("播放异常：" + entry.title, true);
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

        int[] dims = LegacyAspectMath.computeDimensions(aspectMode, cw, ch, videoWidth, videoHeight);
        FrameLayout.LayoutParams lp = (dims[0] == cw && dims[1] == ch)
            ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
            : new FrameLayout.LayoutParams(dims[0], dims[1], Gravity.CENTER);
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
        boolean hiddenByOverlay = overlayState == OVERLAY_SETTINGS
            || overlayState == OVERLAY_SEARCH
            || overlayState == OVERLAY_RECENT;
        if (!showClock || hiddenByOverlay) {
            clockHud.setVisibility(View.GONE);
            return;
        }
        clockHud.setText(clockFormat.format(new Date()));
        clockHud.setVisibility(View.VISIBLE);
    }

    private void addCompactBadge(String text) {
        TextView badge = new TextView(this);
        badge.setText(text);
        badge.setTextColor(Color.parseColor("#EAF0FA"));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(7), dp(2), dp(7), dp(2));
        badge.setBackground(LegacyUiTokens.pillPanel(this, LegacyUiTokens.BADGE_BG, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = dp(6);
        infoBadgesRow.addView(badge, lp);
    }

    private void refreshInfoCardContent() {
        LegacyChannelGroup.Entry entry = currentEntry();
        if (entry == null || infoCard == null) return;

        infoMonogramView.setText(monogramFor(entry.title));
        logoLoader.load(infoLogoView, entry.logo, infoMonogramView);

        infoTitleView.setText(entry.number + ". " + entry.title);
        infoGroupView.setText(entry.group);

        infoBadgesRow.removeAllViews();
        if (favorites != null && favorites.contains(entry.title)) {
            addCompactBadge("★ 收藏");
        }
        if (videoHeight > 0 && videoWidth >= 160) {
            if (videoHeight >= 2000) addCompactBadge("4K");
            else if (videoHeight >= 1000) addCompactBadge("1080P");
            else if (videoHeight >= 700) addCompactBadge("720P");
        }
        if (entry.sources.size() > 1) {
            addCompactBadge("线路 " + (currentSourceIndex + 1) + "/" + entry.sources.size());
        }

        long now = epgNowMs();
        LegacyEpgStore.NowNext nn = epgStore.lookup(entry.tvgId, entry.tvgName, entry.title, now);
        if (nn != null && nn.current != null) {
            infoCurProgramView.setText(nn.current.title);
            infoCurProgramView.setTextColor(Color.parseColor("#E4EAF4"));
            infoCurTimeView.setText(LegacyEpgStore.formatTimeRange(nn.current));
            long span = Math.max(1L, nn.current.stopMs - nn.current.startMs);
            final float progress = Math.max(0f, Math.min(1f, (float) (now - nn.current.startMs) / span));
            infoProgressTrack.setVisibility(View.VISIBLE);
            infoProgressTrack.post(new Runnable() {
                @Override
                public void run() {
                    int w = infoProgressTrack.getWidth();
                    if (w > 0) {
                        ViewGroup.LayoutParams lp = infoProgressFill.getLayoutParams();
                        lp.width = Math.max(2, Math.round(w * progress));
                        infoProgressFill.setLayoutParams(lp);
                    }
                }
            });
        } else {
            infoCurProgramView.setText("暂无节目单");
            infoCurProgramView.setTextColor(LegacyUiTokens.TEXT_MUTED);
            infoCurTimeView.setText("");
            infoProgressTrack.setVisibility(View.INVISIBLE);
        }

        if (nn != null && nn.next != null) {
            infoNextCol.setVisibility(View.VISIBLE);
            infoNextLabelView.setText("接下来 · " + epgStartFormat.format(new Date(nn.next.startMs)));
            infoNextProgramView.setText(nn.next.title);
        } else {
            infoNextCol.setVisibility(View.GONE);
        }
    }

    private void showInfoCard(boolean manual) {
        handler.removeCallbacks(hideInfoTask);
        infoCard.setBackgroundColor(manual ? LegacyUiTokens.SURFACE_BANNER_MANUAL : LegacyUiTokens.SURFACE_BANNER_ZAP);
        refreshInfoCardContent();
        infoCard.setVisibility(View.VISIBLE);
        long delayMs = manual ? (infoTimeoutSec * 1000L) : Math.min(4000L, infoTimeoutSec * 1000L);
        handler.postDelayed(hideInfoTask, delayMs);
    }

    private List<LegacyChannelGroup.Entry> currentTabEntries() {
        if (groupTabs.isEmpty()) return allEntries;
        int safe = Math.max(0, Math.min(selectedTabIndex, groupTabs.size() - 1));
        return groupTabs.get(safe).entries;
    }

    private void updateChannelsHeader() {
        if (groupTabs.isEmpty()) return;
        int safeTab = Math.max(0, Math.min(selectedTabIndex, groupTabs.size() - 1));
        LegacyChannelGroup.Tab tab = groupTabs.get(safeTab);
        channelsHeaderTitle.setText(tab.title);
        int total = tab.entries.size();
        int cur = total > 0 ? (Math.max(0, Math.min(hoveredChannelPos, total - 1)) + 1) : 0;
        channelsHeaderCount.setText(cur + "/" + total);
    }

    private void updateProgramsForPosition(int chPos) {
        List<LegacyChannelGroup.Entry> list = currentTabEntries();
        if (chPos < 0 || chPos >= list.size()) {
            focusedChannelPrograms = Collections.emptyList();
            programsChannelTitleView.setText("");
            programsSubtitleView.setText("");
            programsEmptyView.setVisibility(View.VISIBLE);
            epgListView.setVisibility(View.GONE);
            epgAdapter.notifyDataSetChanged();
            return;
        }
        LegacyChannelGroup.Entry entry = list.get(chPos);
        programsChannelTitleView.setText(entry.title);
        List<LegacyEpgStore.Program> progs = epgStore.programsFor(entry.tvgId, entry.tvgName, entry.title);
        focusedChannelPrograms = progs;
        if (progs.isEmpty()) {
            programsSubtitleView.setText("节目单");
            programsEmptyView.setVisibility(View.VISIBLE);
            epgListView.setVisibility(View.GONE);
            epgAdapter.notifyDataSetChanged();
        } else {
            programsSubtitleView.setText("节目单 · " + progs.size() + " 档");
            programsEmptyView.setVisibility(View.GONE);
            epgListView.setVisibility(View.VISIBLE);
            epgAdapter.notifyDataSetChanged();
            long now = epgNowMs();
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

    private void expandGroupsHidePrograms() {
        activeColumn = COL_GROUPS;
        groupsPane.setVisibility(View.VISIBLE);
        programsPane.setVisibility(View.GONE);
        groupListView.setSelection(selectedTabIndex);
        groupListView.requestFocus();
    }

    private void collapseGroupsShowPrograms() {
        activeColumn = COL_CHANNELS;
        groupsPane.setVisibility(View.GONE);
        programsPane.setVisibility(View.VISIBLE);
        updateChannelsHeader();
        updateProgramsForPosition(hoveredChannelPos);
        channelListView.requestFocus();
    }

    private void refreshAdapters() {
        if (groupAdapter != null) groupAdapter.notifyDataSetChanged();
        if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
    }

    private void openChannelDrawer(boolean autoLocateCurrent) {
        closeOverlays();
        rebuildModelKeepingCurrent();
        overlayState = OVERLAY_CHANNELS;
        activeColumn = COL_CHANNELS;
        groupsPane.setVisibility(View.GONE);
        programsPane.setVisibility(View.VISIBLE);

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
        hoveredChannelPos = Math.max(0, chPos);
        refreshAdapters();
        updateChannelsHeader();
        channelListView.setSelection(hoveredChannelPos);
        updateProgramsForPosition(hoveredChannelPos);
        channelDrawer.setVisibility(View.VISIBLE);
        channelListView.requestFocus();
    }

    private void openSettingsDrawer() {
        closeOverlays();
        overlayState = OVERLAY_SETTINGS;
        updateClockHud();
        settingsPage = PAGE_ROOT;
        rebuildSettingsRows();
        settingsDrawer.setVisibility(View.VISIBLE);
        settingsListView.setSelection(Math.max(0, Math.min(settingsRootFocus, settingsRows.size() - 1)));
        settingsListView.requestFocus();
    }

    private void openSearchModal() {
        closeOverlays();
        overlayState = OVERLAY_SEARCH;
        updateClockHud();
        searchInput.setText("");
        updateSearchResults("");
        searchModalOverlay.setVisibility(View.VISIBLE);
        if (firstSearchKeyView != null) {
            firstSearchKeyView.requestFocus();
        } else {
            searchInput.requestFocus();
        }
    }

    private void openRecentModal() {
        closeOverlays();
        rebuildModelKeepingCurrent();
        overlayState = OVERLAY_RECENT;
        updateClockHud();
        List<LegacyChannelGroup.Entry> items = new ArrayList<LegacyChannelGroup.Entry>();
        List<String> titles = LegacyPrefs.getRecentTitles(this);
        for (String t : titles) {
            int idx = LegacyChannelGroup.findEntryIndexByTitle(allEntries, t);
            if (idx >= 0) items.add(allEntries.get(idx));
        }
        recentModalItems = items;
        recentAdapter.notifyDataSetChanged();
        recentModalOverlay.setVisibility(View.VISIBLE);
        if (items.isEmpty()) {
            recentListView.setVisibility(View.GONE);
            recentEmptyView.setVisibility(View.VISIBLE);
            if (recentClearBtn != null) recentClearBtn.requestFocus();
        } else {
            recentEmptyView.setVisibility(View.GONE);
            recentListView.setVisibility(View.VISIBLE);
            recentListView.setSelection(0);
            recentListView.requestFocus();
        }
    }

    private void updateSearchResults(String query) {
        String q = query == null ? "" : query.trim();
        searchResults = LegacyChannelGroup.search(allEntries, q);
        if (searchHeaderView != null) {
            searchHeaderView.setText(q.isEmpty()
                ? ("全部频道快捷直达（共 " + allEntries.size() + " 台）")
                : ("匹配结果（" + searchResults.size() + "）"));
        }
        searchAdapter.notifyDataSetChanged();
    }

    private void closeOverlays() {
        overlayState = OVERLAY_NONE;
        if (channelDrawer != null) channelDrawer.setVisibility(View.GONE);
        if (settingsDrawer != null) settingsDrawer.setVisibility(View.GONE);
        if (recentModalOverlay != null) recentModalOverlay.setVisibility(View.GONE);
        if (searchModalOverlay != null) {
            searchModalOverlay.setVisibility(View.GONE);
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && searchInput != null) {
                imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            }
        }
        updateClockHud();
    }

    private void clearDigitOsd() {
        handler.removeCallbacks(digitTimeoutTask);
        digitBuffer.setLength(0);
        digitMatches = Collections.emptyList();
        digitSelectedMatch = 0;
        if (digitMatchList != null) digitMatchList.removeAllViews();
        if (digitOsdBox != null) digitOsdBox.setVisibility(View.GONE);
    }

    private void updateDigitOsd() {
        String digits = digitBuffer.toString();
        if (digits.isEmpty()) {
            clearDigitOsd();
            return;
        }
        digitBanner.setText(digits);
        digitMatches = LegacyChannelGroup.matchDigits(allEntries, digits, 5);
        digitSelectedMatch = 0;
        renderDigitMatches();
        digitOsdBox.setVisibility(View.VISIBLE);
        handler.removeCallbacks(digitTimeoutTask);
        handler.postDelayed(digitTimeoutTask, 3000L);
    }

    private void renderDigitMatches() {
        if (digitMatchList == null) return;
        digitMatchList.removeAllViews();
        for (int i = 0; i < digitMatches.size(); i++) {
            final LegacyChannelGroup.Entry match = digitMatches.get(i);
            final boolean sel = (i == digitSelectedMatch);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(5), dp(8), dp(5));
            if (sel) {
                row.setBackground(LegacyUiTokens.roundedCard(this, LegacyUiTokens.FOCUS_SURFACE, Color.TRANSPARENT, 4));
            }
            TextView numTv = new TextView(this);
            numTv.setText(Integer.toString(match.number));
            numTv.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
            numTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13));
            numTv.setTypeface(Typeface.DEFAULT_BOLD);
            numTv.setPadding(0, 0, dp(8), 0);
            row.addView(numTv);

            TextView nameTv = new TextView(this);
            nameTv.setText(match.title);
            nameTv.setTextColor(sel ? LegacyUiTokens.TEXT_PRIMARY : LegacyUiTokens.TEXT_SECONDARY);
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13.5f));
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            digitMatchList.addView(row);
        }
    }

    private void commitNumericJump() {
        if (!digitMatches.isEmpty()) {
            int sel = Math.max(0, Math.min(digitSelectedMatch, digitMatches.size() - 1));
            int globalIdx = allEntries.indexOf(digitMatches.get(sel));
            clearDigitOsd();
            if (globalIdx >= 0) {
                playChannel(globalIdx, 0);
            }
            return;
        }
        int num;
        try {
            num = Integer.parseInt(digitBuffer.toString());
        } catch (NumberFormatException e) {
            num = -1;
        }
        clearDigitOsd();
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
            clearDigitOsd();
            openSearchModal();
            return true;
        }

        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 && overlayState == OVERLAY_NONE) {
            if (digitBuffer.length() < 6) {
                digitBuffer.append(code - KeyEvent.KEYCODE_0);
                updateDigitOsd();
            }
            return true;
        }

        if (overlayState == OVERLAY_NONE && digitOsdBox.getVisibility() == View.VISIBLE) {
            if (code == KeyEvent.KEYCODE_DPAD_UP && !digitMatches.isEmpty()) {
                digitSelectedMatch = (digitSelectedMatch - 1 + digitMatches.size()) % digitMatches.size();
                renderDigitMatches();
                handler.removeCallbacks(digitTimeoutTask);
                handler.postDelayed(digitTimeoutTask, 3000L);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && !digitMatches.isEmpty()) {
                digitSelectedMatch = (digitSelectedMatch + 1) % digitMatches.size();
                renderDigitMatches();
                handler.removeCallbacks(digitTimeoutTask);
                handler.postDelayed(digitTimeoutTask, 3000L);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                commitNumericJump();
                return true;
            }
        }

        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS) {
            clearDigitOsd();
            if (overlayState == OVERLAY_SETTINGS) {
                closeOverlays();
            } else {
                openSettingsDrawer();
            }
            return true;
        }

        // 与主线 BackKeyPolicy 一致的分层返回裁决
        if (code == KeyEvent.KEYCODE_BACK) {
            if (digitBuffer.length() > 0) {
                clearDigitOsd();
                return true;
            }
            if (overlayState == OVERLAY_SEARCH || overlayState == OVERLAY_RECENT || overlayState == OVERLAY_CHANNELS) {
                closeOverlays();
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
            if (infoCard.getVisibility() == View.VISIBLE) {
                infoCard.setVisibility(View.GONE);
                handler.removeCallbacks(hideInfoTask);
                return true;
            }
            if (!doubleBackExit) {
                finish();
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
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && searchInput.hasFocus() && firstSearchKeyView != null) {
                firstSearchKeyView.requestFocus();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && searchListView.hasFocus() && firstSearchKeyView != null) {
                firstSearchKeyView.requestFocus();
                return true;
            }
            if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
                String cur = searchInput.getText().toString();
                if (cur.length() < 24) {
                    searchInput.setText(cur + (code - KeyEvent.KEYCODE_0));
                    searchInput.setSelection(searchInput.getText().length());
                }
                return true;
            }
            if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) {
                char letter = (char) ('A' + (code - KeyEvent.KEYCODE_A));
                String cur = searchInput.getText().toString();
                if (cur.length() < 24) {
                    searchInput.setText(cur + letter);
                    searchInput.setSelection(searchInput.getText().length());
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_DEL) {
                String cur = searchInput.getText().toString();
                if (!cur.isEmpty()) {
                    searchInput.setText(cur.substring(0, cur.length() - 1));
                    searchInput.setSelection(searchInput.getText().length());
                }
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (overlayState == OVERLAY_RECENT) {
            return super.dispatchKeyEvent(event);
        }

        // 与主线 NativeChannelDrawerView 一致的渐进式列切换逻辑
        if (overlayState == OVERLAY_CHANNELS) {
            if (activeColumn == COL_GROUPS) {
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    collapseGroupsShowPrograms();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    closeOverlays();
                    return true;
                }
            } else if (activeColumn == COL_CHANNELS) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    expandGroupsHidePrograms();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (!focusedChannelPrograms.isEmpty()) {
                        activeColumn = COL_PROGRAMS;
                        epgListView.requestFocus();
                    } else {
                        closeOverlays();
                    }
                    return true;
                }
            } else if (activeColumn == COL_PROGRAMS) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    activeColumn = COL_CHANNELS;
                    channelListView.requestFocus();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    closeOverlays();
                    return true;
                }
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

        if (code == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (remoteChannelKeysEnabled) playChannel(currentEntryIndex - 1, 0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (remoteChannelKeysEnabled) playChannel(currentEntryIndex + 1, 0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            if (remoteUpDown == LegacyPrefs.REMOTE_UPDOWN_DRAWER) {
                openChannelDrawer(true);
            } else {
                playChannel(currentEntryIndex - 1, 0);
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (remoteUpDown == LegacyPrefs.REMOTE_UPDOWN_DRAWER) {
                openChannelDrawer(true);
            } else {
                playChannel(currentEntryIndex + 1, 0);
            }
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
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (remoteOk == LegacyPrefs.REMOTE_OK_DRAWER) {
                openChannelDrawer(true);
            } else if (infoCard.getVisibility() == View.VISIBLE) {
                infoCard.setVisibility(View.GONE);
                handler.removeCallbacks(hideInfoTask);
            } else {
                showInfoCard(true);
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

    private static String monogramFor(String title) {
        if (title == null) return "TV";
        String s = title.trim();
        if (s.isEmpty()) return "TV";
        return s.length() <= 2 ? s.toUpperCase(Locale.US) : s.substring(0, 2).toUpperCase(Locale.US);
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
                tv.setPadding(dp(16), dp(11), dp(16), dp(11));
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
            }
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
            LegacyChannelGroup.Tab tab = groupTabs.get(position);
            tv.setText(tab.title);
            boolean activeTab = position == selectedTabIndex;
            tv.setTextColor(activeTab ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_PRIMARY);
            tv.setTypeface(activeTab ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            return tv;
        }
    }

    // ── 适配器：频道列（固定 58dp×36dp 台标槽，行高 66dp 对齐主线）────────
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
            FrameLayout logoSlot;
            TextView monoView;
            ImageView logoView;
            TextView titleView;
            TextView subView;
            TextView badgeView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof Object[]) {
                row = (LinearLayout) convertView;
                Object[] holder = (Object[]) row.getTag();
                logoSlot = (FrameLayout) holder[0];
                monoView = (TextView) holder[1];
                logoView = (ImageView) holder[2];
                titleView = (TextView) holder[3];
                subView = (TextView) holder[4];
                badgeView = (TextView) holder[5];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(8), dp(14), dp(8));

                logoSlot = new FrameLayout(LegacyPlayerActivity.this);
                LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(58), dp(36));
                logoLp.rightMargin = dp(10);
                row.addView(logoSlot, logoLp);

                monoView = new TextView(LegacyPlayerActivity.this);
                monoView.setGravity(Gravity.CENTER);
                monoView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
                monoView.setTypeface(Typeface.DEFAULT_BOLD);
                monoView.setBackground(LegacyUiTokens.pillPanel(LegacyPlayerActivity.this, LegacyUiTokens.SURFACE_INPUT, 3));
                logoSlot.addView(monoView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ));

                logoView = new ImageView(LegacyPlayerActivity.this);
                logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                logoSlot.addView(logoView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ));

                LinearLayout col = new LinearLayout(LegacyPlayerActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(titleView);

                subView = new TextView(LegacyPlayerActivity.this);
                subView.setSingleLine(true);
                subView.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(subView);

                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                badgeView = new TextView(LegacyPlayerActivity.this);
                badgeView.setPadding(dp(6), 0, 0, 0);
                row.addView(badgeView);

                row.setTag(new Object[]{logoSlot, monoView, logoView, titleView, subView, badgeView});
            }

            float scale = LegacyPrefs.uiScaleMultiplier(uiScale);
            int rowHeight = Math.round(dp(64) * scale);
            row.setMinimumHeight(rowHeight);
            logoSlot.getLayoutParams().width = Math.round(dp(56) * scale);
            logoSlot.getLayoutParams().height = Math.round(dp(34) * scale);

            LegacyChannelGroup.Entry entry = currentTabEntries().get(position);
            boolean playing = currentEntry() == entry;
            boolean fav = favorites != null && favorites.contains(entry.title);

            monoView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            monoView.setText(monogramFor(entry.title));
            logoLoader.load(logoView, entry.logo, monoView);

            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14.5f));
            titleView.setText(entry.number + ". " + entry.title);
            titleView.setTextColor(playing ? LegacyUiTokens.ACCENT_PLAYING : LegacyUiTokens.TEXT_PRIMARY);
            titleView.setTypeface(playing ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

            LegacyEpgStore.NowNext nn = epgStore.lookup(entry.tvgId, entry.tvgName, entry.title, epgNowMs());
            subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            if (nn != null && nn.current != null) {
                subView.setText(nn.current.title);
                subView.setTextColor(playing ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_SECONDARY);
            } else {
                subView.setText(entry.group);
                subView.setTextColor(LegacyUiTokens.TEXT_MUTED);
            }

            badgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11f));
            if (fav && entry.sources.size() > 1) {
                badgeView.setText("★ " + entry.sources.size() + "源");
                badgeView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                badgeView.setVisibility(View.VISIBLE);
            } else if (fav) {
                badgeView.setText("★");
                badgeView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                badgeView.setVisibility(View.VISIBLE);
            } else if (entry.sources.size() > 1) {
                badgeView.setText(entry.sources.size() + " 源");
                badgeView.setTextColor(LegacyUiTokens.TEXT_MUTED);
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
                row.setPadding(dp(14), dp(8), dp(14), dp(8));

                timeView = new TextView(LegacyPlayerActivity.this);
                row.addView(timeView);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView);

                row.setTag(new TextView[]{timeView, titleView});
            }
            LegacyEpgStore.Program p = focusedChannelPrograms.get(position);
            long now = epgNowMs();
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

    // ── 适配器：搜索弹窗列表（固定 48dp×30dp 台标槽）──────────────────────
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
            TextView monoView;
            ImageView logoView;
            TextView numView;
            TextView titleView;
            TextView groupView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof Object[]) {
                row = (LinearLayout) convertView;
                Object[] holder = (Object[]) row.getTag();
                monoView = (TextView) holder[0];
                logoView = (ImageView) holder[1];
                numView = (TextView) holder[2];
                titleView = (TextView) holder[3];
                groupView = (TextView) holder[4];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(8), dp(10), dp(8));

                FrameLayout slot = new FrameLayout(LegacyPlayerActivity.this);
                LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(dp(48), dp(30));
                slotLp.rightMargin = dp(10);
                row.addView(slot, slotLp);

                monoView = new TextView(LegacyPlayerActivity.this);
                monoView.setGravity(Gravity.CENTER);
                monoView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
                monoView.setTypeface(Typeface.DEFAULT_BOLD);
                monoView.setBackground(LegacyUiTokens.pillPanel(LegacyPlayerActivity.this, LegacyUiTokens.SURFACE_INPUT, 3));
                slot.addView(monoView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                logoView = new ImageView(LegacyPlayerActivity.this);
                logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                slot.addView(logoView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                numView = new TextView(LegacyPlayerActivity.this);
                numView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                numView.setPadding(0, 0, dp(8), 0);
                row.addView(numView);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                groupView = new TextView(LegacyPlayerActivity.this);
                groupView.setTextColor(LegacyUiTokens.TEXT_MUTED);
                groupView.setPadding(dp(8), 0, 0, 0);
                row.addView(groupView);

                row.setTag(new Object[]{monoView, logoView, numView, titleView, groupView});
            }
            monoView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(10.5f));
            numView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(12.5f));
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(14f));
            groupView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));

            LegacyChannelGroup.Entry e = searchResults.get(position);
            monoView.setText(monogramFor(e.title));
            logoLoader.load(logoView, e.logo, monoView);
            numView.setText(Integer.toString(e.number));
            titleView.setText(e.title);
            groupView.setText(e.group);
            return row;
        }
    }

    // ── 适配器：最近观看弹窗列表（对齐主线 RecentChannelsDialog 56dp×36dp）───
    private final class RecentAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return recentModalItems.size();
        }

        @Override
        public Object getItem(int position) {
            return recentModalItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView monoView;
            ImageView logoView;
            TextView titleView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof Object[]) {
                row = (LinearLayout) convertView;
                Object[] holder = (Object[]) row.getTag();
                monoView = (TextView) holder[0];
                logoView = (ImageView) holder[1];
                titleView = (TextView) holder[2];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(8), dp(12), dp(8));

                FrameLayout slot = new FrameLayout(LegacyPlayerActivity.this);
                LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(dp(56), dp(36));
                slotLp.rightMargin = dp(12);
                row.addView(slot, slotLp);

                monoView = new TextView(LegacyPlayerActivity.this);
                monoView.setGravity(Gravity.CENTER);
                monoView.setTextColor(LegacyUiTokens.TEXT_SECONDARY);
                monoView.setTypeface(Typeface.DEFAULT_BOLD);
                monoView.setBackground(LegacyUiTokens.pillPanel(LegacyPlayerActivity.this, LegacyUiTokens.SURFACE_INPUT, 3));
                slot.addView(monoView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                logoView = new ImageView(LegacyPlayerActivity.this);
                logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                slot.addView(logoView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                row.setTag(new Object[]{monoView, logoView, titleView});
            }
            LegacyChannelGroup.Entry e = recentModalItems.get(position);
            boolean playing = currentEntry() == e;
            monoView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
            monoView.setText(monogramFor(e.title));
            logoLoader.load(logoView, e.logo, monoView);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(15.5f));
            titleView.setText(e.number + ". " + e.title);
            titleView.setTextColor(playing ? LegacyUiTokens.ACCENT_PLAYING : LegacyUiTokens.TEXT_PRIMARY);
            titleView.setTypeface(playing ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            return row;
        }
    }

    // ── 适配器：右侧七大类二级设置列表（含胶囊开关与摘要两行风格）─────────
    private static final class SettingsRow {
        static final int TYPE_ROOT = 0;
        static final int TYPE_TOGGLE = 1;
        static final int TYPE_CHOICE = 2;

        static final int ACT_NONE = 0;
        static final int ACT_OPEN_GENERAL = 1;
        static final int ACT_OPEN_PLAYLISTS = 2;
        static final int ACT_OPEN_EPG = 3;
        static final int ACT_OPEN_APPEARANCE = 4;
        static final int ACT_OPEN_PLAYBACK = 5;
        static final int ACT_OPEN_REMOTE = 6;
        static final int ACT_OPEN_ABOUT = 7;

        static final int ACT_AUTO_START = 10;
        static final int ACT_RESUME_LAST = 11;
        static final int ACT_SLEEP_TIMER = 12;
        static final int ACT_DOUBLE_BACK_EXIT = 13;
        static final int ACT_SETUP = 14;
        static final int ACT_RESET_DEFAULTS = 15;
        static final int ACT_SEARCH = 16;
        static final int ACT_RECENT = 17;
        static final int ACT_REFRESH_PLAYLIST = 18;
        static final int ACT_REFRESH_EPG = 19;
        static final int ACT_EPG_OFFSET = 20;
        static final int ACT_UI_SCALE = 21;
        static final int ACT_INFO_TIMEOUT = 22;
        static final int ACT_SHOW_INFO_ON_ZAP = 23;
        static final int ACT_CLOCK = 24;
        static final int ACT_SHOW_FAV_GROUP = 25;
        static final int ACT_SHOW_ALL_GROUP = 26;
        static final int ACT_CLEAR_LOGOS = 27;
        static final int ACT_SOURCE = 28;
        static final int ACT_FAVORITE = 29;
        static final int ACT_ASPECT = 30;
        static final int ACT_REMOTE_UPDOWN = 31;
        static final int ACT_REMOTE_OK = 32;
        static final int ACT_REMOTE_DIGITS = 33;
        static final int ACT_REMOTE_CHANNEL_KEYS = 34;
        static final int ACT_REMOTE_RESET = 35;
        static final int ACT_AUTO_CHECK_UPDATE = 36;
        static final int ACT_UPDATE = 37;

        final int id;
        final String title;
        final String summary;
        final String value;
        final int type;
        final boolean checked;
        boolean accentSummary = false;

        SettingsRow(int id, String title, String summary, String value, int type, boolean checked) {
            this.id = id;
            this.title = title;
            this.summary = summary;
            this.value = value;
            this.type = type;
            this.checked = checked;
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
            TextView summaryView;
            TextView valueView;
            View switchView;
            TextView chevronView;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof Object[]) {
                row = (LinearLayout) convertView;
                Object[] holder = (Object[]) row.getTag();
                titleView = (TextView) holder[0];
                summaryView = (TextView) holder[1];
                valueView = (TextView) holder[2];
                switchView = (View) holder[3];
                chevronView = (TextView) holder[4];
            } else {
                row = new LinearLayout(LegacyPlayerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(11), dp(14), dp(11));

                LinearLayout leftCol = new LinearLayout(LegacyPlayerActivity.this);
                leftCol.setOrientation(LinearLayout.VERTICAL);

                titleView = new TextView(LegacyPlayerActivity.this);
                titleView.setTextColor(LegacyUiTokens.TEXT_PRIMARY);
                titleView.setSingleLine(true);
                titleView.setEllipsize(TextUtils.TruncateAt.END);
                leftCol.addView(titleView);

                summaryView = new TextView(LegacyPlayerActivity.this);
                summaryView.setSingleLine(true);
                summaryView.setEllipsize(TextUtils.TruncateAt.END);
                summaryView.setPadding(0, dp(2), 0, 0);
                leftCol.addView(summaryView);

                row.addView(leftCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                valueView = new TextView(LegacyPlayerActivity.this);
                valueView.setTextColor(LegacyUiTokens.BRAND_LITE_BLUE);
                valueView.setPadding(dp(8), 0, 0, 0);
                row.addView(valueView);

                switchView = new View(LegacyPlayerActivity.this);
                LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(38), dp(20));
                swLp.leftMargin = dp(8);
                row.addView(switchView, swLp);

                chevronView = new TextView(LegacyPlayerActivity.this);
                chevronView.setText("›");
                chevronView.setTextColor(LegacyUiTokens.TEXT_MUTED);
                chevronView.setPadding(dp(8), 0, 0, 0);
                row.addView(chevronView);

                row.setTag(new Object[]{titleView, summaryView, valueView, switchView, chevronView});
            }

            SettingsRow item = settingsRows.get(position);
            titleView.setText(item.title);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(item.type == SettingsRow.TYPE_ROOT ? 15.5f : 14.5f));
            titleView.setTypeface(item.type == SettingsRow.TYPE_ROOT ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

            if (item.summary != null && !item.summary.isEmpty()) {
                summaryView.setText(item.summary);
                summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(11.5f));
                summaryView.setTextColor(item.accentSummary ? LegacyUiTokens.BRAND_LITE_BLUE : LegacyUiTokens.TEXT_MUTED);
                summaryView.setVisibility(View.VISIBLE);
            } else {
                summaryView.setVisibility(View.GONE);
            }

            if (item.type == SettingsRow.TYPE_ROOT) {
                valueView.setVisibility(View.GONE);
                switchView.setVisibility(View.GONE);
                chevronView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(18f));
                chevronView.setVisibility(View.VISIBLE);
            } else if (item.type == SettingsRow.TYPE_TOGGLE) {
                valueView.setVisibility(View.GONE);
                chevronView.setVisibility(View.GONE);
                switchView.setBackground(LegacyUiTokens.toggleCapsule(LegacyPlayerActivity.this, item.checked));
                switchView.setVisibility(View.VISIBLE);
            } else {
                switchView.setVisibility(View.GONE);
                chevronView.setVisibility(View.GONE);
                valueView.setText(item.value == null ? "" : item.value);
                valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(13f));
                valueView.setVisibility(View.VISIBLE);
            }
            return row;
        }
    }
}
