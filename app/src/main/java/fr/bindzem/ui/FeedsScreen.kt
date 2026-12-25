package fr.bindzem.ui

import fr.bindzem.R
import android.text.format.DateUtils
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistAddCheck
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import fr.bindzem.data.Repository
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.bindzem.data.Feed
import fr.bindzem.data.FeedType
import fr.bindzem.data.ItemWithFeed

/** Onglet Feeds : tous les abonnements, en grille de 3 colonnes par ordre alphabétique. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedsScreen(vm: MainViewModel, sharedUrl: String?, onSharedConsumed: () -> Unit, onOpenFeed: (Long) -> Unit, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit) {
    val feeds by vm.feeds.collectAsState()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var prefill by remember { mutableStateOf("") }
    var options by remember { mutableStateOf<Feed?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlineQuery by remember { mutableStateOf<String?>(null) }
    // Dernier choix « Podcasts et chaînes / Vidéos » de la recherche en ligne.
    var onlineVideos by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null) {
            prefill = sharedUrl
            showAdd = true
            onSharedConsumed()
        }
    }

    // Les comptes sociaux ont leur propre mode (Social).
    val q = query.trim()
    val folders = foldersOf(feeds)
    var pickedFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = pickedFolder?.takeIf { it in folders }
    // Dossier en cours de création ("") ou de modification (son nom).
    var editFolder by remember { mutableStateOf<String?>(null) }
    val lastPublished by vm.lastPublished.collectAsState()
    val sleeping = remember(feeds, lastPublished) { lastPublished?.let { sleepingFeeds(feeds, it) }.orEmpty() }
    var pickedSleeping by rememberSaveable { mutableStateOf(false) }
    val onlySleeping = pickedSleeping && sleeping.isNotEmpty()
    val shown = (if (onlySleeping) sleeping else feeds).filter {
        it.type != FeedType.SOCIAL && (filter == null || it.type == filter) && (folder == null || it.folder == folder) &&
            (q.isEmpty() || it.title.contains(q, ignoreCase = true))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.feed_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, stringResource(R.string.action_clear)) }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (q.isNotEmpty()) { focus.clearFocus(); onlineQuery = q } }),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            )
            if (q.isNotEmpty()) {
                TextButton(
                    onClick = { focus.clearFocus(); onlineQuery = q },
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.search_online, q), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(stringResource(R.string.filter_all)) })
                // Juste après « Tous » : plus loin, il serait hors de l'écran.
                if (sleeping.isNotEmpty()) FilterChip(
                    selected = onlySleeping,
                    onClick = { pickedSleeping = !onlySleeping },
                    label = { Text(stringResource(R.string.sleeping, sleeping.size)) },
                    leadingIcon = { Icon(Icons.Outlined.Bedtime, null, Modifier.size(18.dp)) },
                )
                FeedType.all.forEach { t ->
                    FilterChip(
                        selected = filter == t,
                        onClick = { filter = t },
                        label = { Text(stringResource(FeedType.label(t))) },
                        leadingIcon = { Icon(typeIcon(t), null, Modifier.size(18.dp)) },
                    )
                }
            }
            if (feeds.isNotEmpty()) Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                FolderChips(folders, folder, { pickedFolder = it }, Modifier.weight(1f)) {
                    if (folders.isEmpty()) NewFolderChip { editFolder = "" }
                }
                // Toujours visibles, même quand les dossiers dépassent la largeur de l'écran.
                if (folder != null) IconButton(onClick = { editFolder = folder }) { Icon(Icons.Outlined.Edit, stringResource(R.string.folder_edit)) }
                if (folders.isNotEmpty()) IconButton(onClick = { editFolder = "" }) { Icon(Icons.Outlined.CreateNewFolder, stringResource(R.string.folder_new)) }
            }
            if (onlySleeping) Text(
                stringResource(R.string.sleeping_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
            if (shown.isEmpty()) {
                EmptyState(if (feeds.isEmpty()) stringResource(R.string.feeds_empty) else if (q.isNotEmpty()) stringResource(R.string.feeds_no_match) else stringResource(R.string.feeds_none_of_type))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { it.id }) { feed ->
                        FeedTile(
                            feed, Modifier.combinedClickable(onClick = { onOpenFeed(feed.id) }, onLongClick = { options = feed }),
                            note = if (!onlySleeping) null else lastPublished?.get(feed.id)
                                ?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString() }
                                ?: stringResource(R.string.sleeping_never),
                        )
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { prefill = ""; showAdd = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Add, stringResource(R.string.feed_add)) }
    }

    if (showAdd) AddFeedDialog(vm, prefill) { showAdd = false }
    editFolder?.let { name -> FolderDialog(vm, name.ifEmpty { null }, onSaved = { pickedFolder = it }) { editFolder = null } }
    onlineQuery?.let { OnlineSearchDialog(vm, it, onlineVideos, { v -> onlineVideos = v }, onPlay = { hit ->
            // La fenêtre se ferme : le mini-lecteur et les messages d'erreur sont visibles.
            onlineQuery = null
            vm.openVideo(hit) { item -> onOpen(item, listOf(item)) }
        }) { onlineQuery = null } }
    options?.let { f ->
        // On relit le flux à jour (le type peut avoir changé).
        val current = feeds.firstOrNull { it.id == f.id } ?: f
        FeedOptionsDialog(vm, current) { options = null }
    }
}

/** [note] : ligne sous le titre. */
@Composable
fun FeedTile(feed: Feed, modifier: Modifier, note: String? = null) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer)) {
            if (feed.imageUrl != null) {
                AsyncImage(feed.imageUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    feed.title.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) {
                val t = if (feed.type == FeedType.VIDEO && feed.audioOnly) FeedType.AUDIO else feed.type
                Icon(typeIcon(t), stringResource(FeedType.label(t)), Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            feed.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AddFeedDialog(vm: MainViewModel, prefill: String, onClose: () -> Unit) {
    var url by remember { mutableStateOf(prefill) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.feed_add)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.feed_add_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; error = null },
                    singleLine = true,
                    placeholder = { Text("https://…") },
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    enabled = !busy,
                )
                if (busy) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(24.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && url.isNotBlank(), onClick = {
                busy = true
                vm.addFeed(url) { err ->
                    busy = false
                    if (err == null) onClose() else error = err
                }
            }) { Text(stringResource(R.string.action_subscribe)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Flux en erreur à la dernière actualisation : raison, et un appui ouvre les options (adresse, désabonnement). */
@Composable
fun FeedErrorsDialog(vm: MainViewModel, onClose: () -> Unit) {
    val feeds by vm.feeds.collectAsState()
    var open by remember { mutableStateOf<Feed?>(null) }
    open?.let { f ->
        val current = feeds.firstOrNull { it.id == f.id }
        if (current != null) {
            FeedOptionsDialog(vm, current) { open = null }
            return
        }
    }
    // Les flux supprimés entre-temps disparaissent de la liste.
    val errors = vm.feedErrors.filter { e -> feeds.any { it.id == e.feed.id } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.feed_errors)) },
        text = {
            if (errors.isEmpty()) Text(stringResource(R.string.feed_errors_none))
            else LazyColumn(Modifier.heightIn(max = 480.dp)) {
                listItems(errors, key = { it.feed.id }) { e ->
                    Column(
                        Modifier.fillMaxWidth().clickable { open = e.feed }.padding(vertical = 8.dp),
                    ) {
                        Text(e.feed.title, style = MaterialTheme.typography.titleSmall)
                        Text(e.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        Text(e.feed.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

/** Changer l'adresse d'un flux (flux qui a déménagé) : l'appli vérifie qu'elle donne bien un flux. */
@Composable
fun ChangeFeedUrlDialog(vm: MainViewModel, feed: Feed, onClose: () -> Unit) {
    var url by remember { mutableStateOf(feed.url) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.feed_url_edit)) },
        text = {
            Column {
                Text(stringResource(R.string.feed_url_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it; error = null }, enabled = !busy,
                    isError = error != null, supportingText = { error?.let { Text(it) } },
                )
                if (busy) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(24.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && url.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    val err = vm.changeFeedUrl(feed, url)
                    busy = false
                    if (err == null) onClose() else error = err
                }
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun FeedOptionsDialog(vm: MainViewModel, feed: Feed, onClose: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    var editUrl by remember { mutableStateOf(false) }
    if (editUrl) {
        ChangeFeedUrlDialog(vm, feed) { editUrl = false }
        return
    }
    var newFolder by remember { mutableStateOf(false) }
    if (newFolder) {
        FolderDialog(vm, null, preselected = setOf(feed.id)) { newFolder = false }
        return
    }
    val error = vm.feedErrors.firstOrNull { it.feed.id == feed.id }
    if (confirmDelete) {
        ConfirmDelete(
            stringResource(R.string.unsubscribe_confirm, feed.title),
            onYes = { vm.deleteFeed(feed); onClose() },
            onDismiss = { confirmDelete = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(feed.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.feed_type), style = MaterialTheme.typography.titleSmall)
                FeedType.all.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = feed.type == t, onClick = { vm.setFeedType(feed, t) }).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = feed.type == t, onClick = null)
                        Icon(typeIcon(t), null, Modifier.padding(horizontal = 8.dp).size(20.dp))
                        Text(stringResource(FeedType.label(t)))
                    }
                }
                if (feed.type == FeedType.VIDEO) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.audio_only))
                            Text(
                                stringResource(R.string.audio_only_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = feed.audioOnly, onCheckedChange = { vm.setAudioOnly(feed, it) })
                    }
                }
                if (feed.type == FeedType.NEWS) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.full_article))
                            Text(
                                stringResource(R.string.full_article_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = feed.fullText, onCheckedChange = { vm.setFullText(feed, it) })
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                FolderPicker(vm, feed) { newFolder = true }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                error?.let { Text(stringResource(R.string.error_reason, it.reason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Text(feed.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { editUrl = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.feed_url_edit)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.action_unsubscribe), color = MaterialTheme.colorScheme.error) } },
    )
}

/**
 * Recherche en ligne. Au choix : podcasts (annuaire Apple) et chaînes YouTube, avec abonnement en un appui,
 * ou vidéos YouTube, à lire, mettre en liste de lecture, ou dont on suit la chaîne.
 */
@Composable
fun OnlineSearchDialog(vm: MainViewModel, query: String, videos: Boolean, onVideosChange: (Boolean) -> Unit, onPlay: (Repository.VideoHit) -> Unit, onClose: () -> Unit) {
    var feedResult by remember { mutableStateOf<Repository.SearchResult?>(null) }
    var videoResult by remember { mutableStateOf<VideoResult?>(null) }
    // Adresse -> busy / done / message d'erreur.
    val subscriptions = remember { mutableStateMapOf<String, String>() }
    val subscribe: (String) -> Unit = { url ->
        subscriptions[url] = "busy"
        vm.addFeed(url) { err -> subscriptions[url] = err ?: "done" }
    }
    LaunchedEffect(query, videos) {
        if (videos) {
            if (videoResult == null) videoResult = VideoResult(vm.searchVideos(query))
        } else if (feedResult == null) feedResult = vm.searchFeeds(query)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.quoted, query), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = !videos, onClick = { onVideosChange(false) }, label = { Text(stringResource(R.string.search_feeds)) })
                    FilterChip(selected = videos, onClick = { onVideosChange(true) }, label = { Text(stringResource(R.string.search_videos)) })
                }
                if (videos) VideoResults(vm, videoResult, subscriptions, onPlay, subscribe) else FeedResults(feedResult, subscriptions, subscribe)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

/** Vidéos trouvées ; [hits] est null si la recherche n'a pas répondu. */
class VideoResult(val hits: List<Repository.VideoHit>?)

@Composable
private fun SearchRunning() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun FeedResults(result: Repository.SearchResult?, state: Map<String, String>, subscribe: (String) -> Unit) {
    val list = result?.hits
    val failed = result?.failed.orEmpty()
    when {
        list == null -> SearchRunning()
        list.isEmpty() && failed.size == 2 -> Text(stringResource(R.string.search_failed))
        list.isEmpty() && failed.isNotEmpty() -> Text(stringResource(R.string.search_empty_partial, stringResource(failed.first())))
        list.isEmpty() -> Text(stringResource(R.string.search_empty))
        else -> LazyColumn(Modifier.heightIn(max = 480.dp)) {
            if (failed.isNotEmpty()) item {
                Text(
                    stringResource(R.string.search_partial, stringResource(failed.first())),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            listItems(list, key = { it.url }) { hit ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer)) {
                        if (hit.imageUrl != null) AsyncImage(hit.imageUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(typeIcon(hit.type), null, Modifier.align(Alignment.Center))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(hit.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val st = state[hit.url]
                        val sub = if (st != null && st != "busy" && st != "done") st else if (hit.subscribed) stringResource(R.string.already_subscribed) + " · " + hit.subtitle else hit.subtitle
                        Text(
                            sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (sub == st) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    when (if (hit.subscribed) "done" else state[hit.url]) {
                        "busy" -> CircularProgressIndicator(Modifier.size(24.dp))
                        "done" -> Icon(Icons.Filled.CheckCircle, stringResource(R.string.subscribed), tint = MaterialTheme.colorScheme.primary)
                        else -> IconButton(onClick = { subscribe(hit.url) }) {
                            Icon(Icons.Filled.AddCircle, stringResource(R.string.action_subscribe), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoResults(vm: MainViewModel, result: VideoResult?, state: Map<String, String>, onPlay: (Repository.VideoHit) -> Unit, subscribe: (String) -> Unit) {
    val queued by vm.queued.collectAsState()
    val queuedIds = queued.mapNotNull { it.youtubeId }.toSet()
    val list = result?.hits
    when {
        result == null -> SearchRunning()
        list == null -> Text(stringResource(R.string.search_failed))
        list.isEmpty() -> Text(stringResource(R.string.search_videos_empty))
        else -> LazyColumn(Modifier.heightIn(max = 480.dp)) {
            listItems(list, key = { it.id }) { hit ->
                VideoHitRow(
                    hit,
                    inQueue = hit.id in queuedIds,
                    subscription = if (hit.subscribed) "done" else hit.channelUrl?.let { state[it] },
                    onPlay = { onPlay(hit) },
                    onQueue = { vm.queueVideo(hit) },
                    onSubscribe = hit.channelUrl?.let { url -> { subscribe(url) } },
                )
                HorizontalDivider()
            }
        }
    }
}

/** Vidéo trouvée. [subscription] : null, busy, done ou message d'erreur. */
@Composable
fun VideoHitRow(
    hit: Repository.VideoHit, inQueue: Boolean, subscription: String?,
    onPlay: () -> Unit, onQueue: () -> Unit, onSubscribe: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.clickable(onClick = onPlay)) {
            Box(Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer)) {
                AsyncImage(hit.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Text(
                    formatTime(hit.durationSec * 1000),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 4.dp),
                )
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(hit.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val date = if (hit.published > 0) DateUtils.getRelativeTimeSpanString(hit.published).toString() else null
                Text(
                    listOfNotNull(hit.channel, hit.views, date).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (subscription != null && subscription != "busy" && subscription != "done") Text(
            subscription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                IconButton(onClick = onPlay) {
                    Icon(Icons.Filled.PlayArrow, stringResource(R.string.player_play))
                }
                IconButton(enabled = !inQueue, onClick = onQueue) {
                    if (inQueue) Icon(Icons.AutoMirrored.Outlined.PlaylistAddCheck, stringResource(R.string.queue_in))
                    else Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, stringResource(R.string.queue_add))
                }
            }
            Spacer(Modifier.weight(1f))
            when (subscription) {
                "busy" -> CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(24.dp))
                "done" -> Text(
                    stringResource(R.string.subscribed), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp),
                )
                else -> if (onSubscribe != null) TextButton(onClick = onSubscribe) { Text(stringResource(R.string.action_subscribe)) }
            }
        }
    }
}
