package fr.bindzem.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import fr.bindzem.data.FeedType
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.data.Repository
import fr.bindzem.music.MusicLibrary
import fr.bindzem.music.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Suite de la lecture : la liste de lecture [queue], après l'élément en cours.
 * Un élément lancé d'ailleurs (Accueil, abonnement, recherche) est suivi de toute la liste.
 */
class QueueFollower {
    /** Éléments placés avant celui en cours dans la liste : la lecture ne revient pas dessus. */
    private var skipped = emptySet<Long>()

    fun reset() {
        skipped = emptySet()
    }

    fun after(current: Long, queue: List<Long>): List<Long> {
        // L'élément en cours quitte la liste dès 90 % : on garde alors ce qu'on savait de sa place.
        val at = queue.indexOf(current)
        if (at >= 0) skipped = queue.take(at).toSet()
        return queue.filter { it != current && it !in skipped }
    }
}

/** État de lecture affiché par le mini-lecteur et l'écran de lecture. */
data class PlaybackState(
    /** Élément des flux en cours (null pour un morceau de musique). */
    val itemId: Long? = null,
    /** Quelque chose est chargé dans le lecteur (flux ou musique). */
    val active: Boolean = false,
    /** Morceau de la bibliothèque musicale. */
    val isMusic: Boolean = false,
    val musicId: Long? = null,
    val title: String = "",
    val subtitle: String = "",
    val artwork: String? = null,
    val isPlaying: Boolean = false,
    /** La lecture est demandée, mais le son n'est pas encore arrivé. */
    val isLoading: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isVideo: Boolean = false,
    /** Vidéo YouTube lue en son seul : l'image peut être affichée à la demande. */
    val canShowVideo: Boolean = false,
    /** Minuterie de sommeil : temps restant, ou null. */
    val sleepLeftMs: Long? = null,
    /** Minuterie de sommeil réglée sur la fin de l'épisode. */
    val sleepAtEnd: Boolean = false,
)

