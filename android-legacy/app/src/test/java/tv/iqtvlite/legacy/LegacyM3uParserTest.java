package tv.iqtvlite.legacy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.junit.Assert;
import org.junit.Test;

public class LegacyM3uParserTest {
    private static final Charset UTF8 = Charset.forName("UTF-8");

    @Test
    public void parsesExtM3uHeadersLogosTvgIdsAndEpgUrl() {
        String sample = "#EXTM3U url-tvg=\"https://epg.example/guide.xml.gz\"\n"
            + "#EXTINF:-1 tvg-id=\"cctv1\" tvg-name=\"CCTV1\" tvg-logo=\"https://img.example/c1.png\" group-title=\"央视频道\" http-user-agent=\"CustomUA\",CCTV-1\n"
            + "http://example.com/cctv1.m3u8|Referer=https://ref.example/\n";
        Assert.assertEquals("https://epg.example/guide.xml.gz", LegacyM3uParser.extractEpgUrl(sample));

        List<LegacyChannel> list = LegacyM3uParser.parse(sample);
        Assert.assertEquals(1, list.size());
        LegacyChannel ch = list.get(0);
        Assert.assertEquals("CCTV-1", ch.title);
        Assert.assertEquals("央视频道", ch.group);
        Assert.assertEquals("http://example.com/cctv1.m3u8", ch.url);
        Assert.assertEquals("CustomUA", ch.userAgent);
        Assert.assertEquals("https://ref.example/", ch.referer);
        Assert.assertEquals("https://img.example/c1.png", ch.logo);
        Assert.assertEquals("cctv1", ch.tvgId);
        Assert.assertEquals("CCTV1", ch.tvgName);
    }

    @Test
    public void parsesTxtGenreFormat() {
        String txt = "卫视频道,#genre#\n北京卫视,http://example.com/bj.m3u8\n湖南卫视,http://example.com/hn.m3u8\n";
        List<LegacyChannel> list = LegacyM3uParser.parse(txt);
        Assert.assertEquals(2, list.size());
        Assert.assertEquals("卫视频道", list.get(0).group);
        Assert.assertEquals("北京卫视", list.get(0).title);
        Assert.assertEquals("http://example.com/hn.m3u8", list.get(1).url);
    }

    @Test
    public void mergesDuplicateTitlesAndBuildsFavoriteTabs() {
        String sample = "#EXTM3U\n"
            + "#EXTINF:-1 tvg-logo=\"https://img.example/c1.png\" group-title=\"央视\",CCTV-1\nhttp://a.example/1.m3u8\n"
            + "#EXTINF:-1 group-title=\"央视\",CCTV-1\nhttp://b.example/1.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",北京卫视\nhttp://c.example/bj.m3u8\n";
        List<LegacyChannel> raw = LegacyM3uParser.parse(sample);
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(raw, Collections.singleton("北京卫视"));

        Assert.assertEquals(2, model.allEntries.size());
        Assert.assertEquals(2, model.allEntries.get(0).sources.size());
        Assert.assertEquals("https://img.example/c1.png", model.allEntries.get(0).logo);
        Assert.assertEquals(1, model.allEntries.get(0).number);
        Assert.assertEquals(2, model.allEntries.get(1).number);

        Assert.assertEquals(4, model.tabs.size());
        Assert.assertEquals(LegacyChannelGroup.TAB_FAVORITES, model.tabs.get(0).type);
        Assert.assertEquals(1, model.tabs.get(0).entries.size());
        Assert.assertEquals("北京卫视", model.tabs.get(0).entries.get(0).title);
        Assert.assertEquals("全部频道", model.tabs.get(1).title);
        Assert.assertEquals("央视", model.tabs.get(2).title);
        Assert.assertEquals("卫视", model.tabs.get(3).title);
    }

