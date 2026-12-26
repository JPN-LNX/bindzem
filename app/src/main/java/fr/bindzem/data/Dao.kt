package fr.bindzem.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val SELECT_WITH_FEED = """
    SELECT i.id, i.feedId, i.title, i.link, i.content, i.pubDate, i.mediaUrl, i.mediaType, i.youtubeId,
           i.imageUrl, i.status, i.queuedAt, i.read, i.favorite, i.positionMs, i.localPath,
           f.title AS feedTitle, f.imageUrl AS feedImage, f.type AS feedType, f.audioOnly AS audioOnly, f.fullText AS fullText,
           f.folder AS folder
    FROM items i JOIN feeds f ON f.id = i.feedId
"""

@Dao
interface BzDao {
    // Flux
    @Query("SELECT * FROM feeds WHERE url NOT LIKE '${Feed.SEARCH_PREFIX}%' ORDER BY title COLLATE NOCASE")
    fun feeds(): Flow<List<Feed>>

    /** Tous les abonnements (sans les flux cachés de la recherche de vidéos). */
    @Query("SELECT * FROM feeds WHERE url NOT LIKE '${Feed.SEARCH_PREFIX}%'")
    suspend fun allFeeds(): List<Feed>

    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun feed(id: Long): Feed?

    @Query("SELECT * FROM feeds WHERE url = :url")
    suspend fun feedByUrl(url: String): Feed?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFeed(feed: Feed): Long

    @Update
    suspend fun updateFeed(feed: Feed)

    @Query("DELETE FROM feeds WHERE id = :id")
    suspend fun deleteFeed(id: Long)

