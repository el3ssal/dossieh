package com.el3ssal.dossieh.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import coil.compose.AsyncImage
import com.el3ssal.dossieh.R
import com.el3ssal.dossieh.data.Category
import com.el3ssal.dossieh.data.CategoryStats
import com.el3ssal.dossieh.data.MediaItem
import com.el3ssal.dossieh.data.MediaRepository
import com.el3ssal.dossieh.data.Prefs
import com.el3ssal.dossieh.data.BrowseRepository
import com.el3ssal.dossieh.data.FileEntry
import com.el3ssal.dossieh.data.FileOps
import com.el3ssal.dossieh.data.OpItem
import com.el3ssal.dossieh.data.SortField
import java.io.File
import com.el3ssal.dossieh.ui.theme.DossiehTheme
import com.el3ssal.dossieh.ui.theme.DossiehThemeMode
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private sealed interface Screen {
    data object Home : Screen
    data class CategoryScreen(val category: Category) : Screen
    data object SettingsScreen : Screen
    data object SearchScreen : Screen
    data object BrowseScreen : Screen
    data object AboutScreen : Screen
    data object TrashScreen : Screen
}

private const val PAGE_SIZE = 100

@Composable
fun DossiehApp() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    // Screen survives rotation/process death via saveable keys.
    var screenKey by rememberSaveable { mutableStateOf("home") }
    var screenCategory by rememberSaveable { mutableStateOf(Category.RECENT.name) }
    val screen: Screen = when (screenKey) {
        "category" -> Screen.CategoryScreen(
            runCatching { Category.valueOf(screenCategory) }
                .getOrDefault(Category.RECENT),
        )
        "settings" -> Screen.SettingsScreen
        "search" -> Screen.SearchScreen
        "browse" -> Screen.BrowseScreen
        "about" -> Screen.AboutScreen
        "trash" -> Screen.TrashScreen
        else -> Screen.Home
    }
    fun setScreen(next: Screen) {
        when (next) {
            is Screen.CategoryScreen -> {
                screenCategory = next.category.name
                screenKey = "category"
            }
            Screen.SettingsScreen -> screenKey = "settings"
            Screen.SearchScreen -> screenKey = "search"
            Screen.BrowseScreen -> screenKey = "browse"
            Screen.AboutScreen -> screenKey = "about"
            Screen.TrashScreen -> screenKey = "trash"
            Screen.Home -> screenKey = "home"
        }
    }
    var viewer by remember { mutableStateOf<ViewerSession?>(null) }
    var viewerAudioResume by remember { mutableStateOf(true) }
    // Archive + clipboard survive rotation/process death via savers
    // (flattened to strings/numbers; see Archive.kt / Ops.kt).
    var archive by rememberSaveable(stateSaver = ArchiveTargetStateSaver) {
        mutableStateOf<ArchiveTarget?>(null)
    }
    // Copy/move clipboard: app-level so it survives navigation between
    // screens/tabs while the user walks to the destination folder.
    var clipboard by rememberSaveable(stateSaver = OpsClipboardStateSaver) {
        mutableStateOf<OpsClipboard?>(null)
    }
    // Browse folder is hoisted so folder entries from categories/search
    // can land here, and Paste knows the current browse folder.
    var browseDirPath by rememberSaveable { mutableStateOf<String?>(null) }
    var browseRefreshTick by remember { mutableStateOf(0) }
    fun openFolder(dir: File) {
        archive = null
        browseDirPath = dir.absolutePath
        setScreen(Screen.BrowseScreen)
    }
    var access by remember { mutableStateOf(mediaAccess(context)) }
    val mediaGranted = access.anyGranted
    var permissionAsked by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionAsked = true
        access = mediaAccess(context)
    }
    // Returning from Android settings (permission or all-files) re-checks.
    OnResumeEffect { access = mediaAccess(context) }
    // Trash auto-purge: entries older than 30 days go on app start.
    LaunchedEffect(Unit) { FileOps(context).purgeExpired() }

    BackHandler(enabled = screen != Screen.Home) { setScreen(Screen.Home) }

    DossiehTheme(mode = themeMode) {
        viewer?.let { session ->
            // Leaving the audio viewer minimizes it: playback continues in
            // the mini-player bar instead of stopping.
            BackHandler { viewer = null }
            ViewerScreen(session, audioResume = viewerAudioResume) {
                viewer = null
            }
            return@DossiehTheme
        }
        archive?.let { target ->
            ArchiveScreen(
                target = target,
                onBack = { archive = null },
                onOpen = { viewerAudioResume = true; viewer = it },
                onOpenFolder = { openFolder(it) },
            )
            return@DossiehTheme
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                Column {
                if (mediaGranted) {
                    AudioMiniPlayer { session ->
                        viewerAudioResume = false
                        viewer = session
                    }
                }
                clipboard?.let { clip ->
                    ClipboardBar(
                        clipboard = clip,
                        destination = if (screen is Screen.BrowseScreen) {
                            browseDirPath?.let { File(it) }
                                ?.takeIf { it.isDirectory }
                        } else {
                            null
                        },
                        onClear = { clipboard = null },
                        onPasted = { browseRefreshTick++ },
                    )
                }
                if (mediaGranted && screen !is Screen.SearchScreen) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = screen is Screen.Home,
                            onClick = { setScreen(Screen.Home) },
                            icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_home)) },
                        )
                        NavigationBarItem(
                            selected = screen is Screen.CategoryScreen &&
                                (screen as Screen.CategoryScreen).category ==
                                Category.RECENT,
                            onClick = {
                                setScreen(Screen.CategoryScreen(Category.RECENT))
                            },
                            icon = {
                                Icon(Icons.Filled.History, contentDescription = null)
                            },
                            label = { Text(stringResource(R.string.cat_recent)) },
                        )
                        NavigationBarItem(
                            selected = screen is Screen.BrowseScreen,
                            onClick = { setScreen(Screen.BrowseScreen) },
                            icon = {
                                Icon(Icons.Filled.Folder, contentDescription = null)
                            },
                            label = { Text(stringResource(R.string.nav_browse)) },
                        )
                        NavigationBarItem(
                            selected = screen is Screen.SettingsScreen,
                            onClick = { setScreen(Screen.SettingsScreen) },
                            icon = {
                                Icon(Icons.Filled.Settings, contentDescription = null)
                            },
                            label = { Text(stringResource(R.string.settings)) },
                        )
                    }
                }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
              Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 1100.dp)
                    .fillMaxWidth(),
              ) {
                when {
                    !mediaGranted -> PermissionScreen(
                        asked = permissionAsked,
                        onGrant = { permissionLauncher.launch(mediaPermissions()) },
                    )
                    screen is Screen.CategoryScreen ->
                        CategoryList(
                            category = (screen as Screen.CategoryScreen).category,
                            prefs = prefs,
                            accessGranted = access.grantedFor(
                                (screen as Screen.CategoryScreen).category,
                            ),
                            onRequestAccess = {
                                permissionLauncher.launch(mediaPermissions())
                            },
                            onBack = { setScreen(Screen.Home) },
                            onOpen = { viewerAudioResume = true; viewer = it },
                            onOpenFolder = { openFolder(it) },
                            onOpenArchive = { archive = it },
                            onClipboard = { items, move ->
                                if (items.isNotEmpty()) {
                                    clipboard = OpsClipboard(items, move)
                                }
                            },
                        )
                    screen is Screen.SearchScreen -> SearchList(
                        onBack = { setScreen(Screen.Home) },
                        onOpen = { viewerAudioResume = true; viewer = it },
                        onOpenFolder = { openFolder(it) },
                        onOpenArchive = { archive = it },
                        onClipboard = { items, move ->
                            if (items.isNotEmpty()) {
                                clipboard = OpsClipboard(items, move)
                            }
                        },
                    )
                    screen is Screen.BrowseScreen -> BrowseList(
                        prefs = prefs,
                        currentDirPath = browseDirPath,
                        onDirChange = { browseDirPath = it?.absolutePath },
                        externalRefreshTick = browseRefreshTick,
                        onBack = { setScreen(Screen.Home) },
                        onOpen = { viewerAudioResume = true; viewer = it },
                        onOpenArchive = { archive = it },
                        onClipboard = { items, move ->
                            if (items.isNotEmpty()) {
                                clipboard = OpsClipboard(items, move)
                            }
                        },
                    )
                    screen is Screen.SettingsScreen -> SettingsList(
                        prefs = prefs,
                        themeMode = themeMode,
                        onThemeChange = {
                            themeMode = it
                            prefs.themeMode = it
                        },
                        onBack = { setScreen(Screen.Home) },
                        onAbout = { setScreen(Screen.AboutScreen) },
                    )
                    screen is Screen.TrashScreen -> TrashScreen(
                        onBack = { setScreen(Screen.Home) },
                    )
                    screen is Screen.AboutScreen -> AboutScreen(
                        onBack = { setScreen(Screen.SettingsScreen) },
                    )
                    else -> HomeScreen(
                        prefs = prefs,
                        onCategory = { setScreen(Screen.CategoryScreen(it)) },
                        onSettings = { setScreen(Screen.SettingsScreen) },
                        onSearch = { setScreen(Screen.SearchScreen) },
                        onTrash = { setScreen(Screen.TrashScreen) },
                    )
                }
              }
            }
        }
    }
}

