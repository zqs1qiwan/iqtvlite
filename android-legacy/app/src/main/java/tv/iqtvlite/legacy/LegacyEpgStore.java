package tv.iqtvlite.legacy;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PushbackInputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;
import javax.xml.parsers.SAXParserFactory;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/**
 * 轻量流式 XMLTV EPG 解析与内存查询存储（SAX + 自动识别 GZIP，兼容 Android 4.2+ 与纯 JVM 单测）。
 * 仅保留 [now - 4h, now + 24h] 窗口节目，控制 512MB 老盒子内存占用。
 */
public final class LegacyEpgStore {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final long WINDOW_PAST_MS = 4L * 3600L * 1000L;
    private static final long WINDOW_FUTURE_MS = 24L * 3600L * 1000L;

    public static final class Program {
        public final long startMs;
        public final long stopMs;
        public final String title;

        public Program(long startMs, long stopMs, String title) {
            this.startMs = startMs;
            this.stopMs = stopMs;
            this.title = title;
        }
    }

    public static final class NowNext {
        public final Program current;
        public final Program next;

        public NowNext(Program current, Program next) {
            this.current = current;
            this.next = next;
        }
    }

    private final Map<String, List<Program>> programsByKey;
    private final Map<String, String> aliasToChannelId;

    public LegacyEpgStore(
        Map<String, List<Program>> programsByKey,
        Map<String, String> aliasToChannelId
    ) {
        this.programsByKey = programsByKey;
        this.aliasToChannelId = aliasToChannelId;
    }

    public static LegacyEpgStore empty() {
        return new LegacyEpgStore(
            Collections.<String, List<Program>>emptyMap(),
            Collections.<String, String>emptyMap()
        );
    }

    public int channelCount() {
        return programsByKey.size();
    }

    public NowNext lookup(String tvgId, String tvgName, String title, long nowMs) {
        List<Program> list = findPrograms(tvgId, tvgName, title);
        if (list == null || list.isEmpty()) return null;
        Program cur = null;
        Program nxt = null;
        for (int i = 0; i < list.size(); i++) {
            Program p = list.get(i);
            if (p.startMs <= nowMs && p.stopMs > nowMs) {
                cur = p;
                if (i + 1 < list.size()) nxt = list.get(i + 1);
                break;
            }
            if (p.startMs > nowMs) {
                nxt = p;
                break;
            }
        }
        if (cur == null && nxt == null) return null;
        return new NowNext(cur, nxt);
    }

    public List<Program> programsFor(String tvgId, String tvgName, String title) {
        List<Program> list = findPrograms(tvgId, tvgName, title);
        return list == null ? Collections.<Program>emptyList() : Collections.unmodifiableList(list);
    }

    private List<Program> findPrograms(String tvgId, String tvgName, String title) {
        String k1 = normalize(tvgId);
        if (!k1.isEmpty()) {
            List<Program> direct = programsByKey.get(k1);
            if (direct != null) return direct;
            String mapped = aliasToChannelId.get(k1);
            if (mapped != null && programsByKey.containsKey(mapped)) return programsByKey.get(mapped);
        }
        String k2 = normalize(tvgName);
        if (!k2.isEmpty()) {
            List<Program> direct = programsByKey.get(k2);
            if (direct != null) return direct;
            String mapped = aliasToChannelId.get(k2);
            if (mapped != null && programsByKey.containsKey(mapped)) return programsByKey.get(mapped);
        }
        String k3 = normalize(title);
        if (!k3.isEmpty()) {
            List<Program> direct = programsByKey.get(k3);
            if (direct != null) return direct;
            String mapped = aliasToChannelId.get(k3);
            if (mapped != null && programsByKey.containsKey(mapped)) return programsByKey.get(mapped);
        }
        return null;
    }

    public static String formatTimeRange(Program p) {
        if (p == null) return "";
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        return fmt.format(new Date(p.startMs)) + "-" + fmt.format(new Date(p.stopMs));
    }

