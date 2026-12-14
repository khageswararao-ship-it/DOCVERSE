package com.docverse.app.core.workspace

import android.content.Context
import com.docverse.app.core.backup.BackupAndSyncDb
import com.docverse.app.core.connect.ConnectDb
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.security.VaultCryptoManager
import com.docverse.app.core.vault.VaultDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/** Pure JVM role-based access policy for Workspace collaboration & unit tests. */
object PureWorkspacePolicy {
    fun isActive(member: WorkspaceMember?): Boolean = member != null && !member.revoked
    fun canManageMembers(member: WorkspaceMember?): Boolean =
        isActive(member) && member!!.role == WorkspaceRole.OWNER
    fun canEditDocument(member: WorkspaceMember?): Boolean =
        isActive(member) && member!!.role.rank >= WorkspaceRole.EDITOR.rank
    fun canAddAnnotation(member: WorkspaceMember?): Boolean =
        isActive(member) && member!!.role.rank >= WorkspaceRole.EDITOR.rank
    fun canAddComment(member: WorkspaceMember?): Boolean =
        isActive(member) && member!!.role.rank >= WorkspaceRole.VIEWER.rank
}

data class WorkspaceUiState(
    val workspaces: List<WorkspaceFolder> = emptyList(),
    val membersByWs: Map<String, List<WorkspaceMember>> = emptyMap(),
    val docsByWs: Map<String, List<WorkspaceDoc>> = emptyMap(),
    val versionsByDoc: Map<String, List<WorkspaceDocVersion>> = emptyMap(),
    val commentsByDoc: Map<String, List<WorkspaceComment>> = emptyMap(),
    val activityByWs: Map<String, List<WorkspaceActivity>> = emptyMap()
)

