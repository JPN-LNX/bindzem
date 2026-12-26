package fr.bindzem.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.bindzem.R
import fr.bindzem.data.TextMatch
import fr.bindzem.music.Genres
import fr.bindzem.music.Playlist
import fr.bindzem.music.Track
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Playlists de l'utilisateur, à la suite de Récemment ajoutés et Favoris. */
fun LazyListScope.userPlaylists(
    vm: MainViewModel, playlists: List<Playlist>, byKey: Map<String, Track>,
    onOpenDetail: (MusicDetail) -> Unit, onNew: () -> Unit, onImport: () -> Unit,
) {
    items(playlists, key = { it.id }) { p ->
        val tracks = p.keys.mapNotNull(byKey::get)
        var menu by remember { mutableStateOf(false) }
        Box {
            GroupRow(
                art = tracks.firstOrNull()?.artUri, icon = Icons.AutoMirrored.Outlined.PlaylistPlay, title = p.name,
                subtitle = pluralStringResource(R.plurals.tracks, tracks.size, tracks.size), onLongClick = { menu = true },
            ) { onOpenDetail(MusicDetail(p.name, emptyList(), playlist = p.id)) }
            PlaylistMenu(vm, p, tracks, menu) { menu = false }
        }
        HorizontalDivider()
    }
    item {
        PlaylistAction(Icons.Filled.Add, stringResource(R.string.playlist_new), onNew)
        PlaylistAction(Icons.Outlined.FileDownload, stringResource(R.string.playlist_import), onImport)
    }
}

@Composable
private fun PlaylistAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Icon(icon, null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/** Renommer, exporter ou supprimer une playlist. */
@Composable
private fun PlaylistMenu(vm: MainViewModel, playlist: Playlist, tracks: List<Track>, expanded: Boolean, onDeleted: () -> Unit = {}, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // Type générique : avec un type audio, certains téléphones changent l'extension du fichier.
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { vm.exportPlaylist(playlist.name, tracks, it) }
    }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(stringResource(R.string.playlist_rename)) }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { onDismiss(); renaming = true })
        if (tracks.isNotEmpty()) DropdownMenuItem(
            text = { Text(stringResource(R.string.playlist_export)) },
            leadingIcon = { Icon(Icons.Outlined.FileUpload, null) },
            onClick = { onDismiss(); exporter.launch(playlist.name.replace(Regex("""[\\/:*?"<>|]"""), "_") + ".m3u8") },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_delete)) },
            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); deleting = true },
        )
    }
    if (renaming) PlaylistNameDialog(playlist.name, onClose = { renaming = false }) { vm.music.playlists.rename(playlist.id, it) }
    if (deleting) ConfirmDelete(
        stringResource(R.string.playlist_delete_confirm, playlist.name),
        onYes = { onDeleted(); vm.music.playlists.delete(playlist.id) }, onDismiss = { deleting = false },
    )
}

/** Nom d'une nouvelle playlist ([current] null) ou d'une playlist à renommer. */
@Composable
fun PlaylistNameDialog(current: String?, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(current.orEmpty()) }
    val focus = remember { FocusRequester() }
    val save = { if (name.isNotBlank()) { onClose(); onName(name.trim()) } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (current == null) R.string.playlist_new else R.string.playlist_rename)) },
        text = {
            // Ici et non plus haut : le champ n'existe qu'une fois la fenêtre affichée.
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text(stringResource(R.string.playlist_name)) }, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = save) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Ligne « Ajouter à une playlist » d'un menu d'appui long. */
@Composable
fun AddToPlaylistItem(onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(stringResource(R.string.playlist_add_to)) },
    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null) },
    onClick = onClick,
)

