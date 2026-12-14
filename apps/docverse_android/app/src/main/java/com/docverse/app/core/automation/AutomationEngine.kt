package com.docverse.app.core.automation

import android.content.Context
import com.docverse.app.core.backup.BackupAndSyncDb
import com.docverse.app.core.schedule.ScheduleDb
import com.docverse.app.core.schedule.ScheduleStatus
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Pure JVM rule evaluator & filename formatter (no Android dependencies). */
object PureAutomationPlanner {

    fun formatRenamedTitle(originalTitle: String, pattern: String, yyyyMmDd: String): String {
        val trimmed = originalTitle.trim()
        val year = yyyyMmDd.take(4).ifBlank { "2026" }
        val month = yyyyMmDd.drop(5).take(2).ifBlank { "01" }
        val ymPrefix = "$year-$month"
        if (trimmed.startsWith(ymPrefix)) return trimmed

        return pattern
            .replace("{YYYY}", year)
            .replace("{MM}", month)
            .replace("{DATE}", yyyyMmDd)
            .replace("{ORIG}", trimmed)
            .trim()
            .ifBlank { trimmed }
    }

    fun matchesOrganizeRule(
        filename: String,
        extension: String,
        extensionsCsv: String,
        keywordsCsv: String
    ): Boolean {
        val ext = extension.trim().lowercase(Locale.ROOT)
        val allowedExts = extensionsCsv
            .split(',', ' ')
            .map { it.trim().lowercase(Locale.ROOT).removePrefix(".") }
            .filter { it.isNotEmpty() }

        val extMatch = allowedExts.isEmpty() || ext in allowedExts
        val words = keywordsCsv
            .split(',', ' ')
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }

        if (words.isEmpty()) return extMatch
        val lowerName = filename.lowercase(Locale.ROOT)
        return extMatch && words.any { lowerName.contains(it) }
    }

    fun selectDuplicateExtras(activeDocs: List<VaultDocument>): List<VaultDocument> {
        return activeDocs
            .filter { !it.isTrashed }
            .groupBy { it.sha256Hash }
            .values
            .filter { it.size > 1 }
            .flatMap { group ->
                // Keep earliest imported copy, return extra copies only
                group.sortedBy { it.createdAtMs }.drop(1)
            }
    }

    fun findExpiringTrash(docs: List<VaultDocument>, nowMs: Long, warnAfterDays: Int = 25): List<VaultDocument> {
        val minAgeMs = warnAfterDays.toLong() * 24L * 60L * 60L * 1000L
        return docs.filter { doc ->
            doc.isTrashed && doc.trashedAtMs != null && (nowMs - doc.trashedAtMs) >= minAgeMs
        }
    }
}

data class AutomationPreview(
    val rule: AutomationRule,
    val matchingDocIds: List<String>,
    val summary: String,
    val sampleLines: List<String>
)

data class AutomationReminderBanner(
    val id: String,
    val title: String,
    val detail: String,
    val actionLabel: String,
    val kind: String // cache | trash_expiring | backup_overdue | schedule_expired
)

data class AutomationUiState(
    val rules: List<AutomationRule> = emptyList(),
    val logs: List<AutomationRunLog> = emptyList(),
    val reminders: List<AutomationReminderBanner> = emptyList()
)

