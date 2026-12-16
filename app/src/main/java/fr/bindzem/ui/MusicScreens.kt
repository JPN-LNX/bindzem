package fr.bindzem.ui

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
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlaylistPlay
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
import fr.bindzem.music.Track

/** Les 4 onglets du mode Musique. */
enum class MusicTab(val label: String, val icon: ImageVector) {
    TRACKS("Morceaux", Icons.Outlined.MusicNote),
    ALBUMS("Albums", Icons.Outlined.Album),
    ARTISTS("Artistes", Icons.Outlined.Person),
    PLAYLISTS("Playlists", Icons.Outlined.PlaylistPlay),
}

/** Liste de morceaux ouverte depuis un album, un artiste, une playlist ou la file. */
data class MusicDetail(val title: String, val tracks: List<Track>, val current: Int = -1)

@Composable
fun MusicTabScreen(vm: MainViewModel, tab: MusicTab, onRequestPermission: () -> Unit, onOpenDetail: (MusicDetail) -> Unit) {
    val tracks by vm.music.tracks.collectAsState()
    val favs by vm.music.favorites.collectAsState()
    val scanned by vm.music.scanned.collectAsState()
    if (!vm.music.hasPermission()) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("BindZem a besoin d'accéder à la musique du téléphone.", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.size(16.dp))
            Button(onClick = onRequestPermission) { Text("Autoriser") }
        }
        return
    }
    if (tracks.isEmpty()) {
        EmptyState(if (!scanned) "Lecture de la bibliothèque…" else "Aucun morceau trouvé.\nChoisis le dossier de ta musique dans le menu ⋮.")
        return
    }
    when (tab) {
        MusicTab.TRACKS -> TrackList(vm, tracks, favs, current = -1)
        MusicTab.ALBUMS -> {
            val albums = tracks.groupBy { it.albumId }.values.sortedBy { it.first().album.lowercase() }
            LazyColumn(Modifier.fillMaxSize()) {
                items(albums, key = { it.first().albumId }) { list ->
                    val first = list.first()
                    GroupRow(
                        art = first.artUri, icon = Icons.Outlined.Album, title = first.album,
                        subtitle = "${list.map { it.artist }.distinct().joinToString(", ")} · ${list.size} morceau(x)",
                    ) { onOpenDetail(MusicDetail(first.album, list.sortedWith(compareBy({ it.trackNo }, { it.title.lowercase() })))) }
                    HorizontalDivider()
                }
            }
        }
        MusicTab.ARTISTS -> {
            val artists = tracks.groupBy { it.artist }.toList().sortedBy { it.first.lowercase() }
            LazyColumn(Modifier.fillMaxSize()) {
                items(artists, key = { it.first }) { (artist, list) ->
                    val albums = list.map { it.album }.distinct().size
                    GroupRow(art = list.first().artUri, icon = Icons.Outlined.Person, title = artist, subtitle = "$albums album(s) · ${list.size} morceau(x)") {
                        onOpenDetail(MusicDetail(artist, list.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNo }, { it.title.lowercase() }))))
                    }
                    HorizontalDivider()
                }
            }
        }
        MusicTab.PLAYLISTS -> {
            val recent = vm.music.recent(tracks)
            val favorites = vm.music.favoriteTracks(tracks, favs)
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    GroupRow(art = null, icon = Icons.Outlined.History, title = "Récemment ajoutés", subtitle = "Depuis 3 mois · ${recent.size} morceau(x)") {
                        onOpenDetail(MusicDetail("Récemment ajoutés", recent))
                    }
                    HorizontalDivider()
                    GroupRow(art = null, icon = Icons.Filled.Star, title = "Favoris", subtitle = "${favorites.size} morceau(x) · étoile sur un morceau pour l'ajouter") {
                        onOpenDetail(MusicDetail("Favoris", favorites))
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

/** Morceaux ; un toucher lance la lecture de la liste à partir de ce morceau. */
@Composable
fun TrackList(vm: MainViewModel, tracks: List<Track>, favs: Set<String>, current: Int, header: (@Composable () -> Unit)? = null) {
    if (tracks.isEmpty()) {
        EmptyState("Aucun morceau ici pour l'instant.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        header?.let { h -> item { h() } }
        itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { index, t ->
            TrackRow(t, favorite = t.key in favs, playing = index == current, onClick = { vm.player.playMusic(tracks, index) }, onStar = { vm.music.toggleFavorite(t) })
            HorizontalDivider()
        }
    }
}

@Composable
fun TrackRow(t: Track, favorite: Boolean, playing: Boolean, onClick: () -> Unit, onStar: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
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
            if (favorite) Icon(Icons.Filled.Star, "Retirer des favoris", tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Outlined.StarOutline, "Mettre en favori", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GroupRow(art: android.net.Uri?, icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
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

/** Album, artiste, playlist ou file d'attente : la liste de ses morceaux, avec « Tout lire ». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicDetailScreen(vm: MainViewModel, detail: MusicDetail, onBack: () -> Unit) {
    val favs by vm.music.favorites.collectAsState()
    val playback by vm.player.state.collectAsState()
    // Playlist Favoris : la liste suit les étoiles en direct.
    val tracks = if (detail.title == "Favoris") detail.tracks.filter { it.key in favs } else detail.tracks
    val current = if (playback.isMusic) tracks.indexOfFirst { it.id == playback.musicId } else -1
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(detail.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                actions = {
                    if (tracks.isNotEmpty()) IconButton(onClick = { vm.player.playMusic(tracks, 0) }) { Icon(Icons.Filled.PlayArrow, "Tout lire") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            // File d'attente gardée alors qu'un podcast joue : reprendre la musique à sa position.
            val resume: (@Composable () -> Unit)? = if (detail.current >= 0 && !playback.isMusic && tracks.isNotEmpty()) {
                {
                    Button(onClick = { vm.player.resumeMusic() }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Reprendre là où j'en étais")
                    }
                }
            } else null
            val shownCurrent = if (playback.isMusic) current else if (detail.current >= 0) detail.current else -1
            TrackList(vm, tracks, favs, shownCurrent, header = resume)
        }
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
        title = { Text("Dossier de musique") },
        text = {
            LazyColumn {
                item { FolderChoice("Toute la musique du téléphone", folder == null) { vm.music.setFolder(null); onClose() } }
                items(folders, key = { it.first }) { (path, count) ->
                    FolderChoice("$path  ($count)", folder == path, indent = path.count { it == '/' } - 1) { vm.music.setFolder(path); onClose() }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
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
