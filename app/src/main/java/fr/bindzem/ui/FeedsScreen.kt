package fr.bindzem.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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

    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null) {
            prefill = sharedUrl
            showAdd = true
            onSharedConsumed()
        }
    }

    val shown = feeds.filter { filter == null || it.type == filter }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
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
                EmptyState(if (feeds.isEmpty()) "Aucun abonnement.\nAppuie sur + pour ajouter un flux, ou importe tes abonnements (OPML, NewPipe, YouTube) depuis le menu ⋮." else "Aucun abonnement de ce type.")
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

@Composable
fun FeedOptionsDialog(vm: MainViewModel, feed: Feed, onClose: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Se désabonner ?") },
            text = { Text("« ${feed.title} » et tous ses éléments seront retirés de l'appli.") },
            confirmButton = { TextButton(onClick = { vm.deleteFeed(feed); onClose() }) { Text("Se désabonner") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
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
                Text(feed.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
        dismissButton = { TextButton(onClick = { confirmDelete = true }) { Text("Se désabonner", color = MaterialTheme.colorScheme.error) } },
    )
}
