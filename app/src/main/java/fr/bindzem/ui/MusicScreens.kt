package fr.bindzem.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.annotation.StringRes
import fr.bindzem.i18n.str
import fr.bindzem.R
import androidx.compose.ui.res.stringResource
import android.app.RecoverableSecurityException
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.bindzem.music.Genres
import fr.bindzem.music.Track
import kotlinx.coroutines.launch

/** Les 4 onglets du mode Musique. */
enum class MusicTab(@StringRes val label: Int, val icon: ImageVector) {
    TRACKS(R.string.music_tracks, Icons.Outlined.MusicNote),
    ARTISTS(R.string.music_artists, Icons.Outlined.Person),
    GENRES(R.string.music_genres, Icons.Outlined.Category),
    PLAYLISTS(R.string.music_playlists, Icons.AutoMirrored.Outlined.PlaylistPlay),
}

/**
 * Liste de morceaux ouverte depuis un artiste, un genre ou une playlist. [favorites] : la playlist Favoris.
 * [playlist] : numéro d'une playlist créée par l'utilisateur, dont le nom et les morceaux sont alors lus en direct.
 */
data class MusicDetail(val title: String, val tracks: List<Track>, val current: Int = -1, val favorites: Boolean = false, val playlist: Long? = null)

/** Morceaux rangés par album, dans l'ordre de l'album. */
fun byAlbum(tracks: List<Track>) = tracks.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNo }, { it.title.lowercase() }))

@Composable
fun MusicTabScreen(vm: MainViewModel, tab: MusicTab, onRequestPermission: () -> Unit, onOpenDetail: (MusicDetail) -> Unit) {
    val tracks by vm.music.tracks.collectAsState()
    val favs by vm.music.favorites.collectAsState()
    val scanned by vm.music.scanned.collectAsState()
    if (!vm.music.hasPermission()) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(stringResource(R.string.music_permission), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.size(16.dp))
            Button(onClick = onRequestPermission) { Text(stringResource(R.string.action_allow)) }
        }
        return
    }
    if (tracks.isEmpty()) {
        EmptyState(if (!scanned) stringResource(R.string.music_scanning) else stringResource(R.string.music_empty))
        return
    }
    when (tab) {
        MusicTab.TRACKS -> TrackList(vm, tracks, favs, current = -1, header = { ShuffleButton(vm, tracks) })
        MusicTab.ARTISTS -> {
            val artists = tracks.groupBy { it.artist }.toList().sortedBy { it.first.lowercase() }
            LazyColumn(Modifier.fillMaxSize()) {
                item { ShuffleButton(vm, tracks) }
                items(artists, key = { it.first }) { (artist, list) ->
                    val albums = list.map { it.album }.distinct().size
                    TrackGroupRow(vm, Icons.Outlined.Person, artist, pluralStringResource(R.plurals.albums, albums, albums) + " · " + pluralStringResource(R.plurals.tracks, list.size, list.size), byAlbum(list), onOpenDetail)
                    HorizontalDivider()
                }
            }
        }
        MusicTab.GENRES -> {
            val unknown = stringResource(R.string.unknown_genre)
            val genres = remember(tracks) { Genres.group(tracks) }
            LazyColumn(Modifier.fillMaxSize()) {
                item { ShuffleButton(vm, tracks) }
                items(genres, key = { it.first ?: "" }) { (genre, list) ->
                    val artists = list.map { it.artist }.distinct().size
                    TrackGroupRow(vm, Icons.Outlined.Category, genre ?: unknown, pluralStringResource(R.plurals.artists, artists, artists) + " · " + pluralStringResource(R.plurals.tracks, list.size, list.size), list, onOpenDetail)
                    HorizontalDivider()
                }
            }
        }
        MusicTab.PLAYLISTS -> {
            val recentTitle = stringResource(R.string.music_recent)
            val favoritesTitle = stringResource(R.string.favorites)
            val recent = vm.music.recent(tracks)
            val favorites = vm.music.favoriteTracks(tracks, favs)
            val playlists by vm.music.playlists.all.collectAsState()
            val library by vm.music.allTracks.collectAsState()
            val byKey = remember(library) { library.associateBy { it.key } }
            var creating by remember { mutableStateOf(false) }
            val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importPlaylist(it) } }
            if (creating) PlaylistNameDialog(null, onClose = { creating = false }) { name ->
                onOpenDetail(MusicDetail(name, emptyList(), playlist = vm.createPlaylist(name)))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    // Playlists : mélange des récents et des favoris.
                    ShuffleButton(vm, (recent + favorites).distinctBy { it.id })
                    GroupRow(art = null, icon = Icons.Outlined.History, title = recentTitle, subtitle = pluralStringResource(R.plurals.tracks, recent.size, recent.size)) {
                        onOpenDetail(MusicDetail(recentTitle, recent))
                    }
                    HorizontalDivider()
                    GroupRow(art = null, icon = Icons.Filled.Star, title = favoritesTitle, subtitle = pluralStringResource(R.plurals.tracks, favorites.size, favorites.size) + " · " + stringResource(R.string.music_favorites_hint)) {
                        onOpenDetail(MusicDetail(favoritesTitle, favorites, favorites = true))
                    }
                    HorizontalDivider()
                }
                userPlaylists(vm, playlists, byKey, onOpenDetail, onNew = { creating = true }, onImport = { importer.launch(arrayOf("*/*")) })
            }
        }
    }
}

