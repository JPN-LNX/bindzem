package fr.bindzem.ui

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
import androidx.compose.material.icons.outlined.Article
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
fun shareItem(context: android.content.Context, item: ItemWithFeed) =
    shareText(context, listOfNotNull(item.title, item.link).joinToString("\n"))

fun shareText(context: android.content.Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "Partager"))
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleScreen(vm: MainViewModel, itemId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    val item by produceState<ItemWithFeed?>(null, itemId, reload) { value = vm.item(itemId) }
    val dark = isSystemInDarkTheme()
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
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                actions = {
                    item?.let { it ->
                        // Recharger l'article complet depuis le site, quand le flux n'en donne qu'une partie.
                        if (it.link != null) IconButton(enabled = !loadingFull, onClick = {
                            scope.launch {
                                loadingFull = true
                                val full = vm.fullArticle(it, force = true) ?: vm.fullArticleViaBrowser(it)
                                loadingFull = false
                                if (full != null) fullContent = full
                                else android.widget.Toast.makeText(context, "Pas d'article plus complet sur le site", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }) { Icon(Icons.Outlined.Article, "Charger l'article complet") }
                        IconButton(onClick = { scope.launch { vm.toggleFavorite(it).join(); reload++ } }) {
                            Icon(if (it.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline, "Favori")
                        }
                        IconButton(onClick = { shareItem(context, it) }) { Icon(Icons.Outlined.Share, "Partager") }
                        it.link?.let { link ->
                            IconButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }) {
                                Icon(Icons.Outlined.OpenInBrowser, "Ouvrir dans le navigateur")
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        val it = item ?: return@Scaffold
        val html = articleHtml(it.copy(content = fullContent ?: it.content), dark)
        Column(Modifier.padding(padding).fillMaxSize()) {
        if (loadingFull) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = false
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                            return true
                        }
                    }
                }
            },
            update = { web -> web.loadDataWithBaseURL(it.link, html, "text/html", "utf-8", null) },
        )
        }
    }
}

private fun articleHtml(item: ItemWithFeed, dark: Boolean): String {
    val fg = if (dark) "#E2E3DD" else "#1A1C19"
    val link = if (dark) "#81C784" else "#2E7D32"
    val title = item.title.replace("<", "&lt;")
    return """
        <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
          body { color: $fg; font-family: sans-serif; font-size: 17px; line-height: 1.6; padding: 4px 16px 32px; }
          a { color: $link; }
          img, video, iframe { max-width: 100%; height: auto; }
          h1 { font-size: 24px; line-height: 1.3; }
          .meta { opacity: .7; font-size: 14px; }
        </style></head><body>
        <h1>$title</h1>
        <div class="meta">${item.feedTitle.replace("<", "&lt;")}</div>
        ${item.content ?: "<p>Pas de contenu dans le flux. Ouvre l'article dans le navigateur.</p>"}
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
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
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
                    Icon(Icons.Filled.SkipPrevious, "Morceau précédent", Modifier.size(36.dp), tint = BzRed)
                } else IconButton(onClick = { vm.player.seekBack() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Replay30, "Reculer de 30 s", Modifier.size(36.dp), tint = BzRed)
                }
                FilledIconButton(onClick = { vm.player.togglePlay() }, modifier = Modifier.size(72.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = BzRed, contentColor = androidx.compose.ui.graphics.Color.White)) {
                    Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.isPlaying) "Pause" else "Lecture", Modifier.size(40.dp))
                }
                if (state.isMusic) IconButton(onClick = { vm.player.next() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipNext, "Morceau suivant", Modifier.size(36.dp), tint = BzRed)
                } else IconButton(onClick = { vm.player.seekForward() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Forward30, "Avancer de 30 s", Modifier.size(36.dp), tint = BzRed)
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
                    Text("Afficher la vidéo")
                }
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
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
            Text("Chargement…", color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White)
        }
    }
    // Sous la vidéo : étoile à gauche, poubelle à droite.
    Box(Modifier.padding(horizontal = 8.dp)) { PlayerActions(vm, state, tint = Color.White) }
    }
}