    @Test
    public void parsesPlainAndGzipXmltvAndMatchesNowNext() throws Exception {
        long t0 = LegacyEpgStore.parseXmltvTime("20261129140000 +0800");
        long t1 = LegacyEpgStore.parseXmltvTime("20261129150000 +0800");
        long t2 = LegacyEpgStore.parseXmltvTime("20261129160000 +0800");
        long now = (t0 + t1) / 2L;
        Assert.assertTrue(t0 > 0 && t1 > t0 && t2 > t1);

        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<tv>"
            + "<channel id=\"c1\"><display-name>CCTV-1 综合</display-name></channel>"
            + "<programme start=\"20261129140000 +0800\" stop=\"20261129150000 +0800\" channel=\"c1\"><title>新闻直播间</title></programme>"
            + "<programme start=\"20261129150000 +0800\" stop=\"20261129160000 +0800\" channel=\"c1\"><title>今日说法</title></programme>"
            + "</tv>";

        ByteArrayOutputStream gzOut = new ByteArrayOutputStream();
        GZIPOutputStream gzos = new GZIPOutputStream(gzOut);
        gzos.write(xml.getBytes(UTF8));
        gzos.close();

        LegacyEpgStore plain = LegacyEpgStore.parseStream(new ByteArrayInputStream(xml.getBytes(UTF8)), now);
        LegacyEpgStore gzipped = LegacyEpgStore.parseStream(new ByteArrayInputStream(gzOut.toByteArray()), now);

        for (LegacyEpgStore store : new LegacyEpgStore[]{plain, gzipped}) {
            Assert.assertEquals(1, store.channelCount());
            LegacyEpgStore.NowNext nn = store.lookup("", "", "CCTV-1 综合", now);
            Assert.assertNotNull(nn);
            Assert.assertNotNull(nn.current);
            Assert.assertNotNull(nn.next);
            Assert.assertEquals("新闻直播间", nn.current.title);
            Assert.assertEquals("今日说法", nn.next.title);
        }
    }

    @Test
    public void comparesLegacyVersionStrings() {
        Assert.assertTrue(LegacyUpdater.isNewer("v0.3.5", "0.3.4-legacy"));
        Assert.assertTrue(LegacyUpdater.isNewer("v0.4.0-legacy", "0.3.9-legacy"));
        Assert.assertFalse(LegacyUpdater.isNewer("v0.3.4", "0.3.4-legacy"));
        Assert.assertFalse(LegacyUpdater.isNewer("v0.3.3", "0.3.4-legacy"));
    }

    @Test
    public void searchesChannelsAndReturnsEpgScheduleList() throws Exception {
        String sample = "#EXTM3U\n"
            + "#EXTINF:-1 group-title=\"央视\",CCTV-1 综合\nhttp://a.example/1.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",北京卫视\nhttp://b.example/bj.m3u8\n";
        LegacyChannelGroup.Model model = LegacyChannelGroup.build(
            LegacyM3uParser.parse(sample),
            Collections.<String>emptySet(),
            Collections.singletonList("北京卫视")
        );
        Assert.assertEquals("最近观看", model.tabs.get(1).title);
        Assert.assertEquals(1, LegacyChannelGroup.search(model.allEntries, "2").size());
        Assert.assertEquals("北京卫视", LegacyChannelGroup.search(model.allEntries, "北京").get(0).title);

        long now = LegacyEpgStore.parseXmltvTime("20261129143000 +0800");
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<tv><programme start=\"20261129140000 +0800\" stop=\"20261129150000 +0800\" channel=\"CCTV-1 综合\"><title>新闻</title></programme></tv>";
        LegacyEpgStore store = LegacyEpgStore.parseStream(new ByteArrayInputStream(xml.getBytes(UTF8)), now);
        Assert.assertEquals(1, store.programsFor("", "", "CCTV-1 综合").size());

        Assert.assertEquals("v0.3.5", LegacyUpdater.extractTagFromRedirectOrHtml("https://github.com/zqs1qiwan/iqtvlite/releases/tag/v0.3.5", ""));
        Assert.assertEquals("v0.3.4", LegacyUpdater.extractTagFromRedirectOrHtml("https://github.com/zqs1qiwan/iqtvlite/releases/latest", "<a href=\"/zqs1qiwan/iqtvlite/releases/tag/v0.3.4\">v0.3.4</a>"));

        int[] bogusSquare = LegacyAspectMath.computeDimensions(LegacyPrefs.ASPECT_AUTO, 1920, 1080, 1080, 1080);
        Assert.assertEquals(1920, bogusSquare[0]);
        Assert.assertEquals(1080, bogusSquare[1]);

        int[] fourByThree = LegacyAspectMath.computeDimensions(LegacyPrefs.ASPECT_4_3, 1920, 1080, 1920, 1080);
        Assert.assertEquals(1440, fourByThree[0]);
        Assert.assertEquals(1080, fourByThree[1]);
    }