/** Morceaux ; un toucher lance la lecture de la liste à partir de ce morceau. */
@Composable
fun TrackList(
    vm: MainViewModel, tracks: List<Track>, favs: Set<String>, current: Int,
    header: (@Composable () -> Unit)? = null,
) {
    if (tracks.isEmpty()) {
        EmptyState(stringResource(R.string.music_none_here))
        return
    }
    val delete = rememberTrackDeleter(vm)
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var confirm by remember { mutableStateOf<Track?>(null) }
    var adding by remember { mutableStateOf<Track?>(null) }
    adding?.let { AddToPlaylistDialog(vm, listOf(it)) { adding = null } }
    LazyColumn(Modifier.fillMaxSize()) {
        header?.let { h -> item { h() } }
        itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { index, t ->
            Box {
                TrackRow(
                    t, favorite = t.key in favs, playing = index == current,
                    // Le morceau touché, puis les autres en ordre aléatoire.
                    onClick = { vm.player.playMusic(listOf(t) + tracks.filterIndexed { i, _ -> i != index }.shuffled(), 0) },
                    onLongClick = { menuFor = index },
                    onStar = { vm.music.toggleFavorite(t) },
                )
                DropdownMenu(expanded = menuFor == index, onDismissRequest = { menuFor = null }) {
                    AddToPlaylistItem { menuFor = null; adding = t }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_delete)) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuFor = null; confirm = t },
                    )
                }
            }
            HorizontalDivider()
        }
    }
    confirm?.let { t ->
        ConfirmDelete(stringResource(R.string.track_delete_confirm, t.title, t.artist), onYes = { delete(t) }, onDismiss = { confirm = null })
    }
}

/** Bouton « Lecture aléatoire » : lit les morceaux donnés dans un ordre mélangé. */
@Composable
fun ShuffleButton(vm: MainViewModel, tracks: List<Track>) {
    if (tracks.isEmpty()) return
    FilledTonalButton(onClick = { vm.player.playMusic(tracks.shuffled(), 0) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Icon(Icons.Filled.Shuffle, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.shuffle_count, tracks.size))
    }
}

/**
 * Efface un morceau du téléphone. Depuis Android 10, le système affiche sa propre confirmation :
 * on lance sa demande, puis on retire le morceau de la bibliothèque si elle est acceptée.
 */
