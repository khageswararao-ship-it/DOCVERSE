package com.docverse.app.core.workspace

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

enum class WorkspaceRole(val label: String, val rank: Int) {
    OWNER("Owner", 3),
    EDITOR("Editor", 2),
    VIEWER("Viewer", 1);

    companion object {
        fun fromString(raw: String?): WorkspaceRole = when (raw?.uppercase()) {
            "OWNER" -> OWNER
            "EDITOR" -> EDITOR
            else -> VIEWER
        }
    }
}

data class WorkspaceFolder(
    val id: String,
    val name: String,
    val ownerLabel: String,
    val createdAtMs: Long
)

data class WorkspaceMember(
    val workspaceId: String,
    val memberEmail: String,
    val role: WorkspaceRole,
    val inviteCode: String,
    val revoked: Boolean,
    val updatedAtMs: Long
)

data class WorkspaceDoc(
    val id: String,
    val workspaceId: String,
    val vaultDocId: String?,
    val sourcePath: String?,
    val title: String,
    val filename: String,
    val sha256: String,
    val sizeBytes: Long,
    val ownerLabel: String,
    val currentVersion: Int,
    val updatedAtMs: Long
)

data class WorkspaceDocVersion(
    val id: Long,
    val docId: String,
    val versionNumber: Int,
    val authorLabel: String,
    val sha256: String,
    val sizeBytes: Long,
    val note: String,
    val createdAtMs: Long
)

data class WorkspaceComment(
    val id: String,
    val docId: String,
    val authorLabel: String,
    val kind: String, // "comment" or "annotation"
    val pageNumber: Int,
    val body: String,
    val createdAtMs: Long
)

data class WorkspaceActivity(
    val id: String,
    val workspaceId: String,
    val actor: String,
    val summary: String,
    val createdAtMs: Long
)

class WorkspaceDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "docverse_workspace.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE workspaces (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                owner_label TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE workspace_members (
                workspace_id TEXT NOT NULL,
                member_email TEXT NOT NULL,
                role TEXT NOT NULL,
                invite_code TEXT NOT NULL,
                revoked INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                PRIMARY KEY (workspace_id, member_email)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE workspace_docs (
                id TEXT PRIMARY KEY,
                workspace_id TEXT NOT NULL,
                vault_doc_id TEXT,
                source_path TEXT,
                title TEXT NOT NULL,
                filename TEXT NOT NULL,
                sha256 TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                owner_label TEXT NOT NULL,
                current_version INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE workspace_versions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                doc_id TEXT NOT NULL,
                version_number INTEGER NOT NULL,
                author_label TEXT NOT NULL,
                sha256 TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                note TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE workspace_comments (
                id TEXT PRIMARY KEY,
                doc_id TEXT NOT NULL,
                author_label TEXT NOT NULL,
                kind TEXT NOT NULL,
                page_number INTEGER NOT NULL,
                body TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE workspace_activity (
                id TEXT PRIMARY KEY,
                workspace_id TEXT NOT NULL,
                actor TEXT NOT NULL,
                summary TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insertWorkspace(ws: WorkspaceFolder) {
        writableDatabase.insertWithOnConflict("workspaces", null, ContentValues().apply {
            put("id", ws.id)
            put("name", ws.name)
            put("owner_label", ws.ownerLabel)
            put("created_at_ms", ws.createdAtMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteWorkspace(wsId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("workspace_members", "workspace_id = ?", arrayOf(wsId))
            db.delete("workspace_activity", "workspace_id = ?", arrayOf(wsId))
            val docIds = mutableListOf<String>()
            db.rawQuery("SELECT id FROM workspace_docs WHERE workspace_id = ?", arrayOf(wsId)).use { c ->
                while (c.moveToNext()) docIds.add(c.getString(0))
            }
            docIds.forEach { dId ->
                db.delete("workspace_versions", "doc_id = ?", arrayOf(dId))
                db.delete("workspace_comments", "doc_id = ?", arrayOf(dId))
            }
            db.delete("workspace_docs", "workspace_id = ?", arrayOf(wsId))
            db.delete("workspaces", "id = ?", arrayOf(wsId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listWorkspaces(): List<WorkspaceFolder> {
        val out = mutableListOf<WorkspaceFolder>()
        readableDatabase.rawQuery(
            "SELECT id, name, owner_label, created_at_ms FROM workspaces ORDER BY created_at_ms DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(WorkspaceFolder(c.getString(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        return out
    }

    fun upsertMember(m: WorkspaceMember) {
        writableDatabase.insertWithOnConflict("workspace_members", null, ContentValues().apply {
            put("workspace_id", m.workspaceId)
            put("member_email", m.memberEmail)
            put("role", m.role.name)
            put("invite_code", m.inviteCode)
            put("revoked", if (m.revoked) 1 else 0)
            put("updated_at_ms", m.updatedAtMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listMembers(wsId: String): List<WorkspaceMember> {
        val out = mutableListOf<WorkspaceMember>()
        readableDatabase.rawQuery(
            "SELECT workspace_id, member_email, role, invite_code, revoked, updated_at_ms FROM workspace_members WHERE workspace_id = ? ORDER BY updated_at_ms DESC",
            arrayOf(wsId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WorkspaceMember(
                        c.getString(0),
                        c.getString(1),
                        WorkspaceRole.fromString(c.getString(2)),
                        c.getString(3),
                        c.getInt(4) == 1,
                        c.getLong(5)
                    )
                )
            }
        }
        return out
    }

    fun upsertDoc(doc: WorkspaceDoc) {
        writableDatabase.insertWithOnConflict("workspace_docs", null, ContentValues().apply {
            put("id", doc.id)
            put("workspace_id", doc.workspaceId)
            put("vault_doc_id", doc.vaultDocId)
            put("source_path", doc.sourcePath)
            put("title", doc.title)
            put("filename", doc.filename)
            put("sha256", doc.sha256)
            put("size_bytes", doc.sizeBytes)
            put("owner_label", doc.ownerLabel)
            put("current_version", doc.currentVersion)
            put("updated_at_ms", doc.updatedAtMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listDocs(wsId: String): List<WorkspaceDoc> {
        val out = mutableListOf<WorkspaceDoc>()
        readableDatabase.rawQuery(
            "SELECT id, workspace_id, vault_doc_id, source_path, title, filename, sha256, size_bytes, owner_label, current_version, updated_at_ms FROM workspace_docs WHERE workspace_id = ? ORDER BY updated_at_ms DESC",
            arrayOf(wsId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WorkspaceDoc(
                        c.getString(0),
                        c.getString(1),
                        c.getString(2),
                        c.getString(3),
                        c.getString(4),
                        c.getString(5),
                        c.getString(6),
                        c.getLong(7),
                        c.getString(8),
                        c.getInt(9),
                        c.getLong(10)
                    )
                )
            }
        }
        return out
    }

    fun insertVersion(v: WorkspaceDocVersion) {
        writableDatabase.insert("workspace_versions", null, ContentValues().apply {
            put("doc_id", v.docId)
            put("version_number", v.versionNumber)
            put("author_label", v.authorLabel)
            put("sha256", v.sha256)
            put("size_bytes", v.sizeBytes)
            put("note", v.note)
            put("created_at_ms", v.createdAtMs)
        })
    }

    fun listVersions(docId: String): List<WorkspaceDocVersion> {
        val out = mutableListOf<WorkspaceDocVersion>()
        readableDatabase.rawQuery(
            "SELECT id, doc_id, version_number, author_label, sha256, size_bytes, note, created_at_ms FROM workspace_versions WHERE doc_id = ? ORDER BY version_number DESC",
            arrayOf(docId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WorkspaceDocVersion(
                        c.getLong(0),
                        c.getString(1),
                        c.getInt(2),
                        c.getString(3),
                        c.getString(4),
                        c.getLong(5),
                        c.getString(6),
                        c.getLong(7)
                    )
                )
            }
        }
        return out
    }

    fun insertComment(cmt: WorkspaceComment) {
        writableDatabase.insertWithOnConflict("workspace_comments", null, ContentValues().apply {
            put("id", cmt.id)
            put("doc_id", cmt.docId)
            put("author_label", cmt.authorLabel)
            put("kind", cmt.kind)
            put("page_number", cmt.pageNumber)
            put("body", cmt.body)
            put("created_at_ms", cmt.createdAtMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listComments(docId: String): List<WorkspaceComment> {
        val out = mutableListOf<WorkspaceComment>()
        readableDatabase.rawQuery(
            "SELECT id, doc_id, author_label, kind, page_number, body, created_at_ms FROM workspace_comments WHERE doc_id = ? ORDER BY created_at_ms DESC",
            arrayOf(docId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WorkspaceComment(
                        c.getString(0),
                        c.getString(1),
                        c.getString(2),
                        c.getString(3),
                        c.getInt(4),
                        c.getString(5),
                        c.getLong(6)
                    )
                )
            }
        }
        return out
    }

    fun insertActivity(a: WorkspaceActivity) {
        writableDatabase.insertWithOnConflict("workspace_activity", null, ContentValues().apply {
            put("id", a.id)
            put("workspace_id", a.workspaceId)
            put("actor", a.actor)
            put("summary", a.summary)
            put("created_at_ms", a.createdAtMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun listActivity(wsId: String): List<WorkspaceActivity> {
        val out = mutableListOf<WorkspaceActivity>()
        readableDatabase.rawQuery(
            "SELECT id, workspace_id, actor, summary, created_at_ms FROM workspace_activity WHERE workspace_id = ? ORDER BY created_at_ms DESC LIMIT 100",
            arrayOf(wsId)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WorkspaceActivity(
                        c.getString(0),
                        c.getString(1),
                        c.getString(2),
                        c.getString(3),
                        c.getLong(4)
                    )
                )
            }
        }
        return out
    }
}