class PlayerController(private val context: Context, private val repo: Repository, private val music: MusicLibrary) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var pending: (() -> Unit)? = null
    private var lastItemId: Long? = null

    /** Prévenu, avec la raison, quand la lecture échoue. */
    var onError: ((String) -> Unit)? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    /** Le lecteur, pour l'affichage vidéo. */
    val player: Player? get() = controller

    // ---------- Suite de la lecture ----------

    /** Listes de lecture de tous les types, tenues à jour. */
    private var queue = emptyList<ItemWithFeed>()
    private val follower = QueueFollower()

    /** Type de l'élément lancé : la lecture suit la liste de ce type. */
    private var playingType = FeedType.AUDIO

    init {
        scope.launch {
            repo.dao.queuedIds().distinctUntilChanged().collect {
                queue = repo.dao.queuedList()
                followQueue()
            }
        }
    }

    private fun following(current: Long): List<ItemWithFeed> {
        val playable = queue.filter { it.listType == playingType && it.isPlayable() }.associateBy { it.id }
        return follower.after(current, playable.keys.toList()).map { playable.getValue(it) }
    }

    /** Met la suite du lecteur en accord avec la liste de lecture : ajout, retrait ou nouvel ordre. */
    private fun followQueue() {
        val c = controller ?: return
        val current = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val next = following(current)
        val from = c.currentMediaItemIndex + 1
        val planned = (from until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        if (planned == next.map { it.id.toString() }) return
        c.removeMediaItems(from, c.mediaItemCount)
        c.addMediaItems(next.map { it.toMediaItem() })
    }

    private fun ItemWithFeed.isPlayable() = localPath != null || mediaUrl != null || youtubeId != null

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
            saveMusicQueue()
            // L'élément précédent est fini : il quitte la liste de lecture.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                lastItemId?.let { finished(it) }
            }
            lastItemId = mediaItem?.mediaId?.toLongOrNull()
            followQueue()
            refresh()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) stoppedAtEnd()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                lastItemId?.let { finished(it) }
                lastItemId = null
                controller?.clearMediaItems()
            }
            refresh()
        }

        override fun onPlayerError(error: PlaybackException) {
            onError?.invoke(error.cause?.message?.takeIf { it.isNotBlank() } ?: error.errorCodeName)
            refresh()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) {
                savePosition()
                saveListening()
            }
            saveMusicQueue()
            refresh()
        }
    }

    /** Épisodes déjà comptés comme lus pendant cette lecture. */
    private val markedRead = mutableSetOf<Long>()

    /**
     * Un épisode est considéré comme lu dès 90 % de lecture : il quitte sa liste de lecture,
     * mais continue de jouer jusqu'au bout si on le laisse.
     */
    private fun checkNinetyPercent() {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val dur = c.duration
        if (dur <= 0 || id in markedRead) return
        if (c.currentPosition >= dur * 9 / 10) {
            markedRead.add(id)
            scope.launch { repo.markListened(id) }
        }
    }

    private fun finished(id: Long) {
        scope.launch { repo.finishItem(id) }
    }

    // ---------- Minuterie de sommeil ----------

    /** Heure d'arrêt (horloge du système depuis son démarrage), ou null. */
    private var sleepAt: Long? = null

    fun sleepIn(minutes: Int) {
        cancelSleep()
        sleepAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        refresh()
    }

    fun sleepAtEnd() {
        cancelSleep()
        PlaybackService.pauseAtEnd = true
        refresh()
    }

    fun cancelSleep() {
        sleepAt = null
        PlaybackService.pauseAtEnd = false
        refresh()
    }

    private fun checkSleep() {
        if (SystemClock.elapsedRealtime() < (sleepAt ?: return)) return
        cancelSleep()
        controller?.pause()
    }

    /** Arrêt demandé en fin d'épisode : il est fini, et le suivant attend, prêt à reprendre où il en était. */
    private fun stoppedAtEnd() {
        cancelSleep()
        val c = controller ?: return
        val ended = lastItemId
        val next = c.currentMediaItemIndex + 1
        val nextId = if (next < c.mediaItemCount) c.getMediaItemAt(next).mediaId else null
        scope.launch {
            ended?.let { repo.finishItem(it) }
            val position = nextId?.toLongOrNull()?.let { repo.dao.itemWithFeed(it)?.positionMs } ?: 0
            // La lecture a pu être relancée entre-temps.
            if (nextId != null && !c.playWhenReady && next < c.mediaItemCount && c.getMediaItemAt(next).mediaId == nextId) c.seekTo(next, position)
        }
    }

    // ---------- Temps d'écoute ----------

    private var lastTick = 0L
    private val listened = mutableMapOf<Long, Long>()

    /** Ajoute le temps écoulé depuis le dernier passage, si un épisode joue. */
    private fun countListening() {
        val now = SystemClock.elapsedRealtime()
        val elapsed = (now - lastTick).coerceAtMost(2_000)
        lastTick = now
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        if (c.isPlaying) listened[id] = (listened[id] ?: 0) + elapsed
    }

    private fun saveListening() {
        if (listened.isEmpty()) return
        val batch = listened.toMap()
        listened.clear()
        scope.launch { repo.addListening(batch) }
    }

    /** Musique en cours : on garde sa file et sa position, pour la reprendre après un podcast. */
    private fun saveMusicQueue() {
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId?.startsWith("m:") != true) return
        val ids = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).mediaId.removePrefix("m:").toLongOrNull() }
        music.saveQueue(ids, c.currentMediaItemIndex, c.currentPosition.coerceAtLeast(0))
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
                checkNinetyPercent()
                countListening()
                checkSleep()
                if (++n % 20 == 0 && controller?.isPlaying == true) {
                    savePosition()
                    saveMusicQueue()
                    saveListening()
                }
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
            active = true,
            isMusic = item.mediaId.startsWith("m:"),
            musicId = item.mediaId.removePrefix("m:").toLongOrNull()?.takeIf { item.mediaId.startsWith("m:") },
            title = md.title?.toString() ?: "",
            subtitle = md.artist?.toString() ?: "",
            artwork = md.artworkUri?.toString(),
            isPlaying = c.isPlaying,
            isLoading = c.isLoadingSound(),
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            isVideo = md.extras?.getBoolean("video") == true,
            canShowVideo = md.extras?.getString("yt") != null && md.extras?.getBoolean("video") != true &&
                md.extras?.getBoolean("local") != true,
            sleepLeftMs = sleepAt?.let { (it - SystemClock.elapsedRealtime()).coerceAtLeast(0) },
            sleepAtEnd = PlaybackService.pauseAtEnd,
        )
    }

    /**
     * Lit un élément ; la liste de lecture de son type s'enchaîne ensuite, d'où qu'il soit lancé.
     * Les vidéos YouTube sont lues en son seul (l'image s'affiche à la demande, voir [showVideo]).
     * Renvoie true si la lecture commence en vidéo.
     */
    fun playItem(item: ItemWithFeed): Boolean {
        if (!item.isPlayable()) return false
        connect {
            val c = controller ?: return@connect
            savePosition()
            saveMusicQueue()
            follower.reset()
            playingType = item.listType
            c.setMediaItems((listOf(item) + following(item.id)).map { it.toMediaItem() }, 0, item.positionMs)
            c.prepare()
            c.play()
        }
        return item.startsAsVideo()
    }

    /** Lit des morceaux de musique, à partir de [start] : ils remplacent la lecture en cours (dont la position est gardée). */
    fun playMusic(tracks: List<Track>, start: Int, positionMs: Long = 0) {
        if (tracks.isEmpty()) return
        connect {
            val c = controller ?: return@connect
            savePosition()
            saveMusicQueue()
            c.setMediaItems(tracks.map { it.toMediaItem() }, start.coerceIn(0, tracks.size - 1), positionMs)
            c.prepare()
            c.play()
        }
    }

    /** Reprend la file de musique gardée, là où elle s'était arrêtée. */
    fun resumeMusic(): Boolean {
        val (tracks, index, pos) = music.savedQueue()
        if (tracks.isEmpty()) return false
        playMusic(tracks, index, pos)
        return true
    }

    /** File de musique : celle du lecteur si une musique joue, sinon celle gardée. */
    fun musicQueue(): Pair<List<Track>, Int> {
        val c = controller
        if (c != null && c.currentMediaItem?.mediaId?.startsWith("m:") == true) {
            val tracks = (0 until c.mediaItemCount).mapNotNull { music.byId(c.getMediaItemAt(it).mediaId.removePrefix("m:").toLongOrNull() ?: -1) }
            return tracks to c.currentMediaItemIndex
        }
        val (tracks, index, _) = music.savedQueue()
        return tracks to index
    }

    /** Retire un morceau de la file de musique (celle qui joue, ou celle gardée). */
    fun removeMusicAt(index: Int) {
        val c = controller
        if (c != null && c.currentMediaItem?.mediaId?.startsWith("m:") == true) {
            if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
            saveMusicQueue()
            return
        }
        val (tracks, current, pos) = music.savedQueue()
        if (index !in tracks.indices) return
        val ids = tracks.map { it.id }.toMutableList().apply { removeAt(index) }
        val newCurrent = if (index < current) current - 1 else current
        music.saveQueue(ids, newCurrent.coerceAtLeast(0), if (index == current) 0 else pos)
    }

    /** Morceau effacé du téléphone : il disparaît de la file (en cours et gardée). */
    fun removeMusicTrack(id: Long) {
        val c = controller
        if (c != null) {
            for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId == "m:$id") c.removeMediaItem(i)
            saveMusicQueue()
        }
        val (tracks, current, pos) = music.savedQueue()
        val index = tracks.indexOfFirst { it.id == id }
        if (index >= 0) removeMusicAtSaved(tracks, current, pos, index)
    }

    private fun removeMusicAtSaved(tracks: List<Track>, current: Int, pos: Long, index: Int) {
        val ids = tracks.map { it.id }.toMutableList().apply { removeAt(index) }
        val newCurrent = if (index < current) current - 1 else current
        music.saveQueue(ids, newCurrent.coerceAtLeast(0), if (index == current) 0 else pos)
    }

    /** Retire l'élément des flux en cours du lecteur : la lecture passe au suivant, ou s'arrête. */
    fun dropCurrentFeedItem(id: Long) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId == id.toString()) c.removeMediaItem(i)
        if (c.mediaItemCount == 0) c.stop()
    }

    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()

    private fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId("m:$id")
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(artUri)
                .setExtras(android.os.Bundle().apply { putBoolean("local", true) })
                .build()
        )
        .build()

    /** Affiche l'image de la vidéo YouTube en cours (elle était lue en son seul), à la même position. */
    fun showVideo() {
        val c = controller ?: return
        val item = c.currentMediaItem ?: return
        val extrasNow = item.mediaMetadata.extras ?: return
        if (extrasNow.getBoolean("local")) return
        val id = extrasNow.getString("yt") ?: return
        val pos = c.currentPosition
        val extras = android.os.Bundle(item.mediaMetadata.extras ?: android.os.Bundle()).apply { putBoolean("video", true) }
        val videoItem = item.buildUpon()
            .setUri("yt://$id?mode=video")
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
        c.replaceMediaItem(c.currentMediaItemIndex, videoItem)
        c.seekTo(pos)
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying || c.isLoadingSound()) c.pause() else c.play()
    }

    private fun Player.isLoadingSound() = playWhenReady && playbackState == Player.STATE_BUFFERING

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

    private fun ItemWithFeed.startsAsVideo() = listType == FeedType.VIDEO && youtubeId == null

    private fun ItemWithFeed.toMediaItem(): MediaItem {
        val video = startsAsVideo()
        val extras = android.os.Bundle().apply {
            putBoolean("video", video)
            youtubeId?.let { putString("yt", it) }
            putBoolean("local", localPath != null)
        }
        val uri = when {
            localPath != null && localPath.startsWith("content://") -> Uri.parse(localPath)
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
