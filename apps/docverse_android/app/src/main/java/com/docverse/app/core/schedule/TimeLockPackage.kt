package com.docverse.app.core.schedule

import com.docverse.app.core.security.PureVaultCrypto
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer

data class TimeLockHeader(
    val unlockAtMs: Long,
    val originalFilename: String,
    val messageText: String
)

data class UnlockedTimeLockContent(
    val header: TimeLockHeader,
    val fileBytes: ByteArray
)

/**
 * Pure offline Time-Locked document package (.dvlock).
 * Uses binary framing + AES-256-GCM with AAD bound to unlockAtMs (works identically on JVM tests & Android).
 */
object TimeLockPackage {
    private val MAGIC = byteArrayOf('D'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'K'.code.toByte())
    private val PACKAGE_BIND_SECRET = "DOCVERSE_TIMELOCK_V1_KEY_BIND".toByteArray(Charsets.UTF_8)

    fun createPackage(
        plainFileBytes: ByteArray,
        filename: String,
        messageText: String,
        unlockAtMs: Long,
        outputFile: File
    ): File {
        outputFile.parentFile?.mkdirs()
        val key = deriveTimeLockKey(unlockAtMs)
        val aad = ByteBuffer.allocate(8).putLong(unlockAtMs).array()

        val nameBytes = filename.toByteArray(Charsets.UTF_8)
        val msgBytes = messageText.toByteArray(Charsets.UTF_8)

        val plainEnvelope = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { inner ->
                inner.writeInt(nameBytes.size)
                inner.write(nameBytes)
                inner.writeInt(msgBytes.size)
                inner.write(msgBytes)
                inner.writeInt(plainFileBytes.size)
                inner.write(plainFileBytes)
                inner.flush()
            }
        }.toByteArray()

        val encryptedPayload = PureVaultCrypto.aesGcmEncrypt(key, plainEnvelope, aad)
        key.fill(0)

        DataOutputStream(outputFile.outputStream().buffered()).use { dos ->
            dos.write(MAGIC)
            dos.writeLong(unlockAtMs)
            dos.writeInt(nameBytes.size)
            dos.write(nameBytes)
            dos.writeInt(encryptedPayload.size)
            dos.write(encryptedPayload)
            dos.flush()
        }
        return outputFile
    }

    fun inspectHeader(packageFile: File): TimeLockHeader {
        DataInputStream(packageFile.inputStream().buffered()).use { dis ->
            val magic = ByteArray(4)
            dis.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Not a valid DOCVERSE .dvlock package" }
            val unlockAt = dis.readLong()
            val nameLen = dis.readInt()
            require(nameLen in 1..4096) { "Corrupted .dvlock header" }
            val nameBytes = ByteArray(nameLen)
            dis.readFully(nameBytes)
            return TimeLockHeader(
                unlockAtMs = unlockAt,
                originalFilename = String(nameBytes, Charsets.UTF_8),
                messageText = ""
            )
        }
    }

    fun tryUnlockPackage(packageFile: File, currentTimeMs: Long): UnlockedTimeLockContent {
        DataInputStream(packageFile.inputStream().buffered()).use { dis ->
            val magic = ByteArray(4)
            dis.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Not a valid DOCVERSE .dvlock package" }

            val unlockAt = dis.readLong()
            if (currentTimeMs < unlockAt) {
                throw SecurityException("Package is time-locked until ${java.util.Date(unlockAt)}")
            }

            val nameLen = dis.readInt()
            require(nameLen in 1..4096) { "Corrupted .dvlock header" }
            dis.skipBytes(nameLen)

            val encLen = dis.readInt()
            require(encLen in 32..(256 * 1024 * 1024)) { "Corrupted .dvlock payload" }
            val encBytes = ByteArray(encLen)
            dis.readFully(encBytes)

            val key = deriveTimeLockKey(unlockAt)
            val aad = ByteBuffer.allocate(8).putLong(unlockAt).array()
            val plainEnvelope = try {
                PureVaultCrypto.aesGcmDecrypt(key, encBytes, aad)
            } finally {
                key.fill(0)
            }

            DataInputStream(ByteArrayInputStream(plainEnvelope)).use { inner ->
                val fLen = inner.readInt()
                val fBytes = ByteArray(fLen)
                inner.readFully(fBytes)

                val mLen = inner.readInt()
                val mBytes = ByteArray(mLen)
                inner.readFully(mBytes)

                val dLen = inner.readInt()
                val dataBytes = ByteArray(dLen)
                inner.readFully(dataBytes)

                return UnlockedTimeLockContent(
                    header = TimeLockHeader(
                        unlockAtMs = unlockAt,
                        originalFilename = String(fBytes, Charsets.UTF_8),
                        messageText = String(mBytes, Charsets.UTF_8)
                    ),
                    fileBytes = dataBytes
                )
            }
        }
    }

    private fun deriveTimeLockKey(unlockAtMs: Long): ByteArray {
        val salt = ByteBuffer.allocate(8).putLong(unlockAtMs).array()
        return PureVaultCrypto.deriveKey(
            String(PACKAGE_BIND_SECRET, Charsets.UTF_8).toCharArray(),
            salt,
            iterations = 20_000
        )
    }
}
