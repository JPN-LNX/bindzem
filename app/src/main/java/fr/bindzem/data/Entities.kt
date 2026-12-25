package fr.bindzem.data

import fr.bindzem.R
import androidx.annotation.StringRes
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Type d'un abonnement : toute l'appli s'organise autour de ces trois types. */
object FeedType {
    const val NEWS = "NEWS"
    const val AUDIO = "AUDIO"
    const val VIDEO = "VIDEO"
    /** Compte Mastodon ou Bluesky : affiché seulement dans le mode Social. */
    const val SOCIAL = "SOCIAL"
    val all = listOf(NEWS, AUDIO, VIDEO)

    /** Nom affiché (ressource, traduite). */
    @StringRes
    fun label(type: String): Int = when (type) {
        AUDIO -> R.string.type_audio
        VIDEO -> R.string.type_video
        SOCIAL -> R.string.mode_social
        else -> R.string.type_news
    }
}

/** Où se trouve un élément : dans les nouveautés de l'Accueil, dans une liste de lecture, ou retiré. */
object ItemStatus {
    const val NEW = "NEW"
    const val QUEUED = "QUEUED"
    const val DONE = "DONE"
}

@Entity(tableName = "feeds", indices = [Index(value = ["url"], unique = true)])
data class Feed(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val siteUrl: String? = null,
    val imageUrl: String? = null,
    val type: String = FeedType.NEWS,
    /** Type choisi à la main : la détection automatique ne le change plus. */
    val typeLocked: Boolean = false,
    /** Chaînes YouTube : lire le son seul, comme un podcast. */
    val audioOnly: Boolean = false,
    val lastRefresh: Long = 0,
    /** Flux d'actu : toujours charger l'article complet depuis le site (comme Feeder). */
    @ColumnInfo(defaultValue = "0") val fullText: Boolean = false,
    /** Dossier où l'abonnement est rangé. Un dossier existe tant qu'il contient un abonnement. */
    val folder: String? = null,
) {
    companion object {
        /**
         * Début de l'adresse d'un flux caché : il range les vidéos lues ou mises en liste depuis la recherche,
         * quand leur chaîne n'est pas suivie. Il n'est ni affiché, ni actualisé, ni exporté.
         */
        const val SEARCH_PREFIX = "bindzem-search:"
    }
}

@Entity(
    tableName = "items",
    foreignKeys = [ForeignKey(entity = Feed::class, parentColumns = ["id"], childColumns = ["feedId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["feedId", "guid"], unique = true), Index("status")],
)
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedId: Long,
    val guid: String,
    val title: String,
    val link: String? = null,
    val content: String? = null,
    val pubDate: Long = 0,
    val mediaUrl: String? = null,
    val mediaType: String? = null,
    val youtubeId: String? = null,
    val imageUrl: String? = null,
    val durationSec: Long = 0,
    val status: String = ItemStatus.NEW,
    val queuedAt: Long = 0,
    val read: Boolean = false,
    val favorite: Boolean = false,
    val positionMs: Long = 0,
    val localPath: String? = null,
)

/** Élément avec les infos de son flux, pour l'affichage. */
data class ItemWithFeed(
    val id: Long,
    val feedId: Long,
    val title: String,
    val link: String?,
    val content: String?,
    val pubDate: Long,
    val mediaUrl: String?,
    val mediaType: String?,
    val youtubeId: String?,
    val imageUrl: String?,
    val status: String,
    val queuedAt: Long,
    val read: Boolean,
    val favorite: Boolean,
    val positionMs: Long,
    val localPath: String?,
    val feedTitle: String,
    val feedImage: String?,
    val feedType: String,
    val audioOnly: Boolean,
    val fullText: Boolean = false,
    val folder: String? = null,
) {
    /** Type effectif : une vidéo YouTube en audio seul se range avec l'audio. */
    val listType: String get() = if (feedType == FeedType.VIDEO && audioOnly) FeedType.AUDIO else feedType
}

/** Temps d'écoute d'un abonnement pendant une journée. Gardé après un désabonnement, d'où le titre. */
@Entity(tableName = "listening", primaryKeys = ["day", "feedId"])
data class Listening(
    /** Jour, en nombre de jours depuis 1970 (LocalDate.toEpochDay). */
    val day: Long,
    val feedId: Long,
    val title: String,
    val ms: Long,
)

/** Temps d'écoute total d'un abonnement sur une période. */
data class ListeningTotal(val feedId: Long, val title: String, val total: Long)

/** Date de la dernière publication d'un abonnement. */
data class LastPublished(val feedId: Long, val date: Long)

/** Titres seuls, pour la recherche. */
data class ItemTitle(val id: Long, val title: String, val feedTitle: String)
data class ItemContent(val id: Long, val content: String?)