class WorkspaceRepository(
    context: Context,
    private val backupDb: BackupAndSyncDb = BackupAndSyncDb(context)
) {
    private val appContext = context.applicationContext
    private val db = WorkspaceDb(appContext)
    private val _state = MutableStateFlow(WorkspaceUiState())
    val state: StateFlow<WorkspaceUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    private fun currentActorLabel(): String {
        val acc = backupDb.loadAccountState()
        val prefs = VaultCryptoManager(appContext).loadPreferences()
        return when {
            prefs.userName.isNotBlank() -> prefs.userName
            acc.email.isNotBlank() -> acc.email
            else -> "Owner"
        }
    }

    fun refresh() {
        val folders = db.listWorkspaces()
        val memMap = HashMap<String, List<WorkspaceMember>>()
        val docsMap = HashMap<String, List<WorkspaceDoc>>()
        val verMap = HashMap<String, List<WorkspaceDocVersion>>()
        val cmtMap = HashMap<String, List<WorkspaceComment>>()
        val actMap = HashMap<String, List<WorkspaceActivity>>()

        folders.forEach { ws ->
            memMap[ws.id] = db.listMembers(ws.id)
            val docs = db.listDocs(ws.id)
            docsMap[ws.id] = docs
            actMap[ws.id] = db.listActivity(ws.id)
            docs.forEach { d ->
                verMap[d.id] = db.listVersions(d.id)
                cmtMap[d.id] = db.listComments(d.id)
            }
        }
        _state.value = WorkspaceUiState(
            workspaces = folders,
            membersByWs = memMap,
            docsByWs = docsMap,
            versionsByDoc = verMap,
            commentsByDoc = cmtMap,
            activityByWs = actMap
        )
    }

    fun createWorkspace(name: String): Result<WorkspaceFolder> = runCatching {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Workspace folder name cannot be blank" }
        val now = System.currentTimeMillis()
        val actor = currentActorLabel()
        val ws = WorkspaceFolder(
            id = "ws_" + UUID.randomUUID().toString().take(8),
            name = clean,
            ownerLabel = actor,
            createdAtMs = now
        )
        db.insertWorkspace(ws)
        db.upsertMember(
            WorkspaceMember(
                workspaceId = ws.id,
                memberEmail = actor,
                role = WorkspaceRole.OWNER,
                inviteCode = "OWNER",
                revoked = false,
                updatedAtMs = now
            )
        )
        db.insertActivity(
            WorkspaceActivity(
                id = UUID.randomUUID().toString(),
                workspaceId = ws.id,
                actor = actor,
                summary = "Created Workspace folder \"$clean\"",
                createdAtMs = now
            )
        )
        refresh()
        ws
    }

    fun deleteWorkspace(wsId: String) {
        db.deleteWorkspace(wsId)
        refresh()
    }

    fun inviteMember(wsId: String, email: String, role: WorkspaceRole): Result<WorkspaceMember> = runCatching {
        val cleanEmail = email.trim().lowercase()
        require(cleanEmail.contains("@") || cleanEmail.length >= 3) { "Enter a valid member email or handle" }
        val effectiveRole = if (role == WorkspaceRole.OWNER) WorkspaceRole.EDITOR else role
        val now = System.currentTimeMillis()
        val code = "DOCVERSE-WS-${UUID.randomUUID().toString().take(8).uppercase()}"
        val mem = WorkspaceMember(
            workspaceId = wsId,
            memberEmail = cleanEmail,
            role = effectiveRole,
            inviteCode = code,
            revoked = false,
            updatedAtMs = now
        )
        db.upsertMember(mem)
        db.insertActivity(
            WorkspaceActivity(
                id = UUID.randomUUID().toString(),
                workspaceId = wsId,
                actor = currentActorLabel(),
                summary = "Invited $cleanEmail as ${effectiveRole.label} ($code)",
                createdAtMs = now
            )
        )
        refresh()
        mem
    }

    fun updateMemberRole(wsId: String, member: WorkspaceMember, newRole: WorkspaceRole) {
        if (member.role == WorkspaceRole.OWNER) return
        val now = System.currentTimeMillis()
        db.upsertMember(member.copy(role = newRole, revoked = false, updatedAtMs = now))
        db.insertActivity(
            WorkspaceActivity(
                id = UUID.randomUUID().toString(),
                workspaceId = wsId,
                actor = currentActorLabel(),
                summary = "Changed ${member.memberEmail} role to ${newRole.label}",
                createdAtMs = now
            )
        )
        refresh()
    }

    fun revokeMemberAccess(wsId: String, member: WorkspaceMember) {
        if (member.role == WorkspaceRole.OWNER) return
        val now = System.currentTimeMillis()
        db.upsertMember(member.copy(revoked = true, updatedAtMs = now))
        db.insertActivity(
            WorkspaceActivity(
                id = UUID.randomUUID().toString(),
                workspaceId = wsId,
                actor = currentActorLabel(),
                summary = "Revoked access for ${member.memberEmail}",
                createdAtMs = now
            )
        )
        refresh()
    }

    fun shareVaultDocument(wsId: String, doc: VaultDocument, note: String = "Shared from Private Vault"): WorkspaceDoc {
        val now = System.currentTimeMillis()
        val actor = currentActorLabel()
        val existing = db.listDocs(wsId).find { it.vaultDocId == doc.id }
        return if (existing == null) {
            val wDoc = WorkspaceDoc(
                id = "wdoc_" + UUID.randomUUID().toString().take(8),
                workspaceId = wsId,
                vaultDocId = doc.id,
                sourcePath = null,
                title = doc.title,
                filename = doc.originalFilename,
                sha256 = doc.sha256Hash,
                sizeBytes = doc.sizeBytes,
                ownerLabel = actor,
                currentVersion = 1,
                updatedAtMs = now
            )
            db.upsertDoc(wDoc)
            db.insertVersion(
                WorkspaceDocVersion(0, wDoc.id, 1, actor, doc.sha256Hash, doc.sizeBytes, note, now)
            )
            db.insertActivity(
                WorkspaceActivity(
                    id = UUID.randomUUID().toString(),
                    workspaceId = wsId,
                    actor = actor,
                    summary = "Shared \"${doc.originalFilename}\" (v1)",
                    createdAtMs = now
                )
            )
            refresh()
            wDoc
        } else {
            val nextVer = existing.currentVersion + 1
            val updated = existing.copy(
                sha256 = doc.sha256Hash,
                sizeBytes = doc.sizeBytes,
                currentVersion = nextVer,
                updatedAtMs = now
            )
            db.upsertDoc(updated)
            db.insertVersion(
                WorkspaceDocVersion(0, updated.id, nextVer, actor, doc.sha256Hash, doc.sizeBytes, note, now)
            )
            db.insertActivity(
                WorkspaceActivity(
                    id = UUID.randomUUID().toString(),
                    workspaceId = wsId,
                    actor = actor,
                    summary = "Updated \"${updated.filename}\" to v$nextVer",
                    createdAtMs = now
                )
            )
            refresh()
            updated
        }
    }

    suspend fun shareDeviceFile(wsId: String, item: DeviceFileItem, note: String = "Shared from Mobile Storage"): Result<WorkspaceDoc> =
        withContext(Dispatchers.IO) {
            runCatching {
                val shaHex = DeviceFilesScanner.openInputStream(appContext, item)?.use { input ->
                    val md = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        md.update(buf, 0, n)
                    }
                    md.digest().joinToString("") { "%02x".format(it) }
                } ?: throw IllegalStateException("Cannot read ${item.name}")

                val now = System.currentTimeMillis()
                val actor = currentActorLabel()
                val wDoc = WorkspaceDoc(
                    id = "wdoc_" + UUID.randomUUID().toString().take(8),
                    workspaceId = wsId,
                    vaultDocId = null,
                    sourcePath = item.path ?: item.contentUri?.toString(),
                    title = item.name.substringBeforeLast('.', item.name),
                    filename = item.name,
                    sha256 = shaHex,
                    sizeBytes = item.sizeBytes,
                    ownerLabel = actor,
                    currentVersion = 1,
                    updatedAtMs = now
                )
                db.upsertDoc(wDoc)
                db.insertVersion(
                    WorkspaceDocVersion(0, wDoc.id, 1, actor, shaHex, item.sizeBytes, note, now)
                )
                db.insertActivity(
                    WorkspaceActivity(
                        id = UUID.randomUUID().toString(),
                        workspaceId = wsId,
                        actor = actor,
                        summary = "Shared mobile file \"${item.name}\" (v1)",
                        createdAtMs = now
                    )
                )
                refresh()
                wDoc
            }
        }

    fun publishRevisionNote(wsId: String, doc: WorkspaceDoc, note: String): WorkspaceDoc {
        val now = System.currentTimeMillis()
        val actor = currentActorLabel()
        val nextVer = doc.currentVersion + 1
        val updated = doc.copy(currentVersion = nextVer, updatedAtMs = now)
        db.upsertDoc(updated)
        db.insertVersion(
            WorkspaceDocVersion(0, doc.id, nextVer, actor, doc.sha256, doc.sizeBytes, note.ifBlank { "Revision $nextVer" }, now)
        )
        db.insertActivity(
            WorkspaceActivity(
                id = UUID.randomUUID().toString(),
                workspaceId = wsId,
                actor = actor,
                summary = "Recorded ${doc.filename} v$nextVer: ${note.take(40)}",
                createdAtMs = now
            )
        )
        refresh()
        return updated
    }

    fun addComment(wsId: String, doc: WorkspaceDoc, kind: String, page: Int, body: String): Result<WorkspaceComment> = runCatching {
        val clean = body.trim()
        require(clean.isNotEmpty()) { "Comment cannot be blank" }
        val now = System.currentTimeMillis()
        val actor = currentActorLabel()
        val cleanKind = if (kind == "annotation") "annotation" else "comment"
        val cleanPage = page.coerceAtLeast(1)
        val cmt = WorkspaceComment(
            id = "cmt_" + UUID.randomUUID().toString().take(8),
            docId = doc.id,
            authorLabel = actor,
            kind = cleanKind,
            pageNumber = cleanPage,
            body = clean,
            createdAtMs = now
        )
        db.insertComment(cmt)
        db.insertActivity(
            WorkspaceActivity(
                id = UUID.randomUUID().toString(),
                workspaceId = wsId,
                actor = actor,
                summary = "Added $cleanKind on ${doc.filename} (p.$cleanPage)",
                createdAtMs = now
            )
        )
        refresh()
        cmt
    }

    suspend fun pushWorkspaceToServer(ws: WorkspaceFolder): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val acc = backupDb.loadAccountState()
            require(acc.token.isNotBlank()) { "Sign in via Backup & Sync -> Account first to push Workspace to server" }
            val base = ConnectDb(appContext).loadServerUrl().trimEnd('/')

            // Create workspace on server & push docs metadata
            val createBody = JSONObject().put("name", ws.name).toString().toByteArray()
            val conn = (URL("$base/v1/workspace").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${acc.token}")
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(createBody) }
            }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes().decodeToString() } ?: ""
            if (code !in 200..299) throw IllegalStateException("Server error ($code): $raw")
            val remoteWsId = JSONObject(raw).getString("id")

            db.listDocs(ws.id).forEach { doc ->
                val dBody = JSONObject().apply {
                    put("doc_id", doc.id)
                    put("title", doc.title)
                    put("filename", doc.filename)
                    put("sha256", doc.sha256)
                    put("size_bytes", doc.sizeBytes)
                    put("note", "Synced v${doc.currentVersion} from DOCVERSE Android")
                }.toString().toByteArray()
                val dConn = (URL("$base/v1/workspace/$remoteWsId/docs").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer ${acc.token}")
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(dBody) }
                }
                dConn.responseCode
            }
            "Synced '${ws.name}' to Go server ($remoteWsId)"
        }
    }
}
