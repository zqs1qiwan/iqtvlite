package com.cjlhll.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class PlaybackErrorScreenState(
    val channelTitle: String,
    val code: String,
    val detail: String,
    val language: AppLang,
)

@Composable
internal fun PlaybackErrorScreen(error: PlaybackErrorScreenState) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black).testTag("playback_error_screen"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = AppStrings.tr(error.language, "无法播放 · ${error.channelTitle}", "Playback Failed · ${error.channelTitle}"),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = TvDesignTokens.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(error.detail, Modifier.padding(top = 8.dp), color = TvDesignTokens.TextSecondary, fontSize = 14.sp)
            Text(error.code, Modifier.padding(top = 8.dp), color = TvDesignTokens.BrandLiteBlue, fontSize = 12.5.sp)
            Text(
                text = AppStrings.tr(error.language, "按 上/下 切换频道 · 按 左 键打开频道列表", "Press Up/Down to switch channel · Left for channel list"),
                modifier = Modifier.padding(top = 12.dp),
                color = TvDesignTokens.TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}
