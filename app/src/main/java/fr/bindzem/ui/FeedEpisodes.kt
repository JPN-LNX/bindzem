package fr.bindzem.ui

import fr.bindzem.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import fr.bindzem.data.ItemWithFeed

/**
 * Tous les épisodes d'un abonnement, du plus récent au plus ancien.
 * Glisser vers la gauche = liste de lecture. Roue dentée = options de l'abonnement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedEpisodesScreen(
    vm: MainViewModel, feedId: Long, snackbar: SnackbarHostState,
    onBack: () -> Unit, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit,
) {
    val feeds by vm.feeds.collectAsState()
    val feed = feeds.firstOrNull { it.id == feedId }
    val items by remember(feedId) { vm.feedItems(feedId) }.collectAsState(initial = emptyList())
    var options by remember { mutableStateOf(false) }
    // Un toucher affiche la présentation de l'épisode (avec Lire / Ajouter à la playlist), sans lancer la lecture.
    var info by remember { mutableStateOf<ItemWithFeed?>(null) }
    info?.let { EpisodeInfoSheet(vm, it, onPlay = { onOpen(it, items) }) { info = null } }

    Scaffold(
        // Confirmation « Ajouté à la liste … » après un glissement.
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(feed?.title ?: "", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = { IconButton(onClick = { options = true }) { Icon(Icons.Outlined.Settings, stringResource(R.string.feed_options)) } },
            )
        },
    ) { padding ->
        if (items.isEmpty()) {
            EmptyState(stringResource(R.string.feed_empty))
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(items, key = { "${it.id}-${it.status}" }) { item ->
                    SwipeRow(onRight = null, onLeft = if (item.status == "QUEUED") null else ({ vm.queue(item) })) {
                        EpisodeWithMenu(vm, item) { openMenu ->
                            ItemRow(item, onClick = { info = item }, onStar = { vm.toggleFavorite(item) }, fullTitles = true, onLongClick = openMenu)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (options && feed != null) FeedOptionsDialog(vm, feed) { options = false }
    // Désabonné depuis les options : on revient à la liste des abonnements.
    LaunchedEffect(feed == null, feeds.isNotEmpty()) { if (feed == null && feeds.isNotEmpty()) onBack() }
}
