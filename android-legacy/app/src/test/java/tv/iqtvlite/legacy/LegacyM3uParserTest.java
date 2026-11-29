package tv.iqtvlite.legacy;

import java.util.List;
import org.junit.Assert;
import org.junit.Test;

public class LegacyM3uParserTest {
    @Test
    public void parsesExtM3uAndPipeHeaders() {
        String sample = "#EXTM3U\n"
            + "#EXTINF:-1 group-title=\"央视频道\" http-user-agent=\"CustomUA\",CCTV-1\n"
            + "http://example.com/cctv1.m3u8|Referer=https://ref.example/\n";
        List<LegacyChannel> list = LegacyM3uParser.parse(sample);
        Assert.assertEquals(1, list.size());
        LegacyChannel ch = list.get(0);
        Assert.assertEquals("CCTV-1", ch.title);
        Assert.assertEquals("央视频道", ch.group);
        Assert.assertEquals("http://example.com/cctv1.m3u8", ch.url);
        Assert.assertEquals("CustomUA", ch.userAgent);
        Assert.assertEquals("https://ref.example/", ch.referer);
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
}
