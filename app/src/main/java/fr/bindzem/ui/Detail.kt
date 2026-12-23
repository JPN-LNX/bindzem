package fr.bindzem.ui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import fr.bindzem.i18n.str
import fr.bindzem.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import fr.bindzem.data.ItemWithFeed
import fr.bindzem.playback.PlaybackState
import kotlinx.coroutines.launch

/** Partage un élément : le menu de partage d'Android, où Signal apparaît parmi les choix. */
/**
 * Partage : titre, nom du flux et lien. Beaucoup de podcasts n'ont pas de page par épisode :
 * on donne alors le lien YouTube ou le lien direct du fichier audio / vidéo, qui s'ouvre partout.
 */
fun shareItem(context: android.content.Context, item: ItemWithFeed) {
    val url = item.link?.takeIf { it.startsWith("http") }
        ?: item.youtubeId?.let { "https://www.youtube.com/watch?v=$it" }
        ?: item.mediaUrl?.takeIf { it.startsWith("http") }
    shareText(context, listOfNotNull("${item.title} (${item.feedTitle})", url).joinToString("\n"), item.title)
}

fun shareText(context: android.content.Context, text: String, subject: String? = null) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
    }
    context.startActivity(Intent.createChooser(send, context.str(R.string.action_share)))
}

/** Ouvre un lien dans le navigateur (ou l'appli adaptée). Un lien incomplet ou inconnu affiche un message au lieu de planter. */
fun openLink(context: android.content.Context, uri: Uri) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: Exception) {
        android.widget.Toast.makeText(context, context.str(R.string.link_failed), android.widget.Toast.LENGTH_SHORT).show()
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ArticleScreen(vm: MainViewModel, itemId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    val item by produceState<ItemWithFeed?>(null, itemId, reload) { value = vm.item(itemId) }
    val dark = isSystemInDarkTheme()
    // Mode lecture : taille du texte, police et fond, gardés d'un article à l'autre.
    val readerPrefs = remember { context.getSharedPreferences("reader", android.content.Context.MODE_PRIVATE) }
    var textSize by remember { mutableStateOf(readerPrefs.getInt("size", 17)) }
    var serif by remember { mutableStateOf(readerPrefs.getBoolean("serif", false)) }
    var readerTheme by remember { mutableStateOf(readerPrefs.getString("theme", "auto") ?: "auto") }
    var showReader by remember { mutableStateOf(false) }
    // Si le flux ne donne qu'un résumé, on va chercher l'article complet sur le site.
    var loadingFull by remember(itemId) { mutableStateOf(false) }
    var fullContent by remember(itemId) { mutableStateOf<String?>(null) }
    LaunchedEffect(item?.id) {
        val current = item ?: return@LaunchedEffect
        loadingFull = true
        fullContent = vm.fullArticle(current)
        // Flux réglé sur « Article complet » mais site qui refuse le téléchargement direct : on passe par le navigateur.
        if (fullContent == null && current.fullText && !current.content.orEmpty().contains("readability-page")) {
            fullContent = vm.fullArticleViaBrowser(current)
        }
        loadingFull = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item?.feedTitle ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    item?.let { it ->
                        // Recharger l'article complet depuis le site, quand le flux n'en donne qu'une partie.
                        if (it.link != null) IconButton(enabled = !loadingFull, onClick = {
                            scope.launch {
                                loadingFull = true
                                val full = vm.fullArticle(it, force = true) ?: vm.fullArticleViaBrowser(it)
                                loadingFull = false
                                if (full != null) fullContent = full
                                else android.widget.Toast.makeText(context, context.str(R.string.article_no_more), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }) { Icon(Icons.AutoMirrored.Outlined.Article, stringResource(R.string.article_load_full)) }
                        IconButton(onClick = { showReader = true }) { Icon(Icons.Outlined.FormatSize, stringResource(R.string.reader_settings)) }
                        IconButton(onClick = { scope.launch { vm.toggleFavorite(it).join(); reload++ } }) {
                            Icon(if (it.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline, stringResource(R.string.favorite))
                        }
                        IconButton(onClick = { shareItem(context, it) }) { Icon(Icons.Outlined.Share, stringResource(R.string.action_share)) }
                        it.link?.let { link ->
                            IconButton(onClick = { openLink(context, Uri.parse(link)) }) {
                                Icon(Icons.Outlined.OpenInBrowser, stringResource(R.string.open_in_browser))
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        val it = item ?: return@Scaffold
        val colors = readerColors(readerTheme, dark)
        val html = articleHtml(context, it.copy(content = fullContent ?: it.content), colors, textSize, serif)
        Column(Modifier.padding(padding).fillMaxSize()) {
        if (loadingFull) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = false
                    setBackgroundColor(android.graphics.Color.parseColor(colors.bg))
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                            openLink(ctx, request.url)
                            return true
                        }
                    }
                }
            },
            update = { web ->
                web.setBackgroundColor(android.graphics.Color.parseColor(colors.bg))
                web.loadDataWithBaseURL(it.link, html, "text/html", "utf-8", null)
            },
        )
        }
    }
    if (showReader) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showReader = false },
            title = { Text(stringResource(R.string.reader_settings)) },
            text = {
                Column {
                    Text(stringResource(R.string.reader_size, textSize), style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = textSize.toFloat(),
                        onValueChange = { v -> textSize = v.toInt(); readerPrefs.edit().putInt("size", textSize).apply() },
                        valueRange = 13f..28f,
                        steps = 14,
                    )
                    Text(stringResource(R.string.reader_font), style = MaterialTheme.typography.titleSmall)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        listOf(false to stringResource(R.string.reader_sans), true to stringResource(R.string.reader_serif)).forEach { (value, label) ->
                            androidx.compose.material3.FilterChip(
                                selected = serif == value,
                                onClick = { serif = value; readerPrefs.edit().putBoolean("serif", value).apply() },
                                label = { Text(label) },
                            )
                        }
                    }
                    Text(stringResource(R.string.reader_background), style = MaterialTheme.typography.titleSmall)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                        listOf("auto" to stringResource(R.string.reader_auto), "light" to stringResource(R.string.reader_light), "sepia" to stringResource(R.string.reader_sepia), "dark" to stringResource(R.string.reader_dark)).forEach { (value, label) ->
                            androidx.compose.material3.FilterChip(
                                selected = readerTheme == value,
                                onClick = { readerTheme = value; readerPrefs.edit().putString("theme", value).apply() },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { showReader = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
}

private class ReaderColors(val bg: String, val fg: String, val link: String)

private fun readerColors(theme: String, systemDark: Boolean): ReaderColors = when (if (theme == "auto") (if (systemDark) "dark" else "light") else theme) {
    "sepia" -> ReaderColors("#F4ECD8", "#3B2F1E", "#8B4513")
    "dark" -> ReaderColors("#121411", "#E2E3DD", "#81C784")
    else -> ReaderColors("#FBFDF8", "#1A1C19", "#2E7D32")
}

/** Durée de lecture estimée, à 230 mots par minute. */
private fun readingMinutes(html: String?): Int {
    val words = fr.bindzem.data.FeedParser.plainText(html ?: "").split(Regex("\\s+")).count { it.isNotBlank() }
    return maxOf(1, (words + 229) / 230)
}

private fun articleHtml(context: android.content.Context, item: ItemWithFeed, colors: ReaderColors, textSize: Int, serif: Boolean): String {
    val fg = colors.fg
    val link = colors.link
    val font = if (serif) "Georgia, 'Noto Serif', serif" else "sans-serif"
    val title = item.title.replace("<", "&lt;")
    return """
        <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
          body { background: ${colors.bg}; color: $fg; font-family: $font; font-size: ${textSize}px; line-height: 1.6; padding: 4px 16px 32px; }
          a { color: $link; }
          img, video, iframe { max-width: 100%; height: auto; }
          h1 { font-size: 1.4em; line-height: 1.3; }
          .meta { opacity: .7; font-size: 14px; }
        </style></head><body>
        <h1 dir="auto">$title</h1>
        <div class="meta" dir="auto"><bdi>${item.feedTitle.replace("<", "&lt;")}</bdi> · <bdi>${context.str(R.string.reading_time, readingMinutes(item.content))}</bdi></div>
        <div dir="auto">${item.content ?: "<p>${context.str(R.string.article_empty)}</p>"}</div>
        </body></html>
    """.trimIndent()
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(vm: MainViewModel, state: PlaybackState, onBack: () -> Unit, onShowVideo: () -> Unit) {
    LaunchedEffect(state.active) { if (!state.active) onBack() }
    var dragging by remember { mutableStateOf<Float?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AsyncImage(
                model = state.artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth(0.85f).aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Spacer(Modifier.height(24.dp))
            Text(state.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(state.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            // Barre de lecture et commandes de gauche à droite dans toutes les langues, comme sur les lecteurs habituels.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val dur = state.durationMs.coerceAtLeast(1)
            Slider(
                value = dragging ?: (state.positionMs.toFloat() / dur),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { vm.player.seekTo((it * dur).toLong()) }
                    dragging = null
                },
                colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = BzRed, activeTrackColor = BzRed),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(state.positionMs), style = MaterialTheme.typography.labelMedium)
                Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                // Musique : morceau précédent / suivant ; flux : reculer / avancer de 30 s.
                if (state.isMusic) IconButton(onClick = { vm.player.previous() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipPrevious, stringResource(R.string.player_previous), Modifier.size(36.dp), tint = BzRed)
                } else IconButton(onClick = { vm.player.seekBack() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Replay30, stringResource(R.string.player_back_30), Modifier.size(36.dp), tint = BzRed)
                }
                FilledIconButton(onClick = { vm.player.togglePlay() }, modifier = Modifier.size(72.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = BzRed, contentColor = androidx.compose.ui.graphics.Color.White)) {
                    PlayPauseIcon(state, 40.dp)
                }
                if (state.isMusic) IconButton(onClick = { vm.player.next() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipNext, stringResource(R.string.player_next), Modifier.size(36.dp), tint = BzRed)
                } else IconButton(onClick = { vm.player.seekForward() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Forward30, stringResource(R.string.player_forward_30), Modifier.size(36.dp), tint = BzRed)
                }
            }
            }
            // Étoile en bas à gauche, poubelle en bas à droite.
            Spacer(Modifier.height(24.dp))
            PlayerActions(vm, state)
            if (state.canShowVideo) {
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onShowVideo) {
                    Icon(Icons.Outlined.SmartDisplay, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.player_show_video))
                }
            }
        }
    }
}

/** Lecture ou pause ; pendant le chargement, un cercle tourne autour de « pause ». */
@Composable
fun PlayPauseIcon(state: PlaybackState, size: androidx.compose.ui.unit.Dp) {
    val pause = state.isPlaying || state.isLoading
    Box(contentAlignment = Alignment.Center) {
        if (state.isLoading) androidx.compose.material3.CircularProgressIndicator(
            Modifier.size(size * 1.4f), color = androidx.compose.material3.LocalContentColor.current, strokeWidth = 2.dp,
        )
        Icon(
            if (pause) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            stringResource(if (state.isLoading) R.string.loading else if (pause) R.string.player_pause else R.string.player_play),
            Modifier.size(size),
        )
    }
}

fun formatTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, sec) else "%d:%02d".format(java.util.Locale.ROOT, m, sec)
}

@OptIn(UnstableApi::class)
@Composable
fun VideoScreen(vm: MainViewModel, onBack: () -> Unit) {
    // Lire l'état force la mise à jour dès que le lecteur est connecté.
    val state by vm.player.state.collectAsState()
    val player = vm.player.player
    var view by remember { mutableStateOf<PlayerView?>(null) }
    DisposableEffect(Unit) { onDispose { view?.player = null } }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
    Box(Modifier.fillMaxWidth().weight(1f)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    view = this
                }
            },
            update = { v -> if (v.player !== player) v.player = player },
        )
        if (state.itemId == null) {
            Text(stringResource(R.string.loading), color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
        }
    }
    // Sous la vidéo : étoile à gauche, poubelle à droite.
    Box(Modifier.padding(horizontal = 8.dp)) { PlayerActions(vm, state, tint = Color.White) }
    }
}
