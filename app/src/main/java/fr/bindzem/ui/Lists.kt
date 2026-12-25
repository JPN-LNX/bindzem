package fr.bindzem.ui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import fr.bindzem.R
import androidx.compose.ui.res.stringResource
import android.text.format.DateUtils
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistAddCheck
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.bindzem.data.FeedType
import fr.bindzem.data.ItemWithFeed

fun typeIcon(type: String): ImageVector = when (type) {
    FeedType.AUDIO -> Icons.Outlined.Headphones
    FeedType.VIDEO -> Icons.Outlined.SmartDisplay
    else -> Icons.Outlined.Newspaper
}

/** Accueil : toutes les nouveautés, tous flux confondus. Droite = retirer, gauche = liste de lecture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, onSearch: () -> Unit, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit) {
    val all by vm.newItems.collectAsState()
    val feeds by vm.feeds.collectAsState()
    val folders = foldersOf(feeds)
    val folder = vm.homeFolder?.takeIf { it in folders }
    val items = if (folder == null) all else all.filter { it.folder == folder }
    var newFolder by remember { mutableStateOf(false) }
    if (newFolder) FolderDialog(vm, null) { newFolder = false }
    var info by remember { mutableStateOf<ItemWithFeed?>(null) }
    info?.let { EpisodeInfoSheet(vm, it, onPlay = { onOpen(it, items) }) { info = null } }
    Column(Modifier.fillMaxSize()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FolderChips(folders, folder, { vm.homeFolder = it }, Modifier.weight(1f)) {
            if (folders.isEmpty() && feeds.isNotEmpty()) NewFolderChip { newFolder = true }
        }
        IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, stringResource(R.string.item_search)) }
        MarkAllReadButton(vm, items, R.string.mark_read_home)
    }
    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
        if (items.isEmpty()) {
            EmptyState(if (folder == null) stringResource(R.string.home_empty) else stringResource(R.string.folder_nothing_new, folder))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item ->
                    SwipeRow(
                        onRight = { vm.remove(item) },
                        onLeft = { vm.queue(item) },
                    ) { // Accueil : un toucher affiche la présentation (podcast, vidéo), sans lancer la lecture.
                        EpisodeWithMenu(vm, item) { openMenu ->
                            ItemRow(
                                item,
                                onClick = if (item.listType != FeedType.NEWS) ({ info = item }) else null,
                                onStar = { vm.toggleFavorite(item) }, fullTitles = true, onLongClick = openMenu,
                            )
                        } }
                    HorizontalDivider()
                }
            }
        }
    }
    }
}

/** Liste de lecture d'un type (News, Audio ou Vidéo). Droite = retirer ; appui long puis glisser = déplacer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(vm: MainViewModel, type: String, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit) {
    // Filtre étoile : seulement les favoris de ce type, y compris ceux déjà lus et sortis de la liste.
    var favoritesOnly by rememberSaveable(type) { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<ItemWithFeed, List<ItemWithFeed>>?>(null) }
    info?.let { (item, list) -> EpisodeInfoSheet(vm, item, onPlay = { onOpen(item, list) }) { info = null } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.FilterChip(
                selected = favoritesOnly,
                onClick = { favoritesOnly = !favoritesOnly },
                label = { Text(stringResource(R.string.favorites)) },
                leadingIcon = { Icon(if (favoritesOnly) Icons.Filled.Star else Icons.Outlined.StarOutline, null, Modifier.size(18.dp)) },
            )
            Spacer(Modifier.weight(1f))
            val queued by vm.queued.collectAsState()
            if (!favoritesOnly) MarkAllReadButton(vm, queued.filter { it.listType == type }, R.string.mark_read_queue)
        }
        Box(Modifier.weight(1f)) {
            if (favoritesOnly) FavoritesList(vm, type, onOpen) { i, l -> info = i to l } else QueueList(vm, type, onOpen) { i, l -> info = i to l }
        }
    }
}

@Composable
private fun FavoritesList(vm: MainViewModel, type: String, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit, onInfo: (ItemWithFeed, List<ItemWithFeed>) -> Unit) {
    val all by vm.favorites.collectAsState()
    val items = all.filter { it.listType == type }
    if (items.isEmpty()) {
        EmptyState(stringResource(R.string.favorites_empty, stringResource(FeedType.label(type))))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { item ->
            EpisodeWithMenu(vm, item) { openMenu ->
                ItemRow(item, onClick = { onOpen(item, items) }, onStar = { vm.toggleFavorite(item) }, fullTitles = true, onLongClick = openMenu, showShare = true, onInfo = { onInfo(item, items) })
            }
            HorizontalDivider()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueList(vm: MainViewModel, type: String, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit, onInfo: (ItemWithFeed, List<ItemWithFeed>) -> Unit) {
    val all by vm.queued.collectAsState()
    val fromDb = all.filter { it.listType == type }
    // Copie locale pendant le déplacement, enregistrée au lâcher.
    var items by remember { mutableStateOf(fromDb) }
    var dragging by remember { mutableStateOf(false) }
    // Appui long sans déplacement : menu (Supprimer) au lieu de réordonner.
    var moved by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(fromDb) { if (!dragging) items = fromDb }
    val listState = rememberLazyListState()
    // À l'ouverture, on se place en bas de la liste, sur les épisodes les plus récents.
    var scrolledDown by remember(type) { mutableStateOf(false) }
    LaunchedEffect(type, items.isNotEmpty()) {
        if (!scrolledDown && items.isNotEmpty()) {
            listState.scrollToItem(items.lastIndex)
            scrolledDown = true
        }
    }
    val haptic = LocalHapticFeedback.current
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        moved = true
        items = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
        if (items.isEmpty()) {
            EmptyState(stringResource(R.string.queue_empty, stringResource(FeedType.label(type))))
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(items, key = { it.id }) { item ->
                    ReorderableItem(reorderState, key = item.id) { isDragging ->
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
                                    if (moved) vm.reorder(items) else menuFor = item.id
                                },
                            ),
                        ) {
                            Column {
                                SwipeRow(onRight = { vm.remove(item) }, onLeft = null) {
                                    EpisodeWithMenu(vm, item, expanded = menuFor == item.id, onExpandedChange = { menuFor = if (it) item.id else null }) { _ ->
                                        ItemRow(item, onClick = { onOpen(item, items) }, onStar = { vm.toggleFavorite(item) }, fullTitles = true, showShare = true, onInfo = { onInfo(item, items) })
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeRow(onRight: (() -> Unit)?, onLeft: (() -> Unit)?, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        when (value) {
            SwipeToDismissBoxValue.StartToEnd -> {
                if (onRight != null) {
                    onRight(); true
                } else false
            }
            SwipeToDismissBoxValue.EndToStart -> {
                if (onLeft != null) {
                    onLeft(); true
                } else false
            }
            SwipeToDismissBoxValue.Settled -> false
        }
    })
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = onRight != null,
        enableDismissFromEndToStart = onLeft != null,
        backgroundContent = {
            // De droite à gauche (arabe), les gestes sont inversés, mais dismissDirection (Material 3 1.3) reste
            // calé sur le sens physique : on le corrige pour garder la bonne couleur et la bonne icône.
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val removing = state.dismissDirection == if (rtl) SwipeToDismissBoxValue.EndToStart else SwipeToDismissBoxValue.StartToEnd
            val bg = if (removing) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
            val fg = if (removing) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
            Box(
                Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp),
                contentAlignment = if (removing) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(
                    if (removing) Icons.Outlined.Delete else Icons.AutoMirrored.Outlined.PlaylistAdd,
                    contentDescription = if (removing) stringResource(R.string.action_remove) else stringResource(R.string.queue_add),
                    tint = fg,
                )
            }
        },
    ) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) { content() }
    }
}

@Composable
/** [fullTitles] : titres affichés en entier, sans coupure (Accueil). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ItemRow(item: ItemWithFeed, onClick: (() -> Unit)?, onStar: () -> Unit, fullTitles: Boolean = false, onLongClick: (() -> Unit)? = null, showShare: Boolean = false, onInfo: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(
            if (onClick != null || onLongClick != null) Modifier.combinedClickable(onClick = { onClick?.invoke() }, onLongClick = onLongClick) else Modifier
        ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Listes de lecture : miniature réduite, avec le bouton Infos en dessous.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AsyncImage(
                model = item.imageUrl ?: item.feedImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(if (onInfo != null) 44.dp else 56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (onInfo != null) IconButton(onClick = onInfo, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Info, stringResource(R.string.info), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(typeIcon(item.listType), null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    item.feedTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (fullTitles) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.status == "QUEUED") Icon(Icons.AutoMirrored.Outlined.PlaylistAddCheck, stringResource(R.string.queue_in), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                if (item.localPath != null) Icon(Icons.Outlined.DownloadDone, stringResource(R.string.downloaded), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(
                item.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.read) FontWeight.Normal else FontWeight.Medium,
                maxLines = if (fullTitles) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                DateUtils.getRelativeTimeSpanString(item.pubDate).toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Étoile : un favori est gardé et, pour l'audio et la vidéo, téléchargé sur le téléphone.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onStar) {
                if (item.favorite) Icon(Icons.Filled.Star, stringResource(R.string.favorite_remove), tint = MaterialTheme.colorScheme.primary)
                else Icon(Icons.Outlined.StarOutline, stringResource(R.string.favorite_add), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Listes de lecture : partager l'épisode, sous l'étoile.
            if (showShare) {
                val context = androidx.compose.ui.platform.LocalContext.current
                IconButton(onClick = { shareItem(context, item) }) {
                    Icon(Icons.Outlined.Share, stringResource(R.string.action_share), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun EmptyState(text: String) {
    // Colonne défilable pour que le geste « tirer pour actualiser » marche aussi sur une liste vide.
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                text,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(32.dp),
            )
        }
    }
}

/**
 * Épisode avec son menu d'appui long : « Supprimer », après l'avertissement « Supprimer ? Oui / Non ».
 * [content] reçoit l'action qui ouvre le menu.
 */