    // Éléments
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<Item>): List<Long>

    /** Donne les éléments d'un flux à un autre. */
    @Query("UPDATE items SET feedId = :to WHERE feedId = :from")
    suspend fun moveItems(from: Long, to: Long)

    @Query("SELECT COUNT(*) FROM items WHERE feedId = :feedId")
    suspend fun itemCount(feedId: Long): Int

    @Query("$SELECT_WITH_FEED WHERE i.status = 'NEW' AND f.type != 'SOCIAL' ORDER BY i.pubDate DESC")
    fun newItems(): Flow<List<ItemWithFeed>>

    @Query("$SELECT_WITH_FEED WHERE i.status = 'QUEUED' ORDER BY i.queuedAt ASC")
    fun queuedItems(): Flow<List<ItemWithFeed>>

    @Query("$SELECT_WITH_FEED WHERE i.feedId = :feedId ORDER BY i.pubDate DESC")
    fun feedItems(feedId: Long): Flow<List<ItemWithFeed>>

    @Query("$SELECT_WITH_FEED WHERE i.status = 'QUEUED' ORDER BY i.queuedAt ASC")
    suspend fun queuedList(): List<ItemWithFeed>

    /** Ordre des listes de lecture, tous types confondus. */
    @Query("SELECT id FROM items WHERE status = 'QUEUED' ORDER BY queuedAt ASC")
    fun queuedIds(): Flow<List<Long>>

    /** Fil Social : les publications de tous les comptes Mastodon et Bluesky, les plus récentes d'abord. */
    @Query("$SELECT_WITH_FEED WHERE f.type = 'SOCIAL' ORDER BY i.pubDate DESC LIMIT 400")
    fun socialItems(): Flow<List<ItemWithFeed>>

    @Query("$SELECT_WITH_FEED WHERE i.favorite = 1 ORDER BY i.pubDate DESC")
    fun favoriteItems(): Flow<List<ItemWithFeed>>

    @Query("$SELECT_WITH_FEED WHERE i.id = :id")
    suspend fun itemWithFeed(id: Long): ItemWithFeed?

    /** Vidéo YouTube déjà connue de l'appli : celle de la liste de lecture d'abord. */
    @Query("$SELECT_WITH_FEED WHERE i.youtubeId = :videoId ORDER BY i.status = 'QUEUED' DESC, i.id LIMIT 1")
    suspend fun itemByYoutubeId(videoId: String): ItemWithFeed?

    @Query("$SELECT_WITH_FEED WHERE i.id IN (:ids)")
    suspend fun itemsWithFeed(ids: List<Long>): List<ItemWithFeed>

    @Query("UPDATE items SET status = :status, queuedAt = :queuedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, queuedAt: Long = 0)

    /** Retrouve un épisode importé d'une autre appli : même identifiant, même fichier ou même titre. */
    @Query("SELECT id FROM items WHERE feedId = :feedId AND (guid = :guid OR (mediaUrl IS NOT NULL AND mediaUrl = :mediaUrl) OR title = :title) LIMIT 1")
    suspend fun findItem(feedId: Long, guid: String, mediaUrl: String?, title: String): Long?

    @Query("UPDATE items SET content = :content WHERE id = :id")
    suspend fun setContent(id: Long, content: String)

    @Query("UPDATE items SET read = :read WHERE id = :id")
    suspend fun setRead(id: Long, read: Boolean)

    @Query("UPDATE items SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE items SET localPath = :path WHERE id = :id")
    suspend fun setLocalPath(id: Long, path: String?)

    @Query("$SELECT_WITH_FEED WHERE i.favorite = 1 AND i.localPath IS NULL")
    suspend fun favoritesWithoutFile(): List<ItemWithFeed>

    @Query("$SELECT_WITH_FEED WHERE i.favorite = 0 AND i.localPath IS NOT NULL")
    suspend fun filesWithoutFavorite(): List<ItemWithFeed>

    @Query("UPDATE items SET positionMs = :pos WHERE id = :id")
    suspend fun setPosition(id: Long, pos: Long)

    /** Premier rafraîchissement d'un flux : seuls les plus récents vont dans les nouveautés. */
    @Query("UPDATE items SET status = 'DONE' WHERE feedId = :feedId AND status = 'NEW' AND id NOT IN (SELECT id FROM items WHERE feedId = :feedId ORDER BY pubDate DESC LIMIT :keep)")
    suspend fun trimNewOnFirstLoad(feedId: Long, keep: Int)

    // Dossiers
    @Query("UPDATE feeds SET folder = :folder WHERE id IN (:ids)")
    suspend fun setFolder(ids: List<Long>, folder: String?)

    @Query("UPDATE feeds SET folder = NULL WHERE folder = :folder")
    suspend fun clearFolder(folder: String)

    /** Remplace le dossier [old] (null = nouveau dossier) par [name], qui contient les abonnements [ids]. */
    @Transaction
    suspend fun saveFolder(old: String?, name: String, ids: List<Long>) {
        if (old != null) clearFolder(old)
        ids.chunked(CHUNK).forEach { setFolder(it, name) }
    }

    @Query("SELECT feedId, MAX(pubDate) AS date FROM items GROUP BY feedId")
    fun lastPublished(): Flow<List<LastPublished>>

    // Tout marquer comme lu
    @Query("UPDATE items SET status = 'DONE', queuedAt = 0, read = 1 WHERE id IN (:ids)")
    suspend fun markDone(ids: List<Long>)

    @Transaction
    suspend fun markAllDone(ids: List<Long>) = ids.chunked(CHUNK).forEach { markDone(it) }

    /** Annule [markAllDone] : chaque élément reprend sa place. */
    @Transaction
    suspend fun restoreAll(items: List<ItemWithFeed>) = items.forEach {
        setStatus(it.id, it.status, it.queuedAt)
        setRead(it.id, it.read)
    }

    // Recherche
    @Query("SELECT i.id, i.title, f.title AS feedTitle FROM items i JOIN feeds f ON f.id = i.feedId WHERE f.type != 'SOCIAL' ORDER BY i.pubDate DESC")
    suspend fun titles(): List<ItemTitle>

    /** Contenus, limités à leur début : un article entier peut être très long. */
    @Query("SELECT id, substr(content, 1, 30000) AS content FROM items WHERE id IN (:ids)")
    suspend fun contents(ids: List<Long>): List<ItemContent>

    @Query("$SELECT_WITH_FEED WHERE i.id IN (:ids)")
    fun itemsFlow(ids: List<Long>): Flow<List<ItemWithFeed>>

    // Statistiques d'écoute
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertListening(row: Listening)

    @Query("UPDATE listening SET ms = ms + :ms, title = :title WHERE day = :day AND feedId = :feedId")
    suspend fun increaseListening(day: Long, feedId: Long, title: String, ms: Long)

    @Transaction
    suspend fun addListening(day: Long, feedId: Long, title: String, ms: Long) {
        insertListening(Listening(day, feedId, title, 0))
        increaseListening(day, feedId, title, ms)
    }

    @Query("SELECT feedId, MAX(title) AS title, SUM(ms) AS total FROM listening WHERE day >= :fromDay GROUP BY feedId ORDER BY total DESC")
    fun listening(fromDay: Long): Flow<List<ListeningTotal>>

    @Query("DELETE FROM listening")
    suspend fun clearListening()

    companion object {
        /** SQLite accepte au plus 999 paramètres par requête sur les anciens Android. */
        const val CHUNK = 500
    }
}
