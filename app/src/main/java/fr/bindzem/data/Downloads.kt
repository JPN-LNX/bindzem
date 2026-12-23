package fr.bindzem.data

import fr.bindzem.i18n.str
import fr.bindzem.R
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.work.BackoffPolicy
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
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Tout se lit en streaming ; seuls les favoris (étoile) sont téléchargés.
 * Les fichiers vont dans le dossier choisi par l'utilisateur, sinon dans le dossier de l'appli.
 */
object Downloads {
    const val MAX_BYTES = 35L * 1024 * 1024 * 1024
    private const val PREFS = "bindzem"
    private const val KEY_TREE = "download_tree"

    // ---------- Dossier de téléchargement ----------

    fun folder(context: Context): Uri? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TREE, null)?.let(Uri::parse)

    fun setFolder(context: Context, tree: Uri?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TREE, tree?.toString()).apply()
    }

    fun folderName(context: Context): String =
        folder(context)?.let { DocumentFile.fromTreeUri(context, it)?.name } ?: context.str(R.string.downloads_folder_app)

    /** Dossier interne de l'appli (téléchargements en cours, et fichiers si aucun dossier n'est choisi). */
    fun appDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "media").apply { mkdirs() }

    fun usedBytes(context: Context): Long {
        val inApp = appDir(context).listFiles()?.sumOf { it.length() } ?: 0
        val inTree = folder(context)?.let { DocumentFile.fromTreeUri(context, it)?.listFiles()?.sumOf { f -> f.length() } } ?: 0
        return inApp + inTree
    }

    /** Efface un fichier téléchargé (chemin local ou adresse content://). */
    fun deleteLocal(context: Context, path: String) {
        try {
            if (path.startsWith("content://")) DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(path))
            else File(path).delete()
        } catch (_: Exception) {
        }
    }

    fun deleteParts(context: Context, id: Long) {
        appDir(context).listFiles { f -> f.name.startsWith("$id.") && f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    // ---------- File d'attente ----------

    private fun workName(id: Long) = "dl-$id"

    fun enqueue(context: Context, item: ItemWithFeed) {
        if (!item.favorite || item.localPath != null || item.feedType == FeedType.NEWS) return
        if (item.mediaUrl == null && item.youtubeId == null) return
        // Vidéos de podcasts : lourdes, en wifi seulement. Le reste (dont le son des vidéos YouTube) : tout réseau.
        val heavyVideo = item.youtubeId == null && item.feedType == FeedType.VIDEO
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf("id" to item.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (heavyVideo) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(item.id), ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context, id: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val id = inputData.getLong("id", -1)
        val dao = BzDatabase.get(ctx).dao()
        val item = dao.itemWithFeed(id) ?: return@withContext Result.success()
        if (!item.favorite || item.localPath != null) return@withContext Result.success()

        // Limite de 35 Go : on attend que de la place se libère (nouvel essai plus tard).
        if (Downloads.usedBytes(ctx) >= Downloads.MAX_BYTES) return@withContext Result.retry()

        try {
            val (url, ext) = if (item.mediaUrl != null) {
                item.mediaUrl to extensionOf(item.mediaUrl, item.mediaType)
            } else {
                val s = YouTubeResolver.resolve(item.youtubeId!!)
                s.audioUrl to s.audioSuffix
            }
            val part = File(Downloads.appDir(ctx), "$id.$ext.part")
            download(url, part)

            val stored = store(item, part, ext)
            // L'étoile a pu être retirée pendant le téléchargement.
            val now = dao.itemWithFeed(id)
            if (now == null || !now.favorite) Downloads.deleteLocal(ctx, stored)
            else dao.setLocalPath(id, stored)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    /** Range le fichier terminé dans le dossier choisi (ou celui de l'appli) et renvoie son emplacement. */
    private fun store(item: ItemWithFeed, part: File, ext: String): String {
        val ctx = applicationContext
        val name = fileName(item, ext)
        val tree = Downloads.folder(ctx)?.let { DocumentFile.fromTreeUri(ctx, it) }
        if (tree != null && tree.canWrite()) {
            val mime = when (ext) {
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "webm" -> "audio/webm"
                "opus", "ogg" -> "audio/ogg"
                "mp4", "m4v" -> "video/mp4"
                else -> "application/octet-stream"
            }
            val display = if (mime == "application/octet-stream") name else name.substringBeforeLast('.')
            val doc = tree.createFile(mime, display) ?: throw Exception("Création impossible dans le dossier choisi")
            ctx.contentResolver.openOutputStream(doc.uri)?.use { out -> part.inputStream().use { it.copyTo(out, 64 * 1024) } }
                ?: throw Exception("Écriture impossible dans le dossier choisi")
            part.delete()
            return doc.uri.toString()
        }
        val target = File(Downloads.appDir(ctx), name)
        if (!part.renameTo(target)) throw Exception("Écriture impossible")
        return target.path
    }

    /** « Podcast - Titre de l'épisode.mp3 », lisible quand on parcourt le dossier. */
    private fun fileName(item: ItemWithFeed, ext: String): String {
        val raw = "${item.feedTitle} - ${item.title}"
        val clean = raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(120)
        return "$clean.$ext"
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
                c.inputStream.use { input -> FileOutputStream(out, append).use { output -> input.copyTo(output, 64 * 1024) } }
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
            mime?.startsWith("video") == true -> "mp4"
            mime?.contains("mpeg") == true -> "mp3"
            mime?.contains("mp4") == true || mime?.contains("aac") == true -> "m4a"
            else -> "mp3"
        }
    }
}
