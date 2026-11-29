package com.cjlhll.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

private val SEARCH_KEYPAD_ROWS = listOf(
    listOf("A", "B", "C", "D", "E", "F", "G", "H", "I"),
    listOf("J", "K", "L", "M", "N", "O", "P", "Q", "R"),
    listOf("S", "T", "U", "V", "W", "X", "Y", "Z", "0"),
    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9"),
)

/**
 * 电视端极简频道搜索浮层（支持拼音首字母、台名关键词与频道号直达）。
 * 左侧为遥控友好的 A–Z / 0–9 九宫/矩阵点击键盘，右侧实时呈现匹配频道并支持 OK 立即切台。
 */
@Composable
fun ChannelSearchDialog(
    visible: Boolean,
    groups: List<ChannelGroup>,
    channelNumbers: Map<String, Int>,
    lang: AppLang,
    textScale: Float,
    onSelect: (ChannelSearchResult) -> Unit,
    onClose: () -> Unit,
) {
    if (!visible) return
    fun t(zh: String, en: String) = if (lang == AppLang.EN) en else zh

    var query by remember { mutableStateOf("") }
    val firstKeyRequester = remember { FocusRequester() }
    val results = remember(query, groups, channelNumbers) {
        if (query.isBlank()) {
            groups.take(40).mapIndexed { idx, g ->
                val ch = g.defaultChannel
                ChannelSearchResult(idx, ch, channelNumbers[ch.url] ?: (idx + 1))
            }
        } else {
            ChannelSearchEngine.search(groups, channelNumbers, query, limit = 60)
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            query = ""
            runCatching { firstKeyRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB3070A10))
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Back) {
                    onClose()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .fillMaxHeight(0.76f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xF5111722))
                .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(16.dp))
                .padding(22.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 左栏：搜索词展示 + 遥控数字/字母矩阵键盘
            Column(
                modifier = Modifier
                    .width(410.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = t("搜索频道（拼音首字母 / 台号 / 台名）", "Search Channels (Initials / Number / Name)"),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = (15.5f * textScale).sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = TvDesignTokens.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF1A2230))
                            .border(1.dp, Color(0x455C98FF), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = query.ifEmpty { t("例如：BJWS（北京卫视）、CCTV5、16", "e.g. CCTV5, NEWS, 16") },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = (14.5f * textScale).sp,
                                fontWeight = if (query.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (query.isNotEmpty()) Color.White else TvDesignTokens.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SEARCH_KEYPAD_ROWS.forEachIndexed { rowIdx, rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowKeys.forEachIndexed { colIdx, label ->
                                val req = if (rowIdx == 0 && colIdx == 0) firstKeyRequester else null
                                SearchKeyTile(
                                    label = label,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp),
                                    focusRequester = req,
                                    onClick = { if (query.length < 24) query += label },
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SearchKeyTile(
                            label = t("退格", "Del"),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            onClick = { if (query.isNotEmpty()) query = query.dropLast(1) },
                        )
                        SearchKeyTile(
                            label = t("清空", "Clear"),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            onClick = { query = "" },
                        )
                        SearchKeyTile(
                            label = t("关闭", "Close"),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            onClick = onClose,
                        )
                    }
                }
            }

            // 右栏：实时搜索结果
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x800B1018))
                    .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                Text(
                    text = if (query.isBlank()) {
                        t("全部频道快捷直达（共 ${groups.size} 台）", "Quick Tune (${groups.size} channels)")
                    } else {
                        t("匹配结果（${results.size}）", "Matches (${results.size})")
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = (13f * textScale).sp),
                    color = TvDesignTokens.TextSecondary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (results.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = t("未找到匹配频道", "No matching channels"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TvDesignTokens.TextMuted,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(results, key = { "${it.groupIndex}_${it.channel.url}" }) { item ->
                            SearchResultRow(
                                item = item,
                                textScale = textScale,
                                onClick = { onSelect(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchKeyTile(
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val mod = modifier
        .clip(RoundedCornerShape(8.dp))
        .background(if (focused) BrandFocus.FocusBgColor else Color(0x1CFFFFFF))
        .border(
            width = if (focused) 1.5.dp else 1.dp,
            color = if (focused) Color(0x99FFFFFF) else Color(0x18FFFFFF),
            shape = RoundedCornerShape(8.dp),
        )
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .onFocusChanged { focused = it.isFocused }
        .focusable()
        .clickable(onClick = onClick)

    Box(modifier = mod, contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (focused) Color.White else TvDesignTokens.TextPrimary,
        )
    }
}

@Composable
private fun SearchResultRow(
    item: ChannelSearchResult,
    textScale: Float,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) BrandFocus.FocusBgColor else Color(0x12FFFFFF))
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color(0x88FFFFFF) else Color(0x12FFFFFF),
                shape = RoundedCornerShape(8.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (focused) BrandFocus.BlueColor else Color(0x285C98FF))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                text = item.channelNumber.toString(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = (12f * textScale).sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color.White,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = item.channel.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = (14.5f * textScale).sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (focused) Color.White else TvDesignTokens.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        item.channel.group?.takeIf { it.isNotBlank() }?.let { grp ->
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = grp,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (11.5f * textScale).sp),
                color = TvDesignTokens.TextMuted,
                maxLines = 1,
            )
        }
    }
}
