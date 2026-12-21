package com.el3ssal.dossieh.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class StorageRoot(val label: String, val dir: File, val removable: Boolean)

data class FileEntry(
    val file: File,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val childCount: Int?,
)

/** Path browsing over real folders (batch 2). Listing runs on IO, sorted. */
object BrowseRepository {

    fun roots(context: Context): List<StorageRoot> {
        val result = mutableListOf<StorageRoot>()
        val primary = Environment.getExternalStorageDirectory()
        result += StorageRoot("internal", primary, removable = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val manager = context.getSystemService(StorageManager::class.java)
            manager?.storageVolumes?.forEach { volume ->
                if (volume.isPrimary) return@forEach
                val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    volume.directory
                } else {
                    null
                }
                if (dir != null && dir.absolutePath != primary.absolutePath) {
                    result += StorageRoot(
                        label = volume.getDescription(context) ?: "SD",
                        dir = dir,
                        removable = volume.isRemovable,
                    )
                }
            }
        }
        // Fallback discovery for older Android / OEM quirks.
        File("/storage").listFiles()?.forEach { candidate ->
            if (candidate.isDirectory &&
                candidate.name != "emulated" && candidate.name != "self" &&
                result.none { it.dir.absolutePath == candidate.absolutePath } &&
                candidate.canRead()
            ) {
                result += StorageRoot(candidate.name, candidate, removable = true)
            }
        }
        return result
    }

    suspend fun list(
        dir: File,
        sort: SortField,
        ascending: Boolean,
        showHidden: Boolean = false,
    ): List<FileEntry> = withContext(Dispatchers.IO) {
        val children = runCatching { dir.listFiles() }.getOrNull()
            ?: return@withContext emptyList()
        val entries = children
            .filter { showHidden || !it.name.startsWith(".") }
            .map { file ->
                FileEntry(
                    file = file,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) 0L else file.length(),
                    modifiedMillis = file.lastModified(),
                    childCount = if (file.isDirectory) {
                        runCatching { file.list()?.size }.getOrNull()
                    } else {
                        null
                    },
                )
            }
        val comparator = when (sort) {
            SortField.NAME -> compareBy<FileEntry> { it.file.name.lowercase() }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.DATE -> compareBy { it.modifiedMillis }
            SortField.TYPE -> compareBy {
                it.file.extension.lowercase()
            }
        }
        val directed = if (ascending) comparator else comparator.reversed()
        entries.sortedWith(
            compareByDescending<FileEntry> { it.isDirectory }.then(directed),
        )
    }
}
