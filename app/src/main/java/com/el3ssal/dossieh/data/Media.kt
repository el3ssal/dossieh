package com.el3ssal.dossieh.data

import android.content.ContentResolver
import android.content.ContentUris
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The fast categories. Apps arrives in batch 3, so it is not a query yet. */
enum class Category { IMAGES, VIDEOS, AUDIO, DOCUMENTS, DOWNLOADS, RECENT }

/** User-chosen ordering for every list/grid (Ahmed, 21 Dec 2026). */
enum class SortField { DATE, NAME, SIZE, TYPE }

private fun SortField.column(): String = when (this) {
    SortField.DATE -> MediaStore.MediaColumns.DATE_MODIFIED
    SortField.NAME -> MediaStore.MediaColumns.DISPLAY_NAME
    SortField.SIZE -> MediaStore.MediaColumns.SIZE
    SortField.TYPE -> MediaStore.MediaColumns.MIME_TYPE
}

data class MediaItem(
    val id: Long,
    val name: String,
    val sizeBytes: Long,
    val modifiedSeconds: Long,
    val mimeType: String?,
    val uri: Uri,
)

data class CategoryStats(val count: Long, val sizeBytes: Long)

/**
 * Reads Android's own media index (MediaStore) — never scans the filesystem.
 * Every query is paginated so a category opens with its first page instantly,
 * even on old phones with tens of thousands of files.
 */
class MediaRepository(private val resolver: ContentResolver) {

    private fun collection(category: Category): Uri = when (category) {
        Category.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        Category.VIDEOS -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        Category.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        Category.DOCUMENTS, Category.RECENT ->
            MediaStore.Files.getContentUri("external")
        Category.DOWNLOADS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Files.getContentUri("external")
            }
    }

    /** Selection + args for the Files-collection categories; null for media. */
    private fun selection(category: Category): Pair<String?, Array<String>?> {
        val mime = MediaStore.Files.FileColumns.MIME_TYPE
        return when (category) {
            Category.DOCUMENTS -> {
                val types = DOCUMENT_MIME_TYPES.joinToString(",") { "?" }
                "$mime IN ($types)" to DOCUMENT_MIME_TYPES
            }
            Category.DOWNLOADS ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    null to null // Downloads collection is already scoped.
                } else {
                    @Suppress("DEPRECATION")
                    "${MediaStore.Files.FileColumns.DATA} LIKE ?" to
                        arrayOf("%/Download/%")
                }
            Category.RECENT -> {
                // Real files only: no folders, no zero-byte placeholders.
                val mediaType = MediaStore.Files.FileColumns.MEDIA_TYPE
                "$mediaType != ${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE} " +
                    "OR ${MediaStore.Files.FileColumns.SIZE} > 0" to null
            }
            else -> null to null
        }
    }

    private fun query(
        category: Category,
        projection: Array<String>,
        limit: Int?,
        offset: Int,
        sort: SortField = SortField.DATE,
        ascending: Boolean = false,
    ): Cursor? {
        val (sel, args) = selection(category)
        val uri = collection(category)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val bundle = Bundle().apply {
                if (sel != null) {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, sel)
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                }
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(sort.column()),
                )
                putInt(
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                    if (ascending) {
                        ContentResolver.QUERY_SORT_DIRECTION_ASCENDING
                    } else {
                        ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                    },
                )
                if (limit != null) {
                    putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                    putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
                }
            }
            resolver.query(uri, projection, bundle, null)
        } else {
            // Pre-API-26 providers accept LIMIT/OFFSET in the sort order.
            val sortOrder = buildString {
                append("${sort.column()} ${if (ascending) "ASC" else "DESC"}")
                if (limit != null) append(" LIMIT $limit OFFSET $offset")
            }
            @Suppress("DEPRECATION")
            resolver.query(uri, projection, sel, args, sortOrder)
        }
    }

    /** Count + total size from the index; one light column, no file access. */
    suspend fun stats(category: Category): CategoryStats = withContext(Dispatchers.IO) {
        var count = 0L
        var size = 0L
        runCatching {
            query(
                category,
                arrayOf(MediaStore.MediaColumns.SIZE),
                limit = null,
                offset = 0,
            )?.use { cursor ->
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    count++
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size += cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        CategoryStats(count, size)
    }

    /** One page of items in the user-chosen order. */
    suspend fun page(
        category: Category,
        offset: Int,
        limit: Int,
        sort: SortField = SortField.DATE,
        ascending: Boolean = false,
    ): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE,
            )
            val items = mutableListOf<MediaItem>()
            runCatching {
                query(category, projection, limit, offset, sort, ascending)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameIdx =
                        cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dateIdx =
                        cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    val base = collection(category)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIdx)
                        items += MediaItem(
                            id = id,
                            name = cursor.getString(nameIdx) ?: "—",
                            sizeBytes = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L,
                            modifiedSeconds = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L,
                            mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null,
                            uri = ContentUris.withAppendedId(base, id),
                        )
                    }
                }
            }
            items
        }

    /**
     * Instant search over Android's index, Everything-style: the name match
     * runs inside MediaStore's database, never by walking folders. Results
     * are paginated and newest first.
     */
    suspend fun search(
        text: String,
        offset: Int,
        limit: Int,
        sort: SortField = SortField.DATE,
        ascending: Boolean = false,
    ): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val needle = text.trim()
            if (needle.isEmpty()) return@withContext emptyList()
            val escaped = needle
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE,
            )
            val selection =
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'"
            val args = arrayOf("%$escaped%")
            val uri = MediaStore.Files.getContentUri("external")
            val items = mutableListOf<MediaItem>()
            runCatching {
                val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val bundle = Bundle().apply {
                        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                        putStringArray(
                            ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args,
                        )
                        putStringArray(
                            ContentResolver.QUERY_ARG_SORT_COLUMNS,
                            arrayOf(sort.column()),
                        )
                        putInt(
                            ContentResolver.QUERY_ARG_SORT_DIRECTION,
                            if (ascending) {
                                ContentResolver.QUERY_SORT_DIRECTION_ASCENDING
                            } else {
                                ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                            },
                        )
                        putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                        putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
                    }
                    resolver.query(uri, projection, bundle, null)
                } else {
                    @Suppress("DEPRECATION")
                    resolver.query(
                        uri, projection, selection, args,
                        "${sort.column()} ${if (ascending) "ASC" else "DESC"}" +
                            " LIMIT $limit OFFSET $offset",
                    )
                }
                cursor?.use {
                    val idIdx = it.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameIdx =
                        it.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = it.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dateIdx =
                        it.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val mimeIdx = it.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    while (it.moveToNext()) {
                        val id = it.getLong(idIdx)
                        items += MediaItem(
                            id = id,
                            name = it.getString(nameIdx) ?: "—",
                            sizeBytes = if (sizeIdx >= 0) it.getLong(sizeIdx) else 0L,
                            modifiedSeconds =
                                if (dateIdx >= 0) it.getLong(dateIdx) else 0L,
                            mimeType = if (mimeIdx >= 0) it.getString(mimeIdx) else null,
                            uri = ContentUris.withAppendedId(uri, id),
                        )
                    }
                }
            }
            items
        }

    private companion object {
        val DOCUMENT_MIME_TYPES = arrayOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "text/plain",
            "text/markdown",
            "application/rtf",
            "application/vnd.oasis.opendocument.text",
            "application/vnd.oasis.opendocument.spreadsheet",
            "application/vnd.oasis.opendocument.presentation",
            "application/epub+zip",
        )
    }
}
