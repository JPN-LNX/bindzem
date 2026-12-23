package fr.bindzem.playback

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.util.concurrent.ConcurrentHashMap

/**
 * Retient l'adresse finale d'un fichier après ses redirections.
 * Un podcast passe souvent par plusieurs serveurs de statistiques avant le vrai fichier, et le lecteur ouvre
 * l'adresse à nouveau pour reprendre au milieu ou avancer : sans mémoire, tout le trajet est refait à chaque fois.
 */
@OptIn(UnstableApi::class)
class RedirectMemory(private val upstream: DataSource.Factory) : DataSource.Factory {
    override fun createDataSource(): DataSource = Source(upstream.createDataSource())

    private inner class Source(private val http: DataSource) : DataSource by http {
        // Méthode par défaut de l'interface Java : la délégation de Kotlin ne la transmet pas.
        override fun getResponseHeaders(): Map<String, List<String>> = http.responseHeaders

        override fun open(dataSpec: DataSpec): Long {
            val known = targets[dataSpec.uri]?.takeIf { SystemClock.elapsedRealtime() - it.time < KEEP_MS }
            if (known != null) {
                try {
                    return http.open(dataSpec.withUri(known.uri))
                } catch (e: HttpDataSource.HttpDataSourceException) {
                    targets.remove(dataSpec.uri)
                    // Adresse finale périmée : on repart de celle du flux. Les autres erreurs suivent leur cours.
                    if (e !is HttpDataSource.InvalidResponseCodeException || e.responseCode == 416) throw e
                    http.close()
                }
            }
            val length = http.open(dataSpec)
            http.uri?.takeIf { it != dataSpec.uri }?.let { targets[dataSpec.uri] = Target(it, SystemClock.elapsedRealtime()) }
            return length
        }
    }

    companion object {
        private class Target(val uri: Uri, val time: Long)

        /** Commune à toute l'appli : la présentation d'un épisode prépare la lecture. */
        private val targets = ConcurrentHashMap<Uri, Target>()

        /** Ces adresses sont souvent signées pour une durée limitée. */
        private const val KEEP_MS = 10 * 60_000L
    }
}
