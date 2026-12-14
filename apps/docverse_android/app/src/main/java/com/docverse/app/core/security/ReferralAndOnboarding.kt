package com.docverse.app.core.security

import java.security.MessageDigest
import java.util.Locale

object OnboardingPolicy {
    const val CREATOR_NAME = "Ravada Khageswar Rao"

    val RULES_TEXT: String = """
        DOCVERSE — USER AGREEMENT, DEFAULT READER & PLATFORM RULES

        Please read every rule below carefully before using DOCVERSE on your device:

        1. Default PDF, Document & File Reader
        By accepting these rules, you agree to configure and use DOCVERSE as your primary default reader and opener for PDF files, office documents, text notes, scanned documents, and media previews opened from mobile storage, messaging apps, downloads, and browsers.

        2. Personal Name Account (No Guest Access)
        DOCVERSE does not allow anonymous Guest usage. Every user must register their personal Full Name and agree to these terms before accessing documents. Once registered, your profile name stays locked unless you share the DOCVERSE installer with 5 friends who each install DOCVERSE on their devices, accept these same rules, and verify their login receipt codes.

        3. Mobile Storage, Media & Bluetooth Permissions
        Granting All Files Access, Photos & Videos access, and Bluetooth permissions enables DOCVERSE to read documents directly across your mobile storage without manual importing and lets you run high-speed Quick Share transfers anytime over Internet or offline Bluetooth/Wi-Fi.

        4. Saved Contacts & Quick File Sharing
        When sharing files repeatedly with another user via Internet 5-Minute Temporary ID or Offline Bluetooth/Wi-Fi, you may save their contact name locally to send files quickly in one tap. Only share documents with trusted recipients.

        5. Permanent File Deletion & Recovery Responsibility
        Files moved to Recently Deleted remain recoverable for 30 days. Choosing Delete Forever inside All Mobile Storage or Encrypted Vault permanently erases the file from your mobile storage immediately and cannot be recovered. Keep your offline Recovery Key and .pdfvault backup passwords stored safely—nobody else can recover lost passwords for you.

        6. Free, Ad-Free & Shareable Distribution
        DOCVERSE is 100% free and ad-free for everyone. You may share the official offline installer directly with others while respecting intellectual property and creator attribution to $CREATOR_NAME.
    """.trimIndent()

    val ABOUT_DETAILED_TEXT: String = """
        DOCVERSE is a complete, all-in-one, 100% free and ad-free mobile document ecosystem designed and created by $CREATOR_NAME.

        Creator & Mission:
        Built by $CREATOR_NAME with a simple goal—every mobile user deserves one clean, fast, private workspace to read, create, organize, protect, edit, and share any document without advertisements, subscriptions, forced cloud tracking, or complicated steps.

        What DOCVERSE Includes:
        • Unified Default PDF & File Reader: Automatically open PDFs, text notes, images, and files across your mobile directly from other apps or inside DOCVERSE without manual imports.
        • All-Mobile File Manager & Vault: Browse PDFs, documents, downloads, photos, videos, and archives across your entire phone with permanent deletion just like official mobile file apps, plus a password-locked Private Vault for confidential records and a 30-day Recently Deleted safeguard.
        • DOCVERSE Studio: Offline PDF productivity toolkit featuring Image/Text-to-PDF Conversion, Low/Medium/High PDF Compression, Page Merging, Splitting, Reordering, Rotating, Signing, Markup, Document Scanning with Edge Crop & Offline Text Recognition, and individual PDF Locking.
        • Instant Quick Share & Connect: Share single or multiple files rapidly just like Quick Share over offline Bluetooth/Local Wi-Fi or over the Internet using 5-minute single-use IDs and QR codes, with Saved Frequent Contacts so you never have to re-identify regular teammates.
        • Scheduling, .pdfvault Backups, Collaboration Workspaces & Automation: Schedule reminders and time-locked deliveries, export password-locked .pdfvault archive backups, create role-managed shared team folders, view private local Insights, and run rule-based organization workflows.
    """.trimIndent()
}

object PureReferralVerifier {
    const val REQUIRED_REFERRALS_TO_EDIT_NAME = 5
    private const val RECEIPT_PREFIX = "DOCVERSE-JOIN-"
    private const val CHECK_SALT = "dv-ref-v1-check"

    fun computeReceiptChecksum(deviceTag: String): String {
        val norm = deviceTag.trim().uppercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$CHECK_SALT:$norm".toByteArray(Charsets.UTF_8))
        return digest.take(2).joinToString("") { "%02X".format(it) }
    }

    fun buildOwnReceiptCode(deviceTag: String): String {
        val norm = deviceTag.trim().uppercase(Locale.ROOT)
        return "$RECEIPT_PREFIX$norm-${computeReceiptChecksum(norm)}"
    }

    /**
     * Validates a friend's check-in receipt (DOCVERSE-JOIN-<8CHARS>-<4HEX>),
     * rejects empty/malformed codes, self-codes, and already-verified friend codes.
     */
    fun verifyFriendReceipt(
        ownDeviceTag: String,
        existingVerifiedTags: Set<String>,
        receiptInput: String
    ): Result<String> = runCatching {
        val clean = receiptInput.trim().uppercase(Locale.ROOT)
        require(clean.startsWith(RECEIPT_PREFIX)) {
            "Receipt must start with $RECEIPT_PREFIX"
        }
        val body = clean.removePrefix(RECEIPT_PREFIX)
        val parts = body.split("-")
        require(parts.size == 2 && parts[0].length == 8 && parts[1].length == 4) {
            "Invalid check-in receipt format"
        }
        val tag = parts[0]
        val providedCheck = parts[1]
        val expectedCheck = computeReceiptChecksum(tag)
        require(providedCheck == expectedCheck) {
            "Check-in receipt verification failed"
        }
        require(!tag.equals(ownDeviceTag.trim(), ignoreCase = true)) {
            "You cannot use your own phone's check-in receipt"
        }
        require(tag !in existingVerifiedTags) {
            "This friend's phone has already been counted"
        }
        tag
    }

    fun canEditDisplayName(verifiedCount: Int): Boolean =
        verifiedCount >= REQUIRED_REFERRALS_TO_EDIT_NAME
}