// ---------------------------------------------------------------- permissions

private fun mediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

/** Per-type media access: granting images must not pretend video works. */
private data class MediaAccess(
    val images: Boolean,
    val videos: Boolean,
    val audio: Boolean,
) {
    val anyGranted: Boolean get() = images || videos || audio
    fun grantedFor(category: Category): Boolean = when (category) {
        Category.IMAGES -> images
        Category.VIDEOS -> videos
        Category.AUDIO -> audio
        // Documents/Downloads/Recent read the shared Files index; any media
        // grant (or all-files) gives partial-but-honest results.
        else -> anyGranted || hasAllFilesAccess()
    }
}

private fun mediaAccess(context: Context): MediaAccess {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        MediaAccess(
            images = granted(Manifest.permission.READ_MEDIA_IMAGES),
            videos = granted(Manifest.permission.READ_MEDIA_VIDEO),
            audio = granted(Manifest.permission.READ_MEDIA_AUDIO),
        )
    } else {
        val all = granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        MediaAccess(all, all, all)
    }
}

/** Runs [block] on every ON_RESUME (returning from system settings). */
@Composable
private fun OnResumeEffect(block: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        if (owner == null) {
            block()
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) block()
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }
}

private fun hasAllFilesAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
        Environment.isExternalStorageManager()

private fun openAllFilesSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val intent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    )
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            )
        }
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
        )
    }
}

