package fr.bindzem

import fr.bindzem.i18n.Lang
import android.app.Application
import fr.bindzem.data.Repository
import fr.bindzem.data.Updates
import fr.bindzem.music.MusicLibrary
import fr.bindzem.playback.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BindZemApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var player: PlayerController
        private set
    lateinit var music: MusicLibrary
        private set
    lateinit var updates: Updates
        private set

    /** Le système remet sa propre langue par défaut à chaque changement (rotation, thème…). */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        Lang.init(this)
    }

    override fun onCreate() {
        super.onCreate()
        Lang.init(this)
        repo = Repository(this)
        music = MusicLibrary(this)
        updates = Updates(this)
        player = PlayerController(this, repo, music)
        // Favoris à télécharger, et ménage des fichiers des versions précédentes.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repo.syncDownloads() }
    }
}
