package fr.bindzem.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.bindzem.data.Feed
import fr.bindzem.data.FeedParser
import fr.bindzem.data.FeedType
import kotlinx.coroutines.launch

/**
 * Mode Social : les comptes Mastodon et Bluesky suivis, et le fil de leurs publications.
 * Les autres réseaux (X, Instagram, TikTok, Facebook) ferment leurs accès : ils ne sont pas pris en charge.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SocialScreen(vm: MainViewModel) {
    val feeds by vm.feeds.collectAsState()
    val accounts = feeds.filter { it.type == FeedType.SOCIAL }
    val posts by vm.socialItems.collectAsState()
    val context = LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Feed?>(null) }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Card(
                        Modifier.fillMaxWidth().padding(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Info, null)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Seuls les réseaux Mastodon et Bluesky sont pris en charge.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                if (accounts.isNotEmpty()) item {
                    // Comptes suivis ; appui long pour supprimer.
                    LazyRow(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    ) {
                        items(accounts, key = { it.id }) { a ->
                            Column(
                                Modifier.widthIn(max = 72.dp).combinedClickable(
                                    onClick = { (a.siteUrl ?: a.url.removeSuffix(".rss").removeSuffix("/rss")).let { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } },
                                    onLongClick = { toDelete = a },
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AsyncImage(
                                    model = a.imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                                Text(a.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    HorizontalDivider()
                }
                if (accounts.isEmpty()) item {
                    // Texte simple : une liste dans une liste ferait planter l'appli.
                    Text(
                        "Aucun compte suivi.\nAppuie sur + pour ajouter un compte Mastodon (@nom@instance) ou Bluesky (nom.bsky.social).",
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
                items(posts, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = {
                            p.link?.let { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                        }).padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        AsyncImage(
                            model = p.feedImage, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p.feedTitle, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Text(
                                    " · " + DateUtils.getRelativeTimeSpanString(p.pubDate),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                p.content?.let { FeedParser.plainText(it) }?.takeIf { it.isNotBlank() } ?: p.title,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            p.imageUrl?.let {
                                AsyncImage(
                                    model = it, contentDescription = null, contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)),
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        FloatingActionButton(onClick = { showAdd = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Filled.Add, "Ajouter un compte")
        }
    }

    if (showAdd) AddSocialDialog(vm) { showAdd = false }
    toDelete?.let { a ->
        ConfirmDelete(
            "Tu ne suivras plus « ${a.title} », et ses publications seront retirées de l'appli.",
            onYes = { vm.deleteFeed(a) },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun AddSocialDialog(vm: MainViewModel, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Suivre un compte") },
        text = {
            Column {
                Text("Mastodon : @nom@instance\nBluesky : nom.bsky.social", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(value = text, onValueChange = { text = it; error = null }, singleLine = true, enabled = !busy, isError = error != null)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (busy) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(24.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    error = vm.addSocial(text)
                    busy = false
                    if (error == null) onClose()
                }
            }) { Text("Ajouter") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Annuler") } },
    )
}
