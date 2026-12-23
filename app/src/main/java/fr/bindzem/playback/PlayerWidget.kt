package fr.bindzem.playback

import fr.bindzem.i18n.str
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.media3.common.Player
import fr.bindzem.R
import fr.bindzem.ui.MainActivity

/**
 * Widget d'écran d'accueil : titre en cours, −30 s, lecture/pause, +30 s.
 * Les boutons agissent directement sur le lecteur du service ; si rien n'est chargé, l'appli s'ouvre.
 */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context, PlaybackService.currentPlayer)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == ACTION_BACK || action == ACTION_TOGGLE || action == ACTION_FORWARD) {
            val p = PlaybackService.currentPlayer
            if (p == null || p.mediaItemCount == 0) {
                openApp(context)
                return
            }
            when (action) {
                ACTION_BACK -> p.seekBack()
                ACTION_FORWARD -> p.seekForward()
                else -> {
                    if (p.isPlaying) p.pause() else {
                        if (p.playbackState == Player.STATE_IDLE) p.prepare()
                        p.play()
                    }
                }
            }
            refresh(context, p)
            return
        }
        super.onReceive(context, intent)
    }

    private fun openApp(context: Context) {
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    companion object {
        private const val ACTION_BACK = "fr.bindzem.widget.BACK"
        private const val ACTION_TOGGLE = "fr.bindzem.widget.TOGGLE"
        private const val ACTION_FORWARD = "fr.bindzem.widget.FORWARD"

        /** Met à jour tous les widgets posés avec l'état du lecteur (null = rien en lecture). */
        fun refresh(context: Context, player: Player?) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            val md = player?.takeIf { it.mediaItemCount > 0 }?.mediaMetadata
            val title = md?.title?.toString()?.takeIf { it.isNotBlank() }
            views.setTextViewText(R.id.widget_title, title ?: context.str(R.string.widget_idle))
            views.setTextViewText(
                R.id.widget_subtitle,
                (md?.artist ?: md?.albumTitle)?.toString()?.takeIf { it.isNotBlank() } ?: "BindZem",
            )
            // Posés ici et non dans la mise en page : le lanceur l'afficherait dans la langue du téléphone.
            views.setContentDescription(R.id.widget_back_icon, context.str(R.string.player_back_30))
            views.setContentDescription(R.id.widget_forward_icon, context.str(R.string.player_forward_30))
            val playing = player?.playWhenReady == true && player.mediaItemCount > 0
            views.setImageViewResource(R.id.widget_toggle, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
            views.setContentDescription(R.id.widget_toggle, context.str(if (playing) R.string.player_pause else R.string.player_play))
            views.setOnClickPendingIntent(R.id.widget_back, broadcast(context, ACTION_BACK, 1))
            views.setOnClickPendingIntent(R.id.widget_toggle, broadcast(context, ACTION_TOGGLE, 2))
            views.setOnClickPendingIntent(R.id.widget_forward, broadcast(context, ACTION_FORWARD, 3))
            views.setOnClickPendingIntent(
                R.id.widget_text,
                PendingIntent.getActivity(
                    context, 4, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            manager.updateAppWidget(ids, views)
        }

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, code, Intent(context, PlayerWidget::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}
