package com.docverse.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultUiState
import com.docverse.app.core.workspace.WorkspaceDoc
import com.docverse.app.core.workspace.WorkspaceFolder
import com.docverse.app.core.workspace.WorkspaceRepository
import com.docverse.app.core.workspace.WorkspaceRole
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class WorkspaceDetailTab(val label: String) {
    DOCS("Documents"),
    MEMBERS("Members & Roles"),
    ACTIVITY("Activity")
}

@Composable
fun WorkspaceScreen(
    workspaceRepo: WorkspaceRepository,
    vaultState: VaultUiState,
    onOpenVaultDocument: (VaultDocument) -> Unit,
    onOpenDeviceFile: (DeviceFileItem) -> Unit
) {
    val wsState by workspaceRepo.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    val fmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

    var selectedWsId by remember { mutableStateOf<String?>(null) }
    var detailTab by remember { mutableStateOf(WorkspaceDetailTab.DOCS) }

    var showCreateWsDialog by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var showVaultPicker by remember { mutableStateOf(false) }
    var showDevicePicker by remember { mutableStateOf(false) }
    var deviceChoices by remember { mutableStateOf<List<DeviceFileItem>>(emptyList()) }
    var activeCommentDoc by remember { mutableStateOf<WorkspaceDoc?>(null) }
    var activeHistoryDoc by remember { mutableStateOf<WorkspaceDoc?>(null) }
    var activeRevisionDoc by remember { mutableStateOf<WorkspaceDoc?>(null) }
    var confirmDeleteWs by remember { mutableStateOf<WorkspaceFolder?>(null) }

    val selectedWs = wsState.workspaces.find { it.id == selectedWsId }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedWs == null) {
                // Shared Folders Overview
                DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Groups, contentDescription = null, tint = DocverseColors.ElectricBlue)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("DOCVERSE Workspace", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Shared team folders with Viewer & Editor roles, version history, comments, annotations, and instant access revocation. Your private Vault stays isolated.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        DocverseGradientButton(
                            onClick = { showCreateWsDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Create Shared Workspace")
                        }
                    }
                }

                if (wsState.workspaces.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = DocverseColors.GlowingViolet, modifier = Modifier.size(40.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("No Shared Workspaces Yet", fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Create a workspace folder above to collaborate cleanly without exposing your private Vault.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(wsState.workspaces, key = { it.id }) { ws ->
                            val members = wsState.membersByWs[ws.id].orEmpty()
                            val activeMem = members.count { !it.revoked }
                            val docsCount = wsState.docsByWs[ws.id].orEmpty().size
                            DocverseGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedWsId = ws.id
                                        detailTab = WorkspaceDetailTab.DOCS
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = DocverseColors.ElectricBlue, modifier = Modifier.size(30.dp))
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(ws.name, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = "$docsCount doc(s) • $activeMem member(s) • Owner: ${ws.ownerLabel}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Selected Workspace Detail
                val docs = wsState.docsByWs[selectedWs.id].orEmpty()
                val members = wsState.membersByWs[selectedWs.id].orEmpty()
                val activity = wsState.activityByWs[selectedWs.id].orEmpty()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = { selectedWsId = null }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                        Column {
                            Text(selectedWs.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Owner: ${selectedWs.ownerLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    Row {
                        IconButton(onClick = {
                            scope.launch {
                                workspaceRepo.pushWorkspaceToServer(selectedWs)
                                    .onSuccess { snackbarHostState.showSnackbar(it) }
                                    .onFailure { snackbarHostState.showSnackbar(it.message ?: "Server sync unavailable offline") }
                            }
                        }) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = "Sync Workspace to Server", tint = DocverseColors.ElectricBlue)
                        }
                        IconButton(onClick = { confirmDeleteWs = selectedWs }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Workspace", tint = DocverseColors.CrimsonDanger)
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkspaceDetailTab.entries.forEach { tab ->
                        FilterChip(
                            selected = detailTab == tab,
                            onClick = { detailTab = tab },
                            label = { Text(tab.label) }
                        )
                    }
                }

                when (detailTab) {
                    WorkspaceDetailTab.DOCS -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DocverseGradientButton(
                                onClick = { showVaultPicker = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("From Vault")
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        deviceChoices = DeviceFilesScanner.scanDeviceFiles(context, maxItems = 200)
                                        showDevicePicker = true
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("From Mobile")
                            }
                        }

                        if (docs.isEmpty()) {
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(20.dp)) {
                                    Text("No shared documents in ${selectedWs.name}", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Use 'From Vault' or 'From Mobile' above to explicitly share documents here.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(docs, key = { it.id }) { doc ->
                                    val cmts = wsState.commentsByDoc[doc.id].orEmpty()
                                    val vers = wsState.versionsByDoc[doc.id].orEmpty()
                                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        val vaultMatch = doc.vaultDocId?.let { id ->
                                                            vaultState.documents.find { it.id == id && !it.isTrashed }
                                                        }
                                                        if (vaultMatch != null) {
                                                            onOpenVaultDocument(vaultMatch)
                                                        } else if (doc.sourcePath != null) {
                                                            val f = File(doc.sourcePath)
                                                            if (f.exists()) {
                                                                val ext = f.extension.lowercase()
                                                                onOpenDeviceFile(
                                                                    DeviceFileItem(
                                                                        id = f.absolutePath,
                                                                        name = doc.filename,
                                                                        path = f.absolutePath,
                                                                        contentUri = null,
                                                                        extension = ext,
                                                                        mimeType = "application/octet-stream",
                                                                        sizeBytes = f.length(),
                                                                        lastModifiedMs = f.lastModified(),
                                                                        category = com.docverse.app.core.device.PureDeviceFileClassifier.classifyExtension(ext),
                                                                        folderLabel = "Workspace"
                                                                    )
                                                                )
                                                            } else {
                                                                scope.launch { snackbarHostState.showSnackbar("Original mobile file moved or deleted.") }
                                                            }
                                                        } else {
                                                            scope.launch { snackbarHostState.showSnackbar("Document snapshot stored in workspace history.") }
                                                        }
                                                    },
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Rounded.Description, contentDescription = null, tint = DocverseColors.ElectricBlue)
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(doc.filename, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        text = "v${doc.currentVersion} • ${AppShareHelper.formatBytes(doc.sizeBytes)} • ${cmts.size} comment(s) • ${vers.size} version(s)",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { activeCommentDoc = doc },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Comment, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Discuss")
                                                }
                                                OutlinedButton(
                                                    onClick = { activeRevisionDoc = doc },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(Icons.Rounded.Update, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("New v${doc.currentVersion + 1}")
                                                }
                                                IconButton(onClick = { activeHistoryDoc = doc }) {
                                                    Icon(Icons.Rounded.History, contentDescription = "Versions")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    WorkspaceDetailTab.MEMBERS -> {
                        DocverseGradientButton(
                            onClick = { showInviteDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Invite Member (Viewer / Editor)")
                        }

                        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(members, key = { "${it.workspaceId}_${it.memberEmail}" }) { mem ->
                                DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(mem.memberEmail, fontWeight = FontWeight.Bold)
                                                Text(
                                                    text = if (mem.revoked) "REVOKED" else "${mem.role.label} • Code: ${mem.inviteCode}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (mem.revoked) DocverseColors.CrimsonDanger else colors.onSurfaceVariant
                                                )
                                            }
                                            if (mem.inviteCode != "OWNER") {
                                                IconButton(onClick = {
                                                    clipboard.setText(AnnotatedString(mem.inviteCode))
                                                    scope.launch { snackbarHostState.showSnackbar("Copied invite code ${mem.inviteCode}") }
                                                }) {
                                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Code")
                                                }
                                            }
                                        }
                                        if (mem.role != WorkspaceRole.OWNER) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val toggled = if (mem.role == WorkspaceRole.EDITOR) WorkspaceRole.VIEWER else WorkspaceRole.EDITOR
                                                        workspaceRepo.updateMemberRole(selectedWs.id, mem, toggled)
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(if (mem.revoked) "Restore ${mem.role.label}" else "Switch Role")
                                                }
                                                if (!mem.revoked) {
                                                    OutlinedButton(
                                                        onClick = { workspaceRepo.revokeMemberAccess(selectedWs.id, mem) },
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Rounded.Block, contentDescription = null, tint = DocverseColors.CrimsonDanger, modifier = Modifier.size(16.dp))
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text("Revoke", color = DocverseColors.CrimsonDanger)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    WorkspaceDetailTab.ACTIVITY -> {
                        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(activity, key = { it.id }) { act ->
                                DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(act.summary, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = "${act.actor} • ${fmt.format(Date(act.createdAtMs))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateWsDialog) {
        var wsName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateWsDialog = false },
            title = { Text("Create Shared Workspace") },
            text = {
                OutlinedTextField(
                    value = wsName,
                    onValueChange = { wsName = it },
                    label = { Text("Workspace Name (e.g. Semester Notes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    workspaceRepo.createWorkspace(wsName)
                        .onSuccess {
                            selectedWsId = it.id
                            showCreateWsDialog = false
                        }
                        .onFailure {
                            scope.launch { snackbarHostState.showSnackbar(it.message ?: "Invalid name") }
                        }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateWsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showInviteDialog && selectedWs != null) {
        var email by remember { mutableStateOf("") }
        var role by remember { mutableStateOf(WorkspaceRole.VIEWER) }
        AlertDialog(
            onDismissRequest = { showInviteDialog = false },
            title = { Text("Invite Member") },
            text = {
                Column {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Collaborator Email or Handle") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = role == WorkspaceRole.VIEWER,
                            onClick = { role = WorkspaceRole.VIEWER },
                            label = { Text("Viewer") }
                        )
                        FilterChip(
                            selected = role == WorkspaceRole.EDITOR,
                            onClick = { role = WorkspaceRole.EDITOR },
                            label = { Text("Editor") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    workspaceRepo.inviteMember(selectedWs.id, email, role)
                        .onSuccess {
                            showInviteDialog = false
                            scope.launch { snackbarHostState.showSnackbar("Invited ${it.memberEmail} (${it.inviteCode})") }
                        }
                        .onFailure {
                            scope.launch { snackbarHostState.showSnackbar(it.message ?: "Invite failed") }
                        }
                }) { Text("Invite") }
            },
            dismissButton = { TextButton(onClick = { showInviteDialog = false }) { Text("Cancel") } }
        )
    }

    if (showVaultPicker && selectedWs != null) {
        val eligible = remember(vaultState.documents) { vaultState.documents.filter { !it.isTrashed } }
        AlertDialog(
            onDismissRequest = { showVaultPicker = false },
            title = { Text("Share From Encrypted Vault") },
            text = {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(eligible, key = { it.id }) { vDoc ->
                        TextButton(
                            onClick = {
                                workspaceRepo.shareVaultDocument(selectedWs.id, vDoc)
                                showVaultPicker = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${vDoc.originalFilename} (${AppShareHelper.formatBytes(vDoc.sizeBytes)})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (eligible.isEmpty()) {
                        item { Text("No documents in Encrypted Vault yet.", color = colors.onSurfaceVariant) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showVaultPicker = false }) { Text("Close") } }
        )
    }

    if (showDevicePicker && selectedWs != null) {
        AlertDialog(
            onDismissRequest = { showDevicePicker = false },
            title = { Text("Share From Mobile Storage") },
            text = {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(deviceChoices, key = { it.id }) { item ->
                        TextButton(
                            onClick = {
                                showDevicePicker = false
                                scope.launch {
                                    workspaceRepo.shareDeviceFile(selectedWs.id, item)
                                        .onSuccess { snackbarHostState.showSnackbar("Shared ${item.name} to ${selectedWs.name}") }
                                        .onFailure { snackbarHostState.showSnackbar("Failed: ${it.message}") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${item.name} • ${item.folderLabel}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (deviceChoices.isEmpty()) {
                        item {
                            Text(
                                "No mobile files visible yet. Grant Storage / Media access in Vault -> All Mobile first.",
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDevicePicker = false }) { Text("Close") } }
        )
    }

    activeCommentDoc?.let { doc ->
        val ws = selectedWs ?: return@let
        var kind by remember { mutableStateOf("comment") }
        var pageText by remember { mutableStateOf("1") }
        var body by remember { mutableStateOf("") }
        val comments = wsState.commentsByDoc[doc.id].orEmpty()
        AlertDialog(
            onDismissRequest = { activeCommentDoc = null },
            title = { Text("Comments & Annotations") },
            text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = kind == "comment", onClick = { kind = "comment" }, label = { Text("Comment") })
                        FilterChip(selected = kind == "annotation", onClick = { kind = "annotation" }, label = { Text("Annotation") })
                    }
                    OutlinedTextField(
                        value = pageText,
                        onValueChange = { pageText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Page #") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("Write comment or annotation...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyColumn(modifier = Modifier.height(150.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(comments, key = { it.id }) { c ->
                            Text(
                                text = "[${c.kind.uppercase()} p.${c.pageNumber}] ${c.authorLabel}: ${c.body}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    workspaceRepo.addComment(ws.id, doc, kind, pageText.toIntOrNull() ?: 1, body)
                        .onSuccess { body = "" }
                        .onFailure { scope.launch { snackbarHostState.showSnackbar(it.message ?: "Error") } }
                }) { Text("Post") }
            },
            dismissButton = { TextButton(onClick = { activeCommentDoc = null }) { Text("Close") } }
        )
    }

    activeRevisionDoc?.let { doc ->
        val ws = selectedWs ?: return@let
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { activeRevisionDoc = null },
            title = { Text("Publish Revision v${doc.currentVersion + 1}") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Version summary note") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    workspaceRepo.publishRevisionNote(ws.id, doc, note)
                    activeRevisionDoc = null
                }) { Text("Save Version") }
            },
            dismissButton = { TextButton(onClick = { activeRevisionDoc = null }) { Text("Cancel") } }
        )
    }

    activeHistoryDoc?.let { doc ->
        val versions = wsState.versionsByDoc[doc.id].orEmpty()
        AlertDialog(
            onDismissRequest = { activeHistoryDoc = null },
            title = { Text("Version History • ${doc.filename}") },
            text = {
                LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(versions, key = { "${it.docId}_${it.versionNumber}" }) { v ->
                        Column {
                            Text("v${v.versionNumber} • ${v.authorLabel}", fontWeight = FontWeight.Bold)
                            Text("${v.note} (${fmt.format(Date(v.createdAtMs))})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeHistoryDoc = null }) { Text("Close") } }
        )
    }

    confirmDeleteWs?.let { ws ->
        AlertDialog(
            onDismissRequest = { confirmDeleteWs = null },
            title = { Text("Delete Workspace?") },
            text = { Text("Deletes shared folder '${ws.name}' and its comments/history. Your original Vault and mobile files are NOT deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    workspaceRepo.deleteWorkspace(ws.id)
                    if (selectedWsId == ws.id) selectedWsId = null
                    confirmDeleteWs = null
                }) { Text("Delete", color = DocverseColors.CrimsonDanger) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteWs = null }) { Text("Cancel") } }
        )
    }
}
