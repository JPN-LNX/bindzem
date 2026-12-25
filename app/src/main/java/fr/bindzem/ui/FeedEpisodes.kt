package fr.bindzem.ui

import fr.bindzem.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.data.KeywordFilters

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
    val all by remember(feedId) { vm.feedItems(feedId) }.collectAsState(initial = emptyList())
    val words by vm.repo.keywords.words.collectAsState()
    var showHidden by remember { mutableStateOf(false) }
    val visible = remember(all, words) { val hidden = KeywordFilters.matcher(words); all.filterNot { hidden(it.title) } }
    val items = if (showHidden) all else visible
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
                actions = {
                    // Ce qui est en liste de lecture y reste.
                    MarkAllReadButton(vm, all.filter { it.status != "QUEUED" && (it.status == "NEW" || !it.read) }, R.string.mark_read_feed)
                    IconButton(onClick = { options = true }) { Icon(Icons.Outlined.Settings, stringResource(R.string.feed_options)) }
                },
            )
        },
    ) { padding ->
        if (all.isEmpty()) {
            Column(Modifier.padding(padding)) {
                if (feed != null) SocialSuggestions(vm, feed)
                EmptyState(stringResource(R.string.feed_empty))
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                if (feed != null) item(key = "social") { SocialSuggestions(vm, feed) }
                if (visible.size < all.size) item(key = "hidden") {
                    TextButton(onClick = { showHidden = !showHidden }, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(stringResource(if (showHidden) R.string.keywords_hide else R.string.keywords_show, all.size - visible.size))
                    }
                }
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
