package com.el3ssal.dossieh.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import coil.compose.AsyncImage
import com.el3ssal.dossieh.R
import com.el3ssal.dossieh.data.Category
import com.el3ssal.dossieh.data.CategoryStats
import com.el3ssal.dossieh.data.MediaItem
import com.el3ssal.dossieh.data.MediaRepository
import com.el3ssal.dossieh.data.Prefs
import com.el3ssal.dossieh.ui.theme.DossiehTheme
import com.el3ssal.dossieh.ui.theme.DossiehThemeMode
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private sealed interface Screen {
    data object Home : Screen
    data class CategoryScreen(val category: Category) : Screen
    data object SettingsScreen : Screen
    data object SearchScreen : Screen
}

private const val PAGE_SIZE = 100

@Composable
fun DossiehApp() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var mediaGranted by remember { mutableStateOf(hasMediaPermission(context)) }
    var permissionAsked by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        permissionAsked = true
        mediaGranted = result.values.any { it } || hasMediaPermission(context)
    }

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    DossiehTheme(mode = themeMode) {
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when {
                    !mediaGranted -> PermissionScreen(
                        asked = permissionAsked,
                        onGrant = { permissionLauncher.launch(mediaPermissions()) },
                    )
                    screen is Screen.CategoryScreen ->
                        CategoryList(
                            category = (screen as Screen.CategoryScreen).category,
                            onBack = { screen = Screen.Home },
                        )
                    screen is Screen.SearchScreen -> SearchList(
                        onBack = { screen = Screen.Home },
                    )
                    screen is Screen.SettingsScreen -> SettingsList(
                        prefs = prefs,
                        themeMode = themeMode,
                        onThemeChange = {
                            themeMode = it
                            prefs.themeMode = it
                        },
                        onBack = { screen = Screen.Home },
                    )
                    else -> HomeScreen(
                        prefs = prefs,
                        onCategory = { screen = Screen.CategoryScreen(it) },
                        onSettings = { screen = Screen.SettingsScreen },
                        onSearch = { screen = Screen.SearchScreen },
                    )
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

private fun hasMediaPermission(context: Context): Boolean =
    mediaPermissions().any {
        ContextCompat.checkSelfPermission(context, it) ==
            PackageManager.PERMISSION_GRANTED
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
        Text(text = "🗂", style = MaterialTheme.typography.displayMedium)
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
    val icon: String,
    val iconBg: Color,
    val titleRes: Int,
)

private val CATEGORY_UI = listOf(
    CategoryUi(Category.IMAGES, "🖼", Color(0xFFFCE7F3), R.string.cat_images),
    CategoryUi(Category.VIDEOS, "🎬", Color(0xFFEDE9FE), R.string.cat_videos),
    CategoryUi(Category.AUDIO, "🎵", Color(0xFFFEF3C7), R.string.cat_audio),
    CategoryUi(Category.DOCUMENTS, "📄", Color(0xFFDBEAFE), R.string.cat_documents),
    CategoryUi(Category.DOWNLOADS, "⬇", Color(0xFFDCFCE7), R.string.cat_downloads),
    CategoryUi(Category.RECENT, "◷", Color(0xFFE0F2FE), R.string.cat_recent),
    // Apps is batch 3; shown honestly as coming soon, never with fake numbers.
    CategoryUi(null, "▦", Color(0xFFFFE4E6), R.string.cat_apps),
)

@Composable
private fun HomeScreen(
    prefs: Prefs,
    onCategory: (Category) -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onSettings) {
                    Text("⚙ ${stringResource(R.string.settings)}")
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
                Text(
                    text = "🔍  ${stringResource(R.string.search_hint)}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { StorageCard() }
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
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun StorageCard() {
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
            Row(modifier = Modifier.fillMaxWidth()) {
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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(
                            if (total > 0) used.toFloat() / total else 0f,
                        )
                        .height(10.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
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
        modifier = Modifier.clickable(enabled = ui.category != null, onClick = onClick),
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
                Text(text = ui.icon, style = MaterialTheme.typography.titleLarge)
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
private fun CategoryList(category: Category, onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { MediaRepository(context.contentResolver) }
    val items = remember(category) { mutableStateListOf<MediaItem>() }
    var loading by remember(category) { mutableStateOf(true) }
    var endReached by remember(category) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    fun loadNext() {
        if (loading && items.isNotEmpty()) return
        if (endReached) return
        loading = true
        scope.launch {
            val page = repository.page(category, offset = items.size, limit = PAGE_SIZE)
            if (page.size < PAGE_SIZE) endReached = true
            items.addAll(page)
            loading = false
        }
    }

    LaunchedEffect(category) { loadNext() }
    LaunchedEffect(listState, items.size) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= items.size - 30
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd && items.isNotEmpty()) loadNext()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("‹ ${stringResource(R.string.back)}")
            }
            Text(
                text = stringResource(
                    CATEGORY_UI.first { it.category == category }.titleRes,
                ),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        if (items.isEmpty() && !loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.empty_category),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(items, key = { it.uri.toString() }) { item ->
                    MediaRow(item)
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
    }
}

@Composable
private fun MediaRow(item: MediaItem) {
    val context = LocalContext.current
    val isVisual = item.mimeType?.startsWith("image/") == true ||
        item.mimeType?.startsWith("video/") == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isVisual) {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when {
                        item.mimeType?.startsWith("audio/") == true -> "🎵"
                        item.mimeType == "application/pdf" -> "📕"
                        else -> "📄"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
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
                text = "${Formatter.formatFileSize(context, item.sizeBytes)}" +
                    if (date.isNotEmpty()) " · $date" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ----------------------------------------------------------------- settings

@Composable
private fun SettingsList(
    prefs: Prefs,
    themeMode: DossiehThemeMode?,
    onThemeChange: (DossiehThemeMode?) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var language by remember { mutableStateOf(prefs.language) }
    var allFiles by remember { mutableStateOf(hasAllFilesAccess()) }

    // Re-check all-files access when returning from Android settings.
    LaunchedEffect(Unit) { allFiles = hasAllFilesAccess() }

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
                TextButton(onClick = onBack) {
                    Text("‹ ${stringResource(R.string.back)}")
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
            OptionRow(
                label = stringResource(R.string.theme_system),
                selected = themeMode == null,
            ) { onThemeChange(null) }
            OptionRow(
                label = stringResource(R.string.theme_light),
                selected = themeMode == DossiehThemeMode.LIGHT,
            ) { onThemeChange(DossiehThemeMode.LIGHT) }
            OptionRow(
                label = stringResource(R.string.theme_dark),
                selected = themeMode == DossiehThemeMode.DARK,
            ) { onThemeChange(DossiehThemeMode.DARK) }
            OptionRow(
                label = stringResource(R.string.theme_amoled),
                selected = themeMode == DossiehThemeMode.AMOLED,
            ) { onThemeChange(DossiehThemeMode.AMOLED) }
        }
        item {
            SettingsHeader(stringResource(R.string.settings_language))
            OptionRow(
                label = stringResource(R.string.language_system),
                selected = language == null,
            ) {
                language = null
                prefs.language = null
                (context as? Activity)?.recreate()
            }
            OptionRow(
                label = stringResource(R.string.language_arabic),
                selected = language == "ar",
            ) {
                language = "ar"
                prefs.language = "ar"
                (context as? Activity)?.recreate()
            }
            OptionRow(
                label = stringResource(R.string.language_english),
                selected = language == "en",
            ) {
                language = "en"
                prefs.language = "en"
                (context as? Activity)?.recreate()
            }
        }
        item {
            SettingsHeader(stringResource(R.string.perm_all_files_title))
            Text(
                text = stringResource(R.string.perm_all_files_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            if (allFiles) {
                Text(
                    text = stringResource(R.string.perm_all_files_on),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Button(onClick = { openAllFilesSettings(context) }) {
                    Text(stringResource(R.string.perm_all_files_grant))
                }
            }
            Spacer(Modifier.height(24.dp))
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
private fun SearchList(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { MediaRepository(context.contentResolver) }
    var query by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<MediaItem>() }
    var loading by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    LaunchedEffect(query) {
        results.clear()
        endReached = false
        if (query.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        delay(120)
        val page = repository.search(query, offset = 0, limit = PAGE_SIZE)
        results.addAll(page)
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
                scope.launch {
                    val page = repository.search(
                        query, offset = results.size, limit = PAGE_SIZE,
                    )
                    if (page.size < PAGE_SIZE) endReached = true
                    results.addAll(page)
                    loading = false
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("‹ ${stringResource(R.string.back)}")
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
            )
        }
        when {
            query.isNotBlank() && results.isEmpty() && !loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.search_empty, query),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(results, key = { it.uri.toString() }) { item ->
                    MediaRow(item)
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
    }
}
