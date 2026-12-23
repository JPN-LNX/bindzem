package fr.bindzem.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player

/**
 * Met en pause quand une autre appli se met à jouer un son sans le demander à Android.
 *
 * Normalement l'autre appli demande le « focus audio » et ExoPlayer s'arrête tout seul. Certaines vidéos,
 * dans un navigateur surtout, démarrent sans cette demande : les deux sons se mélangent. On surveille donc aussi
 * les sons en cours sur le téléphone. Android ne dit ni quelle appli joue, ni si le son est coupé :
 * une vidéo muette peut donc aussi mettre en pause, d'où le réglage pour s'en passer.
 */
class OtherAppSound(private val context: Context, private val player: Player) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    /** Sons déjà présents, que l'utilisateur a choisi d'écouter en même temps. */
    private var accepted = 0

    private val pause = Runnable {
        if (player.isPlaying && isEnabled(context) && count(audio.activePlaybackConfigurations) > accepted) player.pause()
    }

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            if (player.isPlaying) check(count(configs))
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            handler.removeCallbacks(pause)
            if (playWhenReady) accepted = count(audio.activePlaybackConfigurations)
        }

        // Un son a pu démarrer pendant une coupure du réseau.
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) check(count(audio.activePlaybackConfigurations))
        }
    }

    fun start() {
        player.addListener(listener)
        audio.registerAudioPlaybackCallback(callback, handler)
    }

    fun stop() {
        player.removeListener(listener)
        audio.unregisterAudioPlaybackCallback(callback)
        handler.removeCallbacks(pause)
    }

    private fun check(others: Int) {
        if (others <= accepted) {
            accepted = others
            handler.removeCallbacks(pause)
        } else if (!handler.hasCallbacks(pause)) {
            handler.postDelayed(pause, DELAY_MS)
        }
    }

    /** Sons de type média des autres : ceux de BindZem sont marqués « parole ». Notifications, GPS et jeux ne comptent pas. */
    private fun count(configs: List<AudioPlaybackConfiguration>) = configs.count {
        it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA &&
            it.audioAttributes.contentType != AudioAttributes.CONTENT_TYPE_SPEECH
    }

    companion object {
        /** Laisse passer les sons très courts. */
        private const val DELAY_MS = 1_000L

        private fun prefs(context: Context) = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        fun isEnabled(context: Context) = prefs(context).getBoolean("pause_for_others", true)
        fun setEnabled(context: Context, value: Boolean) = prefs(context).edit().putBoolean("pause_for_others", value).apply()
    }
}
