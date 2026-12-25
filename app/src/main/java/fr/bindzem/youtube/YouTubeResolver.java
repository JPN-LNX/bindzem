package fr.bindzem.youtube;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.ContentAvailability;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trouve les adresses des flux audio et vidéo d'une vidéo YouTube, avec NewPipeExtractor.
 * Écrit en Java : l'extracteur est compilé avec une version de Kotlin plus récente.
 */
public final class YouTubeResolver {

    public static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

    /** Adresses trouvées pour une vidéo. videoUrl est null s'il n'y a pas de flux vidéo utilisable. */
    public static final class Streams {
        public final String audioUrl;
        public final String audioSuffix;
        public final String videoUrl;
        final long time;

        Streams(String audioUrl, String audioSuffix, String videoUrl) {
            this.audioUrl = audioUrl;
            this.audioSuffix = audioSuffix;
            this.videoUrl = videoUrl;
            this.time = System.currentTimeMillis();
        }
    }

    private static final long CACHE_MS = 3L * 3600 * 1000;
    private static final Map<String, Streams> CACHE = new ConcurrentHashMap<>();
    private static volatile boolean initialized = false;

    private YouTubeResolver() { }

    private static synchronized void init() {
        if (initialized) return;
        NewPipe.init(new HttpDownloader(), new Localization("fr", "FR"), new ContentCountry("FR"));
        initialized = true;
    }

    /** Appel réseau bloquant : jamais sur le fil principal. */
    public static Streams resolve(String videoId) throws Exception {
        Streams cached = CACHE.get(videoId);
        if (cached != null && System.currentTimeMillis() - cached.time < CACHE_MS) return cached;
        init();
        StreamInfo info;
        try {
            info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=" + videoId);
        } catch (ContentNotAvailableException e) {
            // Vidéo « pour enfants » : l'extracteur se présente comme l'appli Vision Pro, à qui YouTube les refuse.
            // Les cas précis (payante, privée, bloquée dans le pays…) ont leur propre classe d'erreur.
            if (e.getClass() != ContentNotAvailableException.class || !String.valueOf(e.getMessage()).contains("UNPLAYABLE")) throw e;
            Streams kids;
            try {
                kids = KidsStreams.resolve(videoId);
            } catch (Exception second) {
                e.addSuppressed(second);
                throw e;
            }
            CACHE.put(videoId, kids);
            return kids;
        }

        AudioStream bestAudio = null;
        int bestAudioScore = Integer.MIN_VALUE;
        for (AudioStream a : info.getAudioStreams()) {
            if (a.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP || !a.isUrl()) continue;
            int score = a.getAverageBitrate();
            // Piste d'origine plutôt qu'un doublage ; M4A plutôt que WebM (plus compatible).
            AudioTrackType type = a.getAudioTrackType();
            if (type == null || type == AudioTrackType.ORIGINAL) score += 100_000;
            if (a.getFormat() == MediaFormat.M4A) score += 1_000;
            if (score > bestAudioScore) {
                bestAudioScore = score;
                bestAudio = a;
            }
        }
        if (bestAudio == null) throw new IOException("Aucun flux audio pour cette vidéo");

        List<VideoStream> videos = new ArrayList<>(info.getVideoOnlyStreams());
        VideoStream bestVideo = null;
        int bestVideoScore = Integer.MIN_VALUE;
        for (VideoStream v : videos) {
            if (v.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP || !v.isUrl()) continue;
            int h = v.getHeight();
            if (h <= 0 || h > 720) continue;
            int score = h * 10 + (v.getFormat() == MediaFormat.MPEG_4 ? 1 : 0);
            if (score > bestVideoScore) {
                bestVideoScore = score;
                bestVideo = v;
            }
        }

        String suffix = bestAudio.getFormat() != null ? bestAudio.getFormat().getSuffix() : "m4a";
        Streams s = new Streams(bestAudio.getContent(), suffix, bestVideo != null ? bestVideo.getContent() : null);
        CACHE.put(videoId, s);
        return s;
    }

    /** Chaîne trouvée par la recherche : nom, adresse, vignette (peut être null), abonnés (-1 si inconnu). */
    public static final class Channel {
        public final String name;
        public final String url;
        public final String thumbnail;
        public final long subscribers;

        Channel(String name, String url, String thumbnail, long subscribers) {
            this.name = name;
            this.url = url;
            this.thumbnail = thumbnail;
            this.subscribers = subscribers;
        }
    }

