package com.el3ssal.dossieh.data

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One entry inside a zip archive. [sizeBytes] is -1 when unknown. */
data class ArchiveEntryInfo(
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
)

/** Why an archive operation refused; the UI maps these to honest text. */
enum class ArchiveError {
    INVALID,
    TOO_MANY_ENTRIES,
    TOO_LARGE,
    UNSAFE_PATH,
    IO,
}

class ArchiveException(val error: ArchiveError, message: String) :
    IOException(message)

data class ExtractResult(
    val folder: File,
    val extracted: Int,
    val skippedUnsafe: Int,
)

/**
 * Zip browsing/extraction with java.util.zip only (no new dependencies).
 *
 * Safety, always: entry count and total extracted bytes are capped
 * (zip-bomb guard, checked against declared sizes first and against
 * actual streamed bytes while extracting), and every entry target is
 * canonical-checked to stay inside the extraction folder (zip-slip).
 * Entries are only ever written as plain files/folders — a symlink
 * entry becomes a regular file holding its target text, never a link.
 * A failed/cancelled extract-all removes the folder it created, so a
 * partial tree is never left behind under a real name.
 */
class ArchiveRepository(private val context: Context) {

    companion object {
        const val MAX_ENTRIES = 10_000
        const val MAX_EXTRACTED_BYTES = 2L * 1024 * 1024 * 1024
        // Cache copy of a content-uri archive is capped at the same size.
        const val MAX_ARCHIVE_BYTES = MAX_EXTRACTED_BYTES
    }

