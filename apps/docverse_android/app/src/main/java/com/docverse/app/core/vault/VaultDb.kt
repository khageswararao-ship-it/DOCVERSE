package com.docverse.app.core.vault

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class VaultFolder(
    val id: String,
    val parentId: String?,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

data class VaultDocument(
    val id: String,
    val folderId: String?,
    val title: String,
    val originalFilename: String,
    val mimeType: String,
    val fileExtension: String,
    val sizeBytes: Long,
    val sha256Hash: String,
    val encryptedBlobName: String,
    val wrappedFileKeyB64: String,
    val pageCount: Int,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val trashedAtMs: Long?,
    val lastReadPage: Int,
    val lastOpenedAtMs: Long?,
    val tags: List<String>,
    val isPdfPasswordLocked: Boolean = false,
    val ocrText: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

data class DocumentBookmark(
    val id: Long,
    val documentId: String,
    val pageNumber: Int,
    val label: String,
    val createdAtMs: Long
)

data class DocumentNote(
    val id: Long,
    val documentId: String,
    val pageNumber: Int,
    val noteText: String,
    val createdAtMs: Long
)

class VaultDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE folders (
                id TEXT PRIMARY KEY,
                parent_id TEXT REFERENCES folders(id) ON DELETE CASCADE,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE documents (
                id TEXT PRIMARY KEY,
                folder_id TEXT REFERENCES folders(id) ON DELETE SET NULL,
                title TEXT NOT NULL,
                original_filename TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                file_extension TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                sha256_hash TEXT NOT NULL,
                encrypted_blob_name TEXT NOT NULL,
                wrapped_file_key TEXT NOT NULL,
                page_count INTEGER NOT NULL DEFAULT 0,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                is_trashed INTEGER NOT NULL DEFAULT 0,
                trashed_at INTEGER,
                last_read_page INTEGER NOT NULL DEFAULT 1,
                last_opened_at INTEGER,
                is_pdf_password_locked INTEGER NOT NULL DEFAULT 0,
                ocr_text TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_docs_folder ON documents(folder_id)")
        db.execSQL("CREATE INDEX idx_docs_sha ON documents(sha256_hash)")
        db.execSQL("CREATE INDEX idx_docs_trashed ON documents(is_trashed)")

        db.execSQL(
            """
            CREATE TABLE tags (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE document_tags (
                document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
                tag_id INTEGER NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
                PRIMARY KEY (document_id, tag_id)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE bookmarks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
                page_number INTEGER NOT NULL,
                label TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                UNIQUE(document_id, page_number)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE document_notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
                page_number INTEGER NOT NULL,
                note_text TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE documents ADD COLUMN is_pdf_password_locked INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE documents ADD COLUMN ocr_text TEXT")
        }
    }

    fun insertFolder(folder: VaultFolder) {
        val values = ContentValues().apply {
            put("id", folder.id)
            put("parent_id", folder.parentId)
            put("name", folder.name)
            put("created_at", folder.createdAtMs)
            put("updated_at", folder.updatedAtMs)
        }
        writableDatabase.insertOrThrow("folders", null, values)
    }

    fun renameFolder(folderId: String, newName: String) {
        val values = ContentValues().apply {
            put("name", newName)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("folders", values, "id = ?", arrayOf(folderId))
    }

    fun deleteFolder(folderId: String) {
        // Move contained docs to root or trash? Keep docs safe at parent/root (ON DELETE SET NULL handles folder_id -> NULL)
        writableDatabase.delete("folders", "id = ?", arrayOf(folderId))
    }

    fun getAllFolders(): List<VaultFolder> {
        val out = mutableListOf<VaultFolder>()
        readableDatabase.rawQuery(
            "SELECT id, parent_id, name, created_at, updated_at FROM folders ORDER BY name COLLATE NOCASE ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    VaultFolder(
                        id = c.getString(0),
                        parentId = if (c.isNull(1)) null else c.getString(1),
                        name = c.getString(2),
                        createdAtMs = c.getLong(3),
                        updatedAtMs = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun insertDocument(doc: VaultDocument) {
        val values = ContentValues().apply {
            put("id", doc.id)
            put("folder_id", doc.folderId)
            put("title", doc.title)
            put("original_filename", doc.originalFilename)
            put("mime_type", doc.mimeType)
            put("file_extension", doc.fileExtension)
            put("size_bytes", doc.sizeBytes)
            put("sha256_hash", doc.sha256Hash)
            put("encrypted_blob_name", doc.encryptedBlobName)
            put("wrapped_file_key", doc.wrappedFileKeyB64)
            put("page_count", doc.pageCount)
            put("is_favorite", if (doc.isFavorite) 1 else 0)
            put("is_trashed", if (doc.isTrashed) 1 else 0)
            put("trashed_at", doc.trashedAtMs)
            put("last_read_page", doc.lastReadPage)
            put("last_opened_at", doc.lastOpenedAtMs)
            put("is_pdf_password_locked", if (doc.isPdfPasswordLocked) 1 else 0)
            put("ocr_text", doc.ocrText)
            put("created_at", doc.createdAtMs)
            put("updated_at", doc.updatedAtMs)
        }
        writableDatabase.insertOrThrow("documents", null, values)
    }

    fun getAllDocuments(): List<VaultDocument> {
        val tagsByDoc = loadTagsMap()
        val out = mutableListOf<VaultDocument>()
        readableDatabase.rawQuery(
            """
            SELECT id, folder_id, title, original_filename, mime_type, file_extension,
                   size_bytes, sha256_hash, encrypted_blob_name, wrapped_file_key,
                   page_count, is_favorite, is_trashed, trashed_at,
                   last_read_page, last_opened_at, is_pdf_password_locked, ocr_text,
                   created_at, updated_at
            FROM documents
            ORDER BY updated_at DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                out.add(
                    VaultDocument(
                        id = id,
                        folderId = if (c.isNull(1)) null else c.getString(1),
                        title = c.getString(2),
                        originalFilename = c.getString(3),
                        mimeType = c.getString(4),
                        fileExtension = c.getString(5),
                        sizeBytes = c.getLong(6),
                        sha256Hash = c.getString(7),
                        encryptedBlobName = c.getString(8),
                        wrappedFileKeyB64 = c.getString(9),
                        pageCount = c.getInt(10),
                        isFavorite = c.getInt(11) == 1,
                        isTrashed = c.getInt(12) == 1,
                        trashedAtMs = if (c.isNull(13)) null else c.getLong(13),
                        lastReadPage = c.getInt(14),
                        lastOpenedAtMs = if (c.isNull(15)) null else c.getLong(15),
                        tags = tagsByDoc[id] ?: emptyList(),
                        isPdfPasswordLocked = c.getInt(16) == 1,
                        ocrText = if (c.isNull(17)) null else c.getString(17),
                        createdAtMs = c.getLong(18),
                        updatedAtMs = c.getLong(19)
                    )
                )
            }
        }
        return out
    }

    fun updateTitle(docId: String, newTitle: String) {
        val values = ContentValues().apply {
            put("title", newTitle)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId))
    }

    fun updateFolder(docIds: List<String>, targetFolderId: String?) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            docIds.forEach { id ->
                val values = ContentValues().apply {
                    if (targetFolderId == null) putNull("folder_id") else put("folder_id", targetFolderId)
                    put("updated_at", now)
                }
                db.update("documents", values, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun setFavorite(docIds: List<String>, favorite: Boolean) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            docIds.forEach { id ->
                val values = ContentValues().apply {
                    put("is_favorite", if (favorite) 1 else 0)
                    put("updated_at", now)
                }
                db.update("documents", values, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun setTrashed(docIds: List<String>, trashed: Boolean) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            docIds.forEach { id ->
                val values = ContentValues().apply {
                    put("is_trashed", if (trashed) 1 else 0)
                    if (trashed) put("trashed_at", now) else putNull("trashed_at")
                    put("updated_at", now)
                }
                db.update("documents", values, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteDocumentRow(docId: String) {
        writableDatabase.delete("documents", "id = ?", arrayOf(docId))
    }

    fun updateReadingProgress(docId: String, page: Int, totalPages: Int? = null) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("last_read_page", page.coerceAtLeast(1))
            put("last_opened_at", now)
            if (totalPages != null && totalPages > 0) put("page_count", totalPages)
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId))
    }

    fun addTagToDocument(docId: String, rawTag: String) {
        val tag = rawTag.trim()
        if (tag.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO tags(name) VALUES(?)", arrayOf(tag))
            var tagId = -1L
            db.rawQuery("SELECT id FROM tags WHERE name = ?", arrayOf(tag)).use { c ->
                if (c.moveToFirst()) tagId = c.getLong(0)
            }
            if (tagId > 0L) {
                db.execSQL(
                    "INSERT OR IGNORE INTO document_tags(document_id, tag_id) VALUES(?, ?)",
                    arrayOf<Any>(docId, tagId)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun removeTagFromDocument(docId: String, tagName: String) {
        writableDatabase.execSQL(
            """
            DELETE FROM document_tags
            WHERE document_id = ? AND tag_id IN (SELECT id FROM tags WHERE name = ?)
            """.trimIndent(),
            arrayOf(docId, tagName)
        )
    }

    private fun loadTagsMap(): Map<String, List<String>> {
        val map = mutableMapOf<String, MutableList<String>>()
        readableDatabase.rawQuery(
            """
            SELECT dt.document_id, t.name
            FROM document_tags dt
            JOIN tags t ON t.id = dt.tag_id
            ORDER BY t.name COLLATE NOCASE ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                map.getOrPut(c.getString(0)) { mutableListOf() }.add(c.getString(1))
            }
        }
        return map
    }

    fun getBookmarks(docId: String): List<DocumentBookmark> {
        val out = mutableListOf<DocumentBookmark>()
        readableDatabase.rawQuery(
            "SELECT id, document_id, page_number, label, created_at FROM bookmarks WHERE document_id = ? ORDER BY page_number ASC",
            arrayOf(docId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    DocumentBookmark(
                        id = c.getLong(0),
                        documentId = c.getString(1),
                        pageNumber = c.getInt(2),
                        label = c.getString(3),
                        createdAtMs = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun toggleBookmark(docId: String, pageNumber: Int, label: String): Boolean {
        val exists = readableDatabase.rawQuery(
            "SELECT 1 FROM bookmarks WHERE document_id = ? AND page_number = ?",
            arrayOf(docId, pageNumber.toString())
        ).use { it.moveToFirst() }

        if (exists) {
            writableDatabase.delete(
                "bookmarks",
                "document_id = ? AND page_number = ?",
                arrayOf(docId, pageNumber.toString())
            )
            return false
        } else {
            val values = ContentValues().apply {
                put("document_id", docId)
                put("page_number", pageNumber)
                put("label", label)
                put("created_at", System.currentTimeMillis())
            }
            writableDatabase.insert("bookmarks", null, values)
            return true
        }
    }

    fun getNotes(docId: String): List<DocumentNote> {
        val out = mutableListOf<DocumentNote>()
        readableDatabase.rawQuery(
            "SELECT id, document_id, page_number, note_text, created_at FROM document_notes WHERE document_id = ? ORDER BY page_number ASC, id DESC",
            arrayOf(docId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    DocumentNote(
                        id = c.getLong(0),
                        documentId = c.getString(1),
                        pageNumber = c.getInt(2),
                        noteText = c.getString(3),
                        createdAtMs = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun addNote(docId: String, pageNumber: Int, noteText: String) {
        val trimmed = noteText.trim()
        if (trimmed.isEmpty()) return
        val values = ContentValues().apply {
            put("document_id", docId)
            put("page_number", pageNumber)
            put("note_text", trimmed)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("document_notes", null, values)
    }

    fun deleteNote(noteId: Long) {
        writableDatabase.delete("document_notes", "id = ?", arrayOf(noteId.toString()))
    }

    fun updateOcrText(docId: String, ocrText: String) {
        val values = ContentValues().apply {
            put("ocr_text", ocrText)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId))
    }

    fun replaceDocumentBlobMetadata(
        docId: String,
        newBlobName: String,
        newWrappedKey: String,
        newSizeBytes: Long,
        newSha256: String,
        newPageCount: Int,
        isPdfPasswordLocked: Boolean
    ) {
        val values = ContentValues().apply {
            put("encrypted_blob_name", newBlobName)
            put("wrapped_file_key", newWrappedKey)
            put("size_bytes", newSizeBytes)
            put("sha256_hash", newSha256)
            put("page_count", newPageCount)
            put("is_pdf_password_locked", if (isPdfPasswordLocked) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("documents", values, "id = ?", arrayOf(docId))
    }

    companion object {
        private const val DB_NAME = "docverse_vault.db"
        private const val DB_VERSION = 2
    }
}
