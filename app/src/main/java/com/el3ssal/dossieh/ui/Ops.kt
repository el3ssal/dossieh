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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.el3ssal.dossieh.data.BrowseRepository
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

private enum class PendingOp { COPY, MOVE, DELETE, RENAME }

/**
 * Selection count bar + operations (copy/move/rename/share/delete-to-trash)
 * with folder picker, conflict choice, all-files prompt, progress + cancel,
 * and an honest partial-success summary. [onDone] reloads the host list.
 */
@Composable
fun OpsBar(
    selected: List<OpItem>,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onClose: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ops = remember { FileOps(context) }

    var pickerFor by remember { mutableStateOf<PendingOp?>(null) }
    var conflictFor by remember { mutableStateOf<Pair<PendingOp, File>?>(null) }
    var conflictNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var allFilesFor by remember { mutableStateOf<PendingOp?>(null) }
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

    fun runCopyMove(op: PendingOp, destination: File, policy: ConflictPolicy) {
        val items = selected
        job = scope.launch {
            val result = ops.copyOrMove(
                items, destination, move = op == PendingOp.MOVE, policy = policy,
            ) { progress = it }
            finish(result)
        }
    }

    fun startCopyMove(op: PendingOp, destination: File) {
        val names = ops.conflicts(selected, destination)
        if (names.isEmpty()) {
            runCopyMove(op, destination, ConflictPolicy.KEEP_BOTH)
        } else {
            conflictNames = names
            conflictFor = op to destination
        }
    }

    fun runDelete() {
        val items = selected
        job = scope.launch {
            finish(ops.moveToTrash(items) { progress = it })
        }
    }

    fun gate(op: PendingOp, action: () -> Unit) {
        if (needsAllFiles()) {
            pendingGateAction = action
            allFilesFor = op
        } else {
            action()
        }
    }

    BackHandler { onClose() }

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
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.close),
                )
            }
            Text(
                text = stringResource(R.string.op_selected, selected.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.size(4.dp))
            if (selected.size < totalCount) {
                IconButton(onClick = onSelectAll) {
                    Icon(
                        Icons.Filled.SelectAll,
                        contentDescription = stringResource(R.string.op_select_all),
                    )
                }
            }
            OpsAction(Icons.Filled.ContentCopy, R.string.op_copy) {
                gate(PendingOp.COPY) { pickerFor = PendingOp.COPY }
            }
            OpsAction(Icons.AutoMirrored.Filled.DriveFileMove, R.string.op_move) {
                gate(PendingOp.MOVE) { pickerFor = PendingOp.MOVE }
            }
            if (selected.size == 1) {
                OpsAction(
                    Icons.Filled.DriveFileRenameOutline, R.string.op_rename,
                ) {
                    gate(PendingOp.RENAME) { renameOpen = true }
                }
            }
            OpsAction(Icons.Filled.Share, R.string.action_share) {
                shareItems(context, selected)
            }
            OpsAction(Icons.Filled.Delete, R.string.op_delete) {
                gate(PendingOp.DELETE) { deleteConfirm = true }
            }
        }
    }

    pickerFor?.let { op ->
        FolderPickerDialog(
            titleRes = if (op == PendingOp.COPY) R.string.op_copy_to
            else R.string.op_move_to,
            onDismiss = { pickerFor = null },
            onPick = { destination ->
                pickerFor = null
                startCopyMove(op, destination)
            },
        )
    }

    conflictFor?.let { (op, destination) ->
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
                        runCopyMove(op, destination, ConflictPolicy.KEEP_BOTH)
                    }) { Text(stringResource(R.string.op_keep_both)) }
                    TextButton(onClick = {
                        conflictFor = null
                        runCopyMove(op, destination, ConflictPolicy.SKIP)
                    }) { Text(stringResource(R.string.op_skip)) }
                    TextButton(onClick = {
                        conflictFor = null
                        runCopyMove(op, destination, ConflictPolicy.OVERWRITE)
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

    if (renameOpen && selected.size == 1) {
        RenameDialog(
            item = selected.first(),
            onDismiss = { renameOpen = false },
            onRename = { newName ->
                renameOpen = false
                val item = selected.first()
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

    allFilesFor?.let {
        AlertDialog(
            onDismissRequest = { allFilesFor = null },
            title = { Text(stringResource(R.string.op_all_files_title)) },
            text = { Text(stringResource(R.string.op_all_files_body)) },
            confirmButton = {
                TextButton(onClick = {
                    allFilesFor = null
                    openAllFilesSettings(context)
                }) { Text(stringResource(R.string.browse_grant_access)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    allFilesFor = null
                    pendingGateAction?.invoke()
                    pendingGateAction = null
                }) { Text(stringResource(R.string.op_continue_anyway)) }
            },
        )
    }

    progress?.let { current ->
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
                TextButton(onClick = { job?.cancel() }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }

    summary?.let { result ->
        AlertDialog(
            onDismissRequest = { summary = null; onClose() },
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
                TextButton(onClick = { summary = null; onClose() }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

// Holds the action waiting behind the all-files prompt (single OpsBar at a time).
private var pendingGateAction: (() -> Unit)? = null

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

/** Folder picker over storage roots, for copy/move destinations. */
@Composable
fun FolderPickerDialog(
    titleRes: Int,
    onDismiss: () -> Unit,
    onPick: (File) -> Unit,
) {
    val context = LocalContext.current
    val roots = remember { BrowseRepository.roots(context) }
    var current by remember { mutableStateOf(roots.firstOrNull()?.dir) }
    var folders by remember { mutableStateOf<List<File>>(emptyList()) }
    var newFolderOpen by remember { mutableStateOf(false) }

    LaunchedEffect(current) {
        val dir = current
        folders = if (dir == null) {
            emptyList()
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dir.listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.sortedBy { it.name.lowercase() }
                    ?: emptyList()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    roots.forEach { root ->
                        val selected = current?.absolutePath
                            ?.startsWith(root.dir.absolutePath) == true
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
                                .clickable { current = root.dir }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (root.label == "internal") {
                                    stringResource(R.string.browse_internal)
                                } else {
                                    root.label
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = current?.absolutePath ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val parent = current?.parentFile
                val atRoot = roots.any { it.dir.absolutePath == current?.absolutePath }
                if (parent != null && !atRoot) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { current = parent }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(stringResource(R.string.op_parent_folder))
                    }
                    HorizontalDivider()
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(folders, key = { it.absolutePath }) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { current = folder }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.size(10.dp))
                            Text(
                                text = folder.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                TextButton(onClick = { newFolderOpen = true }) {
                    Text(stringResource(R.string.op_new_folder))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { current?.let(onPick) },
                enabled = current != null,
            ) { Text(stringResource(R.string.op_pick_here)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.op_cancel))
            }
        },
    )

    if (newFolderOpen) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolderOpen = false },
            title = { Text(stringResource(R.string.op_new_folder)) },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = folderName.trim()
                        val parentDir = current
                        if (name.isNotEmpty() && !name.contains('/') &&
                            parentDir != null
                        ) {
                            val created = File(parentDir, name)
                            if (created.mkdirs() || created.isDirectory) {
                                current = created
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.op_failed),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                        newFolderOpen = false
                    },
                ) { Text(stringResource(R.string.op_create)) }
            },
            dismissButton = {
                TextButton(onClick = { newFolderOpen = false }) {
                    Text(stringResource(R.string.op_cancel))
                }
            },
        )
    }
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

        if (selection.active) {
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
                    IconButton(onClick = { selection.clear() }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.op_selected, selectedEntries.size,
                        ),
                        fontWeight = FontWeight.Bold,
                    )
                    if (selectedEntries.size < entries.size) {
                        IconButton(
                            onClick = {
                                selection.selectAll(entries.map { it.id })
                            },
                        ) {
                            Icon(
                                Icons.Filled.SelectAll,
                                contentDescription = stringResource(
                                    R.string.op_select_all,
                                ),
                            )
                        }
                    }
                    OpsAction(Icons.Filled.RestoreFromTrash, R.string.trash_restore) {
                        val toRestore = selectedEntries
                        job = scope.launch {
                            summary = ops.restore(toRestore) { progress = it }
                            progress = null
                            selection.clear()
                            reload()
                        }
                    }
                    OpsAction(Icons.Filled.DeleteForever, R.string.trash_delete_forever) {
                        confirmForever = selectedEntries
                    }
                }
            }
        }

        when {
            loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.CircularProgressIndicator() }
            entries.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.trash_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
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
                    scope.launch {
                        summary = ops.deleteForever(toDelete)
                        selection.clear()
                        reload()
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
