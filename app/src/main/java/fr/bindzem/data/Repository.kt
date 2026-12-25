package fr.bindzem.data

import fr.bindzem.i18n.Lang
import fr.bindzem.i18n.str
import fr.bindzem.R
import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.dankito.readability4j.extended.Readability4JExtended
import org.json.JSONArray
import org.jsoup.Jsoup
import org.json.JSONObject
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
    val keywords = KeywordFilters(appContext)

    // ---------- Réseau ----------

    /** Langue de l'interface : les sites traduits répondent dans cette langue. */
    private fun acceptLanguage(): String = when (val l = Lang.current(appContext)) {
        "fr" -> "fr-FR,fr;q=0.9"
        "zh" -> "zh-CN,zh;q=0.9,en;q=0.5"
        "en" -> "en-US,en;q=0.9"
        else -> "$l,en;q=0.5"
    }

    /** Pays de l'annuaire de podcasts d'Apple, selon la langue de l'interface. */
    private fun podcastCountry(): String = when (Lang.current(appContext)) {
        "fr" -> "FR"
        "es" -> "ES"
        "ar" -> "SA"
        "ru" -> "RU"
        "zh" -> "CN"
        "hi" -> "IN"
        "ja" -> "JP"
        else -> "US"
    }

    private fun fetch(url: String, maxRedirects: Int = 6): Pair<String, ByteArray> {
        var current = url
        repeat(maxRedirects) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            conn.setRequestProperty("Accept-Language", acceptLanguage())
            if (current.contains("youtube.com")) conn.setRequestProperty("Cookie", "SOCS=CAI; CONSENT=YES+1")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw Exception("HTTP redirect without address")
                    current = URL(URL(current), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) throw Exception("HTTP $code")
                return current to conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
        }
        throw Exception(appContext.str(R.string.error_redirects))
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
    /** Résultat de recherche en ligne : [url] est passée telle quelle à [addFeed]. */
    data class SearchHit(
        val title: String,
        val subtitle: String,
        val url: String,
        val imageUrl: String?,
        val type: String,
        val subscribed: Boolean = false,
    )

    /** Résultats de la recherche en ligne. [failed] : noms (ressources) des sources qui n'ont pas répondu (pas de connexion, panne). */
    data class SearchResult(val hits: List<SearchHit>, val failed: List<Int>)

    /** Clé de comparaison d'adresses : identifiant de chaîne YouTube, sinon adresse sans protocole, www ni / final. */
    private fun feedKey(url: String): String {
        Regex("(?:UC|UULF)([\\w-]{22})").find(url)?.let { return "yt:" + it.groupValues[1] }
        return url.trim().lowercase().substringAfter("://").removePrefix("www.").trimEnd('/')
    }

    /**
     * Recherche de nouveaux flux par mots-clés : podcasts dans l'annuaire Apple (iTunes Search, sans clé)
     * et chaînes YouTube (NewPipeExtractor). Les deux recherches tournent en parallèle ; si l'une échoue, l'autre reste.
     */
    suspend fun searchFeeds(query: String): SearchResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val podcasts = async {
                runCatching {
                    val q = java.net.URLEncoder.encode(query, "UTF-8")
                    val (_, bytes) = fetch("https://itunes.apple.com/search?media=podcast&entity=podcast&country=${podcastCountry()}&limit=20&term=$q")
                    val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("results") ?: JSONArray()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.getJSONObject(i)
                        val feedUrl = o.optString("feedUrl").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        SearchHit(
                            title = o.optString("collectionName", o.optString("trackName")),
                            subtitle = listOf(o.optString("artistName"), o.optString("primaryGenreName")).filter { it.isNotBlank() }.joinToString(" · "),
                            url = feedUrl,
                            imageUrl = o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100") }.ifBlank { null },
                            type = FeedType.AUDIO,
                        )
                    }
                }
            }
            val channels = async {
                runCatching {
                    fr.bindzem.youtube.YouTubeResolver.searchChannels(query).map { c ->
                        SearchHit(
                            title = c.name,
                            subtitle = appContext.str(R.string.youtube_channel) + if (c.subscribers > 0) " · " + appContext.str(R.string.subscribers, formatCount(c.subscribers)) else "",
                            url = c.url,
                            imageUrl = c.thumbnail,
                            type = FeedType.VIDEO,
                        )
                    }
                }
            }
            val feeds = dao.allFeeds()
            val keys = feeds.flatMap { listOfNotNull(it.url, it.siteUrl) }.map(::feedKey).toSet()
            val titles = feeds.map { it.type to it.title.trim().lowercase() }.toSet()
            val p = podcasts.await()
            val c = channels.await()
            // L'annuaire Apple donne parfois plusieurs fois le même flux : affiché deux fois, il ferait planter la liste.
            val hits = (p.getOrDefault(emptyList()) + c.getOrDefault(emptyList())).distinctBy { feedKey(it.url) }.map { h ->
                val known = feedKey(h.url) in keys || (h.type to h.title.trim().lowercase()) in titles
                if (known) h.copy(subscribed = true) else h
            }
            SearchResult(hits, listOfNotNull(R.string.source_podcasts.takeIf { p.isFailure }, R.string.source_channels.takeIf { c.isFailure }))
        }
    }

    /** Vidéo YouTube trouvée en ligne. [views] : nombre de vues déjà mis en forme ; [published] : 0 si inconnu. */
    data class VideoHit(
        val id: String,
        val title: String,
        val channel: String,
        val channelUrl: String?,
        val description: String?,
        val durationSec: Long,
        val views: String?,
        val published: Long,
        val subscribed: Boolean,
    ) {
        val thumbnail get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
    }

    /** Recherche de vidéos YouTube par mots-clés (NewPipeExtractor). Renvoie null si la recherche n'a pas répondu. */
    suspend fun searchVideos(query: String): List<VideoHit>? = withContext(Dispatchers.IO) {
        val found = runCatching { fr.bindzem.youtube.YouTubeResolver.searchVideos(query) }.getOrElse { return@withContext null }
        val keys = dao.allFeeds().flatMap { listOfNotNull(it.url, it.siteUrl) }.map(::feedKey).toSet()
        found.map { v ->
            VideoHit(
                id = v.id,
                title = v.title,
                channel = v.channel,
                channelUrl = v.channelUrl,
                description = v.description,
                durationSec = v.durationSec,
                views = if (v.views >= 0) appContext.str(R.string.views, formatCount(v.views)) else null,
                published = v.published,
                subscribed = v.channelUrl?.let { feedKey(it) in keys } == true,
            )
        }
    }

    /**
     * Élément correspondant à une vidéo trouvée, créé au besoin : dans le flux de sa chaîne si elle est suivie,
     * sinon dans un flux caché à son nom. Il n'arrive pas dans les nouveautés de l'Accueil.
     */
    suspend fun videoItem(hit: VideoHit): ItemWithFeed? = withContext(Dispatchers.IO) {
        dao.itemByYoutubeId(hit.id)?.let { return@withContext it }
        val key = feedKey(hit.channelUrl ?: hit.channel)
        val feedId = dao.allFeeds().firstOrNull { f -> listOfNotNull(f.url, f.siteUrl).any { feedKey(it) == key } }?.id
            ?: (Feed.SEARCH_PREFIX + key).let { url ->
                dao.insertFeed(Feed(url = url, title = hit.channel, siteUrl = hit.channelUrl, type = FeedType.VIDEO, typeLocked = true))
                dao.feedByUrl(url)?.id
            } ?: return@withContext null
        dao.insertItems(
            listOf(
                Item(
                    feedId = feedId,
                    guid = "yt:video:${hit.id}", // Le même que dans le flux de la chaîne : pas de doublon.
                    title = hit.title,
                    link = "https://www.youtube.com/watch?v=${hit.id}",
                    content = hit.description,
                    pubDate = if (hit.published > 0) hit.published else System.currentTimeMillis(),
                    youtubeId = hit.id,
                    imageUrl = "https://i.ytimg.com/vi/${hit.id}/hqdefault.jpg",
                    durationSec = hit.durationSec,
                    status = ItemStatus.DONE,
                )
            )
        )
        dao.itemByYoutubeId(hit.id)
    }

    /** « 1,2 M » en français, « 1.2M » en anglais, « 120万 » en chinois. */
    private fun formatCount(n: Long): String = android.icu.text.CompactDecimalFormat.getInstance(
        java.util.Locale.forLanguageTag(Lang.current(appContext)), android.icu.text.CompactDecimalFormat.CompactStyle.SHORT,
    ).format(n)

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
                if (!discover) return@withContext AddResult.Error(appContext.str(R.string.error_no_feed_here))
                val found = discoverFeed(finalUrl, String(bytes)) ?: return@withContext AddResult.Error(appContext.str(R.string.error_no_feed_found))
                url = found
                dao.feedByUrl(url)?.let { return@withContext AddResult.Exists(it) }
                val r = fetch(url)
                finalUrl = r.first
                bytes = r.second
            }
            var parsed = FeedParser.parse(ByteArrayInputStream(bytes), finalUrl)
            // Chaîne YouTube : on suit la liste sans Shorts, en gardant le nom de la chaîne.
            youtubeLongFormUrl(url)?.let { longUrl ->
                try {
                    val long = FeedParser.parse(ByteArrayInputStream(fetch(longUrl).second), longUrl)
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
                title = parsed.title.ifBlank { appContext.str(R.string.untitled) },
                siteUrl = parsed.siteUrl,
                imageUrl = parsed.imageUrl ?: parsed.items.firstOrNull()?.imageUrl?.takeIf { !parsed.isYoutube },
                type = type,
                typeLocked = forcedType != null,
                lastRefresh = System.currentTimeMillis(),
            )
            val id = dao.insertFeed(feed)
            if (id <= 0) return@withContext AddResult.Error(appContext.str(R.string.error_feed_exists))
            // Vidéos de cette chaîne déjà trouvées par la recherche : elles rejoignent l'abonnement, avec leur place en liste.
            dao.feedByUrl(Feed.SEARCH_PREFIX + feedKey(url))?.let { hidden ->
                dao.moveItems(hidden.id, id)
                dao.deleteFeed(hidden.id)
            }
            dao.insertItems(parsed.items.map { it.toItem(id) })
            // Pour ne pas noyer l'Accueil, seuls les 3 derniers éléments d'un nouveau flux arrivent dans les nouveautés.
            dao.trimNewOnFirstLoad(id, 3)
            AddResult.Added(feed.copy(id = id))
        } catch (e: Exception) {
            AddResult.Error(explain(e))
        }
    }

    private fun detectType(parsed: ParsedFeed): String {
        if (parsed.isYoutube) return FeedType.VIDEO
        val types = parsed.items.mapNotNull { it.mediaType?.lowercase() }.filter { it.startsWith("audio") || it.startsWith("video") }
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

    /** Flux qui n'a pas pu être actualisé, avec la raison en clair. */
    data class FeedError(val feed: Feed, val reason: String)

    private fun explain(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            e is java.net.UnknownHostException || e is java.net.ConnectException -> appContext.str(R.string.error_host)
            e is java.net.SocketTimeoutException -> appContext.str(R.string.error_timeout)
            e is javax.net.ssl.SSLException -> appContext.str(R.string.error_ssl)
            m.contains("HTTP 404") || m.contains("HTTP 410") -> appContext.str(R.string.error_not_found, m.substringAfter("HTTP "))
            m.contains("HTTP 401") || m.contains("HTTP 403") -> appContext.str(R.string.error_denied, m.substringAfter("HTTP "))
            m.contains("HTTP 5") -> appContext.str(R.string.error_server, m.substringAfter("HTTP "))
            m.contains("HTTP 429") -> appContext.str(R.string.error_rate_limit)
            e is org.xmlpull.v1.XmlPullParserException -> appContext.str(R.string.error_invalid_feed)
            m.isNotBlank() -> m
            else -> e.javaClass.simpleName
        }
    }

    /**
     * Nouvelle adresse pour un flux (ex. flux qui a déménagé) : elle doit donner un flux valide,
     * sinon on cherche le flux sur la page. Renvoie un message d'erreur, ou null si c'est bon.
     */
    suspend fun changeFeedUrl(feed: Feed, input: String): String? = withContext(Dispatchers.IO) {
        try {
            var url = normalize(input)
            var (finalUrl, bytes) = fetch(url)
            if (!looksLikeFeed(bytes)) {
                url = discoverFeed(finalUrl, String(bytes)) ?: return@withContext appContext.str(R.string.error_no_feed_found)
                val r = fetch(url)
                finalUrl = r.first
                bytes = r.second
            }
            val parsed = FeedParser.parse(ByteArrayInputStream(bytes), finalUrl)
            dao.feedByUrl(url)?.let { if (it.id != feed.id) return@withContext appContext.str(R.string.already_subscribed_to, it.title) }
            dao.updateFeed(feed.copy(url = url, lastRefresh = System.currentTimeMillis()))
            dao.insertItems(parsed.items.map { it.toItem(feed.id) })
            null
        } catch (e: Exception) {
            explain(e)
        }
    }

    /** Rafraîchit tous les flux (6 à la fois). Renvoie le nombre de nouveaux éléments et les erreurs. */
    suspend fun refreshAll(): Pair<Int, List<FeedError>> = withContext(Dispatchers.IO) {
        val feeds = dao.allFeeds()
        val sem = Semaphore(6)
        // Les éléments masqués par un mot-clé ne sont pas annoncés comme nouveautés.
        val hidden = KeywordFilters.matcher(keywords.words.value)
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
                            val (finalUrl, bytes) = fetch(feedUrl)
                            val parsed = FeedParser.parse(ByteArrayInputStream(bytes), finalUrl)
                            val ids = dao.insertItems(parsed.items.map { it.toItem(feed.id) })
                            // Relu maintenant : ses options ou son dossier ont pu changer pendant le téléchargement.
                            dao.feed(feed.id)?.let { now ->
                                dao.updateFeed(
                                    now.copy(
                                        url = feedUrl,
                                        title = now.title.ifBlank { parsed.title },
                                        imageUrl = now.imageUrl ?: parsed.imageUrl,
                                        type = if (now.typeLocked) now.type else detectType(parsed),
                                        lastRefresh = System.currentTimeMillis(),
                                    )
                                )
                            }
                            ids.zip(parsed.items).count { (id, item) -> id > 0 && !hidden(item.title) } to null
                        } catch (e: Exception) {
                            0 to FeedError(feed, explain(e))
                        }
                    }
                }
            }.awaitAll()
        }
        results.sumOf { it.first } to results.mapNotNull { it.second }
    }

    suspend fun setFeedType(feed: Feed, type: String) = dao.updateFeed(feed.copy(type = type, typeLocked = true))
    /**
     * Compte social → adresse de son flux RSS.
     * Mastodon : « @nom@instance » ou https://instance/@nom → https://instance/@nom.rss
     * Bluesky : « nom.bsky.social » (ou tout domaine) ou https://bsky.app/profile/nom → https://bsky.app/profile/nom/rss
     */
    fun socialFeedUrl(input: String): String? {
        val t = input.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        Regex("^@?([\\w.-]+)@([\\w.-]+\\.[a-z]{2,})$", RegexOption.IGNORE_CASE).find(t)?.let {
            return "https://${it.groupValues[2]}/@${it.groupValues[1]}.rss"
        }
        Regex("^bsky\\.app/profile/([^/]+)", RegexOption.IGNORE_CASE).find(t)?.let {
            return "https://bsky.app/profile/${it.groupValues[1]}/rss"
        }
        Regex("^([\\w-]+\\.[a-z]{2,})/@([\\w.-]+?)(\\.rss)?$", RegexOption.IGNORE_CASE).find(t)?.let {
            return "https://${it.groupValues[1]}/@${it.groupValues[2]}.rss"
        }
        Regex("^@?([\\w-]+(\\.[\\w-]+)+)$").find(t)?.let {
            return "https://bsky.app/profile/${it.groupValues[1]}/rss"
        }
        return null
    }

    suspend fun addSocial(input: String): AddResult {
        val url = socialFeedUrl(input) ?: return AddResult.Error(appContext.str(R.string.social_invalid))
        return addFeed(url, forcedType = FeedType.SOCIAL, discover = false)
    }

    suspend fun setAudioOnly(feed: Feed, audioOnly: Boolean) = dao.updateFeed(feed.copy(audioOnly = audioOnly))
    suspend fun setFullText(feed: Feed, fullText: Boolean) = dao.updateFeed(feed.copy(fullText = fullText))
    suspend fun deleteFeed(feed: Feed) = dao.deleteFeed(feed.id)

    // ---------- Comptes sociaux d'un abonnement ----------

    private val socialPrefs = appContext.getSharedPreferences("social_accounts", Context.MODE_PRIVATE)

    /**
     * Comptes Bluesky et Mastodon indiqués par le site d'un abonnement, et pas encore suivis.
     * Le site n'est consulté qu'une fois par mois ; [hideSocialAccounts] retire la proposition pour de bon.
     */
    suspend fun socialAccounts(feed: Feed): List<SocialAccount> = withContext(Dispatchers.IO) {
        val site = feed.siteUrl?.takeIf { it.startsWith("http") } ?: return@withContext emptyList()
        val saved = socialPrefs.getString(feed.id.toString(), null)?.let(::JSONObject)
        if (saved?.optBoolean("hidden") == true) return@withContext emptyList()
        val accounts = if (saved != null && System.currentTimeMillis() - saved.getLong("at") < SOCIAL_CHECK_MS) {
            val a = saved.getJSONArray("accounts")
            (0 until a.length()).map { a.getJSONObject(it) }.map { SocialAccount(it.getString("handle"), it.getString("name"), it.getString("network")) }
        } else {
            val found = try { findSocialAccounts(site) } catch (e: java.io.IOException) { return@withContext emptyList() }
            val a = JSONArray(found.map { JSONObject().put("handle", it.handle).put("name", it.name).put("network", it.network) })
            socialPrefs.edit().putString(feed.id.toString(), JSONObject().put("at", System.currentTimeMillis()).put("accounts", a).toString()).apply()
            found
        }
        val followed = dao.allFeeds().filter { it.type == FeedType.SOCIAL }.map { it.url.lowercase() }.toSet()
        accounts.filter { socialFeedUrl(it.handle)?.lowercase() !in followed }
    }

    fun hideSocialAccounts(feed: Feed) =
        socialPrefs.edit().putString(feed.id.toString(), JSONObject().put("hidden", true).toString()).apply()

    /** Au plus trois comptes, dont l'existence est vérifiée. Lève une IOException sans connexion. */
    private suspend fun findSocialAccounts(site: String): List<SocialAccount> = coroutineScope {
        val html = try {
            String(fetch(site).second, Charsets.UTF_8)
        } catch (e: java.io.IOException) {
            throw e
        } catch (_: Exception) {
            "" // Page refusée ou disparue : il reste le nom de domaine.
        }
        val found = listOfNotNull(SocialLinks.domainHandle(site)?.let { SocialLinks.BLUESKY to it }) + SocialLinks.find(html)
        found.distinct().take(8).map { (network, handle) -> async { checkSocialAccount(network, handle) } }.awaitAll().filterNotNull().take(3)
    }

    /** Le compte tel que son réseau le présente, ou null s'il n'existe pas. */
    private fun checkSocialAccount(network: String, handle: String): SocialAccount? = try {
        val name = if (network == SocialLinks.BLUESKY) {
            val q = java.net.URLEncoder.encode(handle, "UTF-8")
            JSONObject(String(fetch("https://public.api.bsky.app/xrpc/app.bsky.actor.getProfile?actor=$q").second, Charsets.UTF_8)).optString("displayName")
        } else {
            val url = socialFeedUrl(handle)!!
            val (finalUrl, bytes) = fetch(url)
            if (!looksLikeFeed(bytes)) throw Exception("not a feed")
            FeedParser.parse(ByteArrayInputStream(bytes), finalUrl).title
        }
        SocialAccount(handle, name.ifBlank { handle }, network)
    } catch (_: Exception) {
        null
    }

    // ---------- Recherche dans les épisodes ----------

    /**
     * Éléments qui contiennent tous les mots de [query] dans leur titre ou le nom de leur flux, puis dans leur texte.
     * La liste d'identifiants s'allonge au fil de la recherche ; [SEARCH_LIMIT] résultats au plus.
     */
    fun searchItems(query: String): Flow<List<Long>> = flow {
        val terms = TextMatch.terms(query)
        val found = mutableListOf<Long>()
        val rest = mutableListOf<Pair<ItemTitle, String>>()
        for (t in dao.titles()) {
            val text = TextMatch.fold(t.title + " " + t.feedTitle)
            if (terms.all { it in text }) found.add(t.id) else rest.add(t to text)
        }
        emit(found.take(SEARCH_LIMIT))
        for (chunk in rest.chunked(200)) {
            if (found.size >= SEARCH_LIMIT) break
            val contents = dao.contents(chunk.map { it.first.id }).associate { it.id to it.content }
            val more = chunk.filter { (t, title) ->
                contents[t.id]?.let { html ->
                    val text = TextMatch.foldHtml(html)
                    terms.all { it in text || it in title }
                } == true
            }
            if (more.isNotEmpty()) {
                found.addAll(more.map { it.first.id })
                emit(found.take(SEARCH_LIMIT))
            }
        }
    }.flowOn(Dispatchers.Default)

    // ---------- Statistiques d'écoute ----------

    /** Ajoute au jour en cours le temps écouté, par élément. */
    suspend fun addListening(msByItem: Map<Long, Long>) {
        val day = java.time.LocalDate.now().toEpochDay()
        for ((id, ms) in msByItem) dao.itemWithFeed(id)?.let { dao.addListening(day, it.feedId, it.feedTitle, ms) }
    }

    // ---------- Éléments ----------

    /** Retire un élément (des nouveautés ou d'une liste). Le fichier d'un favori est gardé. */
    suspend fun dismiss(id: Long) = dao.setStatus(id, ItemStatus.DONE)

    /** Envoie un élément dans sa liste de lecture (lecture en streaming). */
    suspend fun queue(id: Long) {
        dao.setStatus(id, ItemStatus.QUEUED, System.currentTimeMillis())
        dedupeQueue()
    }

    /**
     * Retire les doublons de la liste de lecture : même vidéo YouTube, même fichier
     * (adresse sans ses paramètres) ou même titre dans le même flux. On garde le premier de la liste.
     * Renvoie le nombre de doublons retirés.
     */
    suspend fun dedupeQueue(): Int {
        val queued = dao.queuedList()
        fun key(i: ItemWithFeed): List<String> = listOfNotNull(
            i.youtubeId?.let { "yt:$it" },
            i.mediaUrl?.substringBefore('?')?.lowercase()?.let { "media:$it" },
            "title:${i.feedId}:${i.title.trim().lowercase()}",
        )
        val seen = mutableSetOf<String>()
        var removed = 0
        for (i in queued) {
            val keys = key(i)
            if (keys.any { it in seen }) {
                dao.setStatus(i.id, ItemStatus.DONE)
                removed++
            } else seen.addAll(keys)
        }
        return removed
    }

    /** Nouvel ordre d'une liste de lecture, après déplacement d'un épisode. */
    suspend fun reorderQueue(ordered: List<ItemWithFeed>) {
        // On réutilise les mêmes horodatages, dans le nouvel ordre : les autres listes ne bougent pas.
        val times = ordered.map { it.queuedAt }.sorted()
        var prev = Long.MIN_VALUE
        ordered.forEachIndexed { index, item ->
            val t = maxOf(times[index], prev + 1)
            prev = t
            if (t != item.queuedAt) dao.setStatus(item.id, ItemStatus.QUEUED, t)
        }
    }

    suspend fun restore(id: Long, status: String, queuedAt: Long = 0) = dao.setStatus(id, status, queuedAt)

    /** Élément lu à 90 % : il quitte sa liste de lecture et compte comme lu (la position est gardée). */
    suspend fun markListened(id: Long) {
        dao.setStatus(id, ItemStatus.DONE)
        dao.setRead(id, true)
    }

    /** Élément lu jusqu'au bout : il quitte sa liste de lecture. */
    suspend fun finishItem(id: Long) {
        dao.setStatus(id, ItemStatus.DONE)
        dao.setPosition(id, 0)
        dao.setRead(id, true)
    }

    /** Étoile : un favori est téléchargé ; retirer l'étoile efface le fichier. */
    suspend fun setFavorite(id: Long, fav: Boolean) {
        dao.setFavorite(id, fav)
        val item = dao.itemWithFeed(id) ?: return
        if (fav) Downloads.enqueue(appContext, item) else dropFile(item)
    }

    private suspend fun dropFile(item: ItemWithFeed) {
        Downloads.cancel(appContext, item.id)
        withContext(Dispatchers.IO) {
            Downloads.deleteParts(appContext, item.id)
            item.localPath?.let { Downloads.deleteLocal(appContext, it) }
        }
        if (item.localPath != null) dao.setLocalPath(item.id, null)
    }

    /** Au démarrage : télécharge les favoris qui n'ont pas leur fichier, efface les fichiers des non-favoris. */
    suspend fun syncDownloads() {
        dedupeQueue()
        dao.filesWithoutFavorite().forEach { dropFile(it) }
        dao.favoritesWithoutFile().forEach { Downloads.enqueue(appContext, it) }
    }

    suspend fun markRead(id: Long) = dao.setRead(id, true)

    /**
     * Article complet : beaucoup de flux ne donnent qu'un résumé. On charge alors la page de l'article
     * et on en extrait le texte principal (Readability), gardé ensuite dans la base.
     * Renvoie le contenu à afficher, ou null si la page n'a pas pu être lue.
     */
    suspend fun fullArticle(item: ItemWithFeed, force: Boolean = false): String? = withContext(Dispatchers.IO) {
        val current = item.content.orEmpty()
        val link = item.link ?: return@withContext null
        // Déjà chargé une fois : le contenu gardé est l'article complet.
        if (!force && fullTextDone.contains(item.id)) return@withContext null
        if (!force && !item.fullText && plainLength(current) >= 1500) return@withContext null
        try {
            val (finalUrl, bytes) = fetch(link)
            // Jsoup lit l'encodage annoncé par la page (utf-8, iso-8859-1…).
            val doc = Jsoup.parse(ByteArrayInputStream(bytes), null, finalUrl)
            val article = Readability4JExtended(finalUrl, doc).parse()
            val html = article.content ?: return@withContext null
            fullTextDone.add(item.id)
            if (plainLength(html) <= plainLength(current)) return@withContext null
            dao.setContent(item.id, html)
            html
        } catch (_: Throwable) {
            null
        }
    }

    private val fullTextDone = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    /**
     * Article extrait d'une page déjà affichée par un vrai navigateur (WebView).
     * Sert pour les sites qui bloquent les téléchargements directs (Le Monde, protection anti-robots).
     */
    suspend fun articleFromRenderedPage(item: ItemWithFeed, url: String, html: String): String? = withContext(Dispatchers.Default) {
        try {
            val content = Readability4JExtended(url, html).parse().content ?: return@withContext null
            if (plainLength(content) <= plainLength(item.content.orEmpty())) return@withContext null
            dao.setContent(item.id, content)
            fullTextDone.add(item.id)
            content
        } catch (_: Throwable) {
            null
        }
    }

    private fun plainLength(html: String) = html.replace(Regex("<[^>]*>"), "").replace(Regex("\\s+"), " ").trim().length

    // ---------- Import des abonnements ----------

    /** Bilan d'un import. [skipped] : abonnements NewPipe hors YouTube (SoundCloud, PeerTube…), sans flux RSS. */
    data class ImportResult(
        val added: Int, val exists: Int, val errors: Int, val skipped: Int,
        val queued: Int = 0, val favorites: Int = 0,
    )

    /**
     * Importe un fichier d'abonnements en reconnaissant son format :
     * OPML, export JSON de NewPipe, CSV de Google Takeout (abonnements YouTube) ou base AntennaPod (.db).
     */
    suspend fun importSubscriptions(input: InputStream, onProgress: (Int, Int) -> Unit): ImportResult = withContext(Dispatchers.IO) {
        val bytes = input.readBytes()
        if (bytes.size > 16 && String(bytes, 0, 15, Charsets.US_ASCII) == "SQLite format 3") {
            return@withContext importAntennaPod(bytes, onProgress)
        }
        val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        var skipped = 0
        val fullTextUrls = mutableSetOf<String>()
        val folders = mutableMapOf<String, String>()
        val urls: List<String> = when {
            text.startsWith("{") || text.startsWith("[") -> {
                val (u, s) = parseNewPipeJson(text)
                skipped = s
                u
            }
            text.startsWith("<") -> parseOpml(ByteArrayInputStream(bytes), fullTextUrls, folders)
            else -> parseTakeoutCsv(text)
        }
        if (urls.isEmpty() && skipped == 0) throw Exception(appContext.str(R.string.import_none))
        val added = AtomicInteger()
        val exists = AtomicInteger()
        val errors = AtomicInteger()
        val done = AtomicInteger()
        val unique = urls.map { normalize(it) }.distinct()
        val sem = Semaphore(4)
        coroutineScope {
            unique.map { u ->
                async {
                    sem.withPermit {
                        // Adresse de site (blog, @pseudo YouTube…) au lieu d'un flux : on cherche le flux sur la page.
                        val r = addFeed(u, discover = true)
                        when (r) {
                            is AddResult.Added -> added.incrementAndGet()
                            is AddResult.Exists -> exists.incrementAndGet()
                            is AddResult.Error -> errors.incrementAndGet()
                        }
                        // Feeder : « texte intégral par défaut » devient l'option « article complet ».
                        val feed = (r as? AddResult.Added)?.feed ?: (r as? AddResult.Exists)?.feed
                        if (feed != null && u in fullTextUrls) dao.feed(feed.id)?.let { dao.updateFeed(it.copy(fullText = true)) }
                        // Dossier du fichier OPML, sans déplacer un abonnement déjà rangé.
                        val folder = folders[u]
                        if (feed != null && folder != null && dao.feed(feed.id)?.folder == null) dao.setFolder(listOf(feed.id), folder)
                        onProgress(done.incrementAndGet(), unique.size)
                    }
                }
            }.awaitAll()
        }
        ImportResult(added.get(), exists.get(), errors.get(), skipped)
    }

    /**
     * Base exportée par AntennaPod (Réglages > Import/Export > Exporter la base de données).
     * Importe les abonnements, puis la liste de lecture dans son ordre avec la position de reprise,
     * puis les favoris. Un épisode trop ancien pour être encore dans le flux est recréé à partir de la base.
     */
    private suspend fun importAntennaPod(bytes: ByteArray, onProgress: (Int, Int) -> Unit): ImportResult = coroutineScope {
        val file = java.io.File(appContext.cacheDir, "antennapod-import.db")
        file.writeBytes(bytes)
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        try {
            // 1. Abonnements (les dossiers locaux d'AntennaPod n'ont pas d'adresse web : ignorés).
            val apFeeds = mutableListOf<Pair<Long, String>>()
            var skipped = 0
            db.rawQuery("SELECT id, download_url FROM Feeds", null).use { c ->
                while (c.moveToNext()) {
                    val url = c.getString(1).orEmpty()
                    if (url.startsWith("http")) apFeeds.add(c.getLong(0) to url) else skipped++
                }
            }
            if (apFeeds.isEmpty()) throw Exception(appContext.str(R.string.import_none))
            val feedMap = java.util.concurrent.ConcurrentHashMap<Long, Long>()
            val added = AtomicInteger()
            val exists = AtomicInteger()
            val errors = AtomicInteger()
            val done = AtomicInteger()
            val sem = Semaphore(4)
            apFeeds.map { (apId, url) ->
                async {
                    sem.withPermit {
                        when (val r = addFeed(url, discover = false)) {
                            is AddResult.Added -> { added.incrementAndGet(); feedMap[apId] = r.feed.id }
                            is AddResult.Exists -> { exists.incrementAndGet(); feedMap[apId] = r.feed.id }
                            is AddResult.Error -> errors.incrementAndGet()
                        }
                        onProgress(done.incrementAndGet(), apFeeds.size)
                    }
                }
            }.awaitAll()

            // Retrouve (ou recrée) dans BindZem l'épisode d'une ligne de la requête ci-dessous.
            fun episodeQuery(from: String) = """
                SELECT fi.feed, fi.item_identifier, fi.title, fi.link, fi.pubDate,
                       fm.download_url, fm.mime_type, fm.position, fm.duration
                FROM $from x JOIN FeedItems fi ON fi.id = x.feeditem
                LEFT JOIN FeedMedia fm ON fm.feeditem = fi.id
                ORDER BY x.id
            """
            suspend fun resolve(c: android.database.Cursor): Pair<Long, Long>? {
                val feedId = feedMap[c.getLong(0)] ?: return null
                val title = c.getString(2) ?: return null
                val mediaUrl = c.getString(5)
                val guid = c.getString(1)?.takeIf { it.isNotBlank() } ?: c.getString(3) ?: mediaUrl ?: title
                val position = if (c.isNull(7)) 0L else c.getLong(7)
                dao.findItem(feedId, guid, mediaUrl, title)?.let { return it to position }
                val item = Item(
                    feedId = feedId, guid = guid, title = title, link = c.getString(3),
                    pubDate = if (c.isNull(4)) 0L else c.getLong(4),
                    mediaUrl = mediaUrl, mediaType = c.getString(6),
                    durationSec = if (c.isNull(8)) 0L else c.getLong(8) / 1000,
                    status = ItemStatus.DONE,
                )
                val id = dao.insertItems(listOf(item)).firstOrNull()?.takeIf { it > 0 }
                    ?: dao.findItem(feedId, guid, mediaUrl, title) ?: return null
                return id to position
            }

            // 2. Liste de lecture, dans l'ordre d'AntennaPod, avec la position de reprise.
            var queued = 0
            val base = System.currentTimeMillis()
            db.rawQuery(episodeQuery("Queue"), null).use { c ->
                while (c.moveToNext()) {
                    val (id, position) = resolve(c) ?: continue
                    dao.setStatus(id, ItemStatus.QUEUED, base + queued)
                    if (position > 0) dao.setPosition(id, position)
                    queued++
                }
            }

            // 3. Favoris : gardés et téléchargés, comme dans BindZem.
            var favorites = 0
            val hasFavorites = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='Favorites'", null).use { it.count > 0 }
            if (hasFavorites) db.rawQuery(episodeQuery("Favorites"), null).use { c ->
                while (c.moveToNext()) {
                    val (id, _) = resolve(c) ?: continue
                    setFavorite(id, true)
                    favorites++
                }
            }
            dedupeQueue()
            ImportResult(added.get(), exists.get(), errors.get(), skipped, queued, favorites)
        } finally {
            db.close()
            file.delete()
        }
    }

    /** [folders] reçoit le dossier de chaque flux : la ligne sans adresse qui le contient. */
    private fun parseOpml(input: InputStream, fullTextUrls: MutableSet<String>, folders: MutableMap<String, String>): List<String> {
        val open = ArrayDeque<String?>()
        val urls = mutableListOf<String>()
        val p = Xml.newPullParser()
        p.setInput(input, null)
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name.equals("outline", true)) {
                val u = p.getAttributeValue(null, "xmlUrl") ?: p.getAttributeValue(null, "xmlurl")
                if (!u.isNullOrBlank()) {
                    urls.add(u.trim())
                    val full = (0 until p.attributeCount).any {
                        (p.getAttributeName(it).endsWith("fullTextByDefault") || p.getAttributeName(it) == "fullText") &&
                            p.getAttributeValue(it) == "true"
                    }
                    if (full) fullTextUrls.add(normalize(u.trim()))
                    open.lastOrNull { it != null }?.let { folders[normalize(u.trim())] = it }
                    open.addLast(null)
                } else open.addLast((p.getAttributeValue(null, "text") ?: p.getAttributeValue(null, "title"))?.trim()?.takeIf { it.isNotEmpty() })
            } else if (ev == XmlPullParser.END_TAG && p.name.equals("outline", true)) open.removeLastOrNull()
            ev = p.next()
        }
        // Tout dans une seule ligne (« Abonnements YouTube ») : c'est l'enveloppe du fichier, pas un rangement.
        if (urls.size > 1 && folders.size == urls.map { normalize(it) }.distinct().size && folders.values.distinct().size == 1) folders.clear()
        return urls
    }

    /**
     * Export NewPipe : {"subscriptions":[{"service_id":0,"url":"https://www.youtube.com/channel/UC…","name":"…"}]}.
     * service_id 0 = YouTube ; les autres services n'ont pas de flux RSS et sont ignorés.
     * Renvoie (adresses YouTube, nombre d'abonnements ignorés).
     */
    private fun parseNewPipeJson(text: String): Pair<List<String>, Int> {
        val arr = if (text.startsWith("[")) JSONArray(text)
        else JSONObject(text).optJSONArray("subscriptions") ?: throw Exception(appContext.str(R.string.import_none))
        val urls = mutableListOf<String>()
        var skipped = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            if (o.optInt("service_id", 0) == 0 && url.contains("youtube.com")) urls.add(url) else skipped++
        }
        return urls to skipped
    }

    /** CSV Google Takeout : « Channel Id,Channel Url,Channel Title » (en-têtes traduits selon la langue). */
    private fun parseTakeoutCsv(text: String): List<String> =
        Regex("(?<![\\w-])UC[\\w-]{22}(?![\\w-])").findAll(text).map { youtubeFeed(it.value) }.distinct().toList()

    suspend fun exportOpml(out: OutputStream) = withContext(Dispatchers.IO) {
        fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n<head><title>${esc(appContext.str(R.string.export_title))}</title></head>\n<body>\n")
        fun add(f: Feed) {
            sb.append("  <outline type=\"rss\" text=\"${esc(f.title)}\" title=\"${esc(f.title)}\" xmlUrl=\"${esc(f.url)}\"")
            f.siteUrl?.let { sb.append(" htmlUrl=\"${esc(it)}\"") }
            sb.append(" category=\"${f.type}\"")
            if (f.fullText) sb.append(" fullText=\"true\"")
            sb.append("/>\n")
        }
        val (inFolder, alone) = dao.allFeeds().sortedBy { it.title.lowercase() }.partition { it.folder != null }
        for ((folder, feeds) in inFolder.groupBy { it.folder!! }.entries.sortedBy { it.key.lowercase() }) {
            sb.append("  <outline text=\"${esc(folder)}\" title=\"${esc(folder)}\">\n")
            feeds.forEach(::add)
            sb.append("  </outline>\n")
        }
        alone.forEach(::add)
        sb.append("</body>\n</opml>\n")
        out.write(sb.toString().toByteArray())
    }

    companion object {
        const val SEARCH_LIMIT = 200
        private const val SOCIAL_CHECK_MS = 30L * 24 * 3600 * 1000
    }
}
