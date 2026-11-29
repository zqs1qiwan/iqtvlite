package tv.iqtvlite.legacy;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;

/**
 * 与主线 `TvDesignTokens` / `NativeChannelDrawerView` 1:1 对齐的视觉色板与 API 17+ 原生 Drawable 工具。
 */
public final class LegacyUiTokens {
    public static final int BG_DEEP = Color.parseColor("#0A0D12");
    public static final int SURFACE_OBSIDIAN = Color.parseColor("#0F131A");
    public static final int SURFACE_DRAWER = Color.parseColor("#EB0F131A");
    public static final int SURFACE_EPG_PANE = Color.parseColor("#9E0F131A");
    public static final int SURFACE_SETTINGS = Color.parseColor("#F00F131A");
    public static final int SURFACE_BANNER_ZAP = Color.parseColor("#B20F131A");
    public static final int SURFACE_BANNER_MANUAL = Color.parseColor("#EB0F131A");
    public static final int SURFACE_ELEVATED = Color.parseColor("#171D27");
    public static final int SURFACE_INPUT = Color.parseColor("#1D2532");

    public static final int FOCUS_SURFACE = Color.parseColor("#24FFFFFF");
    public static final int ACCENT_PLAYING = Color.parseColor("#2F6BFF");
    public static final int BRAND_LITE_BLUE = Color.parseColor("#7AA7FF");

    public static final int TEXT_PRIMARY = Color.parseColor("#F3F6FA");
    public static final int TEXT_SECONDARY = Color.parseColor("#A8B3C4");
    public static final int TEXT_MUTED = Color.parseColor("#6E7A8D");
    public static final int DIVIDER = Color.parseColor("#242E3E");
    public static final int TRACK_BG = Color.parseColor("#2AFFFFFF");
    public static final int BADGE_BG = Color.parseColor("#29FFFFFF");

    private LegacyUiTokens() {}

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            ctx.getResources().getDisplayMetrics()
        ));
    }

    public static GradientDrawable cardPanel(Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(SURFACE_ELEVATED);
        d.setCornerRadius(dp(ctx, 2));
        d.setStroke(Math.max(1, dp(ctx, 1)), DIVIDER);
        return d;
    }

    public static GradientDrawable pillPanel(Context ctx, int bgColor, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bgColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    /** 与主线 NativeChannelDrawerView 相同的 6dp 圆角对称磨砂焦点框（无橙色系统框）。 */
    public static StateListDrawable focusRowRoundedBg(Context ctx) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(FOCUS_SURFACE);
        focused.setCornerRadius(dp(ctx, 6));
        InsetDrawable insetFocused = new InsetDrawable(focused, dp(ctx, 6), dp(ctx, 1), dp(ctx, 6), dp(ctx, 1));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, insetFocused);
        states.addState(new int[]{android.R.attr.state_selected}, insetFocused);
        states.addState(new int[]{android.R.attr.state_pressed}, insetFocused);
        states.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    public static StateListDrawable focusRowBg() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(FOCUS_SURFACE));
        states.addState(new int[]{android.R.attr.state_selected}, new ColorDrawable(FOCUS_SURFACE));
        states.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(FOCUS_SURFACE));
        states.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    public static StateListDrawable focusButtonBg(Context ctx, int normalColor, int focusedColor) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(focusedColor);
        focused.setCornerRadius(dp(ctx, 2));
        focused.setStroke(dp(ctx, 2), Color.WHITE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(normalColor);
        normal.setCornerRadius(dp(ctx, 2));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }
}
