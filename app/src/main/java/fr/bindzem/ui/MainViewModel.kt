package fr.bindzem.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.bindzem.BindZemApp
import fr.bindzem.data.Feed
import fr.bindzem.data.ItemStatus
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Message affiché en bas de l'écran, avec une action facultative (ex. « Annuler »). */
data class UiMessage(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null, val long: Boolean = false)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val bz = app as BindZemApp
    val repo: Repository = bz.repo
    val player = bz.player
    val music = bz.music

    fun scanMusic() = viewModelScope.launch { music.scan() }

    val socialItems = repo.dao.socialItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Ajoute un compte Mastodon ou Bluesky ; renvoie un message d'erreur, ou null si c'est bon. */
    suspend fun addSocial(input: String): String? = when (val r = repo.addSocial(input)) {
        is Repository.AddResult.Added -> { say(UiMessage("Compte ajouté : ${r.feed.title}")); null }
        is Repository.AddResult.Exists -> "Ce compte est déjà suivi"
        is Repository.AddResult.Error -> r.message
    }

    val newItems = repo.dao.newItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favorites = repo.dao.favoriteItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val queued = repo.dao.queuedItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val feeds = repo.dao.feeds().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
            say(UiMessage("Adresse mise à jour : ${feed.title}"))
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
                say(UiMessage("$count nouveauté(s) · ${errors.size} flux en erreur", "Voir", { showFeedErrors = true }, long = true))
            } else {
                say(UiMessage(if (count == 0) "Rien de neuf" else "$count nouveauté(s)"))
            }
        }
    }

    /** Retire un élément (des nouveautés ou d'une liste de lecture), avec possibilité d'annuler. */
    /** Supprimer un épisode : il quitte sa liste et le lecteur, et son fichier téléchargé est effacé. */
    fun deleteEpisode(item: ItemWithFeed) = viewModelScope.launch {
        player.dropCurrentFeedItem(item.id)
        repo.dismiss(item.id)
        if (item.favorite || item.localPath != null) repo.setFavorite(item.id, false)
        say(UiMessage("Épisode supprimé"))
    }
    fun deleteCurrentEpisode(item: ItemWithFeed) = deleteEpisode(item)

    fun reorder(ordered: List<ItemWithFeed>) = viewModelScope.launch { repo.reorderQueue(ordered) }

    fun remove(item: ItemWithFeed) {
        viewModelScope.launch {
            repo.dismiss(item.id)
            say(UiMessage("Élément retiré", "Annuler") {
                viewModelScope.launch { repo.restore(item.id, item.status, item.queuedAt) }
            })
        }
    }

    /** Envoie un élément des nouveautés dans la liste de lecture de son type. */
    fun queue(item: ItemWithFeed) {
        viewModelScope.launch {
            repo.queue(item.id)
            val list = fr.bindzem.data.FeedType.label(item.listType)
            say(UiMessage("Ajouté à la liste $list", "Annuler") {
                viewModelScope.launch { repo.restore(item.id, ItemStatus.NEW) }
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

    fun addFeed(url: String, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            when (val r = repo.addFeed(url)) {
                is Repository.AddResult.Added -> {
                    onResult(null)
                    say(UiMessage("Abonné à ${r.feed.title}"))
                }
                is Repository.AddResult.Exists -> {
                    onResult(null)
                    say(UiMessage("Déjà abonné à ${r.feed.title}"))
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
        say(UiMessage("Désabonné de ${feed.title}"))
    }

    fun importSubscriptions(uri: Uri) {
        viewModelScope.launch {
            importProgress = "Import en cours…"
            try {
                val cr = getApplication<Application>().contentResolver
                val input = withContext(Dispatchers.IO) { cr.openInputStream(uri) } ?: throw Exception("Fichier illisible")
                val r = input.use { s ->
                    repo.importSubscriptions(s) { done, total -> importProgress = "Import : $done / $total" }
                }
                val skipped = if (r.skipped > 0) " · ${r.skipped} ignoré(s) (sans flux RSS)" else ""
                val queue = if (r.queued > 0 || r.favorites > 0) " · ${r.queued} en liste de lecture · ${r.favorites} favori(s)" else ""
                say(UiMessage("${r.added} ajouté(s) · ${r.exists} déjà présent(s) · ${r.errors} en erreur$skipped$queue"))
            } catch (e: Exception) {
                say(UiMessage("Import impossible : ${e.message}"))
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
                say(UiMessage("Abonnements exportés"))
            } catch (e: Exception) {
                say(UiMessage("Export impossible : ${e.message}"))
            }
        }
    }

    fun message(text: String) = say(UiMessage(text))
}
