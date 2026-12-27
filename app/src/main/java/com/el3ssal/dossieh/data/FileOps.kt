package com.el3ssal.dossieh.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * One thing an operation can act on: a real path (browse) or a MediaStore
 * content item (category/search). A content item may also resolve to a path.
 */
data class OpItem(
    val key: String,
    val name: String,
    val uri: Uri?,
    val file: File?,
    val mimeType: String?,
    val sizeBytes: Long,
    val isDirectory: Boolean,
) {
    companion object {
        fun ofMedia(item: MediaItem): OpItem = OpItem(
            key = item.uri.toString(),
            name = item.name,
            uri = item.uri,
            // Keep the resolved path: folder entries (and fast-path
            // copies/trash of files) need it; dropping it made folder
            // copy/trash stream a directory URI as if it were a file.
            file = item.filePath?.let { File(it) }?.takeIf { it.exists() },
            mimeType = item.mimeType,
            sizeBytes = item.sizeBytes,
            // Folder entries leaking into Downloads/Recent/search are
            // folders for share/trash purposes too, not zero-byte files.
            isDirectory = item.isDirectory,
        )

        fun ofEntry(entry: FileEntry): OpItem = OpItem(
            key = entry.file.absolutePath,
            name = entry.file.name,
            uri = Uri.fromFile(entry.file),
            file = entry.file,
            mimeType = null,
            sizeBytes = entry.sizeBytes,
            isDirectory = entry.isDirectory,
        )
    }
}

enum class ConflictPolicy { KEEP_BOTH, SKIP, OVERWRITE }

enum class OpKind { COPY, MOVE, DELETE_TO_TRASH, RESTORE, DELETE_FOREVER }

data class OpFailure(val name: String, val reason: String)

data class OpResult(
    val succeeded: Int,
    val skipped: Int,
    val failures: List<OpFailure>,
    val cancelled: Boolean = false,
    /** MediaStore items Android will only delete after user consent. */
    val consentUris: List<Uri> = emptyList(),
)

data class OpProgress(
    val kind: OpKind,
    val currentName: String,
    val doneItems: Int,
    val totalItems: Int,
    val doneBytes: Long,
    val totalBytes: Long,
)

data class TrashEntry(
    val id: String,
    val name: String,
    val originalPath: String?,
    val deletedAtMillis: Long,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val mimeType: String?,
    val payload: File,
)

private const val TRASH_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000

/** Source copied to trash/destination but Android needs consent to delete it. */
private class ConsentNeededException(val uri: Uri) :
    IOException("Android needs your permission to delete the original")

/**
 * File operations + 30-day trash (batch 2 piece 2). Everything runs on IO,
 * reports byte progress, honours coroutine cancellation between chunks, and
 * returns per-file failures instead of pretending partial success is total.
 *
 * Safety rules (review fixes): copies land in a staging sibling (.part /
 * temp tree), are size-verified, then swapped into place — a cancel or
 * failure never leaves a partial file under the real name, and overwrite
 * never destroys the old file before the new one is complete. Trash meta
 * is written before the source is touched. Symlinks are never followed.
 * All trash operations share one mutex.
 */
class FileOps(private val context: Context) {

    private val resolver get() = context.contentResolver
    private val trashRoot: File get() = File(context.filesDir, "trash")

    companion object {
        /** One lock for every FileOps instance: trash ops never interleave. */
        private val mutex = Mutex()
    }

    // ------------------------------------------------------------- resolving

