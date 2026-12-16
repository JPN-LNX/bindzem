package fr.bindzem.youtube

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Passages à sauter (sponsors, autopromotion), d'après la base communautaire SponsorBlock. */
object SponsorBlock {
    data class Segment(val startMs: Long, val endMs: Long)

    private val cache = ConcurrentHashMap<String, List<Segment>>()
    private const val CATEGORIES = """["sponsor","selfpromo"]"""

    fun cached(videoId: String): List<Segment>? = cache[videoId]

    /** Appel réseau bloquant. Une vidéo sans passage connu renvoie une liste vide. */
    fun fetch(videoId: String): List<Segment> {
        cache[videoId]?.let { return it }
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=" +
            URLEncoder.encode(CATEGORIES, "UTF-8")
        val segments = try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            try {
                if (c.responseCode == 404) emptyList()
                else {
                    val arr = JSONArray(c.inputStream.bufferedReader().readText())
                    (0 until arr.length()).mapNotNull { i ->
                        val seg = arr.getJSONObject(i).getJSONArray("segment")
                        val s = (seg.getDouble(0) * 1000).toLong()
                        val e = (seg.getDouble(1) * 1000).toLong()
                        if (e > s) Segment(s, e) else null
                    }
                }
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
            return emptyList() // Réessaiera au prochain appel.
        }
        cache[videoId] = segments
        return segments
    }
}