    public static LegacyEpgStore fetchFromUrl(String url, long nowMs, File cacheFile) throws Exception {
        OkHttpClient client = Tls12SocketFactory.createHttpClient();
        Request req = new Request.Builder()
            .url(url)
            .header("User-Agent", "IQTVLiteLegacy/1.0")
            .build();
        Response resp = client.newCall(req).execute();
        try {
            if (!resp.isSuccessful() || resp.body() == null) {
                throw new RuntimeException("HTTP " + resp.code());
            }
            LegacyEpgStore store = parseStream(resp.body().byteStream(), nowMs);
            if (cacheFile != null && store.channelCount() > 0) {
                saveCache(store, cacheFile);
            }
            return store;
        } finally {
            resp.close();
        }
    }

    public static LegacyEpgStore parseStream(InputStream rawStream, final long nowMs) throws Exception {
        PushbackInputStream pbis = new PushbackInputStream(rawStream, 2);
        byte[] sig = new byte[2];
        int n = pbis.read(sig);
        if (n > 0) pbis.unread(sig, 0, n);
        InputStream effective = (n == 2 && (sig[0] & 0xFF) == 0x1F && (sig[1] & 0xFF) == 0x8B)
            ? new GZIPInputStream(pbis)
            : pbis;

        final long winStart = nowMs - WINDOW_PAST_MS;
        final long winEnd = nowMs + WINDOW_FUTURE_MS;
        final Map<String, List<Program>> programs = new HashMap<String, List<Program>>();
        final Map<String, String> aliases = new HashMap<String, String>();

        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.newSAXParser().parse(new InputSource(new InputStreamReader(effective, UTF8)), new DefaultHandler() {
            private String currentChannelId = "";
            private String progChannelId = "";
            private long progStart = -1L;
            private long progStop = -1L;
            private boolean inDisplayName = false;
            private boolean inTitle = false;
            private final StringBuilder textBuf = new StringBuilder();

            @Override
            public void startElement(String uri, String localName, String qName, Attributes attrs) {
                String tag = qName == null ? "" : qName.toLowerCase(Locale.US);
                if ("channel".equals(tag)) {
                    currentChannelId = normalize(attrs.getValue("id"));
                } else if ("display-name".equals(tag) && !currentChannelId.isEmpty()) {
                    inDisplayName = true;
                    textBuf.setLength(0);
                } else if ("programme".equals(tag)) {
                    progChannelId = normalize(attrs.getValue("channel"));
                    progStart = parseXmltvTime(attrs.getValue("start"));
                    progStop = parseXmltvTime(attrs.getValue("stop"));
                    if (progStop <= progStart && progStart > 0) {
                        progStop = progStart + 30L * 60L * 1000L;
                    }
                } else if ("title".equals(tag) && !progChannelId.isEmpty() && progStart > 0 && progStop >= winStart && progStart <= winEnd) {
                    inTitle = true;
                    textBuf.setLength(0);
                }
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                if (inDisplayName || inTitle) {
                    textBuf.append(ch, start, length);
                }
            }

            @Override
            public void endElement(String uri, String localName, String qName) {
                String tag = qName == null ? "" : qName.toLowerCase(Locale.US);
                if ("display-name".equals(tag) && inDisplayName) {
                    String alias = normalize(textBuf.toString());
                    if (!alias.isEmpty() && !currentChannelId.isEmpty()) {
                        aliases.put(alias, currentChannelId);
                    }
                    inDisplayName = false;
                } else if ("channel".equals(tag)) {
                    currentChannelId = "";
                } else if ("title".equals(tag) && inTitle) {
                    String title = textBuf.toString().replace('\t', ' ').replace('\n', ' ').trim();
                    if (!title.isEmpty() && !progChannelId.isEmpty() && progStart > 0 && progStop >= winStart && progStart <= winEnd) {
                        List<Program> bucket = programs.get(progChannelId);
                        if (bucket == null) {
                            bucket = new ArrayList<Program>();
                            programs.put(progChannelId, bucket);
                        }
                        bucket.add(new Program(progStart, progStop, title));
                    }
                    inTitle = false;
                } else if ("programme".equals(tag)) {
                    progChannelId = "";
                    progStart = -1L;
                    progStop = -1L;
                    inTitle = false;
                }
            }
        });

        for (List<Program> list : programs.values()) {
            Collections.sort(list, new Comparator<Program>() {
                @Override
                public int compare(Program a, Program b) {
                    return a.startMs < b.startMs ? -1 : (a.startMs == b.startMs ? 0 : 1);
                }
            });
        }
        return new LegacyEpgStore(programs, aliases);
    }

