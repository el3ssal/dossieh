package com.el3ssal.dossieh.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.el3ssal.dossieh.R
import com.el3ssal.dossieh.data.ConflictPolicy
import com.el3ssal.dossieh.data.FileOps
import com.el3ssal.dossieh.data.OpItem
import com.el3ssal.dossieh.data.OpKind
import com.el3ssal.dossieh.data.OpProgress
import com.el3ssal.dossieh.data.OpResult
import com.el3ssal.dossieh.data.TrashEntry
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Multi-selection state shared by browse / category / search lists. */
class Selection {
    var keys by mutableStateOf<Set<String>>(emptySet())
        private set
    val active: Boolean get() = keys.isNotEmpty()

    fun toggle(key: String) {
        keys = if (key in keys) keys - key else keys + key
    }

    fun start(key: String) {
        keys = keys + key
    }

    fun selectAll(all: Collection<String>) {
        keys = all.toSet()
    }

    fun clear() {
        keys = emptySet()
    }
}

@Composable
fun SelectionCheckbox(selected: Boolean, modifier: Modifier = Modifier) {
    Icon(
        if (selected) Icons.Filled.CheckCircle
        else Icons.Filled.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = modifier.size(26.dp),
    )
}

private fun needsAllFiles(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        !Environment.isExternalStorageManager()

private fun openAllFilesSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ),
        )
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            )
        }
    }
}

