package com.docverse.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.docverse.app.core.backup.AutoBackupWorker
import com.docverse.app.core.backup.BackupAndSyncDb
import com.docverse.app.core.backup.BackupEngine
import com.docverse.app.core.backup.RegisteredDeviceInfo
import com.docverse.app.core.backup.SyncManager
import com.docverse.app.core.connect.ConnectDb
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class BackupSyncTab(val label: String) {
    BACKUP("Backup (.pdfvault)"),
    SYNC("Selective Sync"),
    ACCOUNT("Account & Devices")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupAndSyncScreen(
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onExternalIntentLaunched: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { BackupAndSyncDb(context) }
    val connectDb = remember { ConnectDb(context) }
    val backupEngine = remember { BackupEngine(context, vaultRepo, db) }
    val syncManager = remember { SyncManager(context, vaultRepo, db) }

    var activeTab by remember { mutableStateOf(BackupSyncTab.BACKUP) }
    var acctState by remember { mutableStateOf(db.loadAccountState()) }
    var backupHistory by remember { mutableStateOf(db.getBackupHistory()) }
    var syncedFolderIds by remember { mutableStateOf(db.getSyncedFolderIds()) }
    var syncQueue by remember { mutableStateOf(db.getSyncQueue()) }
    var devices by remember { mutableStateOf<List<RegisteredDeviceInfo>>(emptyList()) }
    var serverUrl by remember { mutableStateOf(connectDb.loadServerUrl()) }

    var backupPassword by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var verifyMsg by remember { mutableStateOf<String?>(null) }

    // Sync & Account inputs
    var syncPassphrase by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf(acctState.email) }
    var accountPwdInput by remember { mutableStateOf("") }
    var isRegisterMode by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            backupEngine.createBackupToUri(
                password = backupPassword,
                destUri = uri,
                displayFilename = "DOCVERSE_Backup.pdfvault",
                destinationLabel = "pendrive/local"
            ).onSuccess { res ->
                backupHistory = db.getBackupHistory()
                acctState = db.loadAccountState()
                snackbarHostState.showSnackbar("Saved encrypted .pdfvault (${res.docCount} docs)!")
            }.onFailure {
                snackbarHostState.showSnackbar("Backup failed: ${it.message}")
            }
            isBusy = false
        }
    }

    val verifyBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            backupEngine.verifyBackupUri(uri, backupPassword)
                .onSuccess { res ->
                    verifyMsg = if (res.allEntriesVerified) {
                        "Backup verified: ${res.docCount} doc(s), ${AppShareHelper.formatBytes(res.totalPlainBytes)} intact!"
                    } else {
                        "Warning: Checksum mismatch detected in backup!"
                    }
                }
                .onFailure { verifyMsg = "Verification failed (wrong password or corrupt file): ${it.message}" }
            isBusy = false
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            backupEngine.restoreFromUri(uri, backupPassword)
                .onSuccess { res ->
                    snackbarHostState.showSnackbar("Restored ${res.restoredCount} doc(s) (${res.skippedDuplicates} duplicates skipped)")
                }
                .onFailure { snackbarHostState.showSnackbar("Restore failed: ${it.message}") }
            isBusy = false
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Backup, Sync & Account", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BackupSyncTab.entries.forEach { t ->
                    FilterChip(selected = activeTab == t, onClick = { activeTab = t }, label = { Text(t.label) })
                }
            }

            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            when (activeTab) {
                BackupSyncTab.BACKUP -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Backup, null, tint = DocverseColors.ElectricBlue)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Encrypted .pdfvault Backup", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "Your backup is locked with your Backup Password. Keep it safe—nobody can open or recover a .pdfvault file without that password.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedTextField(
                                value = backupPassword,
                                onValueChange = { backupPassword = it },
                                label = { Text("Backup Password (min 6 chars)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            DocverseGradientButton(
                                onClick = {
                                    onExternalIntentLaunched()
                                    createBackupLauncher.launch("DOCVERSE_${System.currentTimeMillis() / 1000}.pdfvault")
                                },
                                enabled = backupPassword.length >= 6 && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Save, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Save .pdfvault (Storage / Pendrive)")
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        onExternalIntentLaunched()
                                        verifyBackupLauncher.launch(arrayOf("*/*"))
                                    },
                                    enabled = backupPassword.length >= 6 && !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Verify")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onExternalIntentLaunched()
                                        restoreBackupLauncher.launch(arrayOf("*/*"))
                                    },
                                    enabled = backupPassword.length >= 6 && !isBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Restore")
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        backupEngine.createLocalSnapshot(backupPassword)
                                            .onSuccess {
                                                backupHistory = db.getBackupHistory()
                                                acctState = db.loadAccountState()
                                                snackbarHostState.showSnackbar("Local snapshot saved!")
                                            }
                                            .onFailure { snackbarHostState.showSnackbar("Snapshot error: ${it.message}") }
                                        isBusy = false
                                    }
                                },
                                enabled = backupPassword.length >= 6 && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Create Quick Local Snapshot") }

                            if (verifyMsg != null) {
                                Text(
                                    text = verifyMsg!!,
                                    color = if (verifyMsg!!.startsWith("Verified")) DocverseColors.EmeraldOk else DocverseColors.AmberWarn,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Backup Reminder Schedule", fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("off" to "Off", "daily" to "Daily", "weekly" to "Weekly").forEach { (freq, lbl) ->
                                    FilterChip(
                                        selected = acctState.autoBackupFreq == freq,
                                        onClick = {
                                            val next = acctState.copy(autoBackupFreq = freq)
                                            db.saveAccountState(next)
                                            acctState = next
                                            AutoBackupWorker.configureSchedule(context, freq)
                                        },
                                        label = { Text(lbl) }
                                    )
                                }
                            }
                            Text("Backup History (${backupHistory.size})", fontWeight = FontWeight.SemiBold)
                            if (backupHistory.isEmpty()) {
                                Text("No backups recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                backupHistory.take(8).forEach { rec ->
                                    Text(
                                        text = "• ${rec.filename} (${rec.docCount} docs, ${AppShareHelper.formatBytes(rec.sizeBytes)}) • ${fmt.format(Date(rec.createdAtMs))}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }

                BackupSyncTab.SYNC -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.CloudSync, null, tint = DocverseColors.CyanAccent)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text("Selective Folder Sync", fontWeight = FontWeight.Bold)
                                        Text(
                                            text = "Only syncs opted-in folders. Guest Mode stays offline.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = acctState.syncEnabled,
                                    onCheckedChange = { enabled ->
                                        val next = acctState.copy(syncEnabled = enabled)
                                        db.saveAccountState(next)
                                        acctState = next
                                    }
                                )
                            }

                            Text("Select Folders to Synchronize:", fontWeight = FontWeight.SemiBold)
                            if (vaultState.folders.isEmpty()) {
                                Text(
                                    "Create folders in Vault first, then opt specific folders into Sync here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                vaultState.folders.forEach { folder ->
                                    val checked = folder.id in syncedFolderIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                db.setFolderSyncEnabled(folder.id, !checked)
                                                syncedFolderIds = db.getSyncedFolderIds()
                                            }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(checked = checked, onCheckedChange = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(folder.name)
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = syncPassphrase,
                                onValueChange = { syncPassphrase = it },
                                label = { Text("Zero-Knowledge Sync Passphrase (min 6 chars)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            DocverseGradientButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        syncManager.syncSelectedFolders(serverUrl, syncPassphrase)
                                            .onSuccess { res ->
                                                syncQueue = db.getSyncQueue()
                                                acctState = db.loadAccountState()
                                                snackbarHostState.showSnackbar("Synced ${res.uploadedCount} • Conflicts: ${res.conflictsCount} • Failed: ${res.failedCount}")
                                            }
                                            .onFailure { snackbarHostState.showSnackbar("Sync error: ${it.message}") }
                                        isBusy = false
                                    }
                                },
                                enabled = acctState.syncEnabled && acctState.token.isNotBlank() && syncPassphrase.length >= 6 && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Run Selective Sync Now") }
                        }
                    }

                    if (syncQueue.isNotEmpty()) {
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Sync Queue & Conflicts (${syncQueue.size})", fontWeight = FontWeight.Bold)
                                syncQueue.forEach { item ->
                                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                        Text(
                                            text = "${item.title} — ${item.status.uppercase()}",
                                            fontWeight = FontWeight.SemiBold,
                                            color = when (item.status) {
                                                "synced" -> DocverseColors.EmeraldOk
                                                "conflict" -> DocverseColors.AmberWarn
                                                else -> DocverseColors.CrimsonDanger
                                            }
                                        )
                                        if (item.status == "conflict") {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedButton(onClick = {
                                                    scope.launch {
                                                        syncManager.syncSelectedFolders(serverUrl, syncPassphrase, setOf(item.documentId))
                                                        syncQueue = db.getSyncQueue()
                                                    }
                                                }) { Text("Keep Local") }
                                                OutlinedButton(onClick = {
                                                    scope.launch {
                                                        syncManager.pullServerVersionResolveConflict(
                                                            serverUrl, item.documentId, item.folderId, item.title, syncPassphrase
                                                        )
                                                        syncQueue = db.getSyncQueue()
                                                    }
                                                }) { Text("Keep Server Copy") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                BackupSyncTab.ACCOUNT -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.AccountCircle, null, tint = DocverseColors.ElectricBlue)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (acctState.token.isBlank()) "Guest Mode (No Account Required)" else "Signed in: ${acctState.email}",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = {
                                    serverUrl = it
                                    connectDb.saveServerUrl(it)
                                },
                                label = { Text("DOCVERSE Server URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (acctState.token.isBlank()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = !isRegisterMode, onClick = { isRegisterMode = false }, label = { Text("Login") })
                                    FilterChip(selected = isRegisterMode, onClick = { isRegisterMode = true }, label = { Text("Create Account") })
                                }
                                OutlinedTextField(
                                    value = emailInput,
                                    onValueChange = { emailInput = it },
                                    label = { Text("Email") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = accountPwdInput,
                                    onValueChange = { accountPwdInput = it },
                                    label = { Text("Account Password (separate from Vault lock)") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                DocverseGradientButton(
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            val res = if (isRegisterMode) {
                                                syncManager.register(serverUrl, emailInput, accountPwdInput)
                                            } else {
                                                syncManager.login(serverUrl, emailInput, accountPwdInput)
                                            }
                                            res.onSuccess {
                                                acctState = it
                                                accountPwdInput = ""
                                                snackbarHostState.showSnackbar("Account connected!")
                                            }.onFailure {
                                                snackbarHostState.showSnackbar("Auth failed: ${it.message}")
                                            }
                                            isBusy = false
                                        }
                                    },
                                    enabled = emailInput.contains("@") && accountPwdInput.length >= 6 && !isBusy,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (isRegisterMode) "Register Optional Account" else "Login") }
                            } else {
                                Text("Device ID: ${acctState.deviceId}", style = MaterialTheme.typography.bodySmall, color = DocverseColors.CyanAccent)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                syncManager.listDevices(serverUrl)
                                                    .onSuccess { devices = it }
                                                    .onFailure { snackbarHostState.showSnackbar("Device load error: ${it.message}") }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Devices, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Devices")
                                    }
                                    OutlinedButton(
                                        onClick = { acctState = syncManager.signOut() },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Sign Out") }
                                }
                                devices.forEach { dev ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(dev.name, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                text = "${dev.platform} • ${if (dev.revoked) "REVOKED" else "ACTIVE"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (dev.revoked) DocverseColors.CrimsonDanger else DocverseColors.EmeraldOk
                                            )
                                        }
                                        if (!dev.revoked) {
                                            OutlinedButton(onClick = {
                                                scope.launch {
                                                    syncManager.revokeDevice(serverUrl, dev.deviceId)
                                                        .onSuccess {
                                                            syncManager.listDevices(serverUrl).onSuccess { devices = it }
                                                        }
                                                }
                                            }) { Text("Revoke") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
