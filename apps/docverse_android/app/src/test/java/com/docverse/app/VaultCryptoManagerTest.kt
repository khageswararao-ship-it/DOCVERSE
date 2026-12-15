package com.docverse.app

import com.docverse.app.core.automation.PureAutomationPlanner
import com.docverse.app.core.backup.BackupEntryPayload
import com.docverse.app.core.backup.PureBackupPackager
import com.docverse.app.core.connect.ConnectCrypto
import com.docverse.app.core.device.DeviceFileCategory
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.PureDeviceFileClassifier
import com.docverse.app.core.insights.PureInsightsMath
import com.docverse.app.core.schedule.TimeLockPackage
import com.docverse.app.core.security.OnboardingPolicy
import com.docverse.app.core.security.PureLockoutPolicy
import com.docverse.app.core.security.PureReferralVerifier
import com.docverse.app.core.security.PureVaultCrypto
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.viewer.OfficeAndMediaParser
import com.docverse.app.core.workspace.PureWorkspacePolicy
import com.docverse.app.core.workspace.WorkspaceMember
import com.docverse.app.core.workspace.WorkspaceRole
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.crypto.AEADBadTagException

class VaultCryptoManagerTest {

    @Test
    fun aesGcmEncryptDecryptRoundTripSucceeds() {
        val key = PureVaultCrypto.generateVaultMasterKey()
        val plaintext = "DOCVERSE PDF Confidential Test Payload".toByteArray()
        val aad = "docverse-test-aad".toByteArray()

        val encrypted = PureVaultCrypto.aesGcmEncrypt(key, plaintext, aad)
        val decrypted = PureVaultCrypto.aesGcmDecrypt(key, encrypted, aad)

        assertEquals(32, key.size)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test(expected = AEADBadTagException::class)
    fun wrongKeyOrTamperedCiphertextIsRejected() {
        val key = PureVaultCrypto.generateVaultMasterKey()
        val wrongKey = PureVaultCrypto.generateVaultMasterKey()
        val encrypted = PureVaultCrypto.aesGcmEncrypt(key, "Secret".toByteArray())

        PureVaultCrypto.aesGcmDecrypt(wrongKey, encrypted)
    }

    @Test
    fun recoveryKeyFormatAndWrappingRestoresMasterKey() {
        val vmk = PureVaultCrypto.generateVaultMasterKey()
        val recoveryKey = PureVaultCrypto.generateRecoveryKey()
        val normalized = PureVaultCrypto.normalizeRecoveryKey(recoveryKey)

        // Format: 8 blocks of 4 uppercase characters joined by '-'
        assertEquals(8, recoveryKey.split("-").size)
        assertEquals(32, normalized.length)

        val salt = PureVaultCrypto.generateSalt()
        val recKek = PureVaultCrypto.deriveKey(normalized.toCharArray(), salt, iterations = 10_000)
        val wrapped = PureVaultCrypto.aesGcmEncrypt(recKek, vmk)

        // Simulate user typing lowercase without dashes
        val userInput = recoveryKey.lowercase().replace("-", " ")
        val reNormalized = PureVaultCrypto.normalizeRecoveryKey(userInput)
        val derivedAgain = PureVaultCrypto.deriveKey(reNormalized.toCharArray(), salt, iterations = 10_000)
        val restoredVmk = PureVaultCrypto.aesGcmDecrypt(derivedAgain, wrapped)

        assertArrayEquals(vmk, restoredVmk)
        assertNotEquals(String(vmk), String(wrapped))
        assertTrue(wrapped.size > vmk.size)
    }

    @Test
    fun chunkedStreamEncryptionHandlesMultiChunkLargeFiles() {
        val largeBytes = ByteArray(1_300_000) { (it % 251).toByte() }
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(largeBytes)
            .joinToString("") { "%02x".format(it) }

        val encryptedOut = ByteArrayOutputStream()
        val result = PureVaultCrypto.encryptStreamChunked(
            ByteArrayInputStream(largeBytes),
            encryptedOut
        )

        assertEquals(largeBytes.size.toLong(), result.plainSizeBytes)
        assertEquals(expectedSha, result.sha256Hex)

        val decryptedOut = ByteArrayOutputStream()
        PureVaultCrypto.decryptStreamChunked(
            ByteArrayInputStream(encryptedOut.toByteArray()),
            result.fileKey,
            decryptedOut
        )

        assertArrayEquals(largeBytes, decryptedOut.toByteArray())
    }

    @Test(expected = SecurityException::class)
    fun truncatedEncryptedStreamIsRejected() {
        val payload = ByteArray(700_000) { 0x42 }
        val encryptedOut = ByteArrayOutputStream()
        val result = PureVaultCrypto.encryptStreamChunked(
            ByteArrayInputStream(payload),
            encryptedOut
        )

        val cipherBytes = encryptedOut.toByteArray()
        // Cut off the final chunk so truncation guard fires
        val truncated = cipherBytes.copyOf(cipherBytes.size / 2)
        PureVaultCrypto.decryptStreamChunked(
            ByteArrayInputStream(truncated),
            result.fileKey,
            ByteArrayOutputStream()
        )
    }

    @Test
    fun connectEcdhE2eeMessageAndFileStreamRoundTrip() {
        val receiverKp = ConnectCrypto.generateEphemeralKeyPair()
        val senderKp = ConnectCrypto.generateEphemeralKeyPair()
        val code = "DV-849201"

        val senderSessionKey = ConnectCrypto.deriveSharedSessionKey(
            senderKp,
            ConnectCrypto.encodePublicKeyB64(receiverKp),
            code
        )
        val receiverSessionKey = ConnectCrypto.deriveSharedSessionKey(
            receiverKp,
            ConnectCrypto.encodePublicKeyB64(senderKp),
            code
        )

        assertArrayEquals(senderSessionKey, receiverSessionKey)

        val secretMsg = "Exam notes PDF — check chapter 4!"
        val encMsg = ConnectCrypto.encryptMessage(senderSessionKey, secretMsg, code)
        assertNotEquals(secretMsg, encMsg)
        assertEquals(secretMsg, ConnectCrypto.decryptMessage(receiverSessionKey, encMsg, code))

        val fileBytes = ByteArray(600_000) { (it % 199).toByte() }
        val encStream = ByteArrayOutputStream()
        ConnectCrypto.encryptStreamWithSessionKey(senderSessionKey, ByteArrayInputStream(fileBytes), encStream)

        val decStream = ByteArrayOutputStream()
        ConnectCrypto.decryptStreamWithSessionKey(receiverSessionKey, ByteArrayInputStream(encStream.toByteArray()), decStream)
        assertArrayEquals(fileBytes, decStream.toByteArray())
    }

    @Test
    fun timeLockPackageEnforcesTimestampAndRestoresBytesAfterUnlock() {
        val tempFile = File.createTempFile("docverse_tl_", ".dvlock")
        try {
            val payload = "Time-locked PDF content".toByteArray()
            val unlockAt = 2_000_000_000_000L
            TimeLockPackage.createPackage(payload, "exam.pdf", "Good luck!", unlockAt, tempFile)

            val header = TimeLockPackage.inspectHeader(tempFile)
            assertEquals("exam.pdf", header.originalFilename)
            assertEquals(unlockAt, header.unlockAtMs)

            var earlyBlocked = false
            try {
                TimeLockPackage.tryUnlockPackage(tempFile, unlockAt - 10_000L)
            } catch (_: SecurityException) {
                earlyBlocked = true
            }
            assertTrue(earlyBlocked)

            val unlocked = TimeLockPackage.tryUnlockPackage(tempFile, unlockAt + 1_000L)
            assertEquals("Good luck!", unlocked.header.messageText)
            assertArrayEquals(payload, unlocked.fileBytes)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun pdfVaultBackupPackagerRoundTripAndWrongPasswordRejection() {
        val doc1 = "First PDF encrypted backup payload".toByteArray()
        val doc2 = ByteArray(128_000) { (it % 251).toByte() }
        val sha1 = MessageDigest.getInstance("SHA-256").digest(doc1).joinToString("") { "%02x".format(it) }
        val sha2 = MessageDigest.getInstance("SHA-256").digest(doc2).joinToString("") { "%02x".format(it) }
        val entries = listOf(
            BackupEntryPayload("Notes", "lecture.pdf", sha1, doc1),
            BackupEntryPayload("Work/Receipts", "invoice_02.pdf", sha2, doc2)
        )

        val archiveOut = ByteArrayOutputStream()
        PureBackupPackager.writeBackup(
            password = "VaultBackup#2026".toCharArray(),
            entries = entries,
            output = archiveOut,
            pbkdf2Iterations = 10_000
        )
        val archiveBytes = archiveOut.toByteArray()
        assertTrue(archiveBytes.size > doc1.size + doc2.size)

        val decoded = mutableListOf<BackupEntryPayload>()
        val summary = PureBackupPackager.readAndVerifyBackup(
            password = "VaultBackup#2026".toCharArray(),
            input = ByteArrayInputStream(archiveBytes),
            onEntryDecoded = { decoded.add(it) }
        )
        assertEquals(2, summary.docCount)
        assertTrue(summary.allEntriesVerified)
        assertEquals("Notes", decoded[0].folderName)
        assertEquals("lecture.pdf", decoded[0].filename)
        assertArrayEquals(doc1, decoded[0].bytes)
        assertArrayEquals(doc2, decoded[1].bytes)

        var rejected = false
        try {
            PureBackupPackager.readAndVerifyBackup(
                password = "WrongBackupPassword".toCharArray(),
                input = ByteArrayInputStream(archiveBytes)
            )
        } catch (_: AEADBadTagException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun deviceFileClassifierCategorizesCommonMobileFormats() {
        assertEquals(DeviceFileCategory.PDF, PureDeviceFileClassifier.classifyExtension("PDF"))
        assertEquals(DeviceFileCategory.PHOTOS, PureDeviceFileClassifier.classifyExtension("jpg"))
        assertEquals(DeviceFileCategory.VIDEOS, PureDeviceFileClassifier.classifyExtension(".mp4"))
        assertEquals(DeviceFileCategory.AUDIO, PureDeviceFileClassifier.classifyExtension("mp3"))
        assertEquals(DeviceFileCategory.DOCS, PureDeviceFileClassifier.classifyExtension("docx"))
        assertEquals(DeviceFileCategory.ARCHIVES, PureDeviceFileClassifier.classifyExtension("apk"))
        assertTrue(PureDeviceFileClassifier.isInlineViewableExtension("pdf"))
        assertTrue(PureDeviceFileClassifier.isInlineViewableExtension("png"))
        assertTrue(PureDeviceFileClassifier.isInlineViewableExtension("mp4"))
        assertTrue(PureDeviceFileClassifier.isInlineViewableExtension("mp3"))
        assertTrue(PureDeviceFileClassifier.isInlineViewableExtension("docx"))
        assertTrue(PureDeviceFileClassifier.isInlineViewableExtension("xlsx"))
        assertFalse(PureDeviceFileClassifier.isInlineViewableExtension("apk"))
    }

    @Test
    fun workspaceRolePolicyEnforcesOwnerEditorViewerAndRevocation() {
        val owner = WorkspaceMember("ws1", "owner@x.com", WorkspaceRole.OWNER, "OWNER", false, 1L)
        val editor = WorkspaceMember("ws1", "ed@x.com", WorkspaceRole.EDITOR, "CODE1", false, 1L)
        val viewer = WorkspaceMember("ws1", "vw@x.com", WorkspaceRole.VIEWER, "CODE2", false, 1L)
        val revokedEditor = editor.copy(revoked = true)

        assertTrue(PureWorkspacePolicy.canManageMembers(owner))
        assertFalse(PureWorkspacePolicy.canManageMembers(editor))
        assertTrue(PureWorkspacePolicy.canEditDocument(editor))
        assertTrue(PureWorkspacePolicy.canAddAnnotation(editor))
        assertFalse(PureWorkspacePolicy.canEditDocument(viewer))
        assertTrue(PureWorkspacePolicy.canAddComment(viewer))
        assertFalse(PureWorkspacePolicy.isActive(revokedEditor))
        assertFalse(PureWorkspacePolicy.canEditDocument(revokedEditor))
        assertFalse(PureWorkspacePolicy.canAddComment(revokedEditor))
    }

    private fun sampleVaultDoc(
        id: String,
        filename: String,
        ext: String,
        size: Long,
        sha: String,
        createdAt: Long
    ) = VaultDocument(
        id = id,
        folderId = null,
        title = filename.substringBeforeLast('.'),
        originalFilename = filename,
        mimeType = "application/octet-stream",
        fileExtension = ext,
        sizeBytes = size,
        sha256Hash = sha,
        encryptedBlobName = "$id.enc",
        wrappedFileKeyB64 = "k",
        pageCount = 1,
        isFavorite = false,
        isTrashed = false,
        trashedAtMs = null,
        lastReadPage = 1,
        lastOpenedAtMs = null,
        tags = emptyList(),
        createdAtMs = createdAt,
        updatedAtMs = createdAt
    )

    @Test
    fun automationPlannerOrganizeRenameAndDuplicateSelection() {
        assertEquals("2026-12_Invoice", PureAutomationPlanner.formatRenamedTitle("Invoice", "{YYYY}-{MM}_{ORIG}", "2026-12-13"))
        assertEquals("2026-12_Invoice", PureAutomationPlanner.formatRenamedTitle("2026-12_Invoice", "{YYYY}-{MM}_{ORIG}", "2026-12-13"))

        assertTrue(PureAutomationPlanner.matchesOrganizeRule("march_invoice.pdf", "pdf", "pdf,png", "invoice,receipt"))
        assertFalse(PureAutomationPlanner.matchesOrganizeRule("notes.pdf", "pdf", "pdf,png", "invoice,receipt"))

        val d1 = sampleVaultDoc("d1", "copy_orig.pdf", "pdf", 1000L, "samehash", 100L)
        val d2 = sampleVaultDoc("d2", "copy_dup.pdf", "pdf", 1000L, "samehash", 200L)
        val d3 = sampleVaultDoc("d3", "unique.png", "png", 500L, "otherhash", 300L)
        val extras = PureAutomationPlanner.selectDuplicateExtras(listOf(d2, d1, d3))
        assertEquals(listOf("d2"), extras.map { it.id })
    }

    @Test
    fun insightsMathComputesFileTypeBreakdown() {
        val docs = listOf(
            sampleVaultDoc("a", "one.pdf", "pdf", 600L, "h1", 1L),
            sampleVaultDoc("b", "two.pdf", "pdf", 200L, "h2", 2L),
            sampleVaultDoc("c", "photo.jpg", "jpg", 200L, "h3", 3L)
        )
        val stats = PureInsightsMath.computeFileTypeBreakdown(docs)
        assertEquals(2, stats.size)
        assertEquals("PDF", stats[0].label)
        assertEquals(2, stats[0].count)
        assertEquals(800L, stats[0].totalBytes)
        assertEquals("Images", stats[1].label)
        assertEquals(200L, stats[1].totalBytes)
    }

    @Test
    fun onboardingAgreementAboutLengthAndReferralNameUnlockWork() {
        assertTrue(OnboardingPolicy.RULES_TEXT.length >= 1000)
        assertTrue(OnboardingPolicy.ABOUT_DETAILED_TEXT.length >= 1000)
        assertEquals("Ravada Khageswar Rao", OnboardingPolicy.CREATOR_NAME)

        val ownTag = "AA11BB22"
        val ownCode = PureReferralVerifier.buildOwnReceiptCode(ownTag)
        assertTrue(PureReferralVerifier.verifyFriendReceipt(ownTag, emptySet(), ownCode).isFailure)
        assertTrue(PureReferralVerifier.verifyFriendReceipt(ownTag, emptySet(), "DOCVERSE-JOIN-BAD-0000").isFailure)

        val verified = mutableSetOf<String>()
        listOf("1111AAAA", "2222BBBB", "3333CCCC", "4444DDDD").forEach { tag ->
            val code = PureReferralVerifier.buildOwnReceiptCode(tag)
            val res = PureReferralVerifier.verifyFriendReceipt(ownTag, verified, code)
            assertTrue(res.isSuccess)
            verified.add(res.getOrThrow())
        }
        assertFalse(PureReferralVerifier.canEditDisplayName(verified.size))

        // Duplicate 4th friend rejected
        val dupCode = PureReferralVerifier.buildOwnReceiptCode("4444DDDD")
        assertTrue(PureReferralVerifier.verifyFriendReceipt(ownTag, verified, dupCode).isFailure)

        // 5th unique friend unlocks name editing
        val fifth = PureReferralVerifier.verifyFriendReceipt(
            ownTag,
            verified,
            PureReferralVerifier.buildOwnReceiptCode("5555EEEE")
        )
        assertTrue(fifth.isSuccess)
        verified.add(fifth.getOrThrow())
        assertTrue(PureReferralVerifier.canEditDisplayName(verified.size))
    }

    @Test
    fun bruteForceLockoutPolicyEnforcesCooldown() {
        assertEquals(0L, PureLockoutPolicy.computeCooldownSeconds(0))
        assertEquals(0L, PureLockoutPolicy.computeCooldownSeconds(4))
        assertEquals(30L, PureLockoutPolicy.computeCooldownSeconds(5))
        assertEquals(30L, PureLockoutPolicy.computeCooldownSeconds(7))
        assertEquals(120L, PureLockoutPolicy.computeCooldownSeconds(8))
        assertEquals(120L, PureLockoutPolicy.computeCooldownSeconds(12))
    }

    @Test
    fun officeParserParsesQuotedCsvRows() {
        val rows = OfficeAndMediaParser.parseCsvRows("Name,Role,Note\n\"Rao, K\",Creator,\"Line \"\"1\"\"\"\nUser,Viewer,Free")
        assertEquals(3, rows.size)
        assertEquals(listOf("Name", "Role", "Note"), rows[0])
        assertEquals(listOf("Rao, K", "Creator", "Line \"1\""), rows[1])
        assertEquals(listOf("User", "Viewer", "Free"), rows[2])
    }

    @Test
    fun deviceStorageCleanerFindsLargeAndDuplicateFiles() {
        val items = listOf(
            DeviceFileItem("1", "movie.mp4", null, null, "mp4", "video/mp4", 65L * 1024L * 1024L, 100L, DeviceFileCategory.VIDEOS, "Movies"),
            DeviceFileItem("2", "notes.pdf", null, null, "pdf", "application/pdf", 25_000L, 100L, DeviceFileCategory.PDF, "Download"),
            DeviceFileItem("3", "notes.pdf", null, null, "pdf", "application/pdf", 25_000L, 200L, DeviceFileCategory.PDF, "Documents"),
            DeviceFileItem("4", "notes.pdf", null, null, "pdf", "application/pdf", 40_000L, 300L, DeviceFileCategory.PDF, "Other")
        )
        val large = PureDeviceFileClassifier.findLargeFiles(items)
        assertEquals(listOf("1"), large.map { it.id })

        val dups = PureDeviceFileClassifier.findPotentialDuplicates(items)
        assertEquals(listOf("2", "3"), dups.map { it.id })
    }
}