    /** Real path behind a MediaStore item, when Android exposes one. */
    fun resolvePath(item: OpItem): File? {
        item.file?.let { return it }
        val uri = item.uri ?: return null
        if (uri.scheme == "file") return uri.path?.let { File(it) }
        return runCatching {
            @Suppress("DEPRECATION")
            resolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null, null, null,
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                if (idx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(idx)?.let { File(it) }
                } else {
                    null
                }
            }
        }.getOrNull()?.takeIf { it.exists() }
    }

    private fun openInput(item: OpItem, path: File?): InputStream? =
        path?.inputStream() ?: item.uri?.let { resolver.openInputStream(it) }

    // -------------------------------------------------------- path utilities

    /** Canonical form (symlinks resolved) with a safe fallback. */
    private fun canonical(file: File): File =
        runCatching { file.canonicalFile }.getOrElse { file.absoluteFile }

    /** True when [child] is [parent] itself or lives inside it. */
    private fun isSameOrInside(child: File, parent: File): Boolean {
        val childPath = canonical(child).path
        val parentPath = canonical(parent).path
        return childPath == parentPath ||
            childPath.startsWith(parentPath + File.separator)
    }

    /** lstat-based symlink test; never follows the link. */
    private fun isSymlink(file: File): Boolean = runCatching {
        val mode = Os.lstat(file.absolutePath).st_mode
        (mode and OsConstants.S_IFMT) == OsConstants.S_IFLNK
    }.getOrDefault(false)

    /** Exists as a directory entry, even a broken symlink. */
    private fun lexists(file: File): Boolean =
        file.exists() || isSymlink(file)

    private fun isRealDirectory(file: File): Boolean =
        !isSymlink(file) && file.isDirectory

    private fun linkSize(file: File): Long = runCatching {
        Os.lstat(file.absolutePath).st_size
    }.getOrDefault(0L)

    /**
     * Size of a file/tree without following symlinks.
     * Throws when a directory cannot be listed, so a copy is never
     * verified against a silently-undercounted source.
     */
    private fun walkSize(file: File): Long = when {
        isSymlink(file) -> linkSize(file)
        file.isDirectory -> {
            val children = file.listFiles()
                ?: throw IOException("cannot list folder: ${file.name}")
            children.sumOf { walkSize(it) }
        }
        else -> file.length()
    }

    private fun totalSize(item: OpItem, path: File?): Long = when {
        path != null -> walkSize(path)
        else -> item.sizeBytes
    }

    /** Best-effort size for progress totals; never aborts the batch. */
    private fun progressSize(item: OpItem, path: File?): Long =
        runCatching { totalSize(item, path) }.getOrDefault(item.sizeBytes)

    /**
     * Drop duplicates and items already covered by a selected ancestor
     * folder, so a folder and its child are never processed twice.
     */
    private fun pruneSelection(
        resolved: List<Pair<OpItem, File?>>,
    ): List<Pair<OpItem, File?>> {
        val seen = mutableSetOf<String>()
        val deduped = resolved.filter { (item, path) ->
            val id = path?.let { canonical(it).path } ?: item.key
            seen.add(id)
        }
        val folders = deduped.mapNotNull { (item, path) ->
            path?.takeIf { item.isDirectory || isRealDirectory(it) }
        }
        return deduped.filter { (_, path) ->
            path == null || folders.none { folder ->
                canonical(folder).path != canonical(path).path &&
                    isSameOrInside(path, folder)
            }
        }
    }

    // ------------------------------------------------------------------ copy

    suspend fun copyOrMove(
        items: List<OpItem>,
        destinationDir: File,
        move: Boolean,
        policy: ConflictPolicy,
        onProgress: (OpProgress) -> Unit,
    ): OpResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            copyOrMoveLocked(items, destinationDir, move, policy, onProgress)
        }
    }

    private suspend fun copyOrMoveLocked(
        items: List<OpItem>,
        destinationDir: File,
        move: Boolean,
        policy: ConflictPolicy,
        onProgress: (OpProgress) -> Unit,
    ): OpResult {
        val kind = if (move) OpKind.MOVE else OpKind.COPY
        val all = items.map { it to resolvePath(it) }
        val resolved = pruneSelection(all)
        var skipped = all.size - resolved.size
        val totalBytes = resolved.sumOf { (item, path) -> progressSize(item, path) }
        var doneBytes = 0L
        var succeeded = 0
        val failures = mutableListOf<OpFailure>()
        val consentUris = mutableListOf<Uri>()
        val scanPaths = mutableListOf<String>()
        fun emit(index: Int, name: String) =
            onProgress(OpProgress(kind, name, index, resolved.size, doneBytes, totalBytes))
        return try {
            resolved.forEachIndexed { index, (item, path) ->
                currentCoroutineContext().ensureActive()
                emit(index, item.name)
                val itemBytes = progressSize(item, path)
                try {
                    // A folder without a real path cannot be copied by
                    // streaming its content URI; fail this item only,
                    // before anything is read or deleted.
                    if (item.isDirectory && path == null) {
                        throw IOException("folder path unavailable")
                    }
                    // A folder can never go into itself or its own subtree
                    // (canonical check, so symlinked destinations count too).
                    if (path != null && isRealDirectory(path) &&
                        isSameOrInside(destinationDir, path)
                    ) {
                        throw IOException("cannot copy a folder into itself")
                    }
                    var target = File(destinationDir, item.name)
                    // Onto itself: a move is a no-op (never an
                    // overwrite); a copy with keep-both duplicates into
                    // a unique name, other policies skip.
                    if (path != null && lexists(target) &&
                        canonical(target).path == canonical(path).path
                    ) {
                        if (!move && policy == ConflictPolicy.KEEP_BOTH) {
                            target = uniqueFile(target)
                        } else {
                            skipped++
                            doneBytes += itemBytes
                            emit(index, item.name)
                            return@forEachIndexed
                        }
                    }
                    if (lexists(target)) {
                        when (policy) {
                            ConflictPolicy.SKIP -> {
                                skipped++
                                doneBytes += itemBytes
                                emit(index, item.name)
                                return@forEachIndexed
                            }
                            ConflictPolicy.KEEP_BOTH -> target = uniqueFile(target)
                            // OVERWRITE is handled by the staging swap below:
                            // the old file survives until the copy verifies.
                            ConflictPolicy.OVERWRITE -> Unit
                        }
                    }
                    ensureDirectory(destinationDir)
                    val renamed = path != null && move && !lexists(target) &&
                        path.renameTo(target)
                    if (renamed) {
                        doneBytes += itemBytes
                    } else {
                        copyVerified(item, path, target) { chunk ->
                            doneBytes += chunk
                            emit(index, item.name)
                        }
                        if (move) deleteSource(item, path)
                    }
                    scanPaths += target.absolutePath
                    path?.let { scanPaths += it.absolutePath }
                    succeeded++
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (consent: ConsentNeededException) {
                    consentUris += consent.uri
                    failures += OpFailure(item.name, consent.message!!)
                } catch (error: Exception) {
                    failures += OpFailure(
                        item.name, error.message ?: error.javaClass.simpleName,
                    )
                }
            }
            scan(scanPaths)
            OpResult(succeeded, skipped, failures, consentUris = consentUris)
        } catch (cancel: CancellationException) {
            scan(scanPaths)
            OpResult(succeeded, skipped, failures, cancelled = true, consentUris)
        }
    }

    private fun ensureDirectory(dir: File) {
        if (dir.isDirectory) return
        if (!dir.mkdirs() && !dir.isDirectory) {
            throw IOException("cannot create folder: ${dir.name}")
        }
    }

    /**
     * Copy [item] to [target] through a staging sibling, verify the byte
     * count against the source, then swap into place. On any failure or
     * cancellation the staging file is removed and [target] (including a
     * pre-existing file being overwritten) is left untouched.
     */
    private suspend fun copyVerified(
        item: OpItem,
        path: File?,
        target: File,
        onChunk: (Long) -> Unit,
    ) {
        val parent = target.parentFile
            ?: throw IOException("destination has no parent folder")
        ensureDirectory(parent)
        val expected = if (path != null) walkSize(path) else -1L
        val staging = File(
            parent,
            ".dossieh-${UUID.randomUUID()}.part",
        )
        var installed = false
        try {
            val copied = copyInto(item, path, staging, onChunk)
            if (expected >= 0 && copied != expected) {
                throw IOException(
                    "copy incomplete: $copied of $expected bytes",
                )
            }
            if (path != null && walkSize(staging) != expected) {
                throw IOException("copy verification failed for ${item.name}")
            }
            installStaging(staging, target)
            installed = true
        } finally {
            if (!installed && lexists(staging)) deleteRecursively(staging)
        }
    }

    /** Move a verified staging file/tree onto [target], swapping safely. */
    private fun installStaging(staging: File, target: File) {
        if (!lexists(target)) {
            if (!staging.renameTo(target)) {
                throw IOException("could not place ${target.name}")
            }
            return
        }
        // Overwrite: park the old entry, swap the new one in, then delete
        // the old. If the swap fails the old entry is restored.
        val backup = File(
            target.parentFile,
            ".dossieh-old-${UUID.randomUUID()}.part",
        )
        if (!target.renameTo(backup)) {
            throw IOException("could not replace ${target.name}")
        }
        if (!staging.renameTo(target)) {
            backup.renameTo(target)
            throw IOException("could not place ${target.name}")
        }
        if (!deleteRecursively(backup)) {
            // New file is in place; a leftover hidden backup is reported
            // rather than silently kept.
            throw IOException("replaced, but old copy could not be removed")
        }
    }

    /**
     * Recursive copy into [staging] (which must not exist yet).
     * Returns total bytes copied. Symlinks are recreated as links,
     * never followed.
     */
    private suspend fun copyInto(
        item: OpItem,
        path: File?,
        staging: File,
        onChunk: (Long) -> Unit,
    ): Long {
        if (path != null && isSymlink(path)) {
            val linkTarget = runCatching { Os.readlink(path.absolutePath) }
                .getOrElse { throw IOException("cannot read link: ${path.name}") }
            runCatching { Os.symlink(linkTarget, staging.absolutePath) }
                .getOrElse { throw IOException("cannot recreate link: ${path.name}") }
            val size = linkSize(path)
            onChunk(size)
            return size
        }
        if (path != null && path.isDirectory) {
            ensureDirectory(staging)
            val children = path.listFiles()
                ?: throw IOException("cannot list folder: ${path.name}")
            var total = 0L
            children.forEach { child ->
                currentCoroutineContext().ensureActive()
                total += copyInto(
                    item.copy(name = child.name, file = child, uri = null),
                    child,
                    File(staging, child.name),
                    onChunk,
                )
            }
            staging.setLastModified(path.lastModified())
            return total
        }
        val input = openInput(item, path)
            ?: throw IOException("cannot read source")
        var copied = 0L
        input.use { stream ->
            staging.outputStream().use { out ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    copied += read
                    onChunk(read.toLong())
                }
                out.flush()
            }
        }
        if (path != null && copied != path.length()) {
            throw IOException("copy incomplete: $copied of ${path.length()} bytes")
        }
        path?.let { staging.setLastModified(it.lastModified()) }
        return copied
    }

    /**
     * Delete the source after a move / for trash. A failed path delete
     * falls back to MediaStore; a consent requirement is surfaced as
     * [ConsentNeededException] so the UI can ask the user.
     */
    private fun deleteSource(item: OpItem, path: File?) {
        if (path != null && lexists(path)) {
            if (deleteRecursively(path)) return
            // Path delete refused (scoped storage): try MediaStore below.
            val uri = item.uri?.takeIf { it.scheme == "content" }
                ?: throw IOException("copied, but could not delete the original")
            deleteViaResolver(item, uri)
            return
        }
        val uri = item.uri ?: throw IOException("no source to delete")
        if (uri.scheme != "content") {
            throw IOException("copied, but could not delete the original")
        }
        deleteViaResolver(item, uri)
    }

    private fun deleteViaResolver(item: OpItem, uri: Uri) {
        val deleted = try {
            resolver.delete(uri, null, null)
        } catch (error: SecurityException) {
            // RecoverableSecurityException (API 29+) / OEM scoped-storage
            // refusal: matched by name so API <29 never loads the class.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                error.javaClass.name ==
                "android.app.RecoverableSecurityException"
            ) {
                throw ConsentNeededException(uri)
            }
            throw IOException(error.message ?: "delete refused by Android")
        }
        if (deleted <= 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                throw ConsentNeededException(uri)
            }
            throw IOException("Android refused to delete ${item.name}")
        }
    }

    /** Delete a file/tree without following symlinks. Checks every step. */
    private fun deleteRecursively(file: File): Boolean {
        if (isSymlink(file)) {
            return file.delete() || !lexists(file)
        }
        if (file.isDirectory) {
            val children = file.listFiles() ?: return false
            var ok = true
            children.forEach { if (!deleteRecursively(it)) ok = false }
            if (!ok) return false
        }
        return file.delete() || !lexists(file)
    }

    private fun uniqueFile(target: File): File {
        if (!lexists(target)) return target
        val base = target.nameWithoutExtension
        val ext = target.extension
        var counter = 1
        while (true) {
            val candidate = File(
                target.parentFile,
                if (ext.isEmpty()) "$base ($counter)" else "$base ($counter).$ext",
            )
            if (!lexists(candidate)) return candidate
            counter++
        }
    }

    /**
     * Names that would collide: already in [destinationDir], or repeated
     * within the batch itself (two same-named items from different folders).
     * A move onto itself is excluded: it is a no-op, so warning about it
     * as a conflict (overwrite!) would be misleading. A copy onto itself
     * stays a conflict so the user chooses duplicate/skip/overwrite.
     */
    fun conflicts(
        items: List<OpItem>,
        destinationDir: File,
        move: Boolean = false,
    ): List<String> {
        val effective = if (move) {
            items.filterNot { item ->
                val path = resolvePath(item)
                path != null &&
                    canonical(File(destinationDir, item.name)).path ==
                    canonical(path).path
            }
        } else {
            items
        }
        val existing = effective.map { it.name }
            .filter { lexists(File(destinationDir, it)) }
        val repeated = effective.groupingBy { it.name }.eachCount()
            .filterValues { it > 1 }.keys
        return (existing + repeated).distinct()
    }

    // ---------------------------------------------------------------- rename

    suspend fun rename(item: OpItem, newName: String): Result<File> =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val path = resolvePath(item)
                        ?: throw IOException("no real path for this item")
                    val target = File(path.parentFile, newName)
                    if (canonical(target).path == canonical(path).path) {
                        return@runCatching path
                    }
                    if (lexists(target)) {
                        throw IOException("a file with that name exists")
                    }
                    if (!path.renameTo(target)) throw IOException("rename failed")
                    scan(listOf(path.absolutePath, target.absolutePath))
                    target
                }
            }
        }

    // ----------------------------------------------------------------- trash

    suspend fun moveToTrash(
        items: List<OpItem>,
        onProgress: (OpProgress) -> Unit,
    ): OpResult = mutex.withLock {
        withContext(Dispatchers.IO) { moveToTrashLocked(items, onProgress) }
    }

    private suspend fun moveToTrashLocked(
        items: List<OpItem>,
        onProgress: (OpProgress) -> Unit,
    ): OpResult {
        val all = items.map { it to resolvePath(it) }
        val resolved = pruneSelection(all)
        val skipped = all.size - resolved.size
        val totalBytes = resolved.sumOf { (item, path) -> progressSize(item, path) }
        var doneBytes = 0L
        var succeeded = 0
        val failures = mutableListOf<OpFailure>()
        val consentUris = mutableListOf<Uri>()
        val scanPaths = mutableListOf<String>()
        fun emit(index: Int, name: String) = onProgress(
            OpProgress(
                OpKind.DELETE_TO_TRASH, name, index, resolved.size,
                doneBytes, totalBytes,
            ),
        )
        return try {
            resolved.forEachIndexed { index, (item, path) ->
                currentCoroutineContext().ensureActive()
                emit(index, item.name)
                val id = "${System.currentTimeMillis()}-$index-" +
                    UUID.randomUUID().toString().take(8)
                val entryDir = File(trashRoot, id)
                var sourceIntact = true
                var keepEntry = false
                try {
                    // Same guard as copy: a folder with no real path
                    // must never be streamed/deleted as a file, and no
                    // trash entry is created for it.
                    if (item.isDirectory && path == null) {
                        throw IOException("folder path unavailable")
                    }
                    ensureDirectory(entryDir)
                    // Meta FIRST (tmp file + atomic rename): from here on
                    // the entry is always listable/restorable, even if the
                    // process dies while the payload is being moved.
                    writeMeta(
                        entryDir,
                        JSONObject().apply {
                            put("name", item.name)
                            put("originalPath", path?.absolutePath ?: JSONObject.NULL)
                            put("deletedAt", System.currentTimeMillis())
                            put("size", progressSize(item, path))
                            put(
                                "isDirectory",
                                path?.let { isRealDirectory(it) } ?: item.isDirectory,
                            )
                            put("mimeType", item.mimeType ?: JSONObject.NULL)
                        },
                    )
                    val payload = File(entryDir, "payload")
                    val moved = path != null && !isSymlink(path) &&
                        path.renameTo(payload)
                    if (moved) {
                        sourceIntact = false
                        doneBytes += progressSize(item, payload)
                    } else {
                        copyVerified(item, path, payload) { chunk ->
                            doneBytes += chunk
                            emit(index, item.name)
                        }
                        try {
                            deleteSource(item, path)
                            sourceIntact = false
                        } catch (consent: ConsentNeededException) {
                            // Payload is safely in trash; keep the entry so
                            // consenting later never loses the only copy.
                            keepEntry = true
                            throw consent
                        }
                    }
                    path?.let { scanPaths += it.absolutePath }
                    succeeded++
                } catch (cancel: CancellationException) {
                    // Only clean up when the source is still whole; if the
                    // source is gone the trash entry is the only copy.
                    if (sourceIntact && !keepEntry) deleteRecursively(entryDir)
                    throw cancel
                } catch (consent: ConsentNeededException) {
                    consentUris += consent.uri
                    failures += OpFailure(item.name, consent.message!!)
                } catch (error: Exception) {
                    if (sourceIntact && !keepEntry) deleteRecursively(entryDir)
                    failures += OpFailure(
                        item.name, error.message ?: error.javaClass.simpleName,
                    )
                }
            }
            scan(scanPaths)
            OpResult(succeeded, skipped, failures, consentUris = consentUris)
        } catch (cancel: CancellationException) {
            scan(scanPaths)
            OpResult(succeeded, skipped, failures, cancelled = true, consentUris)
        }
    }

    /** Atomic meta write: tmp sibling, then rename over meta.json. */
    private fun writeMeta(entryDir: File, meta: JSONObject) {
        val tmp = File(entryDir, "meta.json.tmp")
        tmp.writeText(meta.toString())
        val target = File(entryDir, "meta.json")
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("could not write trash metadata")
        }
    }

    suspend fun trashEntries(): List<TrashEntry> = mutex.withLock {
        withContext(Dispatchers.IO) { trashEntriesLocked() }
    }

    private fun trashEntriesLocked(): List<TrashEntry> {
        val now = System.currentTimeMillis()
        val dirs = trashRoot.listFiles()?.filter { it.isDirectory }
            ?: emptyList()
        return dirs.mapNotNull { dir ->
            val payload = File(dir, "payload")
            val parsed = runCatching {
                val meta = JSONObject(File(dir, "meta.json").readText())
                TrashEntry(
                    id = dir.name,
                    name = meta.getString("name"),
                    originalPath = meta.optString("originalPath")
                        .takeIf { it.isNotEmpty() && it != "null" },
                    // A future timestamp (clock change) is clamped so the
                    // entry is not immortal.
                    deletedAtMillis = meta.getLong("deletedAt").coerceAtMost(now),
                    sizeBytes = meta.optLong("size"),
                    isDirectory = meta.optBoolean("isDirectory"),
                    mimeType = meta.optString("mimeType")
                        .takeIf { it.isNotEmpty() && it != "null" },
                    payload = payload,
                )
            }.getOrNull()
            when {
                parsed != null && lexists(payload) -> parsed
                // Orphan payload (meta missing/corrupt, e.g. crash between
                // payload move and meta write in older versions): surface
                // it for restore/purge instead of hiding the only copy.
                lexists(payload) -> TrashEntry(
                    id = dir.name,
                    name = dir.name,
                    originalPath = null,
                    deletedAtMillis = dir.lastModified().coerceAtMost(now),
                    sizeBytes = runCatching { walkSize(payload) }.getOrDefault(0L),
                    isDirectory = isRealDirectory(payload),
                    mimeType = null,
                    payload = payload,
                )
                else -> null
            }
        }.sortedByDescending { it.deletedAtMillis }
    }

    suspend fun restore(
        entries: List<TrashEntry>,
        onProgress: (OpProgress) -> Unit,
    ): OpResult = mutex.withLock {
        withContext(Dispatchers.IO) { restoreLocked(entries, onProgress) }
    }

    private suspend fun restoreLocked(
        entries: List<TrashEntry>,
        onProgress: (OpProgress) -> Unit,
    ): OpResult {
        val totalBytes = entries.sumOf { it.sizeBytes }
        var doneBytes = 0L
        var succeeded = 0
        val failures = mutableListOf<OpFailure>()
        val scanPaths = mutableListOf<String>()
        fun emit(index: Int, name: String) = onProgress(
            OpProgress(
                OpKind.RESTORE, name, index, entries.size, doneBytes, totalBytes,
            ),
        )
        return try {
            entries.forEachIndexed { index, entry ->
                currentCoroutineContext().ensureActive()
                emit(index, entry.name)
                try {
                    if (!lexists(entry.payload)) {
                        throw IOException("trash payload is missing")
                    }
                    val original = entry.originalPath?.let { File(it) }
                    val parent = original?.parentFile
                    val parentUsable = parent != null &&
                        runCatching { ensureDirectory(parent) }.isSuccess &&
                        parent.canWrite()
                    when {
                        parentUsable -> {
                            var target = File(parent, entry.name)
                            if (lexists(target)) target = uniqueFile(target)
                            if (!entry.payload.renameTo(target)) {
                                copyVerified(
                                    OpItem(
                                        key = entry.id, name = entry.name,
                                        uri = null, file = entry.payload,
                                        mimeType = entry.mimeType,
                                        sizeBytes = entry.sizeBytes,
                                        isDirectory = entry.isDirectory,
                                    ),
                                    entry.payload,
                                    target,
                                ) { chunk ->
                                    doneBytes += chunk
                                    emit(index, entry.name)
                                }
                                if (!deleteRecursively(entry.payload)) {
                                    throw IOException(
                                        "restored, but trash copy could not be removed",
                                    )
                                }
                            } else {
                                doneBytes += entry.sizeBytes
                            }
                            scanPaths += target.absolutePath
                        }
                        // No original path or no write access there (scoped
                        // storage): restore through MediaStore into
                        // Download/Dossieh Restored instead of failing.
                        !entry.isDirectory && !isSymlink(entry.payload) -> {
                            restoreViaMediaStore(entry) { chunk ->
                                doneBytes += chunk
                                emit(index, entry.name)
                            }
                            if (!deleteRecursively(entry.payload)) {
                                throw IOException(
                                    "restored, but trash copy could not be removed",
                                )
                            }
                        }
                        else -> throw IOException(
                            "original folder is not writable; grant all-files access",
                        )
                    }
                    // Entry dir (meta) goes only after the payload landed.
                    deleteRecursively(File(trashRoot, entry.id))
                    succeeded++
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    failures += OpFailure(
                        entry.name, error.message ?: error.javaClass.simpleName,
                    )
                }
            }
            scan(scanPaths)
            OpResult(succeeded, 0, failures)
        } catch (cancel: CancellationException) {
            scan(scanPaths)
            OpResult(succeeded, 0, failures, cancelled = true)
        }
    }

    /** Restore one file via MediaStore (API 29+ RELATIVE_PATH insert). */
    private suspend fun restoreViaMediaStore(
        entry: TrashEntry,
        onChunk: (Long) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Pre-scoped-storage: plain public Downloads write.
            val parent = File(
                Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS,
                ),
                "Dossieh Restored",
            )
            ensureDirectory(parent)
            var target = File(parent, entry.name)
            if (lexists(target)) target = uniqueFile(target)
            copyVerified(
                OpItem(
                    key = entry.id, name = entry.name, uri = null,
                    file = entry.payload, mimeType = entry.mimeType,
                    sizeBytes = entry.sizeBytes, isDirectory = false,
                ),
                entry.payload,
                target,
                onChunk,
            )
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, entry.name)
            entry.mimeType?.let { put(MediaStore.MediaColumns.MIME_TYPE, it) }
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/Dossieh Restored",
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
        ) ?: throw IOException("MediaStore refused the restore")
        var copied = 0L
        try {
            val out = resolver.openOutputStream(uri)
                ?: throw IOException("cannot open restored file for writing")
            out.use { stream ->
                entry.payload.inputStream().use { input ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        stream.write(buffer, 0, read)
                        copied += read
                        onChunk(read.toLong())
                    }
                    stream.flush()
                }
            }
            if (copied != entry.payload.length()) {
                throw IOException("restore incomplete: $copied bytes")
            }
        } catch (error: Exception) {
            // Never leave a partial pending item behind.
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    suspend fun deleteForever(entries: List<TrashEntry>): OpResult =
        mutex.withLock {
            withContext(Dispatchers.IO) { deleteForeverLocked(entries) }
        }

    private fun deleteForeverLocked(entries: List<TrashEntry>): OpResult {
        var succeeded = 0
        val failures = mutableListOf<OpFailure>()
        entries.forEach { entry ->
            val dir = File(trashRoot, entry.id)
            // Already gone counts as success, not a failure.
            if (!lexists(dir) || deleteRecursively(dir)) {
                succeeded++
            } else {
                failures += OpFailure(entry.name, "could not delete")
            }
        }
        return OpResult(succeeded, 0, failures)
    }

    /**
     * Auto-purge entries older than 30 days; called on app start.
     * Meta-less/corrupt/empty entry dirs are aged by directory mtime so
     * orphans cannot accumulate forever.
     */
    suspend fun purgeExpired(nowMillis: Long = System.currentTimeMillis()) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val dirs = trashRoot.listFiles()?.filter { it.isDirectory }
                    ?: return@withContext
                dirs.forEach { dir ->
                    val deletedAt = runCatching {
                        JSONObject(File(dir, "meta.json").readText())
                            .getLong("deletedAt")
                    }.getOrElse { dir.lastModified() }
                        .coerceAtMost(nowMillis)
                    if (nowMillis - deletedAt > TRASH_RETENTION_MILLIS) {
                        deleteRecursively(dir)
                    }
                }
            }
        }
    }

    private fun scan(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(
                context, paths.toTypedArray(), null, null,
            )
        }
    }
}
