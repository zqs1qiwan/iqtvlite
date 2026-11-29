package com.cjlhll.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelSearchEngineTest {
    private fun makeGroups(): List<ChannelGroup> {
        val channels = listOf(
            Channel(title = "CCTV-1 综合", url = "http://ex/1", group = "央视频道"),
            Channel(title = "CCTV-5 体育", url = "http://ex/5", group = "央视频道"),
            Channel(title = "北京卫视", url = "http://ex/bj", group = "卫视频道"),
            Channel(title = "湖南卫视4K", url = "http://ex/hn", group = "卫视频道"),
            Channel(title = "CCTV-16 奥林匹克", url = "http://ex/16", group = "央视频道"),
        )
        return channels.map { ch ->
            ChannelGroup(
                key = ch.url,
                displayTitle = ch.title,
                logoUrl = null,
                group = ch.group,
                variants = listOf(ChannelVariant(ch, "")),
                defaultVariantIndex = 0,
            )
        }
    }

    @Test
    fun pinyinInitialsMatchChineseSatelliteChannels() {
        val groups = makeGroups()
        val numbers = groups.mapIndexed { i, g -> g.defaultChannel.url to (i + 1) }.toMap()

        val bj = ChannelSearchEngine.search(groups, numbers, "bjws")
        assertTrue(bj.isNotEmpty())
        assertEquals("北京卫视", bj.first().channel.title)

        val hn = ChannelSearchEngine.search(groups, numbers, "HNWS")
        assertTrue(hn.isNotEmpty())
        assertEquals("湖南卫视4K", hn.first().channel.title)
    }

    @Test
    fun keywordAndNumberSearchRankExactFirst() {
        val groups = makeGroups()
        val numbers = groups.mapIndexed { i, g -> g.defaultChannel.url to (i + 1) }.toMap()

        val cctv5 = ChannelSearchEngine.search(groups, numbers, "cctv5")
        assertEquals("CCTV-5 体育", cctv5.first().channel.title)

        val exactNum = ChannelSearchEngine.search(groups, numbers, "5")
        assertEquals(5, exactNum.first().channelNumber)
        assertEquals("CCTV-16 奥林匹克", exactNum.first().channel.title)

        val grp = ChannelSearchEngine.search(groups, numbers, "卫视频道")
        assertEquals(2, grp.size)
        assertTrue(ChannelSearchEngine.search(groups, numbers, "   ").isEmpty())
    }
}
