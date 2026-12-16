package fr.bindzem

import android.app.Application
import fr.bindzem.data.Repository
import fr.bindzem.playback.PlayerController

class BindZemApp : Application() {
    lateinit var repo: Repository
        private set
    lateinit var player: PlayerController
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
        player = PlayerController(this, repo)
    }
}
