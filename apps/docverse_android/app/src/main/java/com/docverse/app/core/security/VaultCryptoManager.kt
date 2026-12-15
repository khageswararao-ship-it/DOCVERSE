package com.docverse.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure JVM cryptographic primitives for DOCVERSE (AES-256-GCM + PBKDF2-HMAC-SHA256).
 * Unit-tested directly without Android framework dependencies.
 */
object PureVaultCrypto {
    private const val AES_MODE = "AES/GCM/NoPadding"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    const val DEFAULT_PBKDF2_ITERATIONS = 210_000
    private const val RECOVERY_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    private val secureRandom = SecureRandom()

    fun generateRandomBytes(length: Int): ByteArray {
        val out = ByteArray(length)
        secureRandom.nextBytes(out)
        return out
    }

    fun generateVaultMasterKey(): ByteArray = generateRandomBytes(KEY_BITS / 8)

    fun generateSalt(): ByteArray = generateRandomBytes(SALT_BYTES)

    /**
     * Generates a 32-character Base32-safe recovery key grouped into 8x4 blocks (160-bit entropy).
     */
    fun generateRecoveryKey(): String {
        val chars = CharArray(32)
        for (i in chars.indices) {
            chars[i] = RECOVERY_ALPHABET[secureRandom.nextInt(RECOVERY_ALPHABET.length)]
        }
        return chars.concatToString().chunked(4).joinToString("-")
    }

    fun normalizeRecoveryKey(input: String): String =
        input.uppercase().filter { it.isLetterOrDigit() }

