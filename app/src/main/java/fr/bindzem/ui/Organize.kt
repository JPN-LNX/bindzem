package fr.bindzem.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.bindzem.R
import fr.bindzem.data.Feed
import fr.bindzem.data.FeedType
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.data.SocialAccount
import kotlinx.coroutines.launch

// ---------- Dossiers ----------

/** Noms des dossiers, par ordre alphabétique. */
fun foldersOf(feeds: List<Feed>): List<String> = feeds.mapNotNull { it.folder }.distinct().sortedBy { it.lowercase() }

/** Rangée de dossiers : « Tous », puis chaque dossier. [end] : boutons à la suite. */
@Composable
fun FolderChips(folders: List<String>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (folders.isNotEmpty()) FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(stringResource(R.string.filter_all)) })
        folders.forEach { f ->
            FilterChip(
                selected = selected == f,
                onClick = { onSelect(if (selected == f) null else f) },
                label = { Text(f, maxLines = 1) },
                leadingIcon = { Icon(Icons.Outlined.Folder, null, Modifier.size(18.dp)) },
            )
        }
        end()
    }
}

@Composable
fun NewFolderChip(onClick: () -> Unit) = AssistChip(
    onClick = onClick,
    label = { Text(stringResource(R.string.folder_new), maxLines = 1) },
    leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(18.dp)) },
)

/** Crée un dossier ([folder] null) ou modifie son nom et son contenu, en cochant les abonnements. */
@Composable
fun FolderDialog(vm: MainViewModel, folder: String?, preselected: Set<Long> = emptySet(), onSaved: (String?) -> Unit = {}, onClose: () -> Unit) {
    val feeds by vm.feeds.collectAsState()
    val all = feeds.filter { it.type != FeedType.SOCIAL }
    var name by remember { mutableStateOf(folder ?: "") }
    var checked by remember { mutableStateOf(preselected + feeds.filter { folder != null && it.folder == folder }.map { it.id }) }
    // Les abonnements du dossier d'abord ; l'ordre ne bouge pas quand on coche.
    val first = remember { checked }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && folder != null) {
        ConfirmDelete(
            stringResource(R.string.folder_delete_confirm, folder),
            onYes = { vm.deleteFolder(folder); onSaved(null); onClose() },
            onDismiss = { confirmDelete = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (folder == null) R.string.folder_new else R.string.folder_edit)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.folder_name)) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.size(8.dp))
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(all.sortedBy { it.id !in first }, key = { it.id }) { f ->
                        val on = f.id in checked
                        Row(
                            Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { checked = if (it) checked + f.id else checked - f.id }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(f.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                // Un abonnement n'a qu'un dossier : le cocher ici le fait changer de place.
                                f.folder?.takeIf { it != folder }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && checked.isNotEmpty(), onClick = {
                vm.saveFolder(folder, name.trim(), checked.toList())
                onSaved(name.trim())
                onClose()
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (folder != null) TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** Choix du dossier, dans les options d'un abonnement. */
@Composable
fun FolderPicker(vm: MainViewModel, feed: Feed, onNew: () -> Unit) {
    val feeds by vm.feeds.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Folder, null, Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.folder))
                Text(feed.folder ?: stringResource(R.string.folder_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.folder_none)) }, onClick = { open = false; vm.setFolder(feed, null) })
            foldersOf(feeds).forEach { f -> DropdownMenuItem(text = { Text(f) }, onClick = { open = false; vm.setFolder(feed, f) }) }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.folder_new)) }, leadingIcon = { Icon(Icons.Filled.Add, null) }, onClick = { open = false; onNew() })
        }
    }
}

// ---------- Abonnements endormis ----------

private const val SLEEP_MS = 182L * DateUtils.DAY_IN_MILLIS

/**
 * Abonnements sans publication depuis six mois, du plus ancien au plus récent. [last] : date de la dernière publication.
 * On compte à partir de la dernière actualisation de l'appli : après une longue absence, tout ne paraît pas endormi.
 */
