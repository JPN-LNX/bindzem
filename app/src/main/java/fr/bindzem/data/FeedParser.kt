package fr.bindzem.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

data class ParsedFeed(
    val title: String,
    val siteUrl: String?,
    val imageUrl: String?,
    val items: List<ParsedItem>,
    val isYoutube: Boolean,
)

data class ParsedItem(
    val guid: String,
    val title: String,
    val link: String?,
    val content: String?,
    val pubDate: Long,
    val mediaUrl: String?,
    val mediaType: String?,
    val youtubeId: String?,
    val imageUrl: String?,
    val durationSec: Long,
)

/** Lit les flux RSS 2.0 et Atom, y compris les extensions iTunes, Media RSS et YouTube. */
object FeedParser {

    /** [feedUrl] : adresse du flux, pour compléter les liens relatifs (« /article.html »). */
    fun parse(input: InputStream, feedUrl: String): ParsedFeed {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)

        var feedTitle = ""
        var siteUrl: String? = null
        var feedImage: String? = null
        var isYoutube = false
        val items = mutableListOf<ParsedItem>()

        var cur: MutableMap<String, String?>? = null
        var depthInImage = false

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = p.name.lowercase(Locale.ROOT)
                when {
                    name == "item" || name == "entry" -> cur = mutableMapOf()
                    name == "image" && cur == null -> depthInImage = true
                    cur == null -> {
                        when (name) {
                            "title" -> if (feedTitle.isEmpty() && !depthInImage) feedTitle = p.nextText().trim()
                            "link" -> {
                                val href = p.getAttributeValue(null, "href")
                                val rel = p.getAttributeValue(null, "rel")
                                if (href != null) {
                                    if (rel == null || rel == "alternate") siteUrl = siteUrl ?: href
                                } else if (!depthInImage) {
                                    val t = p.nextText().trim()
                                    if (t.isNotEmpty()) siteUrl = siteUrl ?: t
                                }
                            }
                            "url" -> if (depthInImage) feedImage = feedImage ?: p.nextText().trim()
                            "itunes:image" -> feedImage = p.getAttributeValue(null, "href") ?: feedImage
                            "logo", "icon" -> feedImage = feedImage ?: p.nextText().trim()
                            "yt:channelid" -> isYoutube = true
                        }
                    }
                    else -> try {
                        readItemTag(p, name, cur)
                    } catch (_: org.xmlpull.v1.XmlPullParserException) {
                        // Balise au contenu imbriqué (ex. Atom xhtml) : ignorée.
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                val name = p.name.lowercase(Locale.ROOT)
                if ((name == "item" || name == "entry") && cur != null) {
                    toItem(cur, resolve(feedUrl, siteUrl) ?: feedUrl)?.let { items.add(it) }
                    cur = null
                } else if (name == "image") {
                    depthInImage = false
                }
            }
            event = p.next()
        }
        if (items.any { it.youtubeId != null }) isYoutube = true
        return ParsedFeed(feedTitle.ifEmpty { "Sans titre" }, resolve(feedUrl, siteUrl), feedImage, items, isYoutube)
    }

    private fun readItemTag(p: XmlPullParser, name: String, cur: MutableMap<String, String?>) {
        when (name) {
            "title" -> cur["title"] = p.nextText().trim()
            "link" -> {
                val href = p.getAttributeValue(null, "href")
                if (href != null) {
                    val rel = p.getAttributeValue(null, "rel")
                    if (rel == "enclosure") {
                        cur["mediaUrl"] = href
                        cur["mediaType"] = p.getAttributeValue(null, "type")
                    } else if (rel == null || rel == "alternate") {
                        cur["link"] = cur["link"] ?: href
                    }
                } else {
                    cur["link"] = p.nextText().trim()
                }
            }
            "guid", "id" -> cur["guid"] = p.nextText().trim()
            "yt:videoid" -> cur["youtubeId"] = p.nextText().trim()
            "description", "summary", "media:description" -> {
                val t = p.nextText()
                if (cur["content"].isNullOrBlank()) cur["content"] = t
            }
            "content:encoded", "content" -> {
                val t = p.nextText()
                if (t.isNotBlank()) cur["content"] = t
            }
            "pubdate", "published", "updated", "dc:date" -> {
                val t = p.nextText().trim()
                if (cur["date"] == null || name == "pubdate" || name == "published") cur["date"] = t
            }
            "enclosure" -> {
                cur["mediaUrl"] = p.getAttributeValue(null, "url")
                cur["mediaType"] = p.getAttributeValue(null, "type")
            }
            "media:content" -> {
                val url = p.getAttributeValue(null, "url")
                val type = p.getAttributeValue(null, "type") ?: p.getAttributeValue(null, "medium")
                if (cur["mediaUrl"] == null && url != null && (type?.startsWith("audio") == true || type?.startsWith("video") == true)) {
                    cur["mediaUrl"] = url
                    cur["mediaType"] = type
                }
            }
            "media:thumbnail" -> cur["image"] = cur["image"] ?: p.getAttributeValue(null, "url")
            "itunes:image" -> cur["image"] = p.getAttributeValue(null, "href") ?: cur["image"]
            "itunes:duration" -> cur["duration"] = p.nextText().trim()
        }
    }

    /** Adresse complète d'un lien, ou le lien tel quel s'il ne peut pas être complété. */
    private fun resolve(base: String, link: String?): String? = when {
        link.isNullOrBlank() -> null
        else -> try {
            java.net.URL(java.net.URL(base), link).toString()
        } catch (_: java.net.MalformedURLException) {
            link
        }
    }

    private fun toItem(m: Map<String, String?>, baseUrl: String): ParsedItem? {
        // Mastodon et Bluesky : pas de titre, on prend le début du texte.
        val title = m["title"]?.takeIf { it.isNotBlank() }
            ?: m["content"]?.let { plainText(it) }?.takeIf { it.isNotBlank() }?.let { if (it.length > 140) it.take(140).trimEnd() + "…" else it }
            ?: return null
        val youtubeId = m["youtubeId"]
        val guid = m["guid"]?.takeIf { it.isNotBlank() } ?: m["link"] ?: m["mediaUrl"] ?: title
        var mediaType = m["mediaType"]
        val mediaUrl = m["mediaUrl"]
        if (mediaUrl != null && mediaType.isNullOrBlank()) mediaType = guessType(mediaUrl)
        // Une pièce jointe image (fréquente dans les flux d'actu) n'est pas un média à lire.
        val isMedia = mediaType != null && (mediaType.startsWith("audio") || mediaType.startsWith("video"))
        val enclosureImage = mediaUrl.takeIf { !isMedia && mediaType?.startsWith("image") == true }
        return ParsedItem(
            guid = guid,
            title = title,
            link = resolve(baseUrl, m["link"]) ?: youtubeId?.let { "https://www.youtube.com/watch?v=$it" },
            content = m["content"],
            pubDate = parseDate(m["date"]),
            mediaUrl = mediaUrl.takeIf { isMedia },
            mediaType = mediaType.takeIf { isMedia },
            youtubeId = youtubeId,
            imageUrl = m["image"] ?: enclosureImage ?: youtubeId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
            durationSec = parseDuration(m["duration"]),
        )
    }

    private fun guessType(url: String): String? {
        val u = url.substringBefore('?').lowercase(Locale.ROOT)
        return when {
            u.endsWith(".mp3") || u.endsWith(".m4a") || u.endsWith(".ogg") || u.endsWith(".opus") || u.endsWith(".aac") -> "audio/*"
            u.endsWith(".mp4") || u.endsWith(".m4v") || u.endsWith(".webm") || u.endsWith(".mov") -> "video/*"
            else -> null
        }
    }

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm Z",
        "dd MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd",
    )

    fun parseDate(s: String?): Long {
        if (s.isNullOrBlank()) return System.currentTimeMillis()
        val clean = s.trim()
        for (f in dateFormats) {
            try {
                val fmt = SimpleDateFormat(f, Locale.US)
                if (f.endsWith("'Z'")) fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
                return fmt.parse(clean)?.time ?: continue
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }

    private fun parseDuration(s: String?): Long {
        if (s.isNullOrBlank()) return 0
        val parts = s.split(":").mapNotNull { it.trim().toDoubleOrNull()?.toLong() }
        return parts.fold(0L) { acc, v -> acc * 60 + v }
    }

    /** Texte brut d'un contenu HTML. */
    fun plainText(html: String): String = android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_COMPACT).toString()
        .replace('\uFFFC', ' ').replace(Regex("\\s+"), " ").trim()
}