    /** Recherche de chaînes YouTube par mots-clés. Appel réseau bloquant. */
    public static List<Channel> searchChannels(String query) throws Exception {
        init();
        org.schabi.newpipe.extractor.search.SearchInfo info = org.schabi.newpipe.extractor.search.SearchInfo.getInfo(
                ServiceList.YouTube,
                ServiceList.YouTube.getSearchQHFactory().fromQuery(
                        query,
                        java.util.Collections.singletonList(
                                org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.CHANNELS),
                        ""));
        List<Channel> out = new ArrayList<>();
        for (org.schabi.newpipe.extractor.InfoItem item : info.getRelatedItems()) {
            if (!(item instanceof org.schabi.newpipe.extractor.channel.ChannelInfoItem)) continue;
            org.schabi.newpipe.extractor.channel.ChannelInfoItem c = (org.schabi.newpipe.extractor.channel.ChannelInfoItem) item;
            String thumb = null;
            List<org.schabi.newpipe.extractor.Image> imgs = c.getThumbnails();
            if (imgs != null && !imgs.isEmpty()) thumb = imgs.get(imgs.size() - 1).getUrl();
            if (thumb != null && thumb.startsWith("//")) thumb = "https:" + thumb;
            out.add(new Channel(c.getName(), c.getUrl(), thumb, c.getSubscriberCount()));
        }
        return out;
    }

    /** Vidéo trouvée par la recherche. channelUrl peut être null ; views vaut -1 et published 0 si inconnus. */
    public static final class Video {
        public final String id;
        public final String title;
        public final String channel;
        public final String channelUrl;
        public final String description;
        public final long durationSec;
        public final long views;
        public final long published;

        Video(String id, String title, String channel, String channelUrl, String description,
              long durationSec, long views, long published) {
            this.id = id;
            this.title = title;
            this.channel = channel;
            this.channelUrl = channelUrl;
            this.description = description;
            this.durationSec = durationSec;
            this.views = views;
            this.published = published;
        }
    }

    /**
     * Recherche de vidéos YouTube par mots-clés, sans les Shorts, ni ce que l'appli ne sait pas lire :
     * directs, premières à venir (sans durée) et vidéos payantes. Appel réseau bloquant.
     */
    public static List<Video> searchVideos(String query) throws Exception {
        init();
        org.schabi.newpipe.extractor.search.SearchInfo info = org.schabi.newpipe.extractor.search.SearchInfo.getInfo(
                ServiceList.YouTube,
                ServiceList.YouTube.getSearchQHFactory().fromQuery(
                        query,
                        java.util.Collections.singletonList(
                                org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.VIDEOS),
                        ""));
        Map<String, Video> out = new java.util.LinkedHashMap<>();
        for (org.schabi.newpipe.extractor.InfoItem item : info.getRelatedItems()) {
            if (!(item instanceof StreamInfoItem)) continue;
            StreamInfoItem v = (StreamInfoItem) item;
            ContentAvailability access = v.getContentAvailability();
            if (v.isShortFormContent() || v.getDuration() <= 0
                    || access == ContentAvailability.MEMBERSHIP || access == ContentAvailability.PAID) continue;
            String id = ServiceList.YouTube.getStreamLHFactory().fromUrl(v.getUrl()).getId();
            String channelUrl = v.getUploaderUrl();
            if (channelUrl != null && channelUrl.isEmpty()) channelUrl = null;
            long published = v.getUploadDate() == null ? 0 : v.getUploadDate().getInstant().toEpochMilli();
            out.putIfAbsent(id, new Video(id, v.getName(), v.getUploaderName() == null ? "" : v.getUploaderName(), channelUrl,
                    v.getShortDescription(), v.getDuration(), v.getViewCount(), published));
        }
        return new ArrayList<>(out.values());
    }

    /** Connexion HTTP utilisée par NewPipeExtractor. */
    static final class HttpDownloader extends Downloader {
        @Override
        public Response execute(Request request) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(request.url()).openConnection();
            c.setConnectTimeout(20_000);
            c.setReadTimeout(30_000);
            c.setRequestMethod(request.httpMethod());
            c.setRequestProperty("User-Agent", USER_AGENT);
            for (Map.Entry<String, List<String>> h : request.headers().entrySet()) {
                c.setRequestProperty(h.getKey(), String.join(", ", h.getValue()));
            }
            if (request.url().contains("youtube.com")) {
                String cookie = c.getRequestProperty("Cookie");
                c.setRequestProperty("Cookie", (cookie == null ? "" : cookie + "; ") + "SOCS=CAI");
            }
            byte[] data = request.dataToSend();
            if (data != null) {
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(data);
                }
            }
            int code = c.getResponseCode();
            if (code == 429) {
                c.disconnect();
                throw new IOException("YouTube limite les requêtes (429), réessaie plus tard");
            }
            String body = "";
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null && !"HEAD".equals(request.httpMethod())) {
                try (InputStream is = in) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
                    body = out.toString("UTF-8");
                }
            }
            Map<String, List<String>> headers = new java.util.HashMap<>();
            for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
                if (h.getKey() != null) headers.put(h.getKey(), h.getValue());
            }
            String latest = c.getURL().toString();
            String message = c.getResponseMessage();
            c.disconnect();
            return new Response(code, message, headers, body, latest);
        }
    }
}