@Composable
private fun PermissionScreen(asked: Boolean, onGrant: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.perm_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.perm_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (asked) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.perm_denied),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrant) {
            Text(stringResource(R.string.perm_grant))
        }
        if (asked) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { openAppSettings(context) }) {
                Text(stringResource(R.string.perm_open_settings))
            }
        }
    }
}

// --------------------------------------------------------------------- home

private data class CategoryUi(
    val category: Category?,
    val icon: ImageVector,
    val tint: Color,
    val iconBg: Color,
    val titleRes: Int,
)

private val CATEGORY_UI = listOf(
    CategoryUi(
        Category.IMAGES, Icons.Filled.Image,
        Color(0xFFDB2777), Color(0xFFFCE7F3), R.string.cat_images,
    ),
    CategoryUi(
        Category.VIDEOS, Icons.Filled.Movie,
        Color(0xFF7C3AED), Color(0xFFEDE9FE), R.string.cat_videos,
    ),
    CategoryUi(
        Category.AUDIO, Icons.Filled.LibraryMusic,
        Color(0xFFD97706), Color(0xFFFEF3C7), R.string.cat_audio,
    ),
    CategoryUi(
        Category.DOCUMENTS, Icons.Filled.Article,
        Color(0xFF2563EB), Color(0xFFDBEAFE), R.string.cat_documents,
    ),
    CategoryUi(
        Category.DOWNLOADS, Icons.Filled.Download,
        Color(0xFF16A34A), Color(0xFFDCFCE7), R.string.cat_downloads,
    ),
    CategoryUi(
        Category.RECENT, Icons.Filled.History,
        Color(0xFF0284C7), Color(0xFFE0F2FE), R.string.cat_recent,
    ),
    // Apps is batch 3; shown honestly as coming soon, never with fake numbers.
    CategoryUi(
        null, Icons.Filled.Apps,
        Color(0xFFE11D48), Color(0xFFFFE4E6), R.string.cat_apps,
    ),
)