/** Choix de la playlist où ajouter [tracks], ou création d'une nouvelle. */
@Composable
fun AddToPlaylistDialog(vm: MainViewModel, tracks: List<Track>, onClose: () -> Unit) {
    val playlists by vm.music.playlists.all.collectAsState()
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        PlaylistNameDialog(null, onClose) { vm.createPlaylist(it, tracks) }
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.playlist_add_to)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                item { PlaylistChoice(Icons.Filled.Add, stringResource(R.string.playlist_new)) { creating = true } }
                items(playlists, key = { it.id }) { p ->
                    PlaylistChoice(Icons.AutoMirrored.Outlined.PlaylistPlay, p.name) { onClose(); vm.addToPlaylist(p.id, tracks) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PlaylistChoice(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Playlist de l'utilisateur. Un toucher lit à partir du morceau, dans l'ordre. Droite = retirer ; appui long puis glisser = déplacer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(vm: MainViewModel, id: Long, onBack: () -> Unit) {
    val playlists by vm.music.playlists.all.collectAsState()
    val library by vm.music.allTracks.collectAsState()
    val favs by vm.music.favorites.collectAsState()
    val playback by vm.player.state.collectAsState()
    val playlist = playlists.firstOrNull { it.id == id } ?: return
    val saved = remember(playlist, library) {
        val byKey = library.associateBy { it.key }
        playlist.keys.mapNotNull(byKey::get)
    }
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        TrackPicker(vm, playlist, onBack = { picking = false })
        return
    }
    // Copie locale pendant le déplacement, enregistrée au lâcher.
    var tracks by remember { mutableStateOf(saved) }
    var dragging by remember { mutableStateOf(false) }
    // Appui long sans déplacement : menu au lieu de réordonner.
    var moved by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(saved) { if (!dragging) tracks = saved }
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<Track?>(null) }
    var confirm by remember { mutableStateOf<Track?>(null) }
    val delete = rememberTrackDeleter(vm)
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        moved = true
        tracks = tracks.toMutableList().apply { add(to.index, removeAt(from.index)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    adding?.let { AddToPlaylistDialog(vm, listOf(it)) { adding = null } }
    confirm?.let { t -> ConfirmDelete(stringResource(R.string.track_delete_confirm, t.title, t.artist), onYes = { delete(t) }, onDismiss = { confirm = null }) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.menu)) }
                        PlaylistMenu(vm, playlist, saved, menu, onDeleted = onBack) { menu = false }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (tracks.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { vm.player.playMusic(tracks, 0) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.player_play), maxLines = 1)
                }
                FilledTonalButton(onClick = { vm.player.playMusic(tracks.shuffled(), 0) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Shuffle, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.playlist_shuffle), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PlaylistAction(Icons.Filled.Add, stringResource(R.string.playlist_add_tracks)) { picking = true }
            if (tracks.isEmpty()) {
                EmptyState(stringResource(R.string.playlist_empty))
                return@Column
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                items(tracks, key = { it.key }) { t ->
                    ReorderableItem(reorderState, key = t.key) { isDragging ->
                        val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "drag")
                        Surface(
                            shadowElevation = elevation,
                            modifier = Modifier.longPressDraggableHandle(
                                onDragStarted = {
                                    dragging = true
                                    moved = false
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragStopped = {
                                    dragging = false
                                    if (moved) vm.music.playlists.reorder(id, tracks.map { it.key }) else menuFor = t.key
                                },
                            ),
                        ) {
                            Column {
                                Box {
                                    SwipeRow(onRight = { vm.removeFromPlaylist(id, t) }, onLeft = null) {
                                        TrackRow(
                                            t, favorite = t.key in favs, playing = playback.isMusic && playback.musicId == t.id,
                                            // Relâcher un appui long compte aussi comme un toucher : il ne doit pas lancer la lecture.
                                            onClick = { if (!dragging) vm.player.playMusic(tracks, tracks.indexOf(t)) },
                                            onLongClick = null,
                                            onStar = { vm.music.toggleFavorite(t) },
                                        )
                                    }
                                    DropdownMenu(expanded = menuFor == t.key, onDismissRequest = { menuFor = null }) {
                                        AddToPlaylistItem { menuFor = null; adding = t }
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.playlist_remove)) },
                                            leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, null) },
                                            onClick = { menuFor = null; vm.removeFromPlaylist(id, t) },
                                        )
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
                    }
                }
            }
        }
    }
}

private enum class PickBy(val label: Int) { TRACK(R.string.music_tracks), ARTIST(R.string.music_artists), GENRE(R.string.music_genres) }

/** Ligne à cocher : un morceau, ou tous ceux d'un artiste ou d'un genre. */
private class PickRow(val id: String, val title: String, val subtitle: String?, val tracks: List<Track>)

/** Bibliothèque avec des cases à cocher, pour ajouter plusieurs morceaux à la fois. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackPicker(vm: MainViewModel, playlist: Playlist, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val library by vm.music.tracks.collectAsState()
    val present = remember(playlist) { playlist.keys.toSet() }
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(PickBy.TRACK) }
    // Dans l'ordre où les morceaux ont été cochés.
    var checked by remember { mutableStateOf(emptySet<String>()) }
    val unknownGenre = stringResource(R.string.unknown_genre)
    val rows = remember(library, mode) {
        when (mode) {
            PickBy.TRACK -> library.distinctBy { it.key }.map { PickRow(it.key, it.title, "${it.artist} · ${it.album}", listOf(it)) }
            PickBy.ARTIST -> library.groupBy { it.artist }.toList().sortedBy { it.first.lowercase() }.map { (a, l) -> PickRow(a, a, null, byAlbum(l)) }
            PickBy.GENRE -> Genres.group(library).map { (g, l) -> PickRow(g.orEmpty(), g ?: unknownGenre, null, l) }
        }.map { it to TextMatch.fold(it.title + " " + it.subtitle.orEmpty()) }
    }
    val shown = remember(rows, query) {
        val terms = TextMatch.terms(query)
        rows.filter { (_, text) -> terms.all { it in text } }.map { it.first }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(mode, query) { listState.scrollToItem(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    TextButton(enabled = checked.isNotEmpty(), onClick = {
                        val byKey = library.associateBy { it.key }
                        vm.addToPlaylist(playlist.id, checked.mapNotNull(byKey::get))
                        onBack()
                    }) { Text(stringResource(R.string.playlist_add_count, checked.size)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.track_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, stringResource(R.string.action_clear)) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PickBy.entries.forEach { b -> FilterChip(selected = mode == b, onClick = { mode = b }, label = { Text(stringResource(b.label), maxLines = 1) }) }
            }
            if (shown.isEmpty()) {
                EmptyState(stringResource(R.string.item_search_empty))
                return@Column
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                items(shown, key = { it.id }) { row ->
                    // Les morceaux déjà dans la playlist restent cochés.
                    val free = row.tracks.map { it.key }.filter { it !in present }
                    val on = free.count { it in checked }
                    val state = when {
                        on == free.size -> ToggleableState.On
                        on > 0 || free.size < row.tracks.size -> ToggleableState.Indeterminate
                        else -> ToggleableState.Off
                    }
                    Row(
                        Modifier.fillMaxWidth().triStateToggleable(state, enabled = free.isNotEmpty(), role = Role.Checkbox) {
                            checked = if (on == free.size) checked - free.toSet() else checked + free
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TriStateCheckbox(state, onClick = null, enabled = free.isNotEmpty())
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (free.isEmpty()) stringResource(R.string.queue_in) else row.subtitle ?: pluralStringResource(R.plurals.tracks, row.tracks.size, row.tracks.size),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
