package com.el3ssal.dossieh.ui

import android.net.Uri
import android.os.Environment
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.el3ssal.dossieh.R
import com.el3ssal.dossieh.data.ArchiveEntryInfo
import com.el3ssal.dossieh.data.ArchiveError
import com.el3ssal.dossieh.data.ArchiveException
import com.el3ssal.dossieh.data.ArchiveRepository
import com.el3ssal.dossieh.data.ExtractResult
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A zip opened inside Dossieh. Source is a real [file] when one is
 * known (browse, or a resolved MediaStore path), else a content [uri]
 * whose stream is copied to cache for reading. Non-zip archives
 * (rar/7z/…) never reach here — they keep external routing.
 */
data class ArchiveTarget(
    val name: String,
    val uri: Uri?,
    val file: File?,
)

/**
 * Rotation/process-death saver for the open-archive state:
 * name/uri/file (empty string = null); empty list = no archive open.
 */
val ArchiveTargetStateSaver = listSaver<MutableState<ArchiveTarget?>, Any>(
    save = { state ->
        val target = state.value
        if (target == null) {
            emptyList<Any>()
        } else {
            listOf<Any>(
                target.name,
                target.uri?.toString() ?: "",
                target.file?.absolutePath ?: "",
            )
        }
    },
    restore = { saved ->
        mutableStateOf(
            if (saved.size < 3) {
                null
            } else {
                val name = saved[0] as? String
                val uri = (saved[1] as? String)?.takeIf { it.isNotEmpty() }
                val file = (saved[2] as? String)?.takeIf { it.isNotEmpty() }
                name?.let {
                    ArchiveTarget(
                        name = it,
                        uri = uri?.let { value -> Uri.parse(value) },
                        file = file?.let { value -> File(value) },
                    )
                }
            },
        )
    },
)

/** True only for real .zip files (APK/EPUB are zip containers, not zips). */
fun isZipArchive(name: String, mimeType: String?): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext == "zip" ||
        (ext.isEmpty() && (mimeType == "application/zip" ||
            mimeType == "application/x-zip-compressed"))
}

private fun archiveErrorRes(error: Throwable): Int =
    when ((error as? ArchiveException)?.error) {
        ArchiveError.INVALID -> R.string.archive_invalid
        ArchiveError.TOO_MANY_ENTRIES -> R.string.archive_too_many
        ArchiveError.TOO_LARGE -> R.string.archive_too_large
        ArchiveError.UNSAFE_PATH -> R.string.archive_unsafe
        ArchiveError.IO, null -> R.string.archive_failed
    }

/**
 * In-app archive screen: entries with name/size/folder-or-file,
 * extract-all to a new folder beside the archive, and tap an entry to
 * open it (extracted to cache; internal viewer when viewable, else
 * another app — APK entries keep the installer routing).
 */
