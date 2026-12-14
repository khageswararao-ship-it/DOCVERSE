package com.docverse.app.core.automation

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

enum class AutomationRuleKind(val label: String, val isDestructive: Boolean) {
    AUTO_ORGANIZE("Auto Folder Organize", false),
    AUTO_RENAME("Smart File Naming", false),
    DUPLICATE_CLEANUP("Duplicate Safe Cleanup", true),
    EXPIRY_GUARD("Expiry & Cache Guard", true),
    BACKUP_REMINDER("Backup Schedule Guard", false);

    companion object {
        fun fromString(raw: String?): AutomationRuleKind =
            entries.find { it.name.equals(raw, ignoreCase = true) } ?: AUTO_ORGANIZE
    }
}

data class AutomationRule(
    val id: String,
    val name: String,
    val description: String,
    val kind: AutomationRuleKind,
    val enabled: Boolean,
    val requiresConfirmation: Boolean,
    val patternOrExtensions: String,
    val keywords: String,
    val targetFolderName: String,
    val runCount: Int,
    val lastRunAtMs: Long?
)

data class AutomationRunLog(
    val id: String,
    val ruleId: String,
    val ruleName: String,
    val summary: String,
    val affectedCount: Int,
    val createdAtMs: Long
)

class AutomationDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "docverse_automation.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE automation_rules (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                description TEXT NOT NULL,
                kind TEXT NOT NULL,
                enabled INTEGER NOT NULL,
                requires_confirmation INTEGER NOT NULL,
                pattern_or_extensions TEXT NOT NULL,
                keywords TEXT NOT NULL,
                target_folder_name TEXT NOT NULL,
                run_count INTEGER NOT NULL,
                last_run_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE automation_logs (
                id TEXT PRIMARY KEY,
                rule_id TEXT NOT NULL,
                rule_name TEXT NOT NULL,
                summary TEXT NOT NULL,
                affected_count INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        // Starter workflow templates (disabled by default until user enables or runs explicitly)
        val defaults = listOf(
            AutomationRule(
                id = "tpl_org_pdf",
                name = "Auto-Organize PDFs",
                description = "Move root PDF files into a dedicated 'PDF Documents' Vault folder.",
                kind = AutomationRuleKind.AUTO_ORGANIZE,
                enabled = false,
                requiresConfirmation = false,
                patternOrExtensions = "pdf",
                keywords = "",
                targetFolderName = "PDF Documents",
                runCount = 0,
                lastRunAtMs = null
            ),
            AutomationRule(
                id = "tpl_org_finance",
                name = "Bills & Receipts Sorter",
                description = "Organize files matching invoice, receipt, bill, tax, or salary into 'Finance'.",
                kind = AutomationRuleKind.AUTO_ORGANIZE,
                enabled = false,
                requiresConfirmation = false,
                patternOrExtensions = "pdf,jpg,jpeg,png",
                keywords = "invoice,receipt,bill,tax,salary",
                targetFolderName = "Finance",
                runCount = 0,
                lastRunAtMs = null
            ),
            AutomationRule(
                id = "tpl_naming_date",
                name = "Standard Date Naming",
                description = "Prefix Vault titles with creation month ({YYYY}-{MM}_{ORIG}) consistently.",
                kind = AutomationRuleKind.AUTO_RENAME,
                enabled = false,
                requiresConfirmation = true,
                patternOrExtensions = "{YYYY}-{MM}_{ORIG}",
                keywords = "",
                targetFolderName = "",
                runCount = 0,
                lastRunAtMs = null
            ),
            AutomationRule(
                id = "tpl_dupe_cleanup",
                name = "Duplicate Safe Cleanup",
                description = "Keep one original per SHA-256 hash and move extra copies to Recently Deleted (requires approval).",
                kind = AutomationRuleKind.DUPLICATE_CLEANUP,
                enabled = false,
                requiresConfirmation = true,
                patternOrExtensions = "",
                keywords = "",
                targetFolderName = "",
                runCount = 0,
                lastRunAtMs = null
            )
        )
        defaults.forEach { insertRuleInternal(db, it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun insertRuleInternal(db: SQLiteDatabase, rule: AutomationRule) {
        db.insertWithOnConflict("automation_rules", null, ContentValues().apply {
            put("id", rule.id)
            put("name", rule.name)
            put("description", rule.description)
            put("kind", rule.kind.name)
            put("enabled", if (rule.enabled) 1 else 0)
            put("requires_confirmation", if (rule.requiresConfirmation) 1 else 0)
            put("pattern_or_extensions", rule.patternOrExtensions)
            put("keywords", rule.keywords)
            put("target_folder_name", rule.targetFolderName)
            put("run_count", rule.runCount)
            if (rule.lastRunAtMs != null) put("last_run_at", rule.lastRunAtMs) else putNull("last_run_at")
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun upsertRule(rule: AutomationRule) {
        insertRuleInternal(writableDatabase, rule)
    }

    fun deleteRule(ruleId: String) {
        writableDatabase.delete("automation_rules", "id = ?", arrayOf(ruleId))
    }

    fun listRules(): List<AutomationRule> {
        val out = mutableListOf<AutomationRule>()
        readableDatabase.rawQuery(
            "SELECT id, name, description, kind, enabled, requires_confirmation, pattern_or_extensions, keywords, target_folder_name, run_count, last_run_at FROM automation_rules ORDER BY enabled DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    AutomationRule(
                        id = c.getString(0),
                        name = c.getString(1),
                        description = c.getString(2),
                        kind = AutomationRuleKind.fromString(c.getString(3)),
                        enabled = c.getInt(4) == 1,
                        requiresConfirmation = c.getInt(5) == 1,
                        patternOrExtensions = c.getString(6),
                        keywords = c.getString(7),
                        targetFolderName = c.getString(8),
                        runCount = c.getInt(9),
                        lastRunAtMs = if (c.isNull(10)) null else c.getLong(10)
                    )
                )
            }
        }
        return out
    }

    fun recordLog(ruleId: String, ruleName: String, summary: String, affectedCount: Int) {
        writableDatabase.insert("automation_logs", null, ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("rule_id", ruleId)
            put("rule_name", ruleName)
            put("summary", summary)
            put("affected_count", affectedCount)
            put("created_at", System.currentTimeMillis())
        })
    }

    fun getRecentLogs(limit: Int = 40): List<AutomationRunLog> {
        val out = mutableListOf<AutomationRunLog>()
        readableDatabase.rawQuery(
            "SELECT id, rule_id, rule_name, summary, affected_count, created_at FROM automation_logs ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    AutomationRunLog(
                        id = c.getString(0),
                        ruleId = c.getString(1),
                        ruleName = c.getString(2),
                        summary = c.getString(3),
                        affectedCount = c.getInt(4),
                        createdAtMs = c.getLong(5)
                    )
                )
            }
        }
        return out
    }
}