fun shareItems(context: Context, items: List<OpItem>) {
    val files = items.filter { !it.isDirectory }
    val droppedFolders = items.size - files.size
    if (files.isNotEmpty() && droppedFolders > 0) {
        Toast.makeText(
            context,
            context.getString(R.string.op_share_folders_dropped, droppedFolders),
            Toast.LENGTH_SHORT,
        ).show()
    }
    if (files.isEmpty()) {
        Toast.makeText(
            context, context.getString(R.string.op_share_folder), Toast.LENGTH_SHORT,
        ).show()
        return
    }
    runCatching {
        val uris = ArrayList<Uri>()
        files.forEach { item ->
            val uri = item.uri ?: item.file?.let { Uri.fromFile(it) }
            if (uri != null) uris += shareableUri(context, uri)
        }
        if (uris.isEmpty()) error("nothing to share")
        val mime = files.mapNotNull { it.mimeType }.distinct()
            .singleOrNull() ?: "*/*"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }.apply {
            clipData = ClipData.newRawUri(files.first().name, uris[0]).also { clip ->
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            intent, context.getString(R.string.action_share),
        ).apply {
            clipData = intent.clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(
            context, context.getString(R.string.op_failed), Toast.LENGTH_SHORT,
        ).show()
    }
}

/**
 * App-level copy/move clipboard (Ahmed's flow, replacing the destination
 * picker): Copy/Move parks the selection here, the user navigates to the
 * destination folder himself, then Paste drops it into that folder.
 * Survives navigation between screens/tabs; cleared on paste or cancel.
 */
data class OpsClipboard(val items: List<OpItem>, val move: Boolean)

/**
 * Rotation/process-death saver for the clipboard state: flattens each
 * [OpItem] to key/name/uri/file/mime/size/isDirectory (empty string =
 * null) so it can be reconstructed exactly. Empty list = no clipboard.
 */
val OpsClipboardStateSaver = listSaver<MutableState<OpsClipboard?>, Any>(
    save = { state ->
        val clipboard = state.value
        if (clipboard == null || clipboard.items.isEmpty()) {
            emptyList<Any>()
        } else {
            buildList<Any> {
                add(clipboard.move)
                add(clipboard.items.size)
                clipboard.items.forEach { item ->
                    add(item.key)
                    add(item.name)
                    add(item.uri?.toString() ?: "")
                    add(item.file?.absolutePath ?: "")
                    add(item.mimeType ?: "")
                    add(item.sizeBytes)
                    add(item.isDirectory)
                }
            }
        }
    },
    restore = { saved -> mutableStateOf(decodeClipboard(saved)) },
)

private fun decodeClipboard(saved: List<Any>): OpsClipboard? {
    if (saved.size < 2) return null
    val move = saved[0] as? Boolean ?: return null
    val count = (saved[1] as? Number)?.toInt() ?: return null
    if (count <= 0 || saved.size < 2 + count * 7) return null
    val items = (0 until count).map { index ->
        val base = 2 + index * 7
        val key = saved[base] as? String ?: return null
        val name = saved[base + 1] as? String ?: return null
        val uri = (saved[base + 2] as? String)?.takeIf { it.isNotEmpty() }
        val file = (saved[base + 3] as? String)?.takeIf { it.isNotEmpty() }
        val mime = (saved[base + 4] as? String)?.takeIf { it.isNotEmpty() }
        OpItem(
            key = key,
            name = name,
            uri = uri?.let { Uri.parse(it) },
            file = file?.let { File(it) },
            mimeType = mime,
            sizeBytes = (saved[base + 5] as? Number)?.toLong() ?: 0L,
            isDirectory = saved[base + 6] as? Boolean ?: false,
        )
    }
    return OpsClipboard(items, move)
}

/**
 * Top of a list screen while selecting: ONLY the selected count and a
 * close X (Ahmed's layout). Every action lives in [OpsBottomBar].
 */
@Composable
fun SelectionTopBar(count: Int, onClose: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.close),
                )
            }
            Text(
                text = stringResource(R.string.op_selected, count),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Bottom action bar while selecting: select all / copy / move / rename /
 * share / delete-to-trash. Copy/Move only park the selection on the
 * app-level clipboard via [onClipboard] (selection clears right after);
 * the actual paste happens from [ClipboardBar] in the destination
 * folder. Rename/delete keep their conflict-free dialogs, all-files
 * prompt, progress + cancel, consent-delete and honest summary here.
 * [onDone] reloads the host list.
 */
@Composable
fun OpsBottomBar(
    selected: List<OpItem>,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onClose: () -> Unit,
    onDone: () -> Unit,
    onClipboard: (items: List<OpItem>, move: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ops = remember { FileOps(context) }

    var renameOpen by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var allFilesOpen by remember { mutableStateOf(false) }
    var pendingGateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var progress by remember { mutableStateOf<OpProgress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var summary by remember { mutableStateOf<OpResult?>(null) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { outcome ->
        Toast.makeText(
            context,
            context.getString(
                if (outcome.resultCode == android.app.Activity.RESULT_OK) {
                    R.string.op_delete_consent_done
                } else {
                    R.string.op_delete_consent_declined
                },
            ),
            Toast.LENGTH_SHORT,
        ).show()
        onDone()
    }

    fun finish(result: OpResult) {
        progress = null
        job = null
        summary = result
        onDone()
        // Android scoped storage: some originals need explicit user
        // consent to delete (MediaStore.createDeleteRequest, API 30+).
        if (result.consentUris.isNotEmpty() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            runCatching {
                val pending = MediaStore.createDeleteRequest(
                    context.contentResolver, result.consentUris,
                )
                consentLauncher.launch(
                    IntentSenderRequest.Builder(pending.intentSender).build(),
                )
            }
        }
    }

    fun runDelete() {
        if (job?.isActive == true) return
        val items = selected
        job = scope.launch {
            finish(ops.moveToTrash(items) { progress = it })
        }
    }

    fun runRename(item: OpItem, newName: String) {
        if (job?.isActive == true) return
        job = scope.launch {
            val result = ops.rename(item, newName)
            finish(
                if (result.isSuccess) {
                    OpResult(1, 0, emptyList())
                } else {
                    OpResult(
                        0, 0,
                        listOf(
                            com.el3ssal.dossieh.data.OpFailure(
                                item.name,
                                result.exceptionOrNull()?.message
                                    ?: "rename failed",
                            ),
                        ),
                    )
                },
            )
        }
    }

    fun gate(action: () -> Unit) {
        if (needsAllFiles()) {
            pendingGateAction = action
            allFilesOpen = true
        } else {
            action()
        }
    }

    BackHandler { onClose() }

    // Stale selection keys (list reloaded under us) can leave selected
    // empty: hide the action row, but keep the dialogs below composed
    // so a progress/summary/consent flow is never unmounted mid-flight.
    if (selected.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected.size < totalCount) {
                    OpsAction(Icons.Filled.SelectAll, R.string.op_select_all) {
                        onSelectAll()
                    }
                }
                OpsAction(Icons.Filled.ContentCopy, R.string.op_copy) {
                    onClipboard(selected, false)
                    onClose()
                }
                OpsAction(Icons.AutoMirrored.Filled.DriveFileMove, R.string.op_move) {
                    onClipboard(selected, true)
                    onClose()
                }
                if (selected.size == 1) {
                    OpsAction(
                        Icons.Filled.DriveFileRenameOutline, R.string.op_rename,
                    ) {
                        gate { renameOpen = true }
                    }
                }
                OpsAction(Icons.Filled.Share, R.string.action_share) {
                    shareItems(context, selected)
                }
                OpsAction(Icons.Filled.Delete, R.string.op_delete) {
                    gate { deleteConfirm = true }
                }
            }
        }
    }

    if (renameOpen && selected.size == 1) {
        RenameDialog(
            item = selected.first(),
            onDismiss = { renameOpen = false },
            onRename = { newName ->
                renameOpen = false
                runRename(selected.first(), newName)
            },
        )
    }

    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { Text(stringResource(R.string.op_delete_title)) },
            text = {
                Text(stringResource(R.string.op_delete_body, selected.size))
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirm = false
                    runDelete()
                }) { Text(stringResource(R.string.op_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirm = false }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }

    if (allFilesOpen) {
        AllFilesDialog(
            onGrant = {
                allFilesOpen = false
                pendingGateAction = null
                openAllFilesSettings(context)
            },
            onContinueAnyway = {
                allFilesOpen = false
                pendingGateAction?.invoke()
                pendingGateAction = null
            },
            onDismiss = {
                allFilesOpen = false
                pendingGateAction = null
            },
        )
    }

    progress?.let { current ->
        ProgressDialog(current) { job?.cancel() }
    }

    summary?.let { result ->
        SummaryDialog(result) {
            summary = null
            onClose()
        }
    }
}

/**
 * Bottom bar shown while the clipboard holds items, on every screen:
 * item count with copy/move indication, Cancel, and Paste. Paste is
 * enabled only inside a browse folder ([destination] non-null);
 * elsewhere it is disabled with a hint to navigate to Browse first.
 * Paste reuses the conflict choice, all-files prompt, progress +
 * cancel, consent-delete and summary. The clipboard clears once the
 * summary is acknowledged (so the summary itself is not unmounted)
 * whenever anything actually landed (succeeded > 0, or a copy whose
 * original only awaits delete-consent) — retrying then would duplicate
 * the landed items, and the summary explains the failures. It is kept
 * only when nothing succeeded, so a fully failed/cancelled paste can
 * be retried or redirected. Cancel always clears. [onPasted]
 * refreshes the browse list.
 */
@Composable
fun ClipboardBar(
    clipboard: OpsClipboard,
    destination: File?,
    onClear: () -> Unit,
    onPasted: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ops = remember { FileOps(context) }

    var conflictFor by remember { mutableStateOf<File?>(null) }
    var conflictNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var allFilesOpen by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<OpProgress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var summary by remember { mutableStateOf<OpResult?>(null) }
    var clearAfterSummary by remember { mutableStateOf(false) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { outcome ->
        Toast.makeText(
            context,
            context.getString(
                if (outcome.resultCode == android.app.Activity.RESULT_OK) {
                    R.string.op_delete_consent_done
                } else {
                    R.string.op_delete_consent_declined
                },
            ),
            Toast.LENGTH_SHORT,
        ).show()
        onPasted()
    }

    fun finish(result: OpResult) {
        progress = null
        job = null
        summary = result
        clearAfterSummary = result.succeeded > 0 ||
            result.consentUris.isNotEmpty()
        onPasted()
        if (result.consentUris.isNotEmpty() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            runCatching {
                val pending = MediaStore.createDeleteRequest(
                    context.contentResolver, result.consentUris,
                )
                consentLauncher.launch(
                    IntentSenderRequest.Builder(pending.intentSender).build(),
                )
            }
        }
    }

    fun runPaste(destinationDir: File, policy: ConflictPolicy) {
        if (job?.isActive == true) return
        val items = clipboard.items
        val move = clipboard.move
        job = scope.launch {
            val result = ops.copyOrMove(
                items, destinationDir, move = move, policy = policy,
            ) { progress = it }
            finish(result)
        }
    }

    fun startPaste() {
        if (job?.isActive == true) return
        val destinationDir = destination ?: return
        val names = ops.conflicts(
            clipboard.items, destinationDir, move = clipboard.move,
        )
        if (names.isEmpty()) {
            runPaste(destinationDir, ConflictPolicy.KEEP_BOTH)
        } else {
            conflictNames = names
            conflictFor = destinationDir
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (clipboard.move) {
                            R.string.op_clipboard_move
                        } else {
                            R.string.op_clipboard_copy
                        },
                        clipboard.items.size,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (destination != null) {
                        stringResource(
                            R.string.op_paste_to,
                            if (destination.absolutePath ==
                                Environment.getExternalStorageDirectory()
                                    .absolutePath
                            ) {
                                stringResource(R.string.browse_internal)
                            } else {
                                destination.name
                            },
                        )
                    } else {
                        stringResource(R.string.op_paste_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.op_cancel))
            }
            Button(
                onClick = {
                    if (needsAllFiles()) {
                        allFilesOpen = true
                    } else {
                        startPaste()
                    }
                },
                enabled = destination != null && job == null &&
                    conflictFor == null && !allFilesOpen && summary == null,
            ) {
                Icon(
                    Icons.Filled.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.op_paste))
            }
        }
    }

    conflictFor?.let { destinationDir ->
        AlertDialog(
            onDismissRequest = { conflictFor = null },
            title = { Text(stringResource(R.string.op_conflict_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.op_conflict_body,
                        conflictNames.size,
                        conflictNames.take(5).joinToString("\n"),
                    ),
                )
            },
            confirmButton = {
                Column {
                    TextButton(onClick = {
                        conflictFor = null
                        runPaste(destinationDir, ConflictPolicy.KEEP_BOTH)
                    }) { Text(stringResource(R.string.op_keep_both)) }
                    TextButton(onClick = {
                        conflictFor = null
                        runPaste(destinationDir, ConflictPolicy.SKIP)
                    }) { Text(stringResource(R.string.op_skip)) }
                    TextButton(onClick = {
                        conflictFor = null
                        runPaste(destinationDir, ConflictPolicy.OVERWRITE)
                    }) { Text(stringResource(R.string.op_overwrite)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { conflictFor = null }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }

    if (allFilesOpen) {
        AllFilesDialog(
            onGrant = {
                allFilesOpen = false
                openAllFilesSettings(context)
            },
            onContinueAnyway = {
                allFilesOpen = false
                startPaste()
            },
            onDismiss = { allFilesOpen = false },
        )
    }

    progress?.let { current ->
        ProgressDialog(current) { job?.cancel() }
    }

    summary?.let { result ->
        SummaryDialog(result) {
            summary = null
            if (clearAfterSummary) {
                clearAfterSummary = false
                onClear()
            }
        }
    }
}

@Composable
private fun AllFilesDialog(
    onGrant: () -> Unit,
    onContinueAnyway: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.op_all_files_title)) },
        text = { Text(stringResource(R.string.op_all_files_body)) },
        confirmButton = {
            TextButton(onClick = onGrant) {
                Text(stringResource(R.string.browse_grant_access))
            }
        },
        dismissButton = {
            TextButton(onClick = onContinueAnyway) {
                Text(stringResource(R.string.op_continue_anyway))
            }
        },
    )
}

@Composable
private fun ProgressDialog(current: OpProgress, onCancel: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { /* cancel button only */ },
        title = {
            Text(
                stringResource(
                    when (current.kind) {
                        OpKind.COPY -> R.string.op_copying
                        OpKind.MOVE -> R.string.op_moving
                        OpKind.DELETE_TO_TRASH -> R.string.op_deleting
                        OpKind.RESTORE -> R.string.op_restoring
                        OpKind.DELETE_FOREVER -> R.string.op_deleting
                    },
                ),
            )
        },
        text = {
            Column {
                Text(
                    text = current.currentName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                val fraction = if (current.totalBytes > 0) {
                    (current.doneBytes.toFloat() / current.totalBytes)
                        .coerceIn(0f, 1f)
                } else {
                    null
                }
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${Formatter.formatFileSize(context, current.doneBytes)}" +
                            " / ${Formatter.formatFileSize(context, current.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = stringResource(
                        R.string.op_progress_items,
                        current.doneItems + 1, current.totalItems,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.op_cancel))
            }
        },
    )
}