@Composable
fun EpisodeWithMenu(
    vm: MainViewModel, item: ItemWithFeed,
    expanded: Boolean? = null, onExpandedChange: ((Boolean) -> Unit)? = null,
    content: @Composable (openMenu: () -> Unit) -> Unit,
) {
    var ownExpanded by remember { mutableStateOf(false) }
    val isOpen = expanded ?: ownExpanded
    val setOpen: (Boolean) -> Unit = onExpandedChange ?: { ownExpanded = it }
    var confirm by remember { mutableStateOf(false) }
    Box {
        content { setOpen(true) }
        androidx.compose.material3.DropdownMenu(expanded = isOpen, onDismissRequest = { setOpen(false) }) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.action_delete)) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { setOpen(false); confirm = true },
            )
        }
    }
    if (confirm) ConfirmDelete(
        stringResource(R.string.episode_delete_confirm, item.title),
        onYes = { vm.deleteEpisode(item) },
        onDismiss = { confirm = false },
    )
}

/** Présentation d'un épisode (podcast ou vidéo) : image, titre, date et description, sans lancer la lecture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeInfoSheet(vm: MainViewModel, item: ItemWithFeed, onPlay: (() -> Unit)? = null, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (onPlay != null) androidx.compose.runtime.LaunchedEffect(item.id) { vm.warmUp(item) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            item {
                AsyncImage(
                    model = item.imageUrl ?: item.feedImage, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.height(12.dp))
                Text(item.feedTitle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(item.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    DateUtils.getRelativeTimeSpanString(item.pubDate).toString(),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onPlay != null) androidx.compose.material3.Button(onClick = { onClose(); onPlay() }) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (item.listType == FeedType.NEWS) stringResource(R.string.read_article) else stringResource(R.string.player_play))
                    }
                    val queued = item.status == "QUEUED"
                    androidx.compose.material3.FilledTonalButton(enabled = !queued, onClick = { vm.queue(item); onClose() }) {
                        Icon(if (queued) Icons.AutoMirrored.Outlined.PlaylistAddCheck else Icons.AutoMirrored.Outlined.PlaylistAdd, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (queued) stringResource(R.string.queue_in) else stringResource(R.string.queue_add))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedButton(onClick = { shareItem(context, item) }) {
                        Icon(Icons.Outlined.Share, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_share))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    item.content?.let { fr.bindzem.data.FeedParser.plainText(it) }?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.episode_no_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}
