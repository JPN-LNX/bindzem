package fr.bindzem.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.bindzem.youtube.YouTubeResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Téléchargement automatique des éléments des listes Audio et Vidéo.
 * - Audio et vidéos YouTube : en wifi comme en données mobiles (YouTube : le son seul).
 * - Vidéos de podcasts : en wifi seulement (fichiers lourds, son impossible à séparer).
 */
object Downloads {
    const val MAX_BYTES = 35L * 1024 * 1024 * 1024

    fun dir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "media").apply { mkdirs() }

    fun usedBytes(context: Context): Long = dir(context).listFiles()?.sumOf { it.length() } ?: 0

    private fun workName(id: Long) = "dl-$id"

    fun enqueue(context: Context, item: ItemWithFeed) {
        if (item.localPath != null || item.listType == FeedType.NEWS) return
        if (item.mediaUrl == null && item.youtubeId == null) return
        val heavyVideo = item.youtubeId == null && item.listType == FeedType.VIDEO
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf("id" to item.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (heavyVideo) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(item.id), ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context, id: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getLong("id", -1)
        val dao = BzDatabase.get(applicationContext).dao()
        val item = dao.itemWithFeed(id) ?: return@withContext Result.success()
        if (item.status != ItemStatus.QUEUED || item.localPath != null) return@withContext Result.success()

        // Limite de 35 Go : on attend que de la place se libère (nouvel essai plus tard).
        if (Downloads.usedBytes(applicationContext) >= Downloads.MAX_BYTES) return@withContext Result.retry()

        try {
            val (url, ext) = if (item.mediaUrl != null) {
                item.mediaUrl to extensionOf(item.mediaUrl, item.mediaType)
            } else {
                val s = YouTubeResolver.resolve(item.youtubeId!!)
                s.audioUrl to s.audioSuffix
            }
            val target = File(Downloads.dir(applicationContext), "$id.$ext")
            val part = File(target.path + ".part")
            download(url, part)
            if (!part.renameTo(target)) throw Exception("Écriture impossible")
            // L'élément a pu être retiré pendant le téléchargement.
            val now = dao.itemWithFeed(id)
            if (now == null || now.status != ItemStatus.QUEUED) {
                target.delete()
            } else {
                dao.setLocalPath(id, target.path)
            }
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    private fun download(url: String, out: File) {
        var current = url
        var redirects = 0
        while (true) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", YouTubeResolver.USER_AGENT)
            // Reprise d'un téléchargement interrompu.
            val already = if (out.exists()) out.length() else 0L
            if (already > 0) c.setRequestProperty("Range", "bytes=$already-")
            try {
                val code = c.responseCode
                if (code in 300..399 && redirects < 8) {
                    current = URL(URL(current), c.getHeaderField("Location")).toString()
                    redirects++
                    continue
                }
                if (code == 416) return // Déjà complet.
                if (code !in 200..299) throw Exception("HTTP $code")
                val append = code == 206 && already > 0
                c.inputStream.use { input ->
                    java.io.FileOutputStream(out, append).use { output -> input.copyTo(output, 64 * 1024) }
                }
                return
            } finally {
                c.disconnect()
            }
        }
    }

    private fun extensionOf(url: String, mime: String?): String {
        val fromUrl = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "")
        if (fromUrl.length in 2..4 && fromUrl.all { it.isLetterOrDigit() }) return fromUrl.lowercase()
        return when {
            mime?.contains("mp4") == true && mime.startsWith("video") -> "mp4"
            mime?.startsWith("video") == true -> "video"
            mime?.contains("mpeg") == true -> "mp3"
            mime?.contains("mp4") == true || mime?.contains("aac") == true -> "m4a"
            else -> "audio"
        }
    }
}