    public static void saveCache(LegacyEpgStore store, File cacheFile) {
        if (store == null || cacheFile == null) return;
        File tmp = new File(cacheFile.getParentFile(), cacheFile.getName() + ".tmp");
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp), UTF8));
            for (Map.Entry<String, String> a : store.aliasToChannelId.entrySet()) {
                bw.write("A\t");
                bw.write(a.getKey());
                bw.write('\t');
                bw.write(a.getValue());
                bw.newLine();
            }
            for (Map.Entry<String, List<Program>> entry : store.programsByKey.entrySet()) {
                for (Program p : entry.getValue()) {
                    bw.write("P\t");
                    bw.write(entry.getKey());
                    bw.write('\t');
                    bw.write(Long.toString(p.startMs));
                    bw.write('\t');
                    bw.write(Long.toString(p.stopMs));
                    bw.write('\t');
                    bw.write(p.title);
                    bw.newLine();
                }
            }
            bw.close();
            bw = null;
            if (cacheFile.exists()) cacheFile.delete();
            tmp.renameTo(cacheFile);
        } catch (Exception ignored) {
        } finally {
            if (bw != null) try { bw.close(); } catch (Exception ignored) {}
        }
    }

    public static LegacyEpgStore loadCache(File cacheFile, long nowMs) {
        if (cacheFile == null || !cacheFile.isFile()) return empty();
        long winStart = nowMs - WINDOW_PAST_MS;
        long winEnd = nowMs + WINDOW_FUTURE_MS;
        Map<String, List<Program>> programs = new HashMap<String, List<Program>>();
        Map<String, String> aliases = new HashMap<String, String>();
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(cacheFile), UTF8));
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", 5);
                if (parts.length == 3 && "A".equals(parts[0])) {
                    aliases.put(parts[1], parts[2]);
                } else if (parts.length == 5 && "P".equals(parts[0])) {
                    long start = Long.parseLong(parts[2]);
                    long stop = Long.parseLong(parts[3]);
                    if (stop < winStart || start > winEnd) continue;
                    List<Program> bucket = programs.get(parts[1]);
                    if (bucket == null) {
                        bucket = new ArrayList<Program>();
                        programs.put(parts[1], bucket);
                    }
                    bucket.add(new Program(start, stop, parts[4]));
                }
            }
            return new LegacyEpgStore(programs, aliases);
        } catch (Exception ignored) {
            return empty();
        } finally {
            if (br != null) try { br.close(); } catch (Exception ignored) {}
        }
    }

    static long parseXmltvTime(String raw) {
        if (raw == null) return -1L;
        String s = raw.trim();
        if (s.length() < 14) return -1L;
        String digits = s.substring(0, 14);
        String tzPart = s.length() > 14 ? s.substring(14).trim().replace(" ", "") : "";
        TimeZone tz = TimeZone.getDefault();
        if (tzPart.length() == 5 && (tzPart.charAt(0) == '+' || tzPart.charAt(0) == '-')) {
            tz = TimeZone.getTimeZone("GMT" + tzPart);
        } else if ("Z".equalsIgnoreCase(tzPart) || "UTC".equalsIgnoreCase(tzPart)) {
            tz = TimeZone.getTimeZone("UTC");
        }
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
            fmt.setTimeZone(tz);
            Date d = fmt.parse(digits);
            return d != null ? d.getTime() : -1L;
        } catch (Exception ignored) {
            return -1L;
        }
    }

    static String normalize(String s) {
        if (s == null) return "";
        return s.trim()
            .toLowerCase(Locale.US)
            .replace("-", "")
            .replace("_", "")
            .replace(" ", "");
    }
}
