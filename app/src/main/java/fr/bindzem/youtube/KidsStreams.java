package fr.bindzem.youtube;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.downloader.Request;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Adresses des vidéos classées « pour enfants », que NewPipeExtractor ne sait pas lire.
 * On les demande comme le fait yt-dlp avec son client « ios_producer » : les adresses arrivent en clair.
 * À retirer quand l'extracteur les prendra en charge.
 */
final class KidsStreams {
    private static final String API = "https://www.youtube.com/youtubei/v1/";
    private static final String VERSION = "0.147.945";
    private static final String USER_AGENT =
            "com.google.ios.youtubeproducer/" + VERSION + " (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";

    private KidsStreams() { }

    /** Appels réseau bloquants. */
    static YouTubeResolver.Streams resolve(String videoId) throws Exception {
        JSONObject client = new JSONObject()
                .put("clientName", "IOS_PRODUCER").put("clientVersion", VERSION)
                .put("clientScreen", "WATCH").put("platform", "MOBILE")
                .put("deviceMake", "Apple").put("deviceModel", "iPhone16,2")
                .put("osName", "iPhone").put("osVersion", "18.3.2.22D82")
                .put("hl", "fr").put("gl", "FR").put("utcOffsetMinutes", 0);
        // Sans identifiant de visiteur, YouTube demande de se connecter.
        String visitor = post("visitor_id", body(client)).getJSONObject("responseContext").getString("visitorData");
        client.put("visitorData", visitor);
        JSONObject answer = post("player", body(client)
                .put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true));

        String status = answer.getJSONObject("playabilityStatus").optString("status");
        if (!"OK".equals(status)) throw new IOException("YouTube : " + status);
        // YouTube répond parfois avec une autre vidéo, qui dit que celle-ci n'est pas disponible.
        if (!videoId.equals(answer.getJSONObject("videoDetails").optString("videoId"))) throw new IOException("Autre vidéo reçue");
        return pick(answer.getJSONObject("streamingData").getJSONArray("adaptiveFormats"));
    }

    /** Meilleur son M4A (piste d'origine) et meilleure image MP4 jusqu'en 720p. */
    private static YouTubeResolver.Streams pick(JSONArray formats) throws IOException, JSONException {
        String audio = null;
        String video = null;
        int bestAudio = -1;
        int bestHeight = -1;
        for (int i = 0; i < formats.length(); i++) {
            JSONObject f = formats.getJSONObject(i);
            String url = f.optString("url");
            String type = f.optString("mimeType");
            if (url.isEmpty()) continue;
            if (type.startsWith("audio/mp4")) {
                int score = f.optInt("averageBitrate", f.optInt("bitrate"));
                JSONObject track = f.optJSONObject("audioTrack");
                if (track == null || track.optBoolean("audioIsDefault")) score += 1_000_000;
                if (score > bestAudio) {
                    bestAudio = score;
                    audio = url;
                }
            } else if (type.startsWith("video/mp4")) {
                int h = f.optInt("height");
                if (h > 0 && h <= 720 && h > bestHeight) {
                    bestHeight = h;
                    video = url;
                }
            }
        }
        if (audio == null) throw new IOException("Aucun flux audio pour cette vidéo");
        return new YouTubeResolver.Streams(audio, "m4a", video);
    }

    private static JSONObject body(JSONObject client) throws JSONException {
        return new JSONObject().put("context", new JSONObject().put("client", client));
    }

    private static JSONObject post(String endpoint, JSONObject body) throws Exception {
        Request request = Request.newBuilder()
                .post(API + endpoint + "?prettyPrint=false", body.toString().getBytes(StandardCharsets.UTF_8))
                .setHeader("Content-Type", "application/json")
                .setHeader("User-Agent", USER_AGENT)
                .setHeader("X-Goog-Api-Format-Version", "2")
                .build();
        return new JSONObject(new YouTubeResolver.HttpDownloader().execute(request).responseBody());
    }
}
