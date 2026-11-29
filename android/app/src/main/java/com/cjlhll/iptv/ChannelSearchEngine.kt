package com.cjlhll.iptv

import java.nio.charset.Charset
import java.util.Locale

data class ChannelSearchResult(
    val groupIndex: Int,
    val channel: Channel,
    val channelNumber: Int,
)

/**
 * 频道极速搜索引擎（纯 Kotlin，Android-free）。
 *
 * 支持：
 * 1. 频道号精准 / 前缀匹配（如 `"16"`）；
 * 2. 频道名与分组名大小写不敏感子串（如 `"cctv5"`、`"体育"`）；
 * 3. 中文拼音首字母匹配（如 `"bjws"` → `"北京卫视"`，`"hnws"` → `"湖南卫视"`）。
 */
object ChannelSearchEngine {
    private val gb2312Charset: Charset? = runCatching { Charset.forName("GB2312") }.getOrNull()

    private val boundarySecPos = intArrayOf(
        1601, 1637, 1833, 2078, 2274, 2302, 2433, 2594,
        2787, 3106, 3212, 3472, 3635, 3722, 3730, 3858,
        4027, 4086, 4390, 4558, 4684, 4925, 5249, 5590,
    )
    private val boundaryLetters = charArrayOf(
        'a', 'b', 'c', 'd', 'e', 'f', 'g',
        'h', 'j', 'k', 'l', 'm', 'n', 'o',
        'p', 'q', 'r', 's', 't', 'w', 'x', 'y', 'z',
    )

    private val extraHanziInitials: Map<Char, Char> = mapOf(
        '粤' to 'y', '港' to 'g', '澳' to 'a', '翡' to 'f', '翠' to 'c',
        '睛' to 'j', '寰' to 'h', '纬' to 'w', '凤' to 'f', '凰' to 'h',
        '戏' to 'x', '剧' to 'j', '综' to 'z', '艺' to 'y', '频' to 'p',
        '视' to 's', '台' to 't', '纪' to 'j', '实' to 's', '体' to 't',
        '育' to 'y', '科' to 'k', '教' to 'j', '财' to 'c', '经' to 'j',
        '少' to 's', '儿' to 'e', '新' to 'x', '闻' to 'w', '乐' to 'l',
        '靓' to 'l', '炫' to 'x', '重' to 'c', '庆' to 'q', '藏' to 'z',
        '广' to 'g', '厦' to 'x', '鹭' to 'l', '闽' to 'm', '赣' to 'g',
    )

    fun charPinyinInitial(ch: Char): Char? {
        if (ch.isLetterOrDigit() && ch.code < 128) return ch.lowercaseChar()
        extraHanziInitials[ch]?.let { return it }
        val cs = gb2312Charset ?: return null
        val bytes = ch.toString().toByteArray(cs)
        if (bytes.size != 2) return null
        val sec = (bytes[0].toInt() and 0xFF) - 160
        val pos = (bytes[1].toInt() and 0xFF) - 160
        val code = sec * 100 + pos
        if (code < boundarySecPos[0] || code >= boundarySecPos.last()) return null
        for (i in boundaryLetters.indices) {
            if (code >= boundarySecPos[i] && code < boundarySecPos[i + 1]) {
                return boundaryLetters[i]
            }
        }
        return null
    }

    fun pinyinInitials(text: String): String {
        if (text.isBlank()) return ""
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val mapped = charPinyinInitial(ch)
            if (mapped != null) sb.append(mapped)
        }
        return sb.toString()
    }

    fun search(
        groups: List<ChannelGroup>,
        channelNumbers: Map<String, Int>,
        query: String,
        limit: Int = 60,
    ): List<ChannelSearchResult> {
        val raw = query.trim()
        if (raw.isEmpty() || groups.isEmpty()) return emptyList()
        val lower = raw.lowercase(Locale.US)
        val compact = lower.filter { it.isLetterOrDigit() }

        val scored = ArrayList<Pair<Int, ChannelSearchResult>>()
        for (idx in groups.indices) {
            val g = groups[idx]
            val ch = g.defaultChannel
            val num = channelNumbers[ch.url] ?: (idx + 1)
            val numStr = num.toString()
            val titleLower = ch.title.lowercase(Locale.US)
            val titleCompact = titleLower.filter { it.isLetterOrDigit() }
            val py by lazy(LazyThreadSafetyMode.NONE) { pinyinInitials(ch.title) }
            val groupLower = (ch.group ?: g.group).orEmpty().lowercase(Locale.US)

            val score = when {
                numStr == lower -> 100
                numStr.startsWith(lower) -> 92
                titleLower.startsWith(lower) -> 88
                compact.isNotEmpty() && titleCompact.startsWith(compact) -> 84
                compact.isNotEmpty() && py.startsWith(compact) -> 78
                titleLower.contains(lower) -> 72
                compact.isNotEmpty() && titleCompact.contains(compact) -> 66
                compact.isNotEmpty() && py.contains(compact) -> 60
                groupLower.contains(lower) -> 45
                else -> 0
            }
            if (score > 0) {
                scored.add(score to ChannelSearchResult(idx, ch, num))
            }
        }
        scored.sortWith(compareByDescending<Pair<Int, ChannelSearchResult>> { it.first }.thenBy { it.second.channelNumber })
        return scored.take(limit).map { it.second }
    }
}