class AutomationEngine(
    context: Context,
    private val vaultRepo: VaultRepository,
    private val backupDb: BackupAndSyncDb = BackupAndSyncDb(context),
    private val scheduleDb: ScheduleDb = ScheduleDb(context)
) {
    private val appContext = context.applicationContext
    private val db = AutomationDb(appContext)
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private val _state = MutableStateFlow(AutomationUiState())
    val state: StateFlow<AutomationUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _state.value = AutomationUiState(
            rules = db.listRules(),
            logs = db.getRecentLogs(),
            reminders = computeReminders()
        )
    }

    fun toggleRule(rule: AutomationRule, enabled: Boolean) {
        db.upsertRule(rule.copy(enabled = enabled))
        db.recordLog(
            rule.id,
            rule.name,
            if (enabled) "Enabled workflow rule" else "Disabled workflow rule",
            0
        )
        refresh()
    }

    fun createCustomRule(
        name: String,
        kind: AutomationRuleKind,
        patternOrExtensions: String,
        keywords: String,
        targetFolderName: String
    ): Result<AutomationRule> = runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "Rule name cannot be blank" }
        val rule = AutomationRule(
            id = "rule_" + UUID.randomUUID().toString().take(8),
            name = cleanName,
            description = when (kind) {
                AutomationRuleKind.AUTO_ORGANIZE -> "Move matching (${patternOrExtensions.ifBlank { "any" }}) files into '${targetFolderName.ifBlank { "Sorted" }}'"
                AutomationRuleKind.AUTO_RENAME -> "Rename Vault titles using pattern '${patternOrExtensions.ifBlank { "{YYYY}-{MM}_{ORIG}" }}'"
                AutomationRuleKind.DUPLICATE_CLEANUP -> "Move duplicate Vault copies to Recently Deleted (requires confirmation)"
                AutomationRuleKind.EXPIRY_GUARD -> "Review stale temp caches & expiring Recently Deleted files"
                AutomationRuleKind.BACKUP_REMINDER -> "Check overdue .pdfvault encrypted backups"
            },
            kind = kind,
            enabled = true,
            requiresConfirmation = kind.isDestructive,
            patternOrExtensions = patternOrExtensions.trim(),
            keywords = keywords.trim(),
            targetFolderName = targetFolderName.trim().ifBlank { "Sorted" },
            runCount = 0,
            lastRunAtMs = null
        )
        db.upsertRule(rule)
        db.recordLog(rule.id, rule.name, "Created workflow rule", 0)
        refresh()
        rule
    }

    fun deleteRule(ruleId: String) {
        db.deleteRule(ruleId)
        refresh()
    }

    fun previewRule(rule: AutomationRule): AutomationPreview {
        val allDocs = vaultRepo.state.value.documents
        val activeDocs = allDocs.filter { !it.isTrashed }
        return when (rule.kind) {
            AutomationRuleKind.AUTO_ORGANIZE -> {
                val targetFolder = vaultRepo.state.value.folders.find {
                    it.parentId == null && it.name.equals(rule.targetFolderName, ignoreCase = true)
                }
                val matches = activeDocs.filter { doc ->
                    doc.folderId != targetFolder?.id &&
                        doc.folderId == null &&
                        PureAutomationPlanner.matchesOrganizeRule(
                            doc.originalFilename,
                            doc.fileExtension,
                            rule.patternOrExtensions,
                            rule.keywords
                        )
                }
                AutomationPreview(
                    rule = rule,
                    matchingDocIds = matches.map { it.id },
                    summary = "${matches.size} root file(s) ready to organize into '${rule.targetFolderName}'",
                    sampleLines = matches.take(6).map { "${it.originalFilename} -> ${rule.targetFolderName}/" }
                )
            }

            AutomationRuleKind.AUTO_RENAME -> {
                val pattern = rule.patternOrExtensions.ifBlank { "{YYYY}-{MM}_{ORIG}" }
                val candidates = activeDocs.mapNotNull { doc ->
                    val newTitle = PureAutomationPlanner.formatRenamedTitle(
                        doc.title,
                        pattern,
                        dateFmt.format(Date(doc.createdAtMs))
                    )
                    if (newTitle != doc.title) doc to newTitle else null
                }
                AutomationPreview(
                    rule = rule,
                    matchingDocIds = candidates.map { it.first.id },
                    summary = "${candidates.size} document title(s) will be standardized",
                    sampleLines = candidates.take(6).map { "${it.first.title} -> ${it.second}" }
                )
            }

            AutomationRuleKind.DUPLICATE_CLEANUP -> {
                val extras = PureAutomationPlanner.selectDuplicateExtras(activeDocs)
                val totalSaved = extras.sumOf { it.sizeBytes }
                AutomationPreview(
                    rule = rule,
                    matchingDocIds = extras.map { it.id },
                    summary = "${extras.size} duplicate copy/copies found (${AppShareHelper.formatBytes(totalSaved)} recoverable to Recently Deleted)",
                    sampleLines = extras.take(6).map { "${it.originalFilename} (${AppShareHelper.formatBytes(it.sizeBytes)})" }
                )
            }

            AutomationRuleKind.EXPIRY_GUARD, AutomationRuleKind.BACKUP_REMINDER -> {
                val reminders = computeReminders()
                AutomationPreview(
                    rule = rule,
                    matchingDocIds = emptyList(),
                    summary = "${reminders.size} active alert(s) checked",
                    sampleLines = reminders.map { "${it.title}: ${it.detail}" }
                )
            }
        }
    }

    fun executeRule(rule: AutomationRule): Result<String> = runCatching {
        val now = System.currentTimeMillis()
        val msg = when (rule.kind) {
            AutomationRuleKind.AUTO_ORGANIZE -> {
                val preview = previewRule(rule)
                if (preview.matchingDocIds.isEmpty()) {
                    "No matching root files needed moving"
                } else {
                    val dest = vaultRepo.ensureFolder(rule.targetFolderName)
                    vaultRepo.moveDocuments(preview.matchingDocIds, dest.id)
                    "Organized ${preview.matchingDocIds.size} file(s) into '${dest.name}'"
                }
            }

            AutomationRuleKind.AUTO_RENAME -> {
                val pattern = rule.patternOrExtensions.ifBlank { "{YYYY}-{MM}_{ORIG}" }
                var renamed = 0
                vaultRepo.state.value.documents.filter { !it.isTrashed }.forEach { doc ->
                    val nextTitle = PureAutomationPlanner.formatRenamedTitle(
                        doc.title,
                        pattern,
                        dateFmt.format(Date(doc.createdAtMs))
                    )
                    if (nextTitle != doc.title) {
                        vaultRepo.renameDocument(doc.id, nextTitle)
                        renamed++
                    }
                }
                "Renamed $renamed document title(s)"
            }

            AutomationRuleKind.DUPLICATE_CLEANUP -> {
                val extras = PureAutomationPlanner.selectDuplicateExtras(vaultRepo.state.value.documents)
                if (extras.isEmpty()) {
                    "No duplicate files found"
                } else {
                    vaultRepo.moveToTrash(extras.map { it.id })
                    "Moved ${extras.size} duplicate copy/copies safely to Recently Deleted"
                }
            }

            AutomationRuleKind.EXPIRY_GUARD -> {
                val freed = clearSafeTempCaches()
                "Cleared ${AppShareHelper.formatBytes(freed)} temporary viewer/preview cache"
            }

            AutomationRuleKind.BACKUP_REMINDER -> {
                "Checked backup status (${computeReminders().size} alert(s))"
            }
        }

        val count = Regex("\\d+").find(msg)?.value?.toIntOrNull() ?: 0
        db.upsertRule(rule.copy(runCount = rule.runCount + 1, lastRunAtMs = now))
        db.recordLog(rule.id, rule.name, msg, count)
        refresh()
        msg
    }

    fun clearSafeTempCaches(): Long {
        var bytes = 0L
        listOf("reader_tmp", "device_preview", "sync_tmp").forEach { sub ->
            val dir = File(appContext.cacheDir, sub)
            if (dir.exists()) {
                dir.walkTopDown().forEach { f ->
                    if (f.isFile) {
                        bytes += f.length()
                        f.delete()
                    }
                }
            }
        }
        if (bytes > 0L) {
            db.recordLog("cache_clean", "Cache Cleanup", "Cleared ${AppShareHelper.formatBytes(bytes)} temp preview files", 1)
            refresh()
        }
        return bytes
    }

    private fun computeReminders(): List<AutomationReminderBanner> {
        val list = mutableListOf<AutomationReminderBanner>()
        val now = System.currentTimeMillis()
        val docs = vaultRepo.state.value.documents

        val expiringTrash = PureAutomationPlanner.findExpiringTrash(docs, now)
        if (expiringTrash.isNotEmpty()) {
            list.add(
                AutomationReminderBanner(
                    id = "trash_expiring",
                    title = "${expiringTrash.size} Recently Deleted File(s) Expiring Soon",
                    detail = "Review in Vault -> Recently Deleted before 30-day permanent removal.",
                    actionLabel = "Open Trash",
                    kind = "trash_expiring"
                )
            )
        }

        val cacheBytes = calculateTempCacheBytes()
        if (cacheBytes >= 2L * 1024L * 1024L) {
            list.add(
                AutomationReminderBanner(
                    id = "cache_cleanup",
                    title = "Temporary Cache Cleanup Recommended",
                    detail = "${AppShareHelper.formatBytes(cacheBytes)} of temporary decrypted previews can be safely cleared.",
                    actionLabel = "Clean Cache",
                    kind = "cache"
                )
            )
        }

        val acct = backupDb.loadAccountState()
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        if (docs.any { !it.isTrashed } && (acct.lastBackupAtMs == 0L || now - acct.lastBackupAtMs > sevenDaysMs)) {
            list.add(
                AutomationReminderBanner(
                    id = "backup_overdue",
                    title = "Encrypted .pdfvault Backup Reminder",
                    detail = if (acct.lastBackupAtMs == 0L) {
                        "No encrypted .pdfvault backup has been exported yet."
                    } else {
                        "Last .pdfvault backup was over 7 days ago."
                    },
                    actionLabel = "Back Up Now",
                    kind = "backup_overdue"
                )
            )
        }

        val expiredJobs = scheduleDb.getAllJobs().count {
            it.status == ScheduleStatus.EXPIRED || it.status == ScheduleStatus.FAILED
        }
        if (expiredJobs > 0) {
            list.add(
                AutomationReminderBanner(
                    id = "schedule_cleanup",
                    title = "$expiredJobs Expired / Failed Scheduled Task(s)",
                    detail = "Review or clear finished tasks in DOCVERSE Schedule.",
                    actionLabel = "View Schedule",
                    kind = "schedule_expired"
                )
            )
        }
        return list
    }

    private fun calculateTempCacheBytes(): Long {
        var total = 0L
        listOf("reader_tmp", "device_preview", "sync_tmp", "exports").forEach { sub ->
            val d = File(appContext.cacheDir, sub)
            if (d.exists()) {
                d.walkTopDown().forEach { if (it.isFile) total += it.length() }
            }
        }
        return total
    }
}