@Composable
private fun HomeScreen(
    prefs: Prefs,
    onCategory: (Category) -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onTrash: () -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { MediaRepository(context.contentResolver) }
    // Cached counts render instantly; the index refreshes behind them.
    val stats = remember {
        mutableStateMapOf<Category, CategoryStats>().apply {
            Category.entries.forEach { category ->
                prefs.cachedStats(category)?.let { put(category, it) }
            }
        }
    }

    LaunchedEffect(Unit) {
        coroutineScope {
            Category.entries.map { category ->
                async { category to repository.stats(category) }
            }.forEach { deferred ->
                val (category, result) = deferred.await()
                stats[category] = result
                prefs.cacheStats(category, result)
            }
        }
    }

    LazyVerticalGrid(
        // Two category cards per row on phones (prototype), more on tablets.
        columns = GridCells.Adaptive(minSize = 150.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0E7490), Color(0xFF155E75)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.FolderOpen,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.size(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onSettings) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.settings),
                    )
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onSearch)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    text = stringResource(R.string.search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { StorageCard(stats) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.categories),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        items(CATEGORY_UI, key = { it.titleRes }) { ui ->
            CategoryCard(
                ui = ui,
                stats = ui.category?.let { stats[it] },
                onClick = { ui.category?.let(onCategory) },
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClick = onTrash)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    text = stringResource(R.string.trash_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun StorageCard(stats: Map<Category, CategoryStats>) {
    val context = LocalContext.current
    val (total, free) = remember {
        val stat = StatFs(Environment.getDataDirectory().path)
        stat.totalBytes to stat.availableBytes
    }
    val used = (total - free).coerceAtLeast(0)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.storage),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(
                        R.string.storage_free,
                        Formatter.formatFileSize(context, free),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            // Segmented bar: videos / images / audio / everything else.
            val segments = listOf(
                (stats[Category.VIDEOS]?.sizeBytes ?: 0L) to Color(0xFF8B5CF6),
                (stats[Category.IMAGES]?.sizeBytes ?: 0L) to Color(0xFFEC4899),
                (stats[Category.AUDIO]?.sizeBytes ?: 0L) to Color(0xFFF59E0B),
            )
            val known = segments.sumOf { it.first }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (total > 0) {
                    // Proportional weights: fillMaxWidth(fraction) inside a
                    // Row is relative to remaining width, not the whole bar.
                    segments.forEach { (bytes, color) ->
                        if (bytes > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(bytes.toFloat())
                                    .height(10.dp)
                                    .background(color),
                            )
                        }
                    }
                    val other = (used - known).coerceAtLeast(0)
                    if (other > 0) {
                        Box(
                            modifier = Modifier
                                .weight(other.toFloat())
                                .height(10.dp)
                                .background(Color(0xFF3B82F6)),
                        )
                    }
                    if (free > 0) {
                        Spacer(Modifier.weight(free.toFloat()))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.storage_used,
                    Formatter.formatFileSize(context, used),
                    Formatter.formatFileSize(context, total),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CategoryCard(ui: CategoryUi, stats: CategoryStats?, onClick: () -> Unit) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .clickable(enabled = ui.category != null, onClick = onClick)
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                RoundedCornerShape(20.dp),
            ),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(ui.iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ui.icon,
                    contentDescription = null,
                    tint = ui.tint,
                    modifier = Modifier.size(26.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(ui.titleRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = when {
                    ui.category == null -> stringResource(R.string.coming_soon)
                    stats == null -> stringResource(R.string.loading)
                    else -> "${stringResource(R.string.files_count, stats.count)}" +
                        " · ${Formatter.formatFileSize(context, stats.sizeBytes)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ----------------------------------------------------------------- category

@Composable
private fun CategoryList(
    category: Category,
    prefs: Prefs,
    accessGranted: Boolean,
    onRequestAccess: () -> Unit,
    onBack: () -> Unit,
    onOpen: (ViewerSession) -> Unit,
    onOpenFolder: (File) -> Unit,
    onOpenArchive: (ArchiveTarget) -> Unit,
    onClipboard: (items: List<OpItem>, move: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { MediaRepository(context.contentResolver) }
    val items = remember(category) { mutableStateListOf<MediaItem>() }
    var loading by remember(category) { mutableStateOf(true) }
    var endReached by remember(category) { mutableStateOf(false) }
    var sortField by remember { mutableStateOf(prefs.sortField) }
    var sortAscending by remember { mutableStateOf(prefs.sortAscending) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val isGrid = category == Category.IMAGES || category == Category.VIDEOS
    val selection = remember(category) { Selection() }
    val ui = CATEGORY_UI.first { it.category == category }

    // Generation guard: a page fetched for an old sort/category must never
    // append after a reload, and duplicates never reach Lazy keys.
    var generation by remember(category) { mutableStateOf(0) }
    var loadJob by remember(category) { mutableStateOf<Job?>(null) }

    fun loadNext() {
        if (!accessGranted || endReached || loadJob?.isActive == true) return
        val gen = generation
        val offset = items.size
        val sort = sortField
        val ascending = sortAscending
        loading = true
        loadJob = scope.launch {
            val page = repository.page(
                category, offset = offset, limit = PAGE_SIZE,
                sort = sort, ascending = ascending,
            )
            if (gen != generation) return@launch
            if (page.size < PAGE_SIZE) endReached = true
            val seen = items.mapTo(HashSet()) { it.uri.toString() }
            items.addAll(page.filter { seen.add(it.uri.toString()) })
            loading = false
        }
    }

    fun reload() {
        generation++
        loadJob?.cancel()
        loadJob = null
        items.clear()
        endReached = false
        loading = false
        loadNext()
    }

    LaunchedEffect(category, accessGranted) { if (accessGranted) loadNext() }
    LaunchedEffect(listState, items.size) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= items.size - 30
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && items.isNotEmpty() && !isGrid) loadNext()
        }
    }
    LaunchedEffect(gridState, items.size) {
        snapshotFlow {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= items.size - 30
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && items.isNotEmpty() && isGrid) loadNext()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(
                count = items.count { it.uri.toString() in selection.keys },
                onClose = { selection.clear() },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(ui.iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    ui.icon,
                    contentDescription = null,
                    tint = ui.tint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.size(10.dp))
            Text(
                text = stringResource(ui.titleRes),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        // Sort: field + direction, persisted (Ahmed's customization).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val fields = listOf(
                SortField.DATE to R.string.sort_date,
                SortField.NAME to R.string.sort_name,
                SortField.SIZE to R.string.sort_size,
                SortField.TYPE to R.string.sort_type,
            )
            fields.forEach { (field, label) ->
                val selected = sortField == field
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .clickable {
                            if (selected) {
                                sortAscending = !sortAscending
                                prefs.sortAscending = sortAscending
                            } else {
                                sortField = field
                                prefs.sortField = field
                                sortAscending = field == SortField.NAME ||
                                    field == SortField.TYPE
                                prefs.sortAscending = sortAscending
                            }
                            // The list is about to be replaced; selection
                            // keys from the old ordering must not linger.
                            selection.clear()
                            reload()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(label) + if (selected) {
                            if (sortAscending) " ↑" else " ↓"
                        } else {
                            ""
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else null,
                    )
                }
            }
        }
        Spacer(Modifier.size(8.dp))
        if (!accessGranted) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.perm_category_missing),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onRequestAccess) {
                    Text(stringResource(R.string.perm_grant))
                }
            }
        } else if (items.isEmpty() && !loading) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.empty_category),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (isGrid) {
            // Images/videos side by side, name UNDER the thumbnail.
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                state = gridState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(items, key = { it.uri.toString() }) { item ->
                    MediaTile(
                        item = item,
                        selected = item.uri.toString() in selection.keys,
                        selectionActive = selection.active,
                        onClick = {
                            if (selection.active) {
                                selection.toggle(item.uri.toString())
                            } else {
                                openMediaItem(context, item, items, onOpen, onOpenFolder, onOpenArchive)
                            }
                        },
                        onLongClick = { selection.start(item.uri.toString()) },
                    )
                }
                if (loading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(items, key = { it.uri.toString() }) { item ->
                    MediaRow(
                        item = item,
                        selected = item.uri.toString() in selection.keys,
                        selectionActive = selection.active,
                        onClick = {
                            if (selection.active) {
                                selection.toggle(item.uri.toString())
                            } else {
                                openMediaItem(context, item, items, onOpen, onOpenFolder, onOpenArchive)
                            }
                        },
                        onLongClick = { selection.start(item.uri.toString()) },
                    )
                }
                if (loading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
        if (selection.active) {
            OpsBottomBar(
                selected = items.filter { it.uri.toString() in selection.keys }
                    .map { OpItem.ofMedia(it) },
                totalCount = items.size,
                onSelectAll = {
                    selection.selectAll(items.map { it.uri.toString() })
                },
                onClose = { selection.clear() },
                onDone = { reload() },
                onClipboard = onClipboard,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaTile(
    item: MediaItem,
    selected: Boolean = false,
    selectionActive: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (item.mimeType?.startsWith("video/") == true) {
                VideoThumbnail(
                    uri = item.uri,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = item.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selectionActive) {
                SelectionCheckbox(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            RoundedCornerShape(999.dp),
                        ),
                )
            }
            if (item.mimeType?.startsWith("video/") == true) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Movie,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(Modifier.size(5.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = Formatter.formatFileSize(context, item.sizeBytes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaRow(
    item: MediaItem,
    selected: Boolean = false,
    selectionActive: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val isVisual = item.mimeType?.startsWith("image/") == true ||
        item.mimeType?.startsWith("video/") == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .combinedClickable(
                enabled = onClick != null,
                onClick = { onClick?.invoke() },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionActive) {
            SelectionCheckbox(selected = selected)
            Spacer(Modifier.size(10.dp))
        }
        if (isVisual && item.mimeType?.startsWith("video/") == true) {
            VideoThumbnail(
                uri = item.uri,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        } else if (isVisual) {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        } else {
            val (icon, tint, bg) = when {
                item.isDirectory -> Triple(
                    Icons.Filled.Folder, Color(0xFFD97706), Color(0xFFFEF3C7),
                )
                isZipArchive(item.name, item.mimeType) -> Triple(
                    Icons.Filled.Archive, Color(0xFFD97706), Color(0xFFFEF3C7),
                )
                item.mimeType?.startsWith("audio/") == true -> Triple(
                    Icons.Filled.MusicNote, Color(0xFFD97706), Color(0xFFFEF3C7),
                )
                item.mimeType == "application/pdf" -> Triple(
                    Icons.Filled.PictureAsPdf, Color(0xFFDC2626), Color(0xFFFEE2E2),
                )
                else -> Triple(
                    Icons.AutoMirrored.Filled.InsertDriveFile,
                    Color(0xFF2563EB), Color(0xFFDBEAFE),
                )
            }
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint)
            }
        }
        Spacer(Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val date = if (item.modifiedSeconds > 0) {
                DateFormat.getDateInstance().format(Date(item.modifiedSeconds * 1000))
            } else {
                ""
            }
            Text(
                text = if (item.isDirectory) {
                    date
                } else {
                    Formatter.formatFileSize(context, item.sizeBytes) +
                        if (date.isNotEmpty()) " · $date" else ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ----------------------------------------------------------------- settings


/** About is its own page (Ahmed, 21 Dec 2026), opened from Settings. */
@Composable
private fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler { onBack() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                )
            }
            Text(
                text = stringResource(R.string.about_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                R.string.about_version,
                remember {
                    runCatching {
                        context.packageManager
                            .getPackageInfo(context.packageName, 0).versionName
                    }.getOrNull() ?: ""
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(
                                "https://github.com/el3ssal/dossieh/releases/latest",
                            ),
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.about_updates))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://ko-fi.com/el3ssal"),
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.about_support))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.about_hosting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/el3ssal/dossieh"),
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.about_github))
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsList(
    prefs: Prefs,
    themeMode: DossiehThemeMode?,
    onThemeChange: (DossiehThemeMode?) -> Unit,
    onBack: () -> Unit,
    onAbout: () -> Unit,
) {
    val context = LocalContext.current
    var language by remember { mutableStateOf(prefs.language) }
    var allFiles by remember { mutableStateOf(hasAllFilesAccess()) }

    // Re-check all-files access when returning from Android settings.
    OnResumeEffect { allFiles = hasAllFilesAccess() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                Text(
                    text = stringResource(R.string.settings),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        item {
            SettingsHeader(stringResource(R.string.settings_theme))
            SegmentedControl(
                options = listOf(
                    stringResource(R.string.theme_system),
                    stringResource(R.string.theme_light),
                    stringResource(R.string.theme_dark),
                    stringResource(R.string.theme_amoled),
                ),
                selectedIndex = when (themeMode) {
                    null -> 0
                    DossiehThemeMode.LIGHT -> 1
                    DossiehThemeMode.DARK -> 2
                    DossiehThemeMode.AMOLED -> 3
                },
                onSelect = { index ->
                    onThemeChange(
                        when (index) {
                            1 -> DossiehThemeMode.LIGHT
                            2 -> DossiehThemeMode.DARK
                            3 -> DossiehThemeMode.AMOLED
                            else -> null
                        },
                    )
                },
            )
        }
        item {
            SettingsHeader(stringResource(R.string.settings_language))
            SegmentedControl(
                options = listOf(
                    stringResource(R.string.language_system),
                    stringResource(R.string.language_arabic),
                    stringResource(R.string.language_english),
                ),
                selectedIndex = when (language) {
                    "ar" -> 1
                    "en" -> 2
                    else -> 0
                },
                onSelect = { index ->
                    val chosen = when (index) {
                        1 -> "ar"
                        2 -> "en"
                        else -> null
                    }
                    language = chosen
                    prefs.language = chosen
                    (context as? Activity)?.recreate()
                },
            )
        }
        item {
            Spacer(Modifier.height(20.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    RoundedCornerShape(20.dp),
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.perm_all_files_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.perm_all_files_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (allFiles) {
                        Text(
                            text = stringResource(R.string.perm_all_files_on),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Button(onClick = { openAllFilesSettings(context) }) {
                            Text(stringResource(R.string.perm_all_files_grant))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onAbout)
                    .padding(horizontal = 8.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.about_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "›",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            Color.Transparent
                        },
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else null,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
@Composable
private fun SettingsHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

// ------------------------------------------------------------------- search

/**
 * Everything-style instant search: each keystroke queries Android's index
 * directly (debounced 120ms), results paginate as you scroll. No folder
 * walking, ever.
 */
@Composable
private fun SearchList(
    onBack: () -> Unit,
    onOpen: (ViewerSession) -> Unit,
    onOpenFolder: (File) -> Unit,
    onOpenArchive: (ArchiveTarget) -> Unit,
    onClipboard: (items: List<OpItem>, move: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { MediaRepository(context.contentResolver) }
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember { mutableStateListOf<MediaItem>() }
    var loading by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val selection = remember { Selection() }
    var refreshTick by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    var generation by remember { mutableStateOf(0) }

    LaunchedEffect(query, refreshTick) {
        // New query invalidates any in-flight pagination page.
        val gen = ++generation
        results.clear()
        endReached = false
        if (query.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        delay(120)
        val page = repository.search(query, offset = 0, limit = PAGE_SIZE)
        if (gen != generation) return@LaunchedEffect
        val seen = HashSet<String>()
        results.addAll(page.filter { seen.add(it.uri.toString()) })
        endReached = page.size < PAGE_SIZE
        loading = false
    }

    LaunchedEffect(listState, results.size, query) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= results.size - 30
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && results.isNotEmpty() && !loading && !endReached) {
                loading = true
                val gen = generation
                val offset = results.size
                val text = query
                scope.launch {
                    val page = repository.search(
                        text, offset = offset, limit = PAGE_SIZE,
                    )
                    if (gen != generation) return@launch
                    if (page.size < PAGE_SIZE) endReached = true
                    val seen = results.mapTo(HashSet()) { it.uri.toString() }
                    results.addAll(page.filter { seen.add(it.uri.toString()) })
                    loading = false
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(
                count = results.count { it.uri.toString() in selection.keys },
                onClose = { selection.clear() },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = {
                    if (it != query) selection.clear()
                    query = it
                },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
            )
        }
        when {
            query.isNotBlank() && results.isEmpty() && !loading -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.search_empty, query),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(results, key = { it.uri.toString() }) { item ->
                    MediaRow(
                        item = item,
                        selected = item.uri.toString() in selection.keys,
                        selectionActive = selection.active,
                        onClick = {
                            if (selection.active) {
                                selection.toggle(item.uri.toString())
                            } else {
                                openMediaItem(context, item, results, onOpen, onOpenFolder, onOpenArchive)
                            }
                        },
                        onLongClick = { selection.start(item.uri.toString()) },
                    )
                }
                if (loading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
        if (selection.active) {
            OpsBottomBar(
                selected = results.filter { it.uri.toString() in selection.keys }
                    .map { OpItem.ofMedia(it) },
                totalCount = results.size,
                onSelectAll = {
                    selection.selectAll(results.map { it.uri.toString() })
                },
                onClose = { selection.clear() },
                onDone = { refreshTick++ },
                onClipboard = onClipboard,
            )
        }
    }
}

// ------------------------------------------------------------------- browse

@Composable
private fun SortChips(
    sortField: SortField,
    sortAscending: Boolean,
    onChange: (SortField, Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fields = listOf(
            SortField.DATE to R.string.sort_date,
            SortField.NAME to R.string.sort_name,
            SortField.SIZE to R.string.sort_size,
            SortField.TYPE to R.string.sort_type,
        )
        fields.forEach { (field, label) ->
            val selected = sortField == field
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    )
                    .clickable {
                        if (selected) {
                            onChange(field, !sortAscending)
                        } else {
                            onChange(
                                field,
                                field == SortField.NAME || field == SortField.TYPE,
                            )
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(label) + if (selected) {
                        if (sortAscending) " ↑" else " ↓"
                    } else {
                        ""
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else null,
                )
            }
        }
    }
}

/** Explicit mime for types MimeTypeMap sometimes misses. */
private fun mimeForName(name: String, fallback: String?): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "gz" -> "application/gzip"
        else -> fallback
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "*/*"
    }
}

/**
 * Open a file Dossieh does not view itself (APK, rar/7z, anything
 * unknown) with another app. Never blocks the main thread and never
 * routes these into the internal viewer. Internal so the archive
 * screen can route extracted entries the same way.
 */
internal fun openExternalUri(
    context: Context,
    uri: Uri,
    name: String,
    mimeType: String?,
) {
    val ext = name.substringAfterLast('.', "").lowercase()
    val isApk = ext == "apk"
    val mime = mimeForName(name, mimeType)
    // Installing needs the per-app "install unknown apps" grant on
    // Android 8+; without it the system installer can stall silently.
    if (isApk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        Toast.makeText(
            context,
            context.getString(R.string.install_permission_needed),
            Toast.LENGTH_LONG,
        ).show()
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        }
        return
    }
    runCatching {
        val shareable = shareableUri(context, uri)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareable, mime)
            clipData = ClipData.newRawUri(name, shareable)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (isApk) {
            context.startActivity(intent)
        } else {
            val chooser = Intent.createChooser(intent, name).apply {
                clipData = ClipData.newRawUri(name, shareable)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
        }
    }.onFailure {
        Toast.makeText(
            context, context.getString(R.string.open_failed), Toast.LENGTH_SHORT,
        ).show()
    }
}

private fun openFile(context: Context, file: File) {
    val mime = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(file.extension.lowercase())
    openExternalUri(context, Uri.fromFile(file), file.name, mime)
}

/**
 * Category/search tap routing: folders that leak into
 * Downloads/Recent/search open inside Dossieh at that folder in
 * Browse (when their real path resolves and verifies as a directory),
 * zip archives open in the in-app archive screen, viewable files open
 * in the viewer, and everything else (APK, rar/7z, unknown) goes to
 * another app. An unresolvable folder keeps the honest message.
 */
private fun openMediaItem(
    context: Context,
    item: MediaItem,
    items: List<MediaItem>,
    onOpen: (ViewerSession) -> Unit,
    onOpenFolder: (File) -> Unit,
    onOpenArchive: (ArchiveTarget) -> Unit,
) {
    val file = item.filePath?.let { File(it) }
    when {
        file != null && file.isDirectory -> onOpenFolder(file)
        isZipArchive(item.name, item.mimeType) -> onOpenArchive(
            ArchiveTarget(
                name = item.name,
                uri = item.uri,
                file = file?.takeIf { it.isFile },
            ),
        )
        isViewable(item.mimeType, item.name) -> onOpen(
            viewerSession(
                items.map { ViewerTarget(it.uri, it.name, it.mimeType, it.sizeBytes) },
                ViewerTarget(item.uri, item.name, item.mimeType, item.sizeBytes),
            ),
        )
        item.mimeType == null &&
            !item.name.contains('.') -> Toast.makeText(
            context,
            context.getString(R.string.open_in_browse),
            Toast.LENGTH_SHORT,
        ).show()
        else -> openExternalUri(context, item.uri, item.name, item.mimeType)
    }
}

@Composable
private fun BrowseList(
    prefs: Prefs,
    // Hoisted in DossiehApp: folder entries from categories/search land
    // here, and the clipboard Paste targets this folder.
    currentDirPath: String?,
    onDirChange: (File?) -> Unit,
    externalRefreshTick: Int,
    onBack: () -> Unit,
    onOpen: (ViewerSession) -> Unit,
    onOpenArchive: (ArchiveTarget) -> Unit,
    onClipboard: (items: List<OpItem>, move: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val roots = remember { BrowseRepository.roots(context) }
    val currentDir: File? = currentDirPath?.let { File(it) }
        ?.takeIf { it.isDirectory } ?: roots.firstOrNull()?.dir
    val root = roots.filter { candidate ->
        currentDir?.absolutePath?.startsWith(candidate.dir.absolutePath) == true
    }.maxByOrNull { it.dir.absolutePath.length } ?: roots.firstOrNull()
    fun setCurrentDir(dir: File?) {
        onDirChange(dir)
    }
    // Report the effective folder (root fallback included) upward so
    // Paste always targets the folder actually on screen.
    LaunchedEffect(currentDir) {
        if (currentDir != null &&
            currentDir.absolutePath != currentDirPath
        ) {
            onDirChange(currentDir)
        }
    }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var sortField by remember { mutableStateOf(prefs.sortField) }
    var sortAscending by remember { mutableStateOf(prefs.sortAscending) }
    val selection = remember { Selection() }
    var refreshTick by remember { mutableStateOf(0) }

    var selectionFolder by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentDirPath) {
        if (selectionFolder != null && selectionFolder != currentDirPath) {
            selection.clear()
        }
        selectionFolder = currentDirPath
    }

    LaunchedEffect(currentDir, sortField, sortAscending, refreshTick, externalRefreshTick) {
        val dir = currentDir ?: return@LaunchedEffect
        loading = true
        entries = BrowseRepository.list(dir, sortField, sortAscending)
        loading = false
    }

    BackHandler {
        if (selection.active) {
            selection.clear()
            return@BackHandler
        }
        val dir = currentDir
        val rootDir = root?.dir
        if (dir != null && rootDir != null &&
            dir.absolutePath != rootDir.absolutePath
        ) {
            setCurrentDir(dir.parentFile ?: rootDir)
        } else {
            onBack()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(
                count = entries.count {
                    it.file.absolutePath in selection.keys
                },
                onClose = { selection.clear() },
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                )
            }
            Text(
                text = stringResource(R.string.nav_browse),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        // Storage roots.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            roots.forEach { candidate ->
                val selected = candidate.dir.absolutePath ==
                    root?.dir?.absolutePath
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .clickable { setCurrentDir(candidate.dir) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = if (candidate.label == "internal") {
                            stringResource(R.string.browse_internal)
                        } else {
                            candidate.label
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else null,
                    )
                }
            }
        }
        Spacer(Modifier.size(6.dp))
        // Breadcrumbs from the root to the current folder.
        val crumbs = remember(currentDir, root) {
            val list = mutableListOf<File>()
            var cursor: File? = currentDir
            val rootPath = root?.dir?.absolutePath
            while (cursor != null) {
                list.add(0, cursor)
                if (cursor.absolutePath == rootPath) break
                cursor = cursor.parentFile
            }
            list
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            crumbs.forEachIndexed { index, dir ->
                if (index > 0) {
                    Text(
                        text = " › ",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (index == 0) {
                        if (root?.label == "internal") {
                            stringResource(R.string.browse_internal)
                        } else {
                            root?.label ?: dir.name
                        }
                    } else {
                        dir.name
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (index == crumbs.lastIndex) {
                        FontWeight.Bold
                    } else {
                        null
                    },
                    color = if (index == crumbs.lastIndex) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.clickable { setCurrentDir(dir) },
                )
            }
        }
        SortChips(sortField, sortAscending) { field, ascending ->
            sortField = field
            sortAscending = ascending
            prefs.sortField = field
            prefs.sortAscending = ascending
        }
        Spacer(Modifier.size(8.dp))
        when {
            loading -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            entries.isEmpty() -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (currentDir?.canRead() == true) {
                            stringResource(R.string.browse_empty)
                        } else {
                            stringResource(R.string.browse_no_access)
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (currentDir?.canRead() != true &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ) {
                        Spacer(Modifier.size(14.dp))
                        Button(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings
                                            .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }
                        }) {
                            Text(stringResource(R.string.browse_grant_access))
                        }
                    }
                }
            }
            else -> LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(entries, key = { it.file.absolutePath }) { entry ->
                    BrowseRow(
                        entry = entry,
                        selected = entry.file.absolutePath in selection.keys,
                        selectionActive = selection.active,
                        onLongClick = {
                            selection.start(entry.file.absolutePath)
                        },
                    ) {
                        if (selection.active) {
                            selection.toggle(entry.file.absolutePath)
                        } else if (entry.isDirectory) {
                            setCurrentDir(entry.file)
                        } else {
                            val mime = MimeTypeMap.getSingleton()
                                .getMimeTypeFromExtension(
                                    entry.file.extension.lowercase(),
                                )
                            if (isZipArchive(entry.file.name, mime)) {
                                onOpenArchive(
                                    ArchiveTarget(
                                        name = entry.file.name,
                                        uri = Uri.fromFile(entry.file),
                                        file = entry.file,
                                    ),
                                )
                            } else if (isViewable(mime, entry.file.name)) {
                                val all = entries.filter { !it.isDirectory }
                                    .map { e ->
                                        ViewerTarget(
                                            Uri.fromFile(e.file),
                                            e.file.name,
                                            MimeTypeMap.getSingleton()
                                                .getMimeTypeFromExtension(
                                                    e.file.extension.lowercase(),
                                                ),
                                            e.sizeBytes,
                                        )
                                    }
                                onOpen(
                                    viewerSession(
                                        all,
                                        ViewerTarget(
                                            Uri.fromFile(entry.file),
                                            entry.file.name,
                                            mime,
                                            entry.sizeBytes,
                                        ),
                                    ),
                                )
                            } else {
                                openFile(context, entry.file)
                            }
                        }
                    }
                }
            }
        }
        if (selection.active) {
            OpsBottomBar(
                selected = entries
                    .filter { it.file.absolutePath in selection.keys }
                    .map { OpItem.ofEntry(it) },
                totalCount = entries.size,
                onSelectAll = {
                    selection.selectAll(entries.map { it.file.absolutePath })
                },
                onClose = { selection.clear() },
                onDone = { refreshTick++ },
                onClipboard = onClipboard,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowseRow(
    entry: FileEntry,
    selected: Boolean = false,
    selectionActive: Boolean = false,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val ext = entry.file.extension.lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    val isVisual = mime?.startsWith("image/") == true ||
        mime?.startsWith("video/") == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionActive) {
            SelectionCheckbox(selected = selected)
            Spacer(Modifier.size(10.dp))
        }
        when {
            entry.isDirectory -> Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color(0xFFFEF3C7)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    tint = Color(0xFFD97706),
                )
            }
            isVisual && mime?.startsWith("video/") == true -> VideoThumbnail(
                uri = Uri.fromFile(entry.file),
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            isVisual -> AsyncImage(
                model = entry.file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            else -> {
                val (icon, tint, bg) = when {
                    isZipArchive(entry.file.name, mime) -> Triple(
                        Icons.Filled.Archive, Color(0xFFD97706),
                        Color(0xFFFEF3C7),
                    )
                    mime?.startsWith("audio/") == true -> Triple(
                        Icons.Filled.MusicNote, Color(0xFFD97706),
                        Color(0xFFFEF3C7),
                    )
                    mime == "application/pdf" -> Triple(
                        Icons.Filled.PictureAsPdf, Color(0xFFDC2626),
                        Color(0xFFFEE2E2),
                    )
                    else -> Triple(
                        Icons.AutoMirrored.Filled.InsertDriveFile,
                        Color(0xFF2563EB), Color(0xFFDBEAFE),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(bg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = tint)
                }
            }
        }
        Spacer(Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.file.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val date = if (entry.modifiedMillis > 0) {
                DateFormat.getDateInstance().format(Date(entry.modifiedMillis))
            } else {
                ""
            }
            Text(
                text = if (entry.isDirectory) {
                    val count = entry.childCount
                    if (count != null) {
                        stringResource(R.string.browse_items, count)
                    } else {
                        date
                    }
                } else {
                    Formatter.formatFileSize(context, entry.sizeBytes) +
                        if (date.isNotEmpty()) " · $date" else ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (entry.isDirectory) {
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