@Composable
private fun SummaryDialog(result: OpResult, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.op_done_title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        R.string.op_summary,
                        result.succeeded, result.skipped, result.failures.size,
                    ),
                )
                if (result.cancelled) {
                    Text(stringResource(R.string.op_cancelled))
                }
                result.failures.take(8).forEach { failure ->
                    Text(
                        text = "• ${failure.name}: ${failure.reason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun OpsAction(icon: ImageVector, labelRes: Int, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(icon, contentDescription = stringResource(labelRes))
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun RenameDialog(
    item: OpItem,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
) {
    var name by remember(item.key) { mutableStateOf(item.name) }
    val invalid = name.isBlank() || name.contains('/') || name.contains('\\') ||
        name == "." || name == ".."
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.op_rename)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    isError = invalid,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (invalid) {
                    Text(
                        text = stringResource(R.string.op_rename_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onRename(name.trim()) },
                enabled = !invalid && name.trim() != item.name,
            ) { Text(stringResource(R.string.op_rename)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.op_cancel))
            }
        },
    )
}


// --------------------------------------------------------------------- trash

@Composable
fun TrashScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ops = remember { FileOps(context) }
    var entries by remember { mutableStateOf<List<TrashEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val selection = remember { Selection() }
    var progress by remember { mutableStateOf<OpProgress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var confirmForever by remember { mutableStateOf<List<TrashEntry>?>(null) }
    var summary by remember { mutableStateOf<OpResult?>(null) }

    fun reload() {
        scope.launch {
            loading = true
            entries = ops.trashEntries()
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        ops.purgeExpired()
        entries = ops.trashEntries()
        loading = false
    }
    BackHandler {
        if (selection.active) selection.clear() else onBack()
    }

    val selectedEntries = entries.filter { it.id in selection.keys }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(
                count = selectedEntries.size,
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
            Icon(
                Icons.Filled.RestoreFromTrash,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.size(10.dp))
            Text(
                text = stringResource(R.string.trash_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (entries.isNotEmpty() && !selection.active) {
                TextButton(onClick = { confirmForever = entries }) {
                    Text(stringResource(R.string.trash_empty_all))
                }
            }
        }
        Text(
            text = stringResource(R.string.trash_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))

        when {
            loading -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.CircularProgressIndicator() }
            entries.isEmpty() -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.trash_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                items(entries, key = { it.id }) { entry ->
                    val selected = entry.id in selection.keys
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                        .copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                            )
                            .clickable { selection.toggle(entry.id) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { selection.toggle(entry.id) },
                        )
                        Spacer(Modifier.size(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val deleted = DateFormat.getDateInstance()
                                .format(Date(entry.deletedAtMillis))
                            Text(
                                text = Formatter.formatFileSize(
                                    context, entry.sizeBytes,
                                ) + " · " + stringResource(
                                    R.string.trash_deleted_on, deleted,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            entry.originalPath?.let { path ->
                                Text(
                                    text = path,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selection.active && selectedEntries.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedEntries.size < entries.size) {
                        OpsAction(
                            Icons.Filled.SelectAll, R.string.op_select_all,
                        ) {
                            selection.selectAll(entries.map { it.id })
                        }
                    }
                    OpsAction(
                        Icons.Filled.RestoreFromTrash, R.string.trash_restore,
                    ) {
                        if (job?.isActive != true) {
                            val toRestore = selectedEntries
                            job = scope.launch {
                                summary = ops.restore(toRestore) {
                                    progress = it
                                }
                                progress = null
                                job = null
                                selection.clear()
                                reload()
                            }
                        }
                    }
                    OpsAction(
                        Icons.Filled.DeleteForever,
                        R.string.trash_delete_forever,
                    ) {
                        confirmForever = selectedEntries
                    }
                }
            }
        }
    }

    progress?.let { current ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.op_restoring)) },
            text = {
                Column {
                    Text(
                        text = current.currentName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = { job?.cancel() }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }

    confirmForever?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { confirmForever = null },
            title = { Text(stringResource(R.string.trash_delete_forever)) },
            text = {
                Text(
                    stringResource(
                        R.string.trash_delete_forever_body, toDelete.size,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmForever = null
                    if (job?.isActive != true) {
                        job = scope.launch {
                            summary = ops.deleteForever(toDelete)
                            job = null
                            selection.clear()
                            reload()
                        }
                    }
                }) { Text(stringResource(R.string.trash_delete_forever)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmForever = null }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }

    summary?.let { result ->
        AlertDialog(
            onDismissRequest = { summary = null },
            title = { Text(stringResource(R.string.op_done_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.op_summary,
                            result.succeeded, result.skipped,
                            result.failures.size,
                        ),
                    )
                    result.failures.take(8).forEach { failure ->
                        Text(
                            text = "• ${failure.name}: ${failure.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { summary = null }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}
