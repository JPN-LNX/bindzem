package fr.bindzem

import android.app.Application
import fr.bindzem.data.Repository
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

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
        music = MusicLibrary(this)
        player = PlayerController(this, repo, music)
        // Favoris à télécharger, et ménage des fichiers des versions précédentes.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repo.syncDownloads() }
    }
}
