package com.docverse.app.core.insights

import android.content.Context
import com.docverse.app.core.automation.AutomationDb
import com.docverse.app.core.backup.BackupAndSyncDb
import com.docverse.app.core.connect.ConnectDb
import com.docverse.app.core.connect.TransferHistoryEntry
import com.docverse.app.core.schedule.ScheduleDb
import com.docverse.app.core.schedule.ScheduleStatus
import com.docverse.app.core.security.SecurityAuditDb
import com.docverse.app.core.security.SecurityAuditEntry
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultUiState
import com.docverse.app.core.workspace.WorkspaceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class FileTypeStat(
    val label: String,
    val count: Int,
    val totalBytes: Long,
    val shareRatio: Float
)

data class DocverseInsightsSnapshot(
    val deviceUsedBytes: Long,
    val deviceTotalBytes: Long,
    val deviceFreeBytes: Long,
    val vaultEncryptedBytes: Long,
    val activeDocCount: Int,
    val favoriteCount: Int,
    val trashedCount: Int,
    val folderCount: Int,
    val duplicateExtraCount: Int,
    val totalPdfPages: Int,
    val fileTypeStats: List<FileTypeStat>,
    val transferTotalCount: Int,
    val transferSentCount: Int,
    val transferReceivedCount: Int,
    val transferNearbyCount: Int,
    val transferBytesTotal: Long,
    val recentTransfers: List<TransferHistoryEntry>,
    val backupCount: Int,
    val lastBackupAtMs: Long,
    val autoBackupFreq: String,
    val syncEnabled: Boolean,
    val syncedFolderCount: Int,
    val syncPendingOrConflictCount: Int,
    val scheduleTotalCount: Int,
    val scheduleQueuedCount: Int,
    val scheduleDeliveredOrUnlockedCount: Int,
    val scheduleFailedOrExpiredCount: Int,
    val workspaceCount: Int,
    val workspaceSharedDocCount: Int,
    val automationRuleEnabledCount: Int,
    val automationRunCount: Int,
    val recentSecurityEvents: List<SecurityAuditEntry>
)

/** Pure JVM breakdown calculator so metrics can be verified in unit tests. */
object PureInsightsMath {
    fun computeFileTypeBreakdown(activeDocs: List<VaultDocument>): List<FileTypeStat> {
        if (activeDocs.isEmpty()) return emptyList()
        val totalBytes = activeDocs.sumOf { it.sizeBytes }.coerceAtLeast(1L)

        fun bucket(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
            "pdf" -> "PDF"
            "jpg", "jpeg", "png", "webp" -> "Images"
            "docx", "xlsx", "pptx", "doc", "xls", "ppt" -> "Office"
            "txt", "md", "csv" -> "Text"
            else -> "Other"
        }

        return activeDocs
            .groupBy { bucket(it.fileExtension) }
            .entries
            .map { (label, group) ->
                val bytes = group.sumOf { it.sizeBytes }
                FileTypeStat(
                    label = label,
                    count = group.size,
                    totalBytes = bytes,
                    shareRatio = (bytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                )
            }
            .sortedByDescending { it.totalBytes }
    }
}

class InsightsAggregator(
    context: Context,
    private val auditDb: SecurityAuditDb
) {
    private val appContext = context.applicationContext
    private val connectDb = ConnectDb(appContext)
    private val backupDb = BackupAndSyncDb(appContext)
    private val scheduleDb = ScheduleDb(appContext)
    private val automationDb = AutomationDb(appContext)

    suspend fun loadSnapshot(
        vaultState: VaultUiState,
        workspaceState: WorkspaceUiState
    ): DocverseInsightsSnapshot = withContext(Dispatchers.IO) {
        val (freeBytes, totalBytes) = AppShareHelper.getDeviceFreeSpaceSummary()
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)

        val activeDocs = vaultState.documents.filter { !it.isTrashed }
        val trashedDocs = vaultState.documents.filter { it.isTrashed }
        val dupeExtras = vaultState.duplicateGroups.sumOf { (it.size - 1).coerceAtLeast(0) }

        val transfers = connectDb.getHistory(100)
        val backups = backupDb.getBackupHistory()
        val acct = backupDb.loadAccountState()
        val syncedFolders = backupDb.getSyncedFolderIds()
        val syncQueue = backupDb.getSyncQueue()
        val jobs = scheduleDb.getAllJobs()
        val rules = automationDb.listRules()
        val secEvents = auditDb.getRecentLogs(12)

        DocverseInsightsSnapshot(
            deviceUsedBytes = usedBytes,
            deviceTotalBytes = totalBytes,
            deviceFreeBytes = freeBytes,
            vaultEncryptedBytes = vaultState.totalEncryptedBytes,
            activeDocCount = activeDocs.size,
            favoriteCount = activeDocs.count { it.isFavorite },
            trashedCount = trashedDocs.size,
            folderCount = vaultState.folders.size,
            duplicateExtraCount = dupeExtras,
            totalPdfPages = activeDocs.sumOf { it.pageCount.coerceAtLeast(0) },
            fileTypeStats = PureInsightsMath.computeFileTypeBreakdown(activeDocs),
            transferTotalCount = transfers.size,
            transferSentCount = transfers.count { it.direction == "send" },
            transferReceivedCount = transfers.count { it.direction == "receive" },
            transferNearbyCount = transfers.count { it.transport != "internet_relay" },
            transferBytesTotal = transfers.sumOf { it.totalBytes },
            recentTransfers = transfers.take(4),
            backupCount = backups.size,
            lastBackupAtMs = acct.lastBackupAtMs,
            autoBackupFreq = acct.autoBackupFreq,
            syncEnabled = acct.syncEnabled,
            syncedFolderCount = syncedFolders.size,
            syncPendingOrConflictCount = syncQueue.count { it.status != "synced" },
            scheduleTotalCount = jobs.size,
            scheduleQueuedCount = jobs.count { it.status == ScheduleStatus.QUEUED || it.status == ScheduleStatus.UPLOADED },
            scheduleDeliveredOrUnlockedCount = jobs.count {
                it.status == ScheduleStatus.DELIVERED || it.status == ScheduleStatus.UNLOCKED || it.status == ScheduleStatus.RECEIVED
            },
            scheduleFailedOrExpiredCount = jobs.count {
                it.status == ScheduleStatus.FAILED || it.status == ScheduleStatus.EXPIRED
            },
            workspaceCount = workspaceState.workspaces.size,
            workspaceSharedDocCount = workspaceState.docsByWs.values.sumOf { it.size },
            automationRuleEnabledCount = rules.count { it.enabled },
            automationRunCount = rules.sumOf { it.runCount },
            recentSecurityEvents = secEvents
        )
    }
}
