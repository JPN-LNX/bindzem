package fr.bindzem.ui

import fr.bindzem.i18n.plural
import fr.bindzem.i18n.str
import fr.bindzem.R
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.bindzem.BindZemApp
import fr.bindzem.data.Feed
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.data.KeywordFilters
import fr.bindzem.data.Repository
import fr.bindzem.data.Update
import fr.bindzem.music.M3u
import fr.bindzem.music.Track
import fr.bindzem.playback.PlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Message affiché en bas de l'écran, avec une action facultative (ex. « Annuler »). */
data class UiMessage(val text: String, val actionLabel: String? = null, val long: Boolean = false, val action: (() -> Unit)? = null)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val bz = app as BindZemApp
    val repo: Repository = bz.repo
    val player = bz.player
    val music = bz.music
    private val updates = bz.updates

    private fun str(id: Int, vararg args: Any) = getApplication<Application>().str(id, *args)
    private fun plural(id: Int, n: Int) = getApplication<Application>().plural(id, n)

    init {
        player.onError = { reason -> say(UiMessage(str(R.string.playback_failed, reason), long = true)) }
    }

    override fun onCleared() {
        player.onError = null
    }

    /** Nouvelle version à annoncer, ou null. */
    var updateAlert by mutableStateOf<Update?>(null)
        private set

    fun checkUpdate() = viewModelScope.launch {
        updates.check()
        updateAlert = updates.toAnnounce()
    }

    fun closeUpdateAlert() {
        updateAlert?.let { updates.setAnnounced(it) }
        updateAlert = null
    }

    fun scanMusic() = viewModelScope.launch { music.scan() }

    /** Crée une playlist avec ces morceaux ; renvoie son numéro. */
    fun createPlaylist(name: String, tracks: List<Track> = emptyList()): Long {
        val p = music.playlists.create(name, tracks.map { it.key })
        if (tracks.isNotEmpty()) say(UiMessage(str(R.string.playlist_added, p.name, p.keys.size)))
        return p.id
    }

    fun addToPlaylist(id: Long, tracks: List<Track>) {
        val name = music.playlists.get(id)?.name ?: return
        val added = music.playlists.add(id, tracks.map { it.key })
        say(UiMessage(if (added == 0) str(R.string.playlist_already, name) else str(R.string.playlist_added, name, added)))
    }

    /** Retire un morceau d'une playlist, sans l'effacer du téléphone. */
    fun removeFromPlaylist(id: Long, track: Track) {
        val index = music.playlists.get(id)?.keys?.indexOf(track.key)?.takeIf { it >= 0 } ?: return
        music.playlists.remove(id, track.key)
        say(UiMessage(str(R.string.playlist_track_removed), str(R.string.action_undo)) { music.playlists.restore(id, track.key, index) })
    }

    fun importPlaylist(uri: Uri) = viewModelScope.launch {
        try {
            val cr = getApplication<Application>().contentResolver
            if (!music.scanned.value) music.scan()
            val library = music.allTracks.value
            val (name, keys) = withContext(Dispatchers.IO) {
                // Une playlist est un petit fichier de texte : au-delà, c'est un autre fichier choisi par erreur.
                val bytes = cr.openInputStream(uri)?.use { it.readBytesUpTo(MAX_PLAYLIST_BYTES) } ?: throw Exception(str(R.string.import_unreadable))
                val parsed = M3u.parse(M3u.decode(bytes))
                val fileName = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                val name = parsed.name ?: fileName?.substringBeforeLast('.')?.trim()?.ifEmpty { null } ?: str(R.string.playlist_new)
                name to M3u.match(parsed.entries, library.map { M3u.Candidate(it.key, it.path, it.artist, it.title) })
            }
            val found = keys.filterNotNull()
            if (found.isEmpty()) throw Exception(str(R.string.playlist_import_none))
            val p = music.playlists.create(name, found)
            val missing = keys.size - found.size
            say(UiMessage(str(R.string.playlist_added, p.name, p.keys.size) + if (missing > 0) " · " + str(R.string.playlist_import_missing, missing) else "", long = true))
        } catch (e: Exception) {
            say(UiMessage(str(R.string.import_failed, e.message ?: e.javaClass.simpleName), long = true))
        }
    }

    fun exportPlaylist(name: String, tracks: List<Track>, uri: Uri) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) {
                val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt") ?: throw Exception(str(R.string.import_unreadable))
                out.use { it.write(M3u.write(name, tracks).toByteArray()) }
            }
            say(UiMessage(str(R.string.playlist_exported)))
        } catch (e: Exception) {
            say(UiMessage(str(R.string.export_failed, e.message ?: e.javaClass.simpleName)))
        }
    }

    val socialItems = repo.dao.socialItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Ajoute un compte Mastodon ou Bluesky ; renvoie un message d'erreur, ou null si c'est bon. */
    suspend fun addSocial(input: String): String? = when (val r = repo.addSocial(input)) {
        is Repository.AddResult.Added -> { say(UiMessage(str(R.string.social_added, r.feed.title))); null }
        is Repository.AddResult.Exists -> str(R.string.social_exists)
        is Repository.AddResult.Error -> r.message
    }

    /** Nouveautés, sans les titres qui contiennent un mot masqué. */
    val newItems = combine(repo.dao.newItems(), repo.keywords.words) { items, words ->
        val hidden = KeywordFilters.matcher(words)
        items.filterNot { hidden(it.title) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favorites = repo.dao.favoriteItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val queued = repo.dao.queuedItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val feeds = repo.dao.feeds().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Dossier affiché sur l'Accueil (null = tous), gardé quand on change d'onglet. */
    var homeFolder by mutableStateOf<String?>(null)

    val lastPublished = repo.dao.lastPublished().map { l -> l.associate { it.feedId to it.date } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Pour chaque mot masqué, nombre de titres concernés parmi tous les éléments reçus. */
    val hiddenCounts = repo.keywords.words.map { words ->
        if (words.isEmpty()) return@map emptyMap()
        val titles = repo.dao.titles().map { it.title }
        words.associateWith { titles.count(KeywordFilters.matcher(listOf(it))) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Recherche dans les épisodes ; [itemResults] est null tant que rien n'est cherché. */
    val itemQuery = MutableStateFlow("")
    val itemResults = itemQuery.debounce(300).map { it.trim() }.distinctUntilChanged().flatMapLatest { q ->
        // Une seule lettre latine donnerait presque tout ; un seul idéogramme est déjà un mot.
        if (q.isEmpty() || (q.length == 1 && q[0].code < 0x530)) flowOf(null)
        else repo.searchItems(q).flatMapLatest { ids ->
            val rank = ids.withIndex().associate { (i, id) -> id to i }
            repo.dao.itemsFlow(ids).map { items -> items.sortedBy { rank[it.id] } }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun listening(days: Int) = repo.dao.listening(if (days == 0) 0 else java.time.LocalDate.now().toEpochDay() - days + 1)
    fun clearListening() = viewModelScope.launch { repo.dao.clearListening() }

    fun saveFolder(old: String?, name: String, ids: List<Long>) = viewModelScope.launch {
        repo.dao.saveFolder(old, name, ids)
        if (old != null && homeFolder == old) homeFolder = name
    }
    fun deleteFolder(name: String) = viewModelScope.launch { repo.dao.clearFolder(name) }
    fun setFolder(feed: Feed, folder: String?) = viewModelScope.launch { repo.dao.setFolder(listOf(feed.id), folder) }

    /** Marque ces éléments comme lus et les retire de leur liste, avec possibilité d'annuler. */
    fun markAllRead(items: List<ItemWithFeed>) = viewModelScope.launch {
        repo.dao.markAllDone(items.map { it.id })
        say(UiMessage(str(R.string.marked_read, items.size), str(R.string.action_undo), long = true) {
            viewModelScope.launch { repo.dao.restoreAll(items) }
        })
    }

    var refreshing by mutableStateOf(false)
        private set

    /** Flux en erreur à la dernière actualisation ; [showFeedErrors] ouvre leur liste (bouton « Voir »). */
    var feedErrors by mutableStateOf<List<Repository.FeedError>>(emptyList())
        private set
    var showFeedErrors by mutableStateOf(false)

    suspend fun changeFeedUrl(feed: Feed, url: String): String? {
        val err = repo.changeFeedUrl(feed, url)
        if (err == null) {
            feedErrors = feedErrors.filter { it.feed.id != feed.id }
            say(UiMessage(str(R.string.feed_url_updated, feed.title)))
        }
        return err
    }
    var importProgress by mutableStateOf<String?>(null)
        private set

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages

    private fun say(msg: UiMessage) {
        _messages.tryEmit(msg)
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            val (count, errors) = repo.refreshAll()
            repo.dedupeQueue()
            refreshing = false
            feedErrors = errors
            if (errors.isNotEmpty()) {
                say(UiMessage(plural(R.plurals.new_items, count) + " · " + plural(R.plurals.feeds_in_error, errors.size), str(R.string.action_view), long = true) { showFeedErrors = true })
            } else {
                say(UiMessage(if (count == 0) str(R.string.nothing_new) else plural(R.plurals.new_items, count)))
            }
        }
    }

    /** Retire un élément (des nouveautés ou d'une liste de lecture), avec possibilité d'annuler. */
    /** Supprimer un épisode : il quitte sa liste et le lecteur, et son fichier téléchargé est effacé. */
    fun deleteEpisode(item: ItemWithFeed) = viewModelScope.launch {
        player.dropCurrentFeedItem(item.id)
        repo.dismiss(item.id)
        if (item.favorite || item.localPath != null) repo.setFavorite(item.id, false)
        say(UiMessage(str(R.string.episode_deleted)))
    }
    fun deleteCurrentEpisode(item: ItemWithFeed) = deleteEpisode(item)

    /** Présentation ouverte : on prépare la lecture pour que le son parte plus vite. */
    fun warmUp(item: ItemWithFeed) {
        if (item.listType == fr.bindzem.data.FeedType.NEWS || item.localPath != null) return
        viewModelScope.launch(Dispatchers.IO) { PlaybackService.warmUp(item.mediaUrl, item.youtubeId) }
    }

    fun reorder(ordered: List<ItemWithFeed>) = viewModelScope.launch { repo.reorderQueue(ordered) }

    fun remove(item: ItemWithFeed) {
        viewModelScope.launch {
            repo.dismiss(item.id)
            say(UiMessage(str(R.string.item_removed), str(R.string.action_undo)) {
                viewModelScope.launch { repo.restore(item.id, item.status, item.queuedAt) }
            })
        }
    }

    /** Envoie un élément des nouveautés dans la liste de lecture de son type. */
    fun queue(item: ItemWithFeed) {
        viewModelScope.launch {
            repo.queue(item.id)
            val list = str(fr.bindzem.data.FeedType.label(item.listType))
            say(UiMessage(str(R.string.queued_in, list), str(R.string.action_undo)) {
                viewModelScope.launch { repo.restore(item.id, item.status) }
            })
        }
    }

    fun markRead(item: ItemWithFeed) = viewModelScope.launch { repo.markRead(item.id) }
    fun toggleFavorite(item: ItemWithFeed) = viewModelScope.launch { repo.setFavorite(item.id, !item.favorite) }

    suspend fun item(id: Long): ItemWithFeed? = repo.dao.itemWithFeed(id)
    fun feedItems(feedId: Long) = repo.dao.feedItems(feedId)
    suspend fun fullArticle(item: ItemWithFeed, force: Boolean = false): String? = repo.fullArticle(item, force)

    /** Si le téléchargement direct échoue, la page est ouverte dans un navigateur invisible, puis l'article en est extrait. */
    suspend fun fullArticleViaBrowser(item: ItemWithFeed): String? {
        val link = item.link ?: return null
        val html = renderPage(getApplication(), link) ?: return null
        return repo.articleFromRenderedPage(item, link, html)
    }

    suspend fun searchFeeds(query: String) = repo.searchFeeds(query)
    suspend fun searchVideos(query: String) = repo.searchVideos(query)

    /** Prépare une vidéo trouvée en ligne, puis la donne à [onReady] pour être lue comme celles des chaînes suivies. */
    fun openVideo(hit: Repository.VideoHit, onReady: (ItemWithFeed) -> Unit) = viewModelScope.launch {
        repo.videoItem(hit)?.let(onReady)
    }

    fun queueVideo(hit: Repository.VideoHit) = viewModelScope.launch { repo.videoItem(hit)?.let { queue(it) } }

    fun addFeed(url: String, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            when (val r = repo.addFeed(url)) {
                is Repository.AddResult.Added -> {
                    onResult(null)
                    say(UiMessage(str(R.string.subscribed_to, r.feed.title)))
                }
                is Repository.AddResult.Exists -> {
                    onResult(null)
                    say(UiMessage(str(R.string.already_subscribed_to, r.feed.title)))
                }
                is Repository.AddResult.Error -> onResult(r.message)
            }
        }
    }

    fun setFeedType(feed: Feed, type: String) = viewModelScope.launch { repo.setFeedType(feed, type) }
    fun setAudioOnly(feed: Feed, value: Boolean) = viewModelScope.launch { repo.setAudioOnly(feed, value) }
    fun setFullText(feed: Feed, value: Boolean) = viewModelScope.launch { repo.setFullText(feed, value) }
    fun deleteFeed(feed: Feed) = viewModelScope.launch {
        repo.deleteFeed(feed)
        say(UiMessage(str(R.string.unsubscribed_from, feed.title)))
    }

    fun importSubscriptions(uri: Uri) {
        viewModelScope.launch {
            importProgress = str(R.string.import_running)
            try {
                val cr = getApplication<Application>().contentResolver
                val input = withContext(Dispatchers.IO) { cr.openInputStream(uri) } ?: throw Exception(str(R.string.import_unreadable))
                val r = input.use { s ->
                    repo.importSubscriptions(s) { done, total -> importProgress = str(R.string.import_progress, done, total) }
                }
                val skipped = if (r.skipped > 0) " · " + str(R.string.import_skipped, r.skipped) else ""
                val queue = if (r.queued > 0 || r.favorites > 0) " · " + str(R.string.import_queue, r.queued, r.favorites) else ""
                say(UiMessage(str(R.string.import_result, r.added, r.exists, r.errors) + skipped + queue))
            } catch (e: Exception) {
                say(UiMessage(str(R.string.import_failed, e.message ?: e.javaClass.simpleName)))
            } finally {
                importProgress = null
            }
        }
    }

    fun exportOpml(uri: Uri) {
        viewModelScope.launch {
            try {
                val cr = getApplication<Application>().contentResolver
                withContext(Dispatchers.IO) { cr.openOutputStream(uri) }?.use { repo.exportOpml(it) }
                say(UiMessage(str(R.string.export_done)))
            } catch (e: Exception) {
                say(UiMessage(str(R.string.export_failed, e.message ?: e.javaClass.simpleName)))
            }
        }
    }

    fun message(text: String) = say(UiMessage(text))

    private fun InputStream.readBytesUpTo(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) throw Exception(str(R.string.import_unreadable))
            out.write(buffer, 0, n)
        }
    }

    private companion object {
        const val MAX_PLAYLIST_BYTES = 5 * 1024 * 1024
    }
}
