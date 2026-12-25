package fr.bindzem.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import fr.bindzem.R
import fr.bindzem.data.ItemWithFeed

/**
 * Recherche dans tous les épisodes et articles déjà reçus : titre, nom de l'abonnement et texte.
 * Un toucher affiche la présentation ; glisser vers la gauche = liste de lecture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(vm: MainViewModel, snackbar: SnackbarHostState, bottomBar: @Composable () -> Unit, onBack: () -> Unit, onOpen: (ItemWithFeed, List<ItemWithFeed>) -> Unit) {
    val query by vm.itemQuery.collectAsState()
    val results by vm.itemResults.collectAsState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Clavier ouvert à l'arrivée, mais pas au retour d'un article.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    var info by remember { mutableStateOf<ItemWithFeed?>(null) }
    info?.let { EpisodeInfoSheet(vm, it, onPlay = { onOpen(it, listOf(it)) }) { info = null } }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = bottomBar,
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                title = {
                    TextField(
                        value = query, onValueChange = { vm.itemQuery.value = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.item_search), maxLines = 1) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { vm.itemQuery.value = ""; focus.requestFocus() }) { Icon(Icons.Filled.Clear, stringResource(R.string.action_clear)) }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            HorizontalDivider()
            val list = results
            when {
                list == null -> EmptyState(stringResource(R.string.item_search_hint))
                list.isEmpty() -> EmptyState(stringResource(R.string.item_search_empty))
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { "${it.id}-${it.status}" }) { item ->
                        SwipeRow(onRight = null, onLeft = if (item.status == "QUEUED") null else ({ vm.queue(item) })) {
                            ItemRow(item, onClick = { info = item }, onStar = { vm.toggleFavorite(item) }, fullTitles = true)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
