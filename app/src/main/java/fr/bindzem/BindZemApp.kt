package fr.bindzem

import android.app.Application
import fr.bindzem.data.Repository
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

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
        player = PlayerController(this, repo)
        // Relance les téléchargements interrompus (ou d'avant la version qui les a ajoutés).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repo.scheduleMissingDownloads() }
    }
}
