package fr.bindzem.music

import fr.bindzem.i18n.str
import fr.bindzem.R
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Un morceau de la bibliothèque musicale du téléphone. */
data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    /** Date d'ajout sur le téléphone, en secondes. */
    val dateAdded: Long,
    val trackNo: Int,
    /** Dossier du fichier, par ex. « Music/Jazz/ ». */
    val folder: String,
    /** Identifiant stable (dossier + nom de fichier), pour garder les favoris après une réindexation. */
    val key: String,
    /** Chemin complet du fichier, écrit dans les playlists exportées. */
    val path: String,
    val genres: List<String>,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val artUri: Uri get() = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
}

/**
 * Musique locale, lue dans l'index des médias d'Android (MediaStore) : rapide, avec titres, artistes et albums.
 * Un dossier peut être choisi pour séparer la musique des autres fichiers audio (podcasts, sonneries…).
 * Favoris et file d'attente sont gardés dans les préférences.
 */
class MusicLibrary(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("music", Context.MODE_PRIVATE)

    val playlists = Playlists(appContext)

    private val _allTracks = MutableStateFlow<List<Track>>(emptyList())
    /** Toute la musique du téléphone, sans tenir compte du dossier choisi : une playlist peut contenir des morceaux d'ailleurs. */
    val allTracks: StateFlow<List<Track>> = _allTracks
    private var all: List<Track> by _allTracks::value
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    /** Morceaux du dossier choisi, par titre. */
    val tracks: StateFlow<List<Track>> = _tracks

    private val _favorites = MutableStateFlow(prefs.getStringSet("favorites", emptySet())!!.toSet())
    val favorites: StateFlow<Set<String>> = _favorites

    private val _folder = MutableStateFlow(prefs.getString("folder", null))
    /** Dossier choisi (avec ses sous-dossiers), ou null pour toute la musique. */
    val folder: StateFlow<String?> = _folder

    private val _scanned = MutableStateFlow(false)
    val scanned: StateFlow<Boolean> = _scanned

    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission() = ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    suspend fun scan() = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext
        val list = mutableListOf<Track>()
        val cols = mutableListOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DISPLAY_NAME,
            @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
        )
        if (Build.VERSION.SDK_INT >= 29) cols.add(MediaStore.Audio.Media.RELATIVE_PATH)
        if (Build.VERSION.SDK_INT >= 30) cols.add(MediaStore.Audio.Media.GENRE)
        val oldGenres = if (Build.VERSION.SDK_INT < 30) genresBeforeAndroid11() else emptyMap()
        appContext.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols.toTypedArray(),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null,
        )?.use { c ->
            val iRel = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1
            val iGenre = if (Build.VERSION.SDK_INT >= 30) c.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1
            while (c.moveToNext()) {
                val name = c.getString(8).orEmpty()
                val folder = (if (iRel >= 0) c.getString(iRel) else null) ?: run {
                    // Avant Android 10 : dossier tiré du chemin complet, sans « /storage/emulated/0/ ».
                    val data = c.getString(9).orEmpty()
                    data.substringBeforeLast('/', "").replace(Regex("^/storage/[^/]+/(\\d+/)?"), "") + "/"
                }
                val rawArtist = c.getString(2)
                list.add(
                    Track(
                        id = c.getLong(0),
                        title = c.getString(1)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.'),
                        artist = rawArtist?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: appContext.str(R.string.unknown_artist),
                        album = c.getString(3)?.takeIf { it.isNotBlank() } ?: appContext.str(R.string.unknown_album),
                        albumId = c.getLong(4),
                        durationMs = c.getLong(5),
                        dateAdded = c.getLong(6),
                        trackNo = c.getInt(7) % 1000,
                        folder = folder,
                        key = folder + name,
                        path = c.getString(9) ?: "/storage/emulated/0/$folder$name",
                        genres = if (iGenre >= 0) Genres.parse(c.getString(iGenre)) else oldGenres[c.getLong(0)].orEmpty(),
                    )
                )
            }
        }
        all = list.sortedBy { it.title.lowercase() }
        applyFolder()
        _scanned.value = true
    }

    /** Genres de chaque morceau : avant Android 11, ils sont dans une table à part, à lire genre par genre. */
    private fun genresBeforeAndroid11(): Map<Long, List<String>> {
        val cr = appContext.contentResolver
        val genres = mutableListOf<Pair<Long, List<String>>>()
        cr.query(
            MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME), null, null, null,
        )?.use { c -> while (c.moveToNext()) genres.add(c.getLong(0) to Genres.parse(c.getString(1))) }
        val byTrack = mutableMapOf<Long, List<String>>()
        for ((id, names) in genres) {
            if (names.isEmpty()) continue
            cr.query(
                MediaStore.Audio.Genres.Members.getContentUri("external", id), arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID), null, null, null,
            )?.use { c -> while (c.moveToNext()) byTrack.merge(c.getLong(0), names) { a, b -> (a + b).distinctBy { it.lowercase() } } }
        }
        return byTrack
    }

    private fun applyFolder() {
        val f = _folder.value
        _tracks.value = if (f == null) all else all.filter { it.folder.startsWith(f) }
    }

    /** Dossiers qui contiennent de la musique, avec le nombre de morceaux (sous-dossiers compris). */
    fun folders(): List<Pair<String, Int>> {
        val counts = sortedMapOf<String, Int>()
        for (t in all) {
            // Chaque niveau du chemin : « Music/ », « Music/Jazz/ »…
            val parts = t.folder.trimEnd('/').split('/').filter { it.isNotEmpty() }
            for (n in 1..parts.size) {
                val p = parts.take(n).joinToString("/") + "/"
                counts[p] = (counts[p] ?: 0) + 1
            }
        }
        return counts.toList()
    }

    fun setFolder(f: String?) {
        prefs.edit().putString("folder", f).apply()
        _folder.value = f
        applyFolder()
    }

    fun isFavorite(t: Track) = t.key in _favorites.value

    fun toggleFavorite(t: Track) {
        val s = _favorites.value.toMutableSet()
        if (!s.remove(t.key)) s.add(t.key)
        prefs.edit().putStringSet("favorites", s).apply()
        _favorites.value = s
    }

    /** Les 100 derniers morceaux ajoutés au dossier, du plus récent au plus ancien. */
    fun recent(list: List<Track>): List<Track> = list.sortedByDescending { it.dateAdded }.take(100)

    fun favoriteTracks(list: List<Track>, favs: Set<String>) = list.filter { it.key in favs }

    fun byId(id: Long) = all.firstOrNull { it.id == id }

    /** Morceau effacé du téléphone : on le retire de la bibliothèque sans tout relire. */
    fun forget(t: Track) {
        all = all.filter { it.id != t.id }
        applyFolder()
        if (t.key in _favorites.value) toggleFavorite(t)
        playlists.forget(t.key)
    }

    // ---------- File d'attente de la musique (séparée de la liste de lecture des flux) ----------

    fun saveQueue(ids: List<Long>, index: Int, positionMs: Long) {
        prefs.edit()
            .putString("queue", ids.joinToString(","))
            .putInt("queueIndex", index)
            .putLong("queuePos", positionMs)
            .apply()
    }

    /** File gardée : (morceaux, index du morceau en cours, position). */
    fun savedQueue(): Triple<List<Track>, Int, Long> {
        val ids = prefs.getString("queue", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        val tracks = ids.mapNotNull { byId(it) }
        val index = prefs.getInt("queueIndex", 0).coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
        return Triple(tracks, index, prefs.getLong("queuePos", 0))
    }
}
