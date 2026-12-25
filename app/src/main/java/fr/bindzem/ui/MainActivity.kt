package fr.bindzem.ui

import androidx.annotation.StringRes
import fr.bindzem.i18n.Lang
import fr.bindzem.i18n.str
import fr.bindzem.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import fr.bindzem.data.FeedType
import fr.bindzem.playback.PlaybackState

/** Les 5 onglets de la barre du bas. */
enum class Tab(@StringRes val label: Int, val icon: ImageVector) {
    HOME(R.string.tab_home, Icons.Outlined.Home),
    NEWS(R.string.type_news, Icons.Outlined.Newspaper),
    AUDIO(R.string.type_audio, Icons.Outlined.Headphones),
    VIDEO(R.string.type_video, Icons.Outlined.SmartDisplay),
    FEEDS(R.string.tab_feeds, Icons.Outlined.RssFeed),
}

/** Écran affiché par-dessus les onglets. */
sealed class Overlay {
    data class Article(val itemId: Long) : Overlay()
    data object Player : Overlay()
    data object Video : Overlay()
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val sharedUrl = mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        Lang.init(newBase)
        Lang.overrideConfig(newBase)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm.player.attach()
        handleIntent(intent)
        setContent {
            BzTheme {
                var asked by remember { mutableStateOf(Lang.asked(this)) }
                if (asked) App(vm, sharedUrl.value) { sharedUrl.value = null }
                else LanguageScreen { Lang.setAsked(this); asked = true }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** « Partager » une adresse vers BindZem ouvre la fenêtre d'abonnement. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            Regex("https?://\\S+").find(text)?.let { sharedUrl.value = it.value }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: MainViewModel, sharedUrl: String?, onSharedConsumed: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var openFeed by rememberSaveable { mutableStateOf<Long?>(null) }
    // Mode Musique : sélecteur « Flux | Musique » en haut, sa propre barre du bas.
    var musicMode by rememberSaveable { mutableStateOf(false) }
    // Mode Social : comptes Mastodon et Bluesky.
    var socialMode by rememberSaveable { mutableStateOf(false) }
    var musicTab by rememberSaveable { mutableStateOf(MusicTab.TRACKS) }
    var musicDetail by remember { mutableStateOf<MusicDetail?>(null) }
    var showMusicFolders by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showKeywords by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val playback by vm.player.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val musicPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.scanMusic()
    }
    LaunchedEffect(musicMode) {
        if (musicMode) {
            if (vm.music.hasPermission()) vm.scanMusic() else musicPermission.launch(vm.music.permission)
        }
    }
    LaunchedEffect(playback.active) {
        // Android 13+ : la notification de lecture (commandes sur l'écran verrouillé) demande une autorisation.
        if (playback.active && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.importSubscriptions(it) }
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            fr.bindzem.data.Downloads.setFolder(context, uri)
            vm.message(context.str(R.string.downloads_folder_set, fr.bindzem.data.Downloads.folderName(context)))
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri: Uri? ->
        uri?.let { vm.exportOpml(it) }
    }

    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            val r = snackbar.showSnackbar(msg.text, msg.actionLabel, duration = if (msg.long) SnackbarDuration.Long else SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) msg.action?.invoke()
        }
    }

    if (vm.showFeedErrors) FeedErrorsDialog(vm) { vm.showFeedErrors = false }

    BackHandler(enabled = overlay != null || openFeed != null || searching || showStats || musicDetail != null || musicMode || socialMode || tab != Tab.HOME) {
        when {
            overlay != null -> overlay = null
            openFeed != null -> openFeed = null
            searching -> searching = false
            showStats -> showStats = false
            musicDetail != null -> musicDetail = null
            musicMode && musicTab != MusicTab.TRACKS -> musicTab = MusicTab.TRACKS
            musicMode -> musicMode = false
            socialMode -> socialMode = false
            else -> tab = Tab.HOME
        }
    }

    val openItem: (fr.bindzem.data.ItemWithFeed, List<fr.bindzem.data.ItemWithFeed>) -> Unit = { item, list ->
        when {
            item.feedType == FeedType.NEWS || (item.youtubeId == null &&
                (item.mediaUrl == null || item.mediaType?.let { it.startsWith("audio") || it.startsWith("video") } == false)) -> {
                vm.markRead(item)
                overlay = Overlay.Article(item.id)
            }
            else -> {
                val asVideo = item.listType == FeedType.VIDEO
                val playList = list.filter { it.listType == item.listType }
                val index = playList.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                if (vm.player.playList(playList, index, asVideo)) overlay = Overlay.Video
            }
        }
    }

    when (val o = overlay) {
        is Overlay.Article -> {
            ArticleScreen(vm, o.itemId, onBack = { overlay = null })
            return
        }
        Overlay.Player -> {
            PlayerScreen(vm, playback, onBack = { overlay = null }, onShowVideo = {
                vm.player.showVideo()
                overlay = Overlay.Video
            })
            return
        }
        Overlay.Video -> {
            VideoScreen(vm, onBack = { overlay = null })
            return
        }
        null -> Unit
    }

    openFeed?.let { id ->
        FeedEpisodesScreen(vm, id, snackbar, onBack = { openFeed = null }, onOpen = openItem)
        return
    }
    val miniPlayer: @Composable () -> Unit = {
        if (playback.active) Box(Modifier.navigationBarsPadding()) {
            AppMiniPlayer(vm, playback, onOpen = { overlay = if (playback.isVideo) Overlay.Video else Overlay.Player })
        }
    }
    if (searching) {
        SearchScreen(vm, snackbar, miniPlayer, onBack = { searching = false }, onOpen = openItem)
        return
    }
    if (showStats) {
        StatsScreen(vm, miniPlayer, onBack = { showStats = false })
        return
    }
    musicDetail?.let { d ->
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
            if (playback.active) Box(Modifier.navigationBarsPadding()) { AppMiniPlayer(vm, playback, onOpen = { overlay = Overlay.Player }) }
        }) { p ->
            Box(Modifier.padding(p)) {
                MusicDetailScreen(vm, d, onBack = { musicDetail = null })
            }
        }
        return
    }
    if (showMusicFolders) MusicFolderDialog(vm) { showMusicFolders = false }
    if (showKeywords) KeywordsDialog(vm) { showKeywords = false }
    if (showLanguage) LanguageDialog { showLanguage = false }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // Sans la coche : les libellés de certaines langues seraient coupés.
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(selected = !musicMode && !socialMode, onClick = { musicMode = false; socialMode = false }, shape = SegmentedButtonDefaults.itemShape(0, 3), icon = {}) { Text(stringResource(R.string.mode_media), maxLines = 1, softWrap = false) }
                        SegmentedButton(selected = socialMode, onClick = { socialMode = true; musicMode = false }, shape = SegmentedButtonDefaults.itemShape(1, 3), icon = {}) { Text(stringResource(R.string.mode_social), maxLines = 1, softWrap = false) }
                        SegmentedButton(selected = musicMode, onClick = { musicMode = true; socialMode = false }, shape = SegmentedButtonDefaults.itemShape(2, 3), icon = {}) { Text(stringResource(R.string.mode_music), maxLines = 1, softWrap = false) }
                    }
                },
                actions = {
                    if (musicMode) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.menu)) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(stringResource(R.string.music_folder))
                                            Text(
                                                vm.music.folder.collectAsState().value ?: stringResource(R.string.music_all),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    onClick = { menuOpen = false; showMusicFolders = true },
                                )
                                DropdownMenuItem(text = { Text(stringResource(R.string.music_rescan)) }, onClick = {
                                    menuOpen = false
                                    vm.scanMusic()
                                })
                                CommonMenuItems({ menuOpen = false }) { showLanguage = true }
                            }
                        }
                    } else if (socialMode) {
                        IconButton(onClick = { vm.refresh() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.action_refresh)) }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.menu)) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                CommonMenuItems({ menuOpen = false }) { showLanguage = true }
                            }
                        }
                    } else {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.action_refresh)) }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.menu)) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.keywords)) }, onClick = { menuOpen = false; showKeywords = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.stats)) }, onClick = { menuOpen = false; showStats = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.import_menu)) }, onClick = {
                                menuOpen = false
                                importLauncher.launch(arrayOf("*/*"))
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_menu)) }, onClick = {
                                menuOpen = false
                                exportLauncher.launch(context.str(R.string.export_filename))
                            })
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(stringResource(R.string.downloads_folder))
                                        Text(
                                            fr.bindzem.data.Downloads.folderName(context),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                onClick = {
                                    menuOpen = false
                                    folderLauncher.launch(null)
                                },
                            )
                            if (fr.bindzem.data.Downloads.folder(context) != null) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.downloads_folder_reset)) }, onClick = {
                                    menuOpen = false
                                    fr.bindzem.data.Downloads.setFolder(context, null)
                                    vm.message(context.str(R.string.downloads_folder_set, fr.bindzem.data.Downloads.folderName(context)))
                                })
                            }
                            CommonMenuItems({ menuOpen = false }) { showLanguage = true }
                        }
                    }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                if (playback.active) {
                    AppMiniPlayer(vm, playback, onOpen = {
                        overlay = if (playback.isVideo) Overlay.Video else Overlay.Player
                    })
                }
                // Pas de barre d'onglets en mode Social : on garde la place de la barre de navigation du téléphone.
                if (socialMode) Spacer(Modifier.navigationBarsPadding()) else if (musicMode) NavigationBar {
                    MusicTab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = musicTab == t,
                            onClick = { musicTab = t },
                            icon = { Icon(t.icon, contentDescription = stringResource(t.label)) },
                            label = { Text(stringResource(t.label), maxLines = 1) },
                            alwaysShowLabel = false,
                        )
                    }
                } else NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, contentDescription = stringResource(t.label)) },
                            label = { Text(stringResource(t.label), maxLines = 1) },
                            alwaysShowLabel = false,
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (socialMode) SocialScreen(vm) else if (musicMode) MusicTabScreen(
                vm, musicTab,
                onRequestPermission = { musicPermission.launch(vm.music.permission) },
                onOpenDetail = { musicDetail = it },
            ) else when (tab) {
                Tab.HOME -> HomeScreen(vm, onSearch = { vm.itemQuery.value = ""; searching = true }, onOpen = openItem)
                Tab.NEWS -> QueueScreen(vm, FeedType.NEWS, openItem)
                Tab.AUDIO -> QueueScreen(vm, FeedType.AUDIO, openItem)
                Tab.VIDEO -> QueueScreen(vm, FeedType.VIDEO, openItem)
                Tab.FEEDS -> FeedsScreen(vm, sharedUrl, onSharedConsumed, onOpenFeed = { openFeed = it }, onOpen = openItem)
            }
            vm.importProgress?.let {
                Surface(
                    Modifier.align(Alignment.TopCenter).padding(8.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
        }
    }

    // Une adresse partagée vers l'appli ouvre l'onglet Feeds et sa fenêtre d'ajout.
    LaunchedEffect(sharedUrl) { if (sharedUrl != null) { musicMode = false; socialMode = false; tab = Tab.FEEDS } }
}

@Composable
fun MiniPlayer(state: PlaybackState, onToggle: () -> Unit, onOpen: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = state.artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(state.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                extra?.invoke()
                IconButton(onClick = onToggle) {
                    PlayPauseIcon(state, 24.dp)
                }
            }
            val progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(3.dp), color = BzRed)
            }
        }
    }
}
