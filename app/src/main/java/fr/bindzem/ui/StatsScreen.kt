package fr.bindzem.ui

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.bindzem.R
import java.util.Locale

/** « 3 h 25 min » dans la langue de l'appli ; moins d'une minute compte pour une minute. */
fun formatDuration(ms: Long, lang: String): String {
    val minutes = (ms / 60_000).coerceAtLeast(if (ms > 0) 1 else 0)
    val parts = listOfNotNull(
        Measure(minutes / 60, MeasureUnit.HOUR).takeIf { minutes >= 60 },
        Measure(minutes % 60, MeasureUnit.MINUTE).takeIf { minutes < 60 || minutes % 60 > 0 },
    )
    return MeasureFormat.getInstance(Locale.forLanguageTag(lang), MeasureFormat.FormatWidth.SHORT).formatMeasures(*parts.toTypedArray())
}

/** Temps d'écoute par podcast ou chaîne, sur une période. Tout reste sur le téléphone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(vm: MainViewModel, bottomBar: @Composable () -> Unit, onBack: () -> Unit) {
    // Nombre de jours, aujourd'hui compris ; 0 = depuis le début.
    var days by rememberSaveable { mutableStateOf(7) }
    val rows by remember(days) { vm.listening(days) }.collectAsState(initial = null)
    val feeds by vm.feeds.collectAsState()
    val lang = stringResource(R.string.lang_code)
    var confirm by remember { mutableStateOf(false) }
    Scaffold(
        bottomBar = bottomBar,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = { IconButton(onClick = { confirm = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.action_clear)) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7 to R.string.stats_7_days, 30 to R.string.stats_30_days, 0 to R.string.stats_always).forEach { (n, label) ->
                    FilterChip(selected = days == n, onClick = { days = n }, label = { Text(stringResource(label)) })
                }
            }
            val list = rows ?: return@Column
            if (list.isEmpty()) {
                EmptyState(stringResource(R.string.stats_empty))
                return@Column
            }
            val max = list.first().total.coerceAtLeast(1)
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                item {
                    Text(stringResource(R.string.stats_total), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
                    Text(formatDuration(list.sumOf { it.total }, lang), style = MaterialTheme.typography.displaySmall)
                    Spacer(Modifier.height(8.dp))
                }
                items(list, key = { it.feedId }) { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = feeds.firstOrNull { it.id == r.feedId }?.imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(r.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(formatDuration(r.total, lang), style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(Modifier.height(6.dp))
                            // Longueur proportionnelle au plus écouté ; une très petite durée reste visible.
                            Box(
                                Modifier.fillMaxWidth((r.total.toFloat() / max).coerceIn(0.01f, 1f)).height(8.dp)
                                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
                item {
                    Text(
                        stringResource(R.string.stats_private), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
    }
    if (confirm) ConfirmDelete(stringResource(R.string.stats_clear_confirm), onYes = { vm.clearListening() }, onDismiss = { confirm = false })
}