    fun deriveKey(
        secret: CharArray,
        salt: ByteArray,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS
    ): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(secret, salt, iterations, KEY_BITS)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun aesGcmEncrypt(keyBytes: ByteArray, plaintext: ByteArray, aad: ByteArray? = null): ByteArray {
        val iv = generateRandomBytes(GCM_IV_BYTES)
        val cipher = Cipher.getInstance(AES_MODE)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        if (aad != null) cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    fun aesGcmDecrypt(keyBytes: ByteArray, packed: ByteArray, aad: ByteArray? = null): ByteArray {
        require(packed.size > GCM_IV_BYTES + 16) { "Corrupted encrypted payload" }
        val iv = packed.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = packed.copyOfRange(GCM_IV_BYTES, packed.size)
        val cipher = Cipher.getInstance(AES_MODE)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    data class StreamEncryptionResult(
        val fileKey: ByteArray,
        val sha256Hex: String,
        val plainSizeBytes: Long
    )

    private val STREAM_MAGIC = byteArrayOf('D'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    const val DEFAULT_CHUNK_BYTES = 512 * 1024

    /**
     * Streams [input] into [output] encrypted in chunks with AES-256-GCM using a fresh 256-bit DEK.
     * Binds chunk index + final-chunk flag into AAD to prevent reordering or truncation attacks.
     */
    fun encryptStreamChunked(
        input: InputStream,
        output: OutputStream,
        chunkSize: Int = DEFAULT_CHUNK_BYTES
    ): StreamEncryptionResult {
        val fileKey = generateVaultMasterKey()
        val digest = MessageDigest.getInstance("SHA-256")
        val dos = DataOutputStream(output)
        dos.write(STREAM_MAGIC)

        val buffer = ByteArray(chunkSize)
        var totalPlain = 0L
        var chunkIndex = 0L

        var currentCount = readFullyUpTo(input, buffer)
        while (true) {
            if (currentCount == 0 && chunkIndex > 0L) break

            val nextProbe = if (currentCount == chunkSize) ByteArray(chunkSize) else ByteArray(0)
            val nextCount = if (currentCount == chunkSize) readFullyUpTo(input, nextProbe) else 0
            val isFinal = nextCount == 0

            val plainSlice = if (currentCount == buffer.size) buffer else buffer.copyOf(currentCount)
            if (currentCount > 0) {
                digest.update(plainSlice)
                totalPlain += currentCount
            }

            val aad = ByteBuffer.allocate(9).putLong(chunkIndex).put(if (isFinal) 1.toByte() else 0.toByte()).array()
            val packedChunk = aesGcmEncrypt(fileKey, plainSlice, aad)
            dos.writeInt(packedChunk.size)
            dos.writeByte(if (isFinal) 1 else 0)
            dos.write(packedChunk)

            if (isFinal) break

            chunkIndex++
            System.arraycopy(nextProbe, 0, buffer, 0, nextCount)
            currentCount = nextCount
        }
        dos.flush()

        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return StreamEncryptionResult(fileKey = fileKey, sha256Hex = hex, plainSizeBytes = totalPlain)
    }

    fun decryptStreamChunked(input: InputStream, fileKey: ByteArray, output: OutputStream) {
        val dis = DataInputStream(input)
        val magic = ByteArray(4)
        dis.readFully(magic)
        require(magic.contentEquals(STREAM_MAGIC)) { "Unsupported encrypted file header" }

        var chunkIndex = 0L
        var sawFinal = false
        while (!sawFinal) {
            val len: Int
            val isFinalFlag: Byte
            val packed: ByteArray
            try {
                len = dis.readInt()
                require(len in 28..(DEFAULT_CHUNK_BYTES + 1024)) { "Invalid encrypted chunk length" }
                isFinalFlag = dis.readByte()
                packed = ByteArray(len)
                dis.readFully(packed)
            } catch (e: EOFException) {
                throw SecurityException("Encrypted file was truncated", e)
            }
            val isFinal = isFinalFlag.toInt() == 1

            val aad = ByteBuffer.allocate(9).putLong(chunkIndex).put(isFinalFlag).array()
            val plain = aesGcmDecrypt(fileKey, packed, aad)
            if (plain.isNotEmpty()) {
                output.write(plain)
            }
            if (isFinal) sawFinal = true
            chunkIndex++
        }
        output.flush()
    }

    private fun readFullyUpTo(input: InputStream, buf: ByteArray): Int {
        var offset = 0
        while (offset < buf.size) {
            val read = input.read(buf, offset, buf.size - offset)
            if (read == -1) break
            offset += read
        }
        return offset
    }
}

/**
 * Manages the offline Vault Master Key (VMK) on Android.
 * - Password/PIN wraps VMK using PBKDF2-HMAC-SHA256 + AES-256-GCM.
 * - Recovery Key wraps the exact same VMK independently.
 * - Optional biometric fast-unlock wraps VMK using a hardware Android KeyStore AES key.
 * - Never writes plaintext passwords, recovery keys, or VMK to disk or logs.
 */
class VaultCryptoManager(context: Context) {

    private val appContext = context.applicationContext
    private val metaDir = File(appContext.filesDir, "vault_meta").apply { mkdirs() }
    private val envelopeFile = File(metaDir, "vault_envelope.json")
    private val biometricBlobFile = File(metaDir, "biometric_vmk.bin")
    private val noLockBlobFile = File(metaDir, "nolock_vmk.bin")
    private val settingsFile = File(metaDir, "vault_prefs.json")

    @Volatile
    private var activeMasterKey: ByteArray? = null

    fun isVaultInitialized(): Boolean = envelopeFile.exists()

    fun isUnlocked(): Boolean = activeMasterKey != null

    /**
     * Creates a fresh AES-256 Vault Master Key, wraps it with [password] and a newly generated
     * Recovery Key, persists only wrapped ciphertext, and returns the Recovery Key once.
     */
    fun initializeVault(password: CharArray): String {
        val vmk = PureVaultCrypto.generateVaultMasterKey()
        val recoveryKey = PureVaultCrypto.generateRecoveryKey()
        val normalizedRecovery = PureVaultCrypto.normalizeRecoveryKey(recoveryKey)

        val pwdSalt = PureVaultCrypto.generateSalt()
        val recSalt = PureVaultCrypto.generateSalt()

        val pwdKek = PureVaultCrypto.deriveKey(password, pwdSalt)
        val recKek = PureVaultCrypto.deriveKey(normalizedRecovery.toCharArray(), recSalt)

        try {
            val wrappedByPwd = PureVaultCrypto.aesGcmEncrypt(pwdKek, vmk, AAD_PWD)
            val wrappedByRec = PureVaultCrypto.aesGcmEncrypt(recKek, vmk, AAD_REC)

            val json = JSONObject().apply {
                put("version", 1)
                put("iterations", PureVaultCrypto.DEFAULT_PBKDF2_ITERATIONS)
                put("pwd_salt", encodeB64(pwdSalt))
                put("pwd_wrapped_vmk", encodeB64(wrappedByPwd))
                put("rec_salt", encodeB64(recSalt))
                put("rec_wrapped_vmk", encodeB64(wrappedByRec))
            }
            envelopeFile.writeText(json.toString())

            // Keep VMK active in memory after initial setup
            setActiveKey(vmk)
            return recoveryKey
        } finally {
            pwdKek.fill(0)
            recKek.fill(0)
            vmk.fill(0)
        }
    }

    fun unlockWithPassword(password: CharArray): Boolean {
        if (!envelopeFile.exists()) return false
        val json = JSONObject(envelopeFile.readText())
        val iterations = json.getInt("iterations")
        val pwdSalt = decodeB64(json.getString("pwd_salt"))
        val wrapped = decodeB64(json.getString("pwd_wrapped_vmk"))

        val pwdKek = PureVaultCrypto.deriveKey(password, pwdSalt, iterations)
        return try {
            val vmk = PureVaultCrypto.aesGcmDecrypt(pwdKek, wrapped, AAD_PWD)
            setActiveKey(vmk)
            vmk.fill(0)
            true
        } catch (_: Exception) {
            false
        } finally {
            pwdKek.fill(0)
        }
    }

    /**
     * Unlocks using the user's Recovery Key and sets [newPassword] as the new vault password.
     */
    fun recoverAndResetPassword(recoveryInput: String, newPassword: CharArray): Boolean {
        if (!envelopeFile.exists()) return false
        val normalized = PureVaultCrypto.normalizeRecoveryKey(recoveryInput)
        if (normalized.length < 16) return false

        val json = JSONObject(envelopeFile.readText())
        val iterations = json.getInt("iterations")
        val recSalt = decodeB64(json.getString("rec_salt"))
        val wrappedRec = decodeB64(json.getString("rec_wrapped_vmk"))

        val recKek = PureVaultCrypto.deriveKey(normalized.toCharArray(), recSalt, iterations)
        return try {
            val vmk = PureVaultCrypto.aesGcmDecrypt(recKek, wrappedRec, AAD_REC)
            try {
                rewrapPasswordWithVmk(json, vmk, newPassword)
                setActiveKey(vmk)
                true
            } finally {
                vmk.fill(0)
            }
        } catch (_: Exception) {
            false
        } finally {
            recKek.fill(0)
        }
    }

    fun changePassword(currentPassword: CharArray, newPassword: CharArray): Boolean {
        if (!unlockWithPassword(currentPassword)) return false
        val vmk = activeMasterKey?.copyOf() ?: return false
        return try {
            val json = JSONObject(envelopeFile.readText())
            rewrapPasswordWithVmk(json, vmk, newPassword)
            true
        } finally {
            vmk.fill(0)
        }
    }

    fun regenerateRecoveryKey(): String? {
        val vmk = activeMasterKey?.copyOf() ?: return null
        return try {
            val json = JSONObject(envelopeFile.readText())
            val newRecovery = PureVaultCrypto.generateRecoveryKey()
            val normalized = PureVaultCrypto.normalizeRecoveryKey(newRecovery)
            val recSalt = PureVaultCrypto.generateSalt()
            val recKek = PureVaultCrypto.deriveKey(normalized.toCharArray(), recSalt)
            try {
                val wrappedByRec = PureVaultCrypto.aesGcmEncrypt(recKek, vmk, AAD_REC)
                json.put("rec_salt", encodeB64(recSalt))
                json.put("rec_wrapped_vmk", encodeB64(wrappedByRec))
                envelopeFile.writeText(json.toString())
                newRecovery
            } finally {
                recKek.fill(0)
            }
        } finally {
            vmk.fill(0)
        }
    }

    fun enableBiometricEnvelope(): Boolean = wrapVmkWithKeystore(biometricBlobFile)

    fun disableBiometricEnvelope() {
        biometricBlobFile.delete()
    }

    fun unlockWithBiometricEnvelope(): Boolean = unlockVmkFromKeystore(biometricBlobFile)

    fun enableNoLockEnvelope(): Boolean = wrapVmkWithKeystore(noLockBlobFile)

    fun disableNoLockEnvelope() {
        noLockBlobFile.delete()
    }

    fun unlockWithNoLockEnvelope(): Boolean = unlockVmkFromKeystore(noLockBlobFile)

    private fun wrapVmkWithKeystore(targetFile: File): Boolean {
        val vmk = activeMasterKey ?: return false
        return try {
            val ksKey = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, ksKey)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(vmk)
            val out = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(encrypted, 0, out, iv.size, encrypted.size)
            targetFile.writeBytes(out)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun unlockVmkFromKeystore(sourceFile: File): Boolean {
        if (!sourceFile.exists()) return false
        return try {
            val packed = sourceFile.readBytes()
            if (packed.size <= 12) return false
            val iv = packed.copyOfRange(0, 12)
            val ciphertext = packed.copyOfRange(12, packed.size)
            val ksKey = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, ksKey, GCMParameterSpec(128, iv))
            val vmk = cipher.doFinal(ciphertext)
            setActiveKey(vmk)
            vmk.fill(0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun lockAndWipeMemory() {
        activeMasterKey?.fill(0)
        activeMasterKey = null
        // Wipe decrypted preview & temp export copies on lock, preserving shared_apk installer cache
        listOf("reader_tmp", "device_preview", "scanner_tmp", "exports", "sync_tmp").forEach { sub ->
            val dir = File(appContext.cacheDir, sub)
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
    }

    data class VaultEncryptedArtifact(
        val wrappedFileKeyB64: String,
        val sha256Hex: String,
        val plainSizeBytes: Long
    )

    fun encryptStreamWithNewFileKey(input: InputStream, destFile: File): VaultEncryptedArtifact {
        val vmk = activeMasterKey ?: throw IllegalStateException("Vault is locked")
        destFile.parentFile?.mkdirs()
        val res = destFile.outputStream().buffered().use { out ->
            PureVaultCrypto.encryptStreamChunked(input, out)
        }
        return try {
            val wrappedKey = PureVaultCrypto.aesGcmEncrypt(vmk, res.fileKey, AAD_FILE_KEY)
            VaultEncryptedArtifact(
                wrappedFileKeyB64 = encodeB64(wrappedKey),
                sha256Hex = res.sha256Hex,
                plainSizeBytes = res.plainSizeBytes
            )
        } finally {
            res.fileKey.fill(0)
        }
    }

    fun decryptFileToStream(srcFile: File, wrappedFileKeyB64: String, output: OutputStream) {
        val vmk = activeMasterKey ?: throw IllegalStateException("Vault is locked")
        val fileKey = PureVaultCrypto.aesGcmDecrypt(vmk, decodeB64(wrappedFileKeyB64), AAD_FILE_KEY)
        try {
            srcFile.inputStream().buffered().use { input ->
                PureVaultCrypto.decryptStreamChunked(input, fileKey, output)
            }
        } finally {
            fileKey.fill(0)
        }
    }

    fun encryptWithActiveMasterKey(plaintext: ByteArray): ByteArray {
        val vmk = activeMasterKey ?: throw IllegalStateException("Vault is locked")
        return PureVaultCrypto.aesGcmEncrypt(vmk, plaintext)
    }

    fun decryptWithActiveMasterKey(ciphertext: ByteArray): ByteArray {
        val vmk = activeMasterKey ?: throw IllegalStateException("Vault is locked")
        return PureVaultCrypto.aesGcmDecrypt(vmk, ciphertext)
    }

    fun loadPreferences(): VaultPreferences {
        if (!settingsFile.exists()) return VaultPreferences()
        return try {
            val json = JSONObject(settingsFile.readText())
            val rawTag = json.optString("own_ref_tag", "").ifBlank {
                PureVaultCrypto.generateRandomBytes(4).joinToString("") { "%02X".format(it) }
            }
            val verifiedSet = json.optString("verified_ref_tags", "")
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            VaultPreferences(
                lockDelaySeconds = json.optInt("lock_delay_sec", 0),
                biometricEnabled = json.optBoolean("biometric_enabled", false),
                darkTheme = json.optBoolean("dark_theme", false),
                userName = json.optString("user_name", ""),
                agreedToRules = json.optBoolean("agreed_to_rules", false),
                ownReferralTag = rawTag,
                verifiedReferralTags = verifiedSet
            )
        } catch (_: Exception) {
            VaultPreferences()
        }
    }

    fun savePreferences(prefs: VaultPreferences) {
        val json = JSONObject().apply {
            put("lock_delay_sec", prefs.lockDelaySeconds)
            put("biometric_enabled", prefs.biometricEnabled)
            put("dark_theme", prefs.darkTheme)
            put("user_name", prefs.userName)
            put("agreed_to_rules", prefs.agreedToRules)
            put("own_ref_tag", prefs.ownReferralTag)
            put("verified_ref_tags", prefs.verifiedReferralTags.joinToString(","))
        }
        settingsFile.writeText(json.toString())
    }

    private fun rewrapPasswordWithVmk(json: JSONObject, vmk: ByteArray, newPassword: CharArray) {
        val newSalt = PureVaultCrypto.generateSalt()
        val newKek = PureVaultCrypto.deriveKey(newPassword, newSalt)
        try {
            val wrappedPwd = PureVaultCrypto.aesGcmEncrypt(newKek, vmk, AAD_PWD)
            json.put("pwd_salt", encodeB64(newSalt))
            json.put("pwd_wrapped_vmk", encodeB64(wrappedPwd))
            envelopeFile.writeText(json.toString())
        } finally {
            newKek.fill(0)
        }
    }

    private fun setActiveKey(vmk: ByteArray) {
        activeMasterKey?.fill(0)
        activeMasterKey = vmk.copyOf()
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(BIO_KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            BIO_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encodeB64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decodeB64(text: String): ByteArray =
        Base64.decode(text, Base64.NO_WRAP)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val BIO_KEY_ALIAS = "DOCVERSE_BIOMETRIC_WRAP_V1"
        private val AAD_PWD = "docverse-pwd-wrap-v1".toByteArray()
        private val AAD_REC = "docverse-rec-wrap-v1".toByteArray()
        private val AAD_FILE_KEY = "docverse-file-dek-v1".toByteArray()
    }
}

data class VaultPreferences(
    val lockDelaySeconds: Int = 0,
    val biometricEnabled: Boolean = false,
    val darkTheme: Boolean = false,
    val userName: String = "",
    val agreedToRules: Boolean = false,
    val ownReferralTag: String = "",
    val verifiedReferralTags: Set<String> = emptySet()
)