fun sleepingFeeds(feeds: List<Feed>, last: Map<Long, Long>): List<Feed> {
    val checked = feeds.maxOfOrNull { it.lastRefresh } ?: return emptyList()
    return feeds.filter { it.type != FeedType.SOCIAL && checked - (last[it.id] ?: 0) > SLEEP_MS }.sortedBy { last[it.id] ?: 0 }
}

// ---------- Tout marquer comme lu ----------

/** Bouton « tout marquer comme lu », avec confirmation. [detail] reçoit le nombre d'éléments. */
@Composable
fun MarkAllReadButton(vm: MainViewModel, items: List<ItemWithFeed>, detail: Int) {
    var confirm by remember { mutableStateOf(false) }
    IconButton(enabled = items.isNotEmpty(), onClick = { confirm = true }) { Icon(Icons.Outlined.DoneAll, stringResource(R.string.mark_all_read)) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.mark_all_read_question)) },
        text = { Text(stringResource(detail, items.size)) },
        confirmButton = { TextButton(onClick = { confirm = false; vm.markAllRead(items) }) { Text(stringResource(R.string.yes)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.no)) } },
    )
}

// ---------- Mots masqués ----------

@Composable
fun KeywordsDialog(vm: MainViewModel, onClose: () -> Unit) {
    val words by vm.repo.keywords.words.collectAsState()
    val counts by vm.hiddenCounts.collectAsState()
    var input by remember { mutableStateOf("") }
    val add = { vm.repo.keywords.add(input); input = "" }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.keywords)) },
        text = {
            Column {
                Text(stringResource(R.string.keywords_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.keywords_add)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    trailingIcon = { IconButton(enabled = input.isNotBlank(), onClick = add) { Icon(Icons.Filled.Add, stringResource(R.string.action_add)) } },
                )
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(words, key = { it }) { w ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(w)
                                counts[w]?.let {
                                    Text(stringResource(R.string.keywords_count, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { vm.repo.keywords.remove(w) }) { Icon(Icons.Filled.Clear, stringResource(R.string.action_remove)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (input.isNotBlank()) add(); onClose() }) { Text(stringResource(R.string.action_close)) } },
    )
}

// ---------- Comptes sociaux suggérés ----------

/** Dans la page d'un abonnement : comptes Bluesky et Mastodon indiqués par son site, à suivre en un appui. */
@Composable
fun SocialSuggestions(vm: MainViewModel, feed: Feed) {
    var accounts by remember(feed.id) { mutableStateOf<List<SocialAccount>>(emptyList()) }
    LaunchedEffect(feed.id) { accounts = vm.repo.socialAccounts(feed) }
    if (accounts.isEmpty()) return
    SocialSuggestionsCard(accounts, follow = { vm.addSocial(it.handle) }, onHide = { vm.repo.hideSocialAccounts(feed); accounts = emptyList() })
}

/** [follow] renvoie un message d'erreur, ou null si le compte est suivi. */
@Composable
fun SocialSuggestionsCard(accounts: List<SocialAccount>, follow: suspend (SocialAccount) -> String?, onHide: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Compte -> busy / done / message d'erreur.
    var states by remember { mutableStateOf(mapOf<String, String>()) }
    Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.social_suggested), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onHide) { Icon(Icons.Filled.Clear, stringResource(R.string.action_remove)) }
            }
            accounts.forEach { a ->
                val state = states[a.handle]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1f).clickable {
                            val url = if (a.network == fr.bindzem.data.SocialLinks.BLUESKY) "https://bsky.app/profile/${a.handle}"
                            else a.handle.drop(1).split("@").let { (name, host) -> "https://$host/@$name" }
                            openLink(context, android.net.Uri.parse(url))
                        }.padding(vertical = 4.dp),
                    ) {
                        Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${a.network} · ${a.handle}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (state != null && state != "busy" && state != "done") Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    when (state) {
                        "busy" -> CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).size(24.dp))
                        "done" -> Text(stringResource(R.string.social_followed), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge)
                        else -> TextButton(onClick = {
                            states = states + (a.handle to "busy")
                            scope.launch { val error = follow(a); states = states + (a.handle to (error ?: "done")) }
                        }) { Text(stringResource(R.string.social_follow_action)) }
                    }
                }
            }
        }
    }
}