@Composable
fun ArchiveScreen(
    target: ArchiveTarget,
    onBack: () -> Unit,
    onOpen: (ViewerSession) -> Unit,
    onOpenFolder: (File) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { ArchiveRepository(context) }

    var zipFile by remember(target) { mutableStateOf<File?>(null) }
    var entries by remember(target) {
        mutableStateOf<List<ArchiveEntryInfo>?>(null)
    }
    var loadError by remember(target) { mutableStateOf<Int?>(null) }
    var extracting by remember { mutableStateOf(false) }
    var extractProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var extractJob by remember { mutableStateOf<Job?>(null) }
    var extracted by remember { mutableStateOf<ExtractResult?>(null) }
    var openingEntry by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(target) {
        try {
            val prepared = repository.prepare(target.file, target.uri)
            zipFile = prepared
            entries = repository.list(prepared)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            loadError = archiveErrorRes(error)
        }
    }
    // A cache copy of a uri-only archive dies with the screen.
    DisposableEffect(target) {
        onDispose {
            zipFile?.takeIf { repository.isCacheCopy(it) }?.delete()
        }
    }
    BackHandler { onBack() }

    fun extractAll() {
        val zip = zipFile ?: return
        extracting = true
        extractProgress = null
        extractJob = scope.launch {
            try {
                val fallback = context.getExternalFilesDir(
                    Environment.DIRECTORY_DOWNLOADS,
                ) ?: context.filesDir
                extracted = repository.extractAll(
                    zipFile = zip,
                    archiveName = target.name,
                    preferredParent = target.file?.parentFile,
                    fallbackParent = fallback,
                ) { done, total, _ ->
                    extractProgress = done to total
                }
            } catch (cancel: CancellationException) {
                Toast.makeText(
                    context,
                    context.getString(R.string.op_cancelled),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (error: Exception) {
                Toast.makeText(
                    context,
                    context.getString(archiveErrorRes(error)),
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                extracting = false
                extractJob = null
                extractProgress = null
            }
        }
    }

    fun openEntry(entry: ArchiveEntryInfo) {
        val zip = zipFile ?: return
        if (entry.isDirectory || openingEntry != null) return
        openingEntry = entry.name
        scope.launch {
            try {
                val file = repository.extractEntry(zip, entry.name)
                val mime = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(file.extension.lowercase())
                if (isViewable(mime, file.name)) {
                    onOpen(
                        ViewerSession(
                            listOf(
                                ViewerTarget(
                                    Uri.fromFile(file), file.name, mime,
                                    file.length(),
                                ),
                            ),
                            index = 0,
                        ),
                    )
                } else {
                    openExternalUri(context, Uri.fromFile(file), file.name, mime)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Toast.makeText(
                    context,
                    context.getString(archiveErrorRes(error)),
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                openingEntry = null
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
                    .background(Color(0xFFFEF3C7)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Archive,
                    contentDescription = null,
                    tint = Color(0xFFD97706),
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.size(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = target.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                entries?.let { list ->
                    Text(
                        text = stringResource(R.string.browse_items, list.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        when {
            loadError != null -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(loadError!!),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            entries == null -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            entries!!.isEmpty() -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.archive_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                itemsIndexed(
                    entries!!,
                    key = { index, entry -> "$index:${entry.name}" },
                ) { _, entry ->
                    ArchiveEntryRow(
                        entry = entry,
                        opening = openingEntry == entry.name,
                        onClick = { openEntry(entry) },
                    )
                }
            }
        }

        if (entries?.isNotEmpty() == true) {
            Button(
                onClick = { extractAll() },
                enabled = !extracting && zipFile != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(
                    Icons.Filled.Unarchive,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.archive_extract_all))
            }
        }
    }

    if (extracting) {
        AlertDialog(
            onDismissRequest = { /* cancel button only */ },
            title = { Text(stringResource(R.string.archive_extracting)) },
            text = {
                Column {
                    val progress = extractProgress
                    if (progress != null && progress.second > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (progress.first.toFloat() / progress.second)
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(
                                R.string.op_progress_items,
                                progress.first, progress.second,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { extractJob?.cancel() }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }

    extracted?.let { result ->
        AlertDialog(
            onDismissRequest = { extracted = null },
            title = { Text(stringResource(R.string.op_done_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.archive_extracted,
                            result.extracted, result.folder.absolutePath,
                        ),
                    )
                    if (result.skippedUnsafe > 0) {
                        Text(
                            text = stringResource(
                                R.string.archive_skipped_unsafe,
                                result.skippedUnsafe,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val folder = result.folder
                    extracted = null
                    onOpenFolder(folder)
                }) { Text(stringResource(R.string.archive_open_folder)) }
            },
            dismissButton = {
                TextButton(onClick = { extracted = null }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

@Composable
private fun ArchiveEntryRow(
    entry: ArchiveEntryInfo,
    opening: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !entry.isDirectory, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    if (entry.isDirectory) {
                        Color(0xFFFEF3C7)
                    } else {
                        Color(0xFFDBEAFE)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (entry.isDirectory) {
                    Icons.Filled.Folder
                } else {
                    Icons.AutoMirrored.Filled.InsertDriveFile
                },
                contentDescription = null,
                tint = if (entry.isDirectory) {
                    Color(0xFFD97706)
                } else {
                    Color(0xFF2563EB)
                },
            )
        }
        Spacer(Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name.trimEnd('/'),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (entry.isDirectory) {
                    stringResource(R.string.archive_folder)
                } else if (entry.sizeBytes >= 0) {
                    Formatter.formatFileSize(context, entry.sizeBytes)
                } else {
                    "—"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (opening) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp))
        }
    }
}