@Composable
fun rememberTrackDeleter(vm: MainViewModel): (Track) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Track?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val t = pending
        pending = null
        if (t == null || result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        // Android 10 : l'autorisation est donnée, il reste à effacer.
        if (Build.VERSION.SDK_INT == 29) runCatching { context.contentResolver.delete(t.uri, null, null) }
        vm.player.removeMusicTrack(t.id)
        vm.music.forget(t)
        vm.message(context.str(R.string.track_deleted))
    }
    return { t ->
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                pending = t
                val req = MediaStore.createDeleteRequest(context.contentResolver, listOf(t.uri))
                launcher.launch(IntentSenderRequest.Builder(req.intentSender).build())
            } else {
                context.contentResolver.delete(t.uri, null, null)
                vm.player.removeMusicTrack(t.id)
                vm.music.forget(t)
                vm.message(context.str(R.string.track_deleted))
            }
        } catch (e: SecurityException) {
            val recoverable = if (Build.VERSION.SDK_INT >= 29) e as? RecoverableSecurityException else null
            if (recoverable != null) {
                pending = t
                launcher.launch(IntentSenderRequest.Builder(recoverable.userAction.actionIntent.intentSender).build())
            } else vm.message(context.str(R.string.track_delete_failed, e.message.orEmpty()))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TrackRow(t: Track, favorite: Boolean, playing: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, onStar: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = t.artUri, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "${t.artist} · ${formatTime(t.durationMs)}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onStar) {
            if (favorite) Icon(Icons.Filled.Star, stringResource(R.string.favorite_remove), tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Outlined.StarOutline, stringResource(R.string.favorite_add), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Artiste ou genre : un toucher ouvre ses morceaux, un appui long propose de tous les ajouter à une playlist. */
@Composable
private fun TrackGroupRow(vm: MainViewModel, icon: ImageVector, title: String, subtitle: String, tracks: List<Track>, onOpenDetail: (MusicDetail) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    Box {
        GroupRow(tracks.first().artUri, icon, title, subtitle, onLongClick = { menu = true }) { onOpenDetail(MusicDetail(title, tracks)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { AddToPlaylistItem { menu = false; adding = true } }
    }
    if (adding) AddToPlaylistDialog(vm, tracks) { adding = false }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GroupRow(art: android.net.Uri?, icon: ImageVector, title: String, subtitle: String, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (art != null) AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Artiste, genre ou playlist : la liste de ses morceaux, avec « Tout lire ». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicDetailScreen(vm: MainViewModel, detail: MusicDetail, onBack: () -> Unit) {
    if (detail.playlist != null) {
        PlaylistScreen(vm, detail.playlist, onBack)
        return
    }
    val favs by vm.music.favorites.collectAsState()
    val playback by vm.player.state.collectAsState()
    // Playlist Favoris : la liste suit les étoiles en direct.
    val library by vm.music.tracks.collectAsState()
    val ids = library.map { it.id }.toSet()
    val base = detail.tracks.filter { it.id in ids }
    val tracks = if (detail.favorites) base.filter { it.key in favs } else base
    val current = if (playback.isMusic) tracks.indexOfFirst { it.id == playback.musicId } else -1
    var adding by remember { mutableStateOf(false) }
    if (adding) AddToPlaylistDialog(vm, tracks) { adding = false }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(detail.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    if (tracks.isNotEmpty()) {
                        IconButton(onClick = { adding = true }) { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, stringResource(R.string.playlist_add_to)) }
                        IconButton(onClick = { vm.player.playMusic(tracks.shuffled(), 0) }) { Icon(Icons.Filled.Shuffle, stringResource(R.string.shuffle)) }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) { TrackList(vm, tracks, favs, current, header = { ShuffleButton(vm, tracks) }) }
    }
}

/** Choix du dossier de musique, pour la séparer des autres fichiers audio. */
@Composable
fun MusicFolderDialog(vm: MainViewModel, onClose: () -> Unit) {
    val folder by vm.music.folder.collectAsState()
    val folders = vm.music.folders()
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(Icons.Outlined.LibraryMusic, null) },
        title = { Text(stringResource(R.string.music_folder)) },
        text = {
            LazyColumn {
                item { FolderChoice(stringResource(R.string.music_all), folder == null) { vm.music.setFolder(null); onClose() } }
                items(folders, key = { it.first }) { (path, count) ->
                    FolderChoice("$path  ($count)", folder == path, indent = path.count { it == '/' } - 1) { vm.music.setFolder(path); onClose() }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun FolderChoice(label: String, selected: Boolean, indent: Int = 0, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = (indent * 12).dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Mini-lecteur de l'appli. */
@Composable
fun AppMiniPlayer(vm: MainViewModel, state: fr.bindzem.playback.PlaybackState, onOpen: () -> Unit) {
    MiniPlayer(state, onToggle = { vm.player.togglePlay() }, onOpen = onOpen)
}

/** Avertissement commun à toutes les suppressions : « Supprimer ? Oui / Non ». */
@Composable
fun ConfirmDelete(detail: String, onYes: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_question)) },
        text = { Text(detail) },
        confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(stringResource(R.string.yes), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.no)) } },
    )
}

/**
 * Sous les commandes du lecteur plein écran, dont la minuterie de sommeil.
 * Musique : favori / effacer le fichier du téléphone.
 * Podcast ou vidéo : favori (gardé et téléchargé) / supprimer l'épisode de la liste de lecture.
 */
@Composable
fun PlayerActions(vm: MainViewModel, state: fr.bindzem.playback.PlaybackState, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val favs by vm.music.favorites.collectAsState()
    val track = state.musicId?.let { vm.music.byId(it) }
    var reload by remember { mutableStateOf(0) }
    val item by androidx.compose.runtime.produceState<fr.bindzem.data.ItemWithFeed?>(null, state.itemId, reload) {
        value = state.itemId?.let { vm.item(it) }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    val delete = rememberTrackDeleter(vm)
    var confirm by remember { mutableStateOf(false) }
    if (track == null && item == null) return
    val favorite = if (track != null) track.key in favs else item?.favorite == true
    var showInfo by remember { mutableStateOf(false) }
    // Dans l'ordre : infos, étoile, partager, minuterie, poubelle.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { showInfo = true }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Outlined.Info, stringResource(R.string.info), Modifier.size(30.dp), tint = tint)
        }
        IconButton(onClick = {
            if (track != null) vm.music.toggleFavorite(track)
            else item?.let { scope.launch { vm.toggleFavorite(it).join(); reload++ } }
        }, modifier = Modifier.size(56.dp)) {
            if (favorite) Icon(Icons.Filled.Star, stringResource(R.string.favorite_remove), Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Outlined.StarOutline, stringResource(R.string.favorite_add), Modifier.size(32.dp), tint = tint)
        }
        // Au centre, sous le bouton lecture : partager l'épisode (ou le titre du morceau).
        IconButton(onClick = {
            if (track != null) shareText(context, "${track.title} - ${track.artist}")
            else item?.let { shareItem(context, it) }
        }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Outlined.Share, stringResource(R.string.action_share), Modifier.size(30.dp), tint = tint)
        }
        SleepTimerButton(vm.player, state, tint)
        IconButton(onClick = { confirm = true }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete), Modifier.size(32.dp), tint = tint)
        }
    }
    if (showInfo) {
        if (track != null) AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(track.title) },
            text = {
                Column {
                    Text(stringResource(R.string.track_artist, track.artist))
                    Text(stringResource(R.string.track_album, track.album))
                    Text(stringResource(R.string.track_duration, formatTime(track.durationMs)))
                    Text(stringResource(R.string.track_folder, track.folder), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.action_close)) } },
        ) else item?.let { EpisodeInfoSheet(vm, it) { showInfo = false } }
    }
    if (confirm) ConfirmDelete(
        detail = if (track != null) stringResource(R.string.track_delete_confirm, track.title, track.artist)
        else stringResource(R.string.episode_delete_confirm, item?.title.orEmpty()),
        onYes = { if (track != null) delete(track) else item?.let { vm.deleteCurrentEpisode(it) } },
        onDismiss = { confirm = false },
    )
}
