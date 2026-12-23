package fr.bindzem.ui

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.bindzem.data.Feed
import fr.bindzem.data.FeedType

/** Onglet Feeds : tous les abonnements, en grille de 3 colonnes par ordre alphabétique. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedsScreen(vm: MainViewModel, sharedUrl: String?, onSharedConsumed: () -> Unit, onOpenFeed: (Long) -> Unit) {
    val feeds by vm.feeds.collectAsState()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var prefill by remember { mutableStateOf("") }
    var options by remember { mutableStateOf<Feed?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlineQuery by remember { mutableStateOf<String?>(null) }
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
    val shown = feeds.filter {
        it.type != FeedType.SOCIAL && (filter == null || it.type == filter) &&
            (q.isEmpty() || it.title.contains(q, ignoreCase = true))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Rechercher un flux") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Effacer") }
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
                    Text("Chercher « $q » en ligne (podcasts, chaînes YouTube)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Tous") })
                FeedType.all.forEach { t ->
                    FilterChip(
                        selected = filter == t,
                        onClick = { filter = t },
                        label = { Text(FeedType.label(t)) },
                        leadingIcon = { Icon(typeIcon(t), null, Modifier.size(18.dp)) },
                    )
                }
            }
            if (shown.isEmpty()) {
                EmptyState(if (feeds.isEmpty()) "Aucun abonnement.\nAppuie sur + pour ajouter un flux, ou importe tes abonnements (OPML, NewPipe, YouTube) depuis le menu ⋮." else if (q.isNotEmpty()) "Aucun de tes abonnements ne correspond.\nUtilise « Chercher en ligne » pour trouver de nouveaux flux." else "Aucun abonnement de ce type.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shown, key = { it.id }) { feed ->
                        FeedTile(feed, Modifier.combinedClickable(onClick = { onOpenFeed(feed.id) }, onLongClick = { options = feed }))
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { prefill = ""; showAdd = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Add, "Ajouter un flux") }
    }

    if (showAdd) AddFeedDialog(vm, prefill) { showAdd = false }
    onlineQuery?.let { OnlineSearchDialog(vm, it) { onlineQuery = null } }
    options?.let { f ->
        // On relit le flux à jour (le type peut avoir changé).
        val current = feeds.firstOrNull { it.id == f.id } ?: f
        FeedOptionsDialog(vm, current) { options = null }
    }
}

@Composable
fun FeedTile(feed: Feed, modifier: Modifier) {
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
                Icon(typeIcon(t), FeedType.label(t), Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            feed.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
fun AddFeedDialog(vm: MainViewModel, prefill: String, onClose: () -> Unit) {
    var url by remember { mutableStateOf(prefill) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Ajouter un flux") },
        text = {
            Column {
                Text(
                    "Adresse d'un flux RSS, d'un site, d'un podcast ou d'une chaîne YouTube.",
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
            }) { Text("S'abonner") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Annuler") } },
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
        title = { Text("Flux en erreur") },
        text = {
            if (errors.isEmpty()) Text("Plus aucun flux en erreur.")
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
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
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
        title = { Text("Modifier l'adresse") },
        text = {
            Column {
                Text("Nouvelle adresse du flux, ou du site : l'appli y cherchera le flux.", style = MaterialTheme.typography.bodySmall)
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
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Annuler") } },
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
    val error = vm.feedErrors.firstOrNull { it.feed.id == feed.id }
    if (confirmDelete) {
        ConfirmDelete(
            "Désabonnement de « ${feed.title} » : l'abonnement et tous ses éléments seront retirés de l'appli.",
            onYes = { vm.deleteFeed(feed); onClose() },
            onDismiss = { confirmDelete = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(feed.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text("Type", style = MaterialTheme.typography.titleSmall)
                FeedType.all.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = feed.type == t, onClick = { vm.setFeedType(feed, t) }).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = feed.type == t, onClick = null)
                        Icon(typeIcon(t), null, Modifier.padding(horizontal = 8.dp).size(20.dp))
                        Text(FeedType.label(t))
                    }
                }
                if (feed.type == FeedType.VIDEO) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Audio seul")
                            Text(
                                "Lire comme un podcast, dans la liste Audio",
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
                            Text("Article complet")
                            Text(
                                "Toujours charger l'article depuis le site, même si le flux en donne un long extrait",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = feed.fullText, onCheckedChange = { vm.setFullText(feed, it) })
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                error?.let { Text("Erreur : ${it.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Text(feed.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { editUrl = true }, contentPadding = PaddingValues(0.dp)) { Text("Modifier l'adresse") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
        dismissButton = { TextButton(onClick = { confirmDelete = true }) { Text("Se désabonner", color = MaterialTheme.colorScheme.error) } },
    )
}

/** Résultats de la recherche en ligne : podcasts (annuaire Apple) et chaînes YouTube, avec abonnement en un appui. */
@Composable
fun OnlineSearchDialog(vm: MainViewModel, query: String, onClose: () -> Unit) {
    var result by remember { mutableStateOf<Repository.SearchResult?>(null) }
    val state = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() } // url -> busy / done / message d'erreur
    LaunchedEffect(query) { result = vm.searchFeeds(query) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("« $query »", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            val list = result?.hits
            val failed = result?.failed.orEmpty()
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() && failed.size == 2 -> Text("La recherche n'a pas abouti. Vérifie ta connexion Internet, puis réessaie.")
                list.isEmpty() && failed.isNotEmpty() -> Text("Aucun résultat, mais la recherche de ${failed.first()} n'a pas répondu. Réessaie plus tard.")
                list.isEmpty() -> Text("Aucun résultat. Pour un site ou un blog, colle son adresse avec le bouton +.")
                else -> LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    if (failed.isNotEmpty()) item {
                        Text(
                            "La recherche de ${failed.first()} n'a pas répondu.",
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
                                val sub = if (st != null && st != "busy" && st != "done") st else if (hit.subscribed) "Déjà abonné · ${hit.subtitle}" else hit.subtitle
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
                                "done" -> Icon(Icons.Filled.CheckCircle, "Abonné", tint = MaterialTheme.colorScheme.primary)
                                else -> IconButton(onClick = {
                                    state[hit.url] = "busy"
                                    vm.addFeed(hit.url) { err -> state[hit.url] = err ?: "done" }
                                }) { Icon(Icons.Filled.AddCircle, "S'abonner", tint = MaterialTheme.colorScheme.primary) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
}
