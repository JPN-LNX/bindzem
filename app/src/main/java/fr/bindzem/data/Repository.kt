package fr.bindzem.data

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

class Repository(context: Context) {
    private val appContext = context.applicationContext
    val dao = BzDatabase.get(context).dao()

    // ---------- Réseau ----------

    private fun fetch(url: String, maxRedirects: Int = 6): Pair<String, ByteArray> {
        var current = url
        repeat(maxRedirects) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) BindZem/0.1")
            conn.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9")
            if (current.contains("youtube.com")) conn.setRequestProperty("Cookie", "SOCS=CAI; CONSENT=YES+1")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw Exception("Redirection sans adresse")
                    current = URL(URL(current), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) throw Exception("Erreur HTTP $code")
                return current to conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
        }
        throw Exception("Trop de redirections")
    }

    private fun looksLikeFeed(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 1024)).lowercase()
        return head.contains("<rss") || head.contains("<feed") || head.contains("<rdf")
    }

    /** Cherche le flux annoncé par une page web (<link rel="alternate" type="application/rss+xml">). */
    private fun discoverFeed(baseUrl: String, html: String): String? {
        val linkTag = Regex("<link[^>]+>", RegexOption.IGNORE_CASE)
        for (m in linkTag.findAll(html)) {
            val tag = m.value
            if (!tag.contains("alternate", true)) continue
            if (!(tag.contains("application/rss+xml", true) || tag.contains("application/atom+xml", true))) continue
            val href = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1) ?: continue
            return URL(URL(baseUrl), href.replace("&amp;", "&")).toString()
        }
        // Page YouTube sans balise <link> : on cherche l'identifiant de chaîne.
        if (baseUrl.contains("youtube.com")) {
            Regex("\"(?:channelId|externalId)\":\"(UC[\\w-]{22})\"").find(html)?.let {
                return youtubeFeed(it.groupValues[1])
            }
        }
        return null
    }

    /**
     * Flux des vidéos « longues » d'une chaîne (playlist UULF…) : sans les Shorts ni les directs.
     * Renvoie null si l'adresse n'est pas celle d'une chaîne YouTube.
     */
    private fun youtubeLongFormUrl(url: String): String? =
        Regex("channel_id=UC([\\w-]{22})").find(url)?.let {
            "https://www.youtube.com/feeds/videos.xml?playlist_id=UULF" + it.groupValues[1]
        }

    private fun youtubeFeed(channelId: String) = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"

    private fun normalize(input: String): String {
        var u = input.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        Regex("youtube\\.com/channel/(UC[\\w-]{22})").find(u)?.let { return youtubeFeed(it.groupValues[1]) }
        return u
    }

    // ---------- Abonnements ----------

    /** Résultat d'un ajout : le flux créé, ou un message d'erreur. */
    sealed class AddResult {
        data class Added(val feed: Feed) : AddResult()
        data class Exists(val feed: Feed) : AddResult()
        data class Error(val message: String) : AddResult()
    }

    suspend fun addFeed(input: String, forcedType: String? = null, discover: Boolean = true): AddResult = withContext(Dispatchers.IO) {
        try {
            var url = normalize(input)
            dao.feedByUrl(url)?.let { return@withContext AddResult.Exists(it) }
            var (finalUrl, bytes) = fetch(url)
            if (!looksLikeFeed(bytes)) {
                if (!discover) return@withContext AddResult.Error("Pas de flux à cette adresse")
                val found = discoverFeed(finalUrl, String(bytes)) ?: return@withContext AddResult.Error("Aucun flux RSS trouvé sur cette page")
                url = found
                dao.feedByUrl(url)?.let { return@withContext AddResult.Exists(it) }
                val r = fetch(url)
                finalUrl = r.first
                bytes = r.second
            }
            var parsed = FeedParser.parse(ByteArrayInputStream(bytes))
            // Chaîne YouTube : on suit la liste sans Shorts, en gardant le nom de la chaîne.
            youtubeLongFormUrl(url)?.let { longUrl ->
                try {
                    val long = FeedParser.parse(ByteArrayInputStream(fetch(longUrl).second))
                    dao.feedByUrl(longUrl)?.let { return@withContext AddResult.Exists(it) }
                    parsed = parsed.copy(items = long.items)
                    url = longUrl
                } catch (_: Exception) {
                    // Pas de liste sans Shorts pour cette chaîne : on garde le flux complet.
                }
            }
            val type = forcedType ?: detectType(parsed)
            val feed = Feed(
                url = url,
                title = parsed.title,
                siteUrl = parsed.siteUrl,
                imageUrl = parsed.imageUrl ?: parsed.items.firstOrNull()?.imageUrl?.takeIf { !parsed.isYoutube },
                type = type,
                typeLocked = forcedType != null,
                lastRefresh = System.currentTimeMillis(),
            )
            val id = dao.insertFeed(feed)
            if (id <= 0) return@withContext AddResult.Error("Abonnement déjà présent")
            dao.insertItems(parsed.items.map { it.toItem(id) })
            // Pour ne pas noyer l'Accueil, seuls les 3 derniers éléments d'un nouveau flux arrivent dans les nouveautés.
            dao.trimNewOnFirstLoad(id, 3)
            AddResult.Added(feed.copy(id = id))
        } catch (e: Exception) {
            AddResult.Error(e.message ?: "Erreur inconnue")
        }
    }

    private fun detectType(parsed: ParsedFeed): String {
        if (parsed.isYoutube) return FeedType.VIDEO
        val types = parsed.items.mapNotNull { it.mediaType?.lowercase() }
        if (types.isEmpty()) return FeedType.NEWS
        val video = types.count { it.startsWith("video") }
        return if (video * 2 > types.size) FeedType.VIDEO else FeedType.AUDIO
    }

    private fun ParsedItem.toItem(feedId: Long) = Item(
        feedId = feedId,
        guid = guid,
        title = title,
        link = link,
        content = content,
        pubDate = pubDate,
        mediaUrl = mediaUrl,
        mediaType = mediaType,
        youtubeId = youtubeId,
        imageUrl = imageUrl,
        durationSec = durationSec,
    )

    /** Rafraîchit tous les flux (6 à la fois). Renvoie le nombre de nouveaux éléments et les erreurs. */
    suspend fun refreshAll(): Pair<Int, List<String>> = withContext(Dispatchers.IO) {
        val feeds = dao.allFeeds()
        val sem = Semaphore(6)
        val results = coroutineScope {
            feeds.map { feed ->
                async {
                    sem.withPermit {
                        try {
                            // Anciennes chaînes YouTube : passage à la liste sans Shorts.
                            var feedUrl = feed.url
                            youtubeLongFormUrl(feedUrl)?.let { longUrl ->
                                if (dao.feedByUrl(longUrl) == null) try {
                                    fetch(longUrl)
                                    feedUrl = longUrl
                                } catch (_: Exception) {
                                }
                            }
                            val (_, bytes) = fetch(feedUrl)
                            val parsed = FeedParser.parse(ByteArrayInputStream(bytes))
                            val ids = dao.insertItems(parsed.items.map { it.toItem(feed.id) })
                            val newType = if (feed.typeLocked) feed.type else detectType(parsed)
                            dao.updateFeed(
                                feed.copy(
                                    url = feedUrl,
                                    title = feed.title.ifBlank { parsed.title },
                                    imageUrl = feed.imageUrl ?: parsed.imageUrl,
                                    type = newType,
                                    lastRefresh = System.currentTimeMillis(),
                                )
                            )
                            ids.count { it > 0 } to null
                        } catch (e: Exception) {
                            0 to "${feed.title} : ${e.message}"
                        }
                    }
                }
            }.awaitAll()
        }
        results.sumOf { it.first } to results.mapNotNull { it.second }
    }

    suspend fun setFeedType(feed: Feed, type: String) = dao.updateFeed(feed.copy(type = type, typeLocked = true))
    suspend fun setAudioOnly(feed: Feed, audioOnly: Boolean) = dao.updateFeed(feed.copy(audioOnly = audioOnly))
    suspend fun deleteFeed(feed: Feed) = dao.deleteFeed(feed.id)

    // ---------- Éléments ----------

    /** Retire un élément de sa liste : téléchargement annulé, fichier effacé sauf favori. */
    suspend fun dismiss(id: Long) {
        dao.setStatus(id, ItemStatus.DONE)
        dropFile(id)
    }

    /** Envoie un élément dans sa liste de lecture et lance son téléchargement (Audio, Vidéo). */
    suspend fun queue(id: Long) {
        dao.setStatus(id, ItemStatus.QUEUED, System.currentTimeMillis())
        dao.itemWithFeed(id)?.let { Downloads.enqueue(appContext, it) }
    }

    suspend fun restore(id: Long, status: String, queuedAt: Long = 0) {
        dao.setStatus(id, status, queuedAt)
        if (status == ItemStatus.QUEUED) dao.itemWithFeed(id)?.let { Downloads.enqueue(appContext, it) }
    }

    /** Élément lu jusqu'au bout : il quitte sa liste de lecture et son fichier est effacé, sauf favori. */
    suspend fun finishItem(id: Long) {
        dao.setStatus(id, ItemStatus.DONE)
        dao.setPosition(id, 0)
        dao.setRead(id, true)
        dropFile(id)
    }

    private suspend fun dropFile(id: Long) {
        Downloads.cancel(appContext, id)
        val item = dao.itemWithFeed(id)
        if (item?.favorite == true && item.localPath != null) return
        withContext(Dispatchers.IO) {
            Downloads.dir(appContext).listFiles { f -> f.name.startsWith("$id.") }?.forEach { it.delete() }
        }
        if (item?.localPath != null) dao.setLocalPath(id, null)
    }

    /** Au démarrage : relance les téléchargements des éléments en liste qui n'ont pas encore leur fichier. */
    suspend fun scheduleMissingDownloads() {
        dao.queuedWithoutFile().forEach { Downloads.enqueue(appContext, it) }
    }

    suspend fun markRead(id: Long) = dao.setRead(id, true)
    suspend fun setFavorite(id: Long, fav: Boolean) = dao.setFavorite(id, fav)

    // ---------- OPML ----------

    /** Lit un fichier OPML et ajoute chaque flux. Renvoie (ajoutés, déjà présents, erreurs). */
    suspend fun importOpml(input: InputStream, onProgress: (Int, Int) -> Unit): Triple<Int, Int, Int> = withContext(Dispatchers.IO) {
        val urls = mutableListOf<String>()
        val p = Xml.newPullParser()
        p.setInput(input, null)
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name.equals("outline", true)) {
                val u = p.getAttributeValue(null, "xmlUrl") ?: p.getAttributeValue(null, "xmlurl")
                if (!u.isNullOrBlank()) urls.add(u.trim())
            }
            ev = p.next()
        }
        val added = AtomicInteger()
        val exists = AtomicInteger()
        val errors = AtomicInteger()
        val done = AtomicInteger()
        val unique = urls.distinct()
        val sem = Semaphore(4)
        coroutineScope {
            unique.map { u ->
                async {
                    sem.withPermit {
                        when (addFeed(u, discover = false)) {
                            is AddResult.Added -> added.incrementAndGet()
                            is AddResult.Exists -> exists.incrementAndGet()
                            is AddResult.Error -> errors.incrementAndGet()
                        }
                        onProgress(done.incrementAndGet(), unique.size)
                    }
                }
            }.awaitAll()
        }
        Triple(added.get(), exists.get(), errors.get())
    }

    suspend fun exportOpml(out: OutputStream) = withContext(Dispatchers.IO) {
        fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n<head><title>Abonnements BindZem</title></head>\n<body>\n")
        for (f in dao.allFeeds().sortedBy { it.title.lowercase() }) {
            sb.append("  <outline type=\"rss\" text=\"${esc(f.title)}\" title=\"${esc(f.title)}\" xmlUrl=\"${esc(f.url)}\"")
            f.siteUrl?.let { sb.append(" htmlUrl=\"${esc(it)}\"") }
            sb.append(" category=\"${f.type}\"/>\n")
        }
        sb.append("</body>\n</opml>\n")
        out.write(sb.toString().toByteArray())
    }
}