    /**
     * A seekable zip file to read: the real file when we have one,
     * otherwise the content stream copied into cache (capped). The
     * caller deletes a cache copy via [isCacheCopy] when done.
     */
    suspend fun prepare(sourceFile: File?, sourceUri: Uri?): File =
        withContext(Dispatchers.IO) {
            pruneOldCache()
            if (sourceFile != null && sourceFile.isFile) {
                return@withContext sourceFile
            }
            val uri = sourceUri
                ?: throw ArchiveException(ArchiveError.IO, "no archive source")
            val dir = File(context.cacheDir, "archive-tmp").apply { mkdirs() }
            val temp = File(dir, "${UUID.randomUUID()}.zip")
            try {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw ArchiveException(
                        ArchiveError.IO, "cannot read archive",
                    )
                input.use { stream ->
                    temp.outputStream().use { out ->
                        val buffer = ByteArray(256 * 1024)
                        var copied = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            copied += read
                            if (copied > MAX_ARCHIVE_BYTES) {
                                throw ArchiveException(
                                    ArchiveError.TOO_LARGE,
                                    "archive is larger than the supported limit",
                                )
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
            } catch (error: Exception) {
                temp.delete()
                throw error
            }
            temp
        }

    fun isCacheCopy(file: File): Boolean =
        file.parentFile?.name == "archive-tmp" &&
            file.parentFile?.parentFile?.absolutePath ==
            context.cacheDir.absolutePath

    /** List entries, enforcing the entry-count and declared-size caps. */
    suspend fun list(zipFile: File): List<ArchiveEntryInfo> =
        withContext(Dispatchers.IO) {
            openZip(zipFile).use { zip ->
                val entries = mutableListOf<ArchiveEntryInfo>()
                var declaredTotal = 0L
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    currentCoroutineContext().ensureActive()
                    val entry = enumeration.nextElement()
                    if (entries.size >= MAX_ENTRIES) {
                        throw ArchiveException(
                            ArchiveError.TOO_MANY_ENTRIES,
                            "archive has more than $MAX_ENTRIES entries",
                        )
                    }
                    if (!entry.isDirectory && entry.size > 0) {
                        // Saturating add: a crafted size near Long.MAX
                        // must trip the cap, never wrap negative past it.
                        declaredTotal =
                            if (entry.size > Long.MAX_VALUE - declaredTotal) {
                                Long.MAX_VALUE
                            } else {
                                declaredTotal + entry.size
                            }
                        if (declaredTotal > MAX_EXTRACTED_BYTES) {
                            throw ArchiveException(
                                ArchiveError.TOO_LARGE,
                                "archive expands beyond the supported limit",
                            )
                        }
                    }
                    entries += ArchiveEntryInfo(
                        name = entry.name,
                        sizeBytes = entry.size,
                        isDirectory = entry.isDirectory,
                    )
                }
                entries.sortedWith(
                    compareByDescending<ArchiveEntryInfo> { it.isDirectory }
                        .thenBy { it.name.lowercase() },
                )
            }
        }

    /**
     * Extract everything into a new folder beside the archive
     * ([preferredParent]); keep-both naming on conflict. When the
     * preferred parent cannot be created in (scoped storage, uri-only
     * source), [fallbackParent] is used and the real path is reported
     * in the result — never a silent different location.
     */
    suspend fun extractAll(
        zipFile: File,
        archiveName: String,
        preferredParent: File?,
        fallbackParent: File,
        onProgress: (done: Int, total: Int, currentName: String) -> Unit,
    ): ExtractResult = withContext(Dispatchers.IO) {
        val baseName = archiveName.substringBeforeLast('.', archiveName)
            .replace('/', '_').replace('\\', '_')
            .trim().ifBlank { "archive" }
        val folder = createUniqueFolder(
            listOfNotNull(preferredParent, fallbackParent), baseName,
        ) ?: throw ArchiveException(
            ArchiveError.IO, "cannot create extraction folder",
        )
        var extracted = 0
        var skippedUnsafe = 0
        val scanPaths = mutableListOf<String>()
        try {
            openZip(zipFile).use { zip ->
                val all = zip.entries().toList()
                if (all.size > MAX_ENTRIES) {
                    throw ArchiveException(
                        ArchiveError.TOO_MANY_ENTRIES,
                        "archive has more than $MAX_ENTRIES entries",
                    )
                }
                var totalBytes = 0L
                all.forEachIndexed { index, entry ->
                    currentCoroutineContext().ensureActive()
                    onProgress(index, all.size, entry.name)
                    val target = safeTarget(folder, entry.name)
                    if (target == null) {
                        skippedUnsafe++
                        return@forEachIndexed
                    }
                    if (entry.isDirectory) {
                        if (!target.isDirectory && !target.mkdirs() &&
                            !target.isDirectory
                        ) {
                            throw ArchiveException(
                                ArchiveError.IO,
                                "cannot create folder ${entry.name}",
                            )
                        }
                        return@forEachIndexed
                    }
                    val parent = target.parentFile
                    if (parent != null && !parent.isDirectory &&
                        !parent.mkdirs() && !parent.isDirectory
                    ) {
                        throw ArchiveException(
                            ArchiveError.IO,
                            "cannot create folder for ${entry.name}",
                        )
                    }
                    // Duplicate entry names keep both copies.
                    val destination = uniqueFile(target)
                    var streamed = 0L
                    totalBytes += copyEntry(zip, entry, destination) { chunk ->
                        streamed += chunk
                        if (totalBytes + streamed > MAX_EXTRACTED_BYTES) {
                            throw ArchiveException(
                                ArchiveError.TOO_LARGE,
                                "archive expands beyond the supported limit",
                            )
                        }
                    }
                    if (entry.time > 0) {
                        destination.setLastModified(entry.time)
                    }
                    extracted++
                    scanPaths += destination.absolutePath
                }
                onProgress(all.size, all.size, "")
            }
        } catch (error: Exception) {
            // Never leave a partial (or bomb) tree behind.
            deleteRecursively(folder)
            throw error
        }
        scan(scanPaths)
        ExtractResult(folder, extracted, skippedUnsafe)
    }

    /**
     * Extract one entry into cache for viewing/opening. Only the base
     * name is used, so a crafted entry path cannot escape the cache.
     */
    suspend fun extractEntry(zipFile: File, entryName: String): File =
        withContext(Dispatchers.IO) {
            val baseName = entryName.substringAfterLast('/').trim()
            if (baseName.isBlank() || baseName == "." || baseName == "..") {
                throw ArchiveException(
                    ArchiveError.UNSAFE_PATH, "unsafe entry name",
                )
            }
            val dir = File(
                File(context.cacheDir, "archive-entries"),
                UUID.randomUUID().toString(),
            )
            if (!dir.mkdirs() && !dir.isDirectory) {
                throw ArchiveException(ArchiveError.IO, "cannot create cache")
            }
            val destination = File(dir, baseName)
            try {
                openZip(zipFile).use { zip ->
                    val entry = zip.getEntry(entryName)
                        ?: throw ArchiveException(
                            ArchiveError.INVALID, "entry not found",
                        )
                    if (entry.isDirectory) {
                        throw ArchiveException(
                            ArchiveError.INVALID, "entry is a folder",
                        )
                    }
                    var copied = 0L
                    copyEntry(zip, entry, destination) { chunk ->
                        copied += chunk
                        if (copied > MAX_EXTRACTED_BYTES) {
                            throw ArchiveException(
                                ArchiveError.TOO_LARGE,
                                "entry expands beyond the supported limit",
                            )
                        }
                    }
                }
            } catch (error: Exception) {
                deleteRecursively(dir)
                throw error
            }
            destination
        }

    // ------------------------------------------------------------- internals

    /** Cache copies/entry extracts older than a day are dead weight. */
    private fun pruneOldCache() {
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        listOf("archive-tmp", "archive-entries").forEach { name ->
            File(context.cacheDir, name).listFiles()?.forEach { child ->
                if (child.lastModified() in 1 until cutoff) {
                    deleteRecursively(child)
                }
            }
        }
    }

    private fun openZip(zipFile: File): ZipFile = try {
        ZipFile(zipFile)
    } catch (error: ZipException) {
        throw ArchiveException(
            ArchiveError.INVALID, error.message ?: "not a valid zip archive",
        )
    } catch (error: IOException) {
        throw ArchiveException(
            ArchiveError.IO, error.message ?: "cannot read archive",
        )
    }

    /**
     * Stream one entry to [destination], reporting each chunk to
     * [onChunk] before it is counted so caps abort mid-stream, not
     * after the disk is already full. Returns bytes written.
     */
    private suspend fun copyEntry(
        zip: ZipFile,
        entry: ZipEntry,
        destination: File,
        onChunk: (Long) -> Unit,
    ): Long {
        val input = zip.getInputStream(entry)
            ?: throw ArchiveException(
                ArchiveError.INVALID, "cannot read entry ${entry.name}",
            )
        var copied = 0L
        input.use { stream ->
            destination.outputStream().use { out ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    onChunk(read.toLong())
                    out.write(buffer, 0, read)
                    copied += read
                }
            }
        }
        return copied
    }

    /**
     * Canonical target inside [root], or null when the entry name tries
     * to escape it (zip-slip: ../, absolute paths, drive tricks).
     */
    private fun safeTarget(root: File, entryName: String): File? {
        if (entryName.isBlank()) return null
        val rootPath = canonical(root).path
        val target = canonical(File(root, entryName))
        return if (target.path == rootPath ||
            target.path.startsWith(rootPath + File.separator)
        ) {
            target
        } else {
            null
        }
    }

    private fun canonical(file: File): File =
        runCatching { file.canonicalFile }.getOrElse { file.absoluteFile }

    /** First creatable unique folder among [parents]; null if none work. */
    private fun createUniqueFolder(parents: List<File>, baseName: String): File? {
        for (parent in parents.distinctBy { it.absolutePath }) {
            var counter = 0
            while (counter < 1000) {
                val candidate = File(
                    parent,
                    if (counter == 0) baseName else "$baseName ($counter)",
                )
                if (!candidate.exists()) {
                    if (candidate.mkdirs() || candidate.isDirectory) {
                        return candidate
                    }
                    break // parent not writable; try the next parent
                }
                counter++
            }
        }
        return null
    }

    private fun uniqueFile(target: File): File {
        if (!target.exists()) return target
        val base = target.nameWithoutExtension
        val ext = target.extension
        var counter = 1
        while (true) {
            val candidate = File(
                target.parentFile,
                if (ext.isEmpty()) "$base ($counter)" else "$base ($counter).$ext",
            )
            if (!candidate.exists()) return candidate
            counter++
        }
    }

    private fun deleteRecursively(file: File): Boolean {
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        return file.delete() || !file.exists()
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
