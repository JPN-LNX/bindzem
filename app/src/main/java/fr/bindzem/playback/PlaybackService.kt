package fr.bindzem.playback

import androidx.media3.common.Player

import androidx.media3.common.ForwardingPlayer

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import fr.bindzem.youtube.SponsorBlock
import fr.bindzem.youtube.YouTubeResolver
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Service de lecture : garde le son actif en arrière-plan et sur l'écran verrouillé.
 * Les vidéos YouTube arrivent sous la forme yt://<id>?mode=audio|video et sont résolues au moment de la lecture.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var otherAppSound: OtherAppSound? = null
    private val handler = Handler(Looper.getMainLooper())
    private val background = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, httpFactory())) { spec -> resolve(spec) }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(YouTubeAwareFactory(resolving))
            // Le son démarre dès qu'une seconde est reçue (2,5 s par défaut), ou deux après une coupure (5 s).
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS, 1_000, 2_000,
                    )
                    .build(),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SKIP_MS)
            .setSeekForwardIncrementMs(SKIP_MS)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.pauseAtEndOfMediaItems = pauseAtEnd
        exoPlayer = player
        val skipPlayer = PodcastSkipPlayer(player)
        session = MediaSession.Builder(this, skipPlayer).build()
        currentPlayer = skipPlayer
        otherAppSound = OtherAppSound(this, player).also { it.start() }
        // Widget d'écran d'accueil : suit le titre et l'état lecture / pause.
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED,
                    )
                ) PlayerWidget.refresh(this@PlaybackService, skipPlayer)
            }
        })
        PlayerWidget.refresh(this, skipPlayer)
        handler.post(sponsorTick)
    }

    /**
     * Les commandes « suivant / précédent » des autoradios, casques et de la notification
     * avancent ou reculent de 30 s dans un podcast ou une vidéo, au lieu de changer d'épisode.
     * Pour la musique, elles gardent leur sens : morceau suivant / précédent.
     */
    private class PodcastSkipPlayer(player: Player) : ForwardingPlayer(player) {
        private fun isMusic() = currentMediaItem?.mediaId?.startsWith("m:") == true

        override fun seekToNext() { if (isMusic()) super.seekToNext() else seekForward() }
        override fun seekToNextMediaItem() { if (isMusic()) super.seekToNextMediaItem() else seekForward() }
        override fun seekToPrevious() { if (isMusic()) super.seekToPrevious() else seekBack() }
        override fun seekToPreviousMediaItem() { if (isMusic()) super.seekToPreviousMediaItem() else seekBack() }

        // Boutons toujours actifs pour un podcast, même seul dans la liste.
        private val skipCommands = listOf(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )

        override fun isCommandAvailable(command: Int): Boolean =
            if (!isMusic() && currentMediaItem != null && command in skipCommands) true else super.isCommandAvailable(command)

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands()
            if (isMusic() || currentMediaItem == null) return base
            return base.buildUpon().addAll(*skipCommands.toIntArray()).build()
        }
    }

    /** ytaudio://<id> et ytvideo://<id> deviennent les vraies adresses YouTube (appel réseau, hors fil principal). */
    private fun resolve(spec: DataSpec): DataSpec {
        val uri = spec.uri
        val id = uri.host ?: return spec
        return when (uri.scheme) {
            "ytaudio" -> spec.withUri(Uri.parse(YouTubeResolver.resolve(id).audioUrl))
            "ytvideo" -> {
                val url = YouTubeResolver.resolve(id).videoUrl ?: throw IOException("Pas de flux vidéo utilisable")
                spec.withUri(Uri.parse(url))
            }
            else -> spec
        }
    }

    /** Fabrique de sources : vidéo YouTube = image + son assemblés ; le reste, comme d'habitude. */
    private class YouTubeAwareFactory(dataSource: ResolvingDataSource.Factory) : MediaSource.Factory {
        private val default = DefaultMediaSourceFactory(dataSource)
        private val progressive = ProgressiveMediaSource.Factory(dataSource)

        override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
            default.setDrmSessionManagerProvider(provider)
            progressive.setDrmSessionManagerProvider(provider)
            return this
        }

        override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
            default.setLoadErrorHandlingPolicy(policy)
            progressive.setLoadErrorHandlingPolicy(policy)
            return this
        }

        override fun getSupportedTypes(): IntArray = default.supportedTypes

        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            val uri = mediaItem.localConfiguration?.uri ?: return default.createMediaSource(mediaItem)
            if (uri.scheme != "yt") return default.createMediaSource(mediaItem)
            val id = uri.host ?: return default.createMediaSource(mediaItem)
            // On garde l'identifiant et les infos de l'élément : le lecteur s'en sert pour savoir ce qui joue.
            val audio = progressive.createMediaSource(mediaItem.buildUpon().setUri("ytaudio://$id").build())
            return if (uri.getQueryParameter("mode") == "video") {
                val video = progressive.createMediaSource(mediaItem.buildUpon().setUri("ytvideo://$id").build())
                MergingMediaSource(video, audio)
            } else {
                audio
            }
        }
    }

    /** Toutes les secondes : si la lecture est dans un passage sponsorisé, on saute à sa fin. */
    private val sponsorTick = object : Runnable {
        override fun run() {
            try {
                val p = session?.player
                val yt = p?.currentMediaItem?.mediaMetadata?.extras?.getString("yt")
                if (p != null && yt != null) {
                    val segments = SponsorBlock.cached(yt)
                    if (segments == null) {
                        background.execute { SponsorBlock.fetch(yt) }
                    } else if (p.isPlaying) {
                        val pos = p.currentPosition
                        segments.firstOrNull { pos >= it.startMs && pos < it.endMs - 1_000 }?.let { p.seekTo(it.endMs) }
                    }
                }
            } finally {
                handler.postDelayed(this, 1_000)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        currentPlayer = null
        exoPlayer = null
        PlayerWidget.refresh(this, null)
        handler.removeCallbacks(sponsorTick)
        background.shutdown()
        otherAppSound?.stop()
        otherAppSound = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        const val SKIP_MS = 30_000L

        private fun httpFactory() = RedirectMemory(
            DefaultHttpDataSource.Factory()
                .setUserAgent(YouTubeResolver.USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(20_000)
                .setReadTimeoutMs(30_000),
        )

        /**
         * Cherche d'avance l'adresse finale d'un épisode, pendant que sa présentation est affichée.
         * Appel réseau bloquant ; un échec est sans conséquence, la lecture refera la recherche.
         */
        fun warmUp(mediaUrl: String?, youtubeId: String?) {
            try {
                if (mediaUrl == null) {
                    youtubeId?.let { YouTubeResolver.resolve(it) }
                } else if (mediaUrl.startsWith("http")) {
                    val source = httpFactory().createDataSource()
                    try {
                        // Deux octets suffisent, et la connexion reste ouverte pour la lecture.
                        source.open(DataSpec.Builder().setUri(mediaUrl).setLength(2).build())
                        source.read(ByteArray(2), 0, 2)
                    } finally {
                        source.close()
                    }
                }
            } catch (_: Exception) {
            }
        }

        private var exoPlayer: ExoPlayer? = null

        /** Minuterie « fin de l'épisode » : la lecture s'arrête à la fin de l'élément en cours. Fil principal seulement. */
        var pauseAtEnd = false
            set(value) {
                field = value
                exoPlayer?.pauseAtEndOfMediaItems = value
            }

        /** Lecteur du service en marche (null s'il est arrêté) : utilisé par le widget. */
        @Volatile
        var currentPlayer: Player? = null
    }
}
