package com.docverse.app.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.docverse.app.core.automation.AutomationEngine
import com.docverse.app.core.automation.AutomationPreview
import com.docverse.app.core.automation.AutomationRule
import com.docverse.app.core.automation.AutomationRuleKind
import com.docverse.app.core.insights.DocverseInsightsSnapshot
import com.docverse.app.core.insights.InsightsAggregator
import com.docverse.app.core.security.SecurityAuditDb
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState
import com.docverse.app.core.workspace.WorkspaceUiState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class InsightsAutomationTab(val label: String) {
    INSIGHTS("Private Insights"),
    AUTOMATION("Automation Rules")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsAndAutomationScreen(
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    workspaceState: WorkspaceUiState,
    initialTab: InsightsAutomationTab = InsightsAutomationTab.INSIGHTS,
    onOpenRecentlyDeleted: () -> Unit,
    onOpenBackupSync: () -> Unit,
    onOpenSchedule: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val auditDb = remember { SecurityAuditDb(context) }
    val insightsAgg = remember { InsightsAggregator(context, auditDb) }
    val automationEngine = remember { AutomationEngine(context, vaultRepo) }
    val autoState by automationEngine.state.collectAsStateWithLifecycle()

    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var snapshot by remember { mutableStateOf<DocverseInsightsSnapshot?>(null) }
    var refreshNonce by remember { mutableStateOf(0) }
    var activePreview by remember { mutableStateOf<AutomationPreview?>(null) }
    var confirmRunRule by remember { mutableStateOf<AutomationRule?>(null) }
    var showCreateRuleDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val fmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

    LaunchedEffect(vaultState, workspaceState, refreshNonce) {
        snapshot = insightsAgg.loadSnapshot(vaultState, workspaceState)
        automationEngine.refresh()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (activeTab == InsightsAutomationTab.INSIGHTS) Icons.Rounded.Analytics else Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = DocverseColors.ElectricBlue
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(activeTab.label, fontWeight = FontWeight.Bold)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { refreshNonce++ }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InsightsAutomationTab.entries.forEach { tab ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }

            if (activeTab == InsightsAutomationTab.INSIGHTS) {
                val s = snapshot
                if (s == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("Private Storage & Activity Overview", fontWeight = FontWeight.Bold, color = DocverseColors.ElectricBlue)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    val ratio = if (s.deviceTotalBytes > 0L) {
                                        (s.deviceUsedBytes.toFloat() / s.deviceTotalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    Text(
                                        text = "Vault Encrypted: ${AppShareHelper.formatBytes(s.vaultEncryptedBytes)} • Mobile Free: ${AppShareHelper.formatBytes(s.deviceFreeBytes)} / ${AppShareHelper.formatBytes(s.deviceTotalBytes)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "${s.activeDocCount} active docs (${s.totalPdfPages} PDF pages) • ${s.folderCount} folders • ${s.favoriteCount} favorites • ${s.duplicateExtraCount} duplicates • ${s.trashedCount} deleted",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        item {
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("File Types Breakdown", fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    if (s.fileTypeStats.isEmpty()) {
                                        Text("No documents in Encrypted Vault yet.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    } else {
                                        s.fileTypeStats.forEach { stat ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("${stat.label} (${stat.count})", fontWeight = FontWeight.Medium)
                                                Text(AppShareHelper.formatBytes(stat.totalBytes), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                            }
                                            LinearProgressIndicator(progress = { stat.shareRatio }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Transfers, Backup, Sync & Schedule", fontWeight = FontWeight.Bold)
                                    Text("Transfers: ${s.transferTotalCount} total (${s.transferSentCount} sent, ${s.transferReceivedCount} received, ${s.transferNearbyCount} offline nearby • ${AppShareHelper.formatBytes(s.transferBytesTotal)})", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        text = "Backups: ${s.backupCount} .pdfvault archive(s) • Reminder: ${s.autoBackupFreq.uppercase()} • Last: ${if (s.lastBackupAtMs > 0L) fmt.format(Date(s.lastBackupAtMs)) else "Never"}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Selective Sync: ${if (s.syncEnabled) "Enabled" else "Off"} • ${s.syncedFolderCount} opted-in folder(s) • ${s.syncPendingOrConflictCount} pending/conflict",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Schedule: ${s.scheduleQueuedCount} queued • ${s.scheduleDeliveredOrUnlockedCount} delivered/unlocked • ${s.scheduleFailedOrExpiredCount} expired/failed",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Workspace: ${s.workspaceCount} shared folder(s) (${s.workspaceSharedDocCount} doc(s)) • Automation: ${s.automationRuleEnabledCount} active rules (${s.automationRunCount} runs)",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        item {
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("Recent Transfers", fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    if (s.recentTransfers.isEmpty()) {
                                        Text("No transfers recorded yet.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    } else {
                                        s.recentTransfers.forEach { tr ->
                                            Text(
                                                text = "• ${tr.direction.uppercase()} ${tr.fileCount} file(s) (${AppShareHelper.formatBytes(tr.totalBytes)}) via ${tr.transport} — ${tr.status} (${fmt.format(Date(tr.createdAtMs))})",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Automation Tab
                DocverseGradientButton(
                    onClick = { showCreateRuleDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("New Automation Workflow Rule")
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (autoState.reminders.isNotEmpty()) {
                        items(autoState.reminders, key = { it.id }) { rem ->
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = DocverseColors.AmberWarn)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rem.title, fontWeight = FontWeight.Bold)
                                        Text(rem.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    TextButton(onClick = {
                                        when (rem.kind) {
                                            "cache" -> {
                                                val freed = automationEngine.clearSafeTempCaches()
                                                scope.launch { snackbarHostState.showSnackbar("Cleared ${AppShareHelper.formatBytes(freed)} temp cache") }
                                            }
                                            "trash_expiring" -> onOpenRecentlyDeleted()
                                            "backup_overdue" -> onOpenBackupSync()
                                            "schedule_expired" -> onOpenSchedule()
                                        }
                                    }) {
                                        Text(rem.actionLabel)
                                    }
                                }
                            }
                        }
                    }

                    items(autoState.rules, key = { it.id }) { rule ->
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rule.name, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = "${rule.kind.label} • Runs: ${rule.runCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DocverseColors.ElectricBlue
                                        )
                                    }
                                    Switch(
                                        checked = rule.enabled,
                                        onCheckedChange = { automationEngine.toggleRule(rule, it) }
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(rule.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { activePreview = automationEngine.previewRule(rule) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Preview")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (rule.requiresConfirmation || rule.kind.isDestructive) {
                                                confirmRunRule = rule
                                            } else {
                                                automationEngine.executeRule(rule)
                                                    .onSuccess { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                                    .onFailure { err -> scope.launch { snackbarHostState.showSnackbar("Failed: ${err.message}") } }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Run Now")
                                    }
                                    if (!rule.id.startsWith("tpl_")) {
                                        IconButton(onClick = { automationEngine.deleteRule(rule.id) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Rule", tint = DocverseColors.CrimsonDanger)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (autoState.logs.isNotEmpty()) {
                        item {
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("Workflow Activity Log", fontWeight = FontWeight.Bold)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    autoState.logs.take(10).forEach { log ->
                                        Text(
                                            text = "• ${log.ruleName}: ${log.summary} (${fmt.format(Date(log.createdAtMs))})",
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

    activePreview?.let { prev ->
        AlertDialog(
            onDismissRequest = { activePreview = null },
            title = { Text("Dry-Run Preview • ${prev.rule.name}") },
            text = {
                Column {
                    Text(prev.summary, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (prev.sampleLines.isEmpty()) {
                        Text("No matching items currently need action.", color = colors.onSurfaceVariant)
                    } else {
                        prev.sampleLines.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val rule = prev.rule
                    activePreview = null
                    if (rule.requiresConfirmation || rule.kind.isDestructive) {
                        confirmRunRule = rule
                    } else {
                        automationEngine.executeRule(rule)
                            .onSuccess { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                            .onFailure { err -> scope.launch { snackbarHostState.showSnackbar("Failed: ${err.message}") } }
                    }
                }) { Text("Run Now") }
            },
            dismissButton = { TextButton(onClick = { activePreview = null }) { Text("Close") } }
        )
    }

    confirmRunRule?.let { rule ->
        val preview = remember(rule.id) { automationEngine.previewRule(rule) }
        AlertDialog(
            onDismissRequest = { confirmRunRule = null },
            title = { Text("Confirm Workflow Action") },
            text = {
                Column {
                    Text("Explicit confirmation is required before running '${rule.name}':")
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(preview.summary, fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRunRule = null
                    automationEngine.executeRule(rule)
                        .onSuccess { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                        .onFailure { err -> scope.launch { snackbarHostState.showSnackbar("Failed: ${err.message}") } }
                }) { Text("Confirm & Run") }
            },
            dismissButton = { TextButton(onClick = { confirmRunRule = null }) { Text("Cancel") } }
        )
    }

    if (showCreateRuleDialog) {
        var ruleName by remember { mutableStateOf("") }
        var kind by remember { mutableStateOf(AutomationRuleKind.AUTO_ORGANIZE) }
        var extsOrPattern by remember { mutableStateOf("pdf") }
        var keywords by remember { mutableStateOf("") }
        var targetFolder by remember { mutableStateOf("Sorted Docs") }

        AlertDialog(
            onDismissRequest = { showCreateRuleDialog = false },
            title = { Text("Create Custom Workflow Rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ruleName,
                        onValueChange = { ruleName = it },
                        label = { Text("Rule Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            AutomationRuleKind.AUTO_ORGANIZE,
                            AutomationRuleKind.AUTO_RENAME,
                            AutomationRuleKind.DUPLICATE_CLEANUP
                        ).forEach { opt ->
                            FilterChip(
                                selected = kind == opt,
                                onClick = {
                                    kind = opt
                                    if (opt == AutomationRuleKind.AUTO_RENAME) extsOrPattern = "{YYYY}-{MM}_{ORIG}"
                                    else if (opt == AutomationRuleKind.AUTO_ORGANIZE) extsOrPattern = "pdf"
                                },
                                label = {
                                    Text(
                                        when (opt) {
                                            AutomationRuleKind.AUTO_ORGANIZE -> "Organize"
                                            AutomationRuleKind.AUTO_RENAME -> "Rename"
                                            else -> "Dupes"
                                        }
                                    )
                                }
                            )
                        }
                    }
                    if (kind != AutomationRuleKind.DUPLICATE_CLEANUP) {
                        OutlinedTextField(
                            value = extsOrPattern,
                            onValueChange = { extsOrPattern = it },
                            label = {
                                Text(if (kind == AutomationRuleKind.AUTO_RENAME) "Naming Pattern" else "Extensions (e.g. pdf,jpg)")
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (kind == AutomationRuleKind.AUTO_ORGANIZE) {
                        OutlinedTextField(
                            value = keywords,
                            onValueChange = { keywords = it },
                            label = { Text("Optional Keywords (comma-separated)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = targetFolder,
                            onValueChange = { targetFolder = it },
                            label = { Text("Target Folder Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    automationEngine.createCustomRule(
                        name = ruleName,
                        kind = kind,
                        patternOrExtensions = extsOrPattern,
                        keywords = keywords,
                        targetFolderName = targetFolder
                    ).onSuccess {
                        showCreateRuleDialog = false
                    }.onFailure { err ->
                        scope.launch { snackbarHostState.showSnackbar(err.message ?: "Invalid rule") }
                    }
                }) { Text("Create Rule") }
            },
            dismissButton = { TextButton(onClick = { showCreateRuleDialog = false }) { Text("Cancel") } }
        )
    }
}