    @Test
    public void matchesDigitsAndRespectsGroupVisibilityFlags() {
        String sample = "#EXTM3U\n"
            + "#EXTINF:-1 group-title=\"央视\",CCTV-1\nhttp://a.example/1.m3u8\n"
            + "#EXTINF:-1 group-title=\"央视\",CCTV-2\nhttp://a.example/2.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",湖南卫视\nhttp://b.example/hn.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",浙江卫视\nhttp://b.example/zj.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",北京卫视\nhttp://b.example/bj.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",东方卫视\nhttp://b.example/df.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",江苏卫视\nhttp://b.example/js.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",广东卫视\nhttp://b.example/gd.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",深圳卫视\nhttp://b.example/sz.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视\",安徽卫视\nhttp://b.example/ah.m3u8\n";
        List<LegacyChannel> raw = LegacyM3uParser.parse(sample);

        LegacyChannelGroup.Model hiddenFavAll = LegacyChannelGroup.build(
            raw,
            Collections.singleton("CCTV-1"),
            Collections.<String>emptyList(),
            false,
            false
        );
        for (LegacyChannelGroup.Tab t : hiddenFavAll.tabs) {
            Assert.assertNotEquals(LegacyChannelGroup.TAB_FAVORITES, t.type);
            Assert.assertNotEquals(LegacyChannelGroup.TAB_ALL, t.type);
        }

        List<LegacyChannelGroup.Entry> digitMatches = LegacyChannelGroup.matchDigits(hiddenFavAll.allEntries, "1", 5);
        Assert.assertEquals(2, digitMatches.size());
        Assert.assertEquals(1, digitMatches.get(0).number);
        Assert.assertEquals(10, digitMatches.get(1).number);
    }

    @Test
    public void extractsM3uAndPipeHeadersWithUrlPriorityAndGlobalFallback() {
        String sample = "#EXTM3U\n"
            + "#EXTGRP:高清频道\n"
            + "#EXTINF:-1 http-user-agent=\"VLC\" http-referer=\"https://extinf.example/\" http-origin=\"https://extinf-ori.example\" http-cookie=\"a=1\",CCTV-1\n"
            + "#EXTVLCOPT:http-origin=https://vlc-ori.example\n"
            + "#KODIPROP:inputstream.adaptive.stream_headers=X-Token=kodi123\n"
            + "http://stream.example/1.m3u8|User-Agent=\"AliPlayer/1.0\"&Referer=https://pipe-ref.example/\n"
            + "#EXTINF:-1,Plain Channel\n"
            + "http://stream.example/2.m3u8\n";

        List<LegacyChannel> list = LegacyM3uParser.parse(sample);
        Assert.assertEquals(2, list.size());

        LegacyChannel ch1 = list.get(0);
        Assert.assertEquals("高清频道", ch1.group);
        Assert.assertEquals("AliPlayer/1.0", ch1.userAgent);
        Assert.assertEquals("https://pipe-ref.example/", ch1.referer);
        Assert.assertEquals("https://vlc-ori.example", ch1.headers.get("Origin"));
        Assert.assertEquals("a=1", ch1.headers.get("Cookie"));
        Assert.assertEquals("kodi123", ch1.headers.get("X-Token"));

        Map<String, String> resolved1 = LegacyHeaders.resolvePlaybackHeaders(
            ch1,
            "GlobalUA/2.0",
            "Referer: https://global-ref.example/\nOrigin: https://global-ori.example\nX-Extra: yes"
        );
        Assert.assertEquals("AliPlayer/1.0", resolved1.get("User-Agent"));
        Assert.assertEquals("https://pipe-ref.example/", resolved1.get("Referer"));
        Assert.assertEquals("https://vlc-ori.example", resolved1.get("Origin"));
        Assert.assertEquals("yes", resolved1.get("X-Extra"));

        Map<String, String> resolved2 = LegacyHeaders.resolvePlaybackHeaders(
            list.get(1),
            "VLC",
            "referer=https://global-ref.example/\nx-custom: val2"
        );
        Assert.assertEquals(LegacyHeaders.DEFAULT_USER_AGENT, resolved2.get("User-Agent"));
        Assert.assertEquals("https://global-ref.example/", resolved2.get("Referer"));
        Assert.assertEquals("val2", resolved2.get("x-custom"));
    }
}
