package fr.bindzem.playback

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** État de lecture affiché par le mini-lecteur et l'écran de lecture. */
data class PlaybackState(
    val itemId: Long? = null,
    val title: String = "",
    val subtitle: String = "",
    val artwork: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isVideo: Boolean = false,
)

class PlayerController(private val context: Context, private val repo: Repository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var pending: (() -> Unit)? = null
    private var lastItemId: Long? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    /** Le lecteur, pour l'affichage vidéo. */
    val player: Player? get() = controller

    private fun connect(then: () -> Unit) {
        controller?.let { then(); return }
        pending = then
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = future.get()
            controller = c
            c.addListener(listener)
            startTicker()
            pending?.invoke()
            pending = null
        }, ContextCompat.getMainExecutor(context))
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // L'élément précédent est fini : il quitte la liste de lecture.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                lastItemId?.let { finished(it) }
            }
            lastItemId = mediaItem?.mediaId?.toLongOrNull()
            refresh()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                lastItemId?.let { finished(it) }
                lastItemId = null
                controller?.clearMediaItems()
            }
            refresh()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) savePosition()
            refresh()
        }
    }

    private fun finished(id: Long) {
        scope.launch { repo.finishItem(id) }
    }

    private fun savePosition() {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val pos = c.currentPosition
        scope.launch { repo.dao.setPosition(id, pos) }
    }

    private fun startTicker() {
        scope.launch {
            var n = 0
            while (isActive) {
                refresh()
                if (++n % 20 == 0 && controller?.isPlaying == true) savePosition()
                delay(500)
            }
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val item = c.currentMediaItem
        if (item == null) {
            _state.value = PlaybackState()
            return
        }
        val md = item.mediaMetadata
        _state.value = PlaybackState(
            itemId = item.mediaId.toLongOrNull(),
            title = md.title?.toString() ?: "",
            subtitle = md.artist?.toString() ?: "",
            artwork = md.artworkUri?.toString(),
            isPlaying = c.isPlaying,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            isVideo = md.extras?.getBoolean("video") == true,
        )
    }

    /**
     * Lit une liste d'éléments à partir de [start] ; les suivants s'enchaînent.
     * Renvoie true si la lecture est en vidéo (en données mobiles, une vidéo YouTube passe en audio seul).
     */
    fun playList(items: List<ItemWithFeed>, start: Int, asVideo: Boolean): Boolean {
        val playable = items.drop(start).filter { it.localPath != null || it.mediaUrl != null || it.youtubeId != null }
        if (playable.isEmpty()) return false
        val metered = (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
        val first = playable.first()
        val video = asVideo && !(first.youtubeId != null && (metered || first.localPath != null))
        connect {
            val c = controller ?: return@connect
            savePosition()
            val mediaItems = playable.map { it.toMediaItem(asVideo && !(metered && it.youtubeId != null)) }
            c.setMediaItems(mediaItems, 0, first.positionMs)
            c.prepare()
            c.play()
        }
        return video
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun seekBack() = controller?.seekBack()
    fun seekForward() = controller?.seekForward()
    fun seekTo(ms: Long) = controller?.seekTo(ms)

    fun stop() {
        savePosition()
        controller?.stop()
        controller?.clearMediaItems()
    }

    /** Se reconnecte au service au démarrage de l'appli (pour retrouver une lecture en cours). */
    fun attach() = connect { refresh() }

    private fun ItemWithFeed.toMediaItem(asVideo: Boolean): MediaItem {
        // Un fichier téléchargé d'une vidéo YouTube ne contient que le son.
        val video = asVideo && !(localPath != null && youtubeId != null)
        val extras = android.os.Bundle().apply {
            putBoolean("video", video)
            youtubeId?.let { putString("yt", it) }
        }
        val uri = when {
            localPath != null -> Uri.fromFile(File(localPath))
            mediaUrl != null -> Uri.parse(mediaUrl)
            else -> Uri.parse("yt://$youtubeId?mode=" + if (video) "video" else "audio")
        }
        val art = imageUrl ?: feedImage
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(feedTitle)
                    .setArtworkUri(art?.let { Uri.parse(it) })
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
