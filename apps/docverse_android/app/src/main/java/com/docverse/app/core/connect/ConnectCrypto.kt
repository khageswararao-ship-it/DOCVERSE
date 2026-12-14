package com.docverse.app.core.connect

import com.docverse.app.core.security.PureVaultCrypto
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Ephemeral end-to-end encryption for DOCVERSE Connect using ECDH (P-256 / secp256r1)
 * + HKDF-SHA256 + AES-256-GCM.
 * Compatible natively across Android API 24–36 and standard JVM tests.
 */
object ConnectCrypto {

    private val STREAM_MAGIC = byteArrayOf('D'.code.toByte(), 'V'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())

    fun generateEphemeralKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    fun encodePublicKeyB64(keyPair: KeyPair): String =
        Base64.getEncoder().encodeToString(keyPair.public.encoded)

    fun deriveSharedSessionKey(
        myKeyPair: KeyPair,
        peerPublicKeyB64: String,
        sessionCode: String
    ): ByteArray {
        val peerBytes = Base64.getDecoder().decode(peerPublicKeyB64.trim())
        val peerPub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerBytes))

        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(myKeyPair.private)
        ka.doPhase(peerPub, true)
        val rawSecret = ka.generateSecret()

        return try {
            hkdfSha256(
                ikm = rawSecret,
                salt = sessionCode.uppercase().toByteArray(Charsets.UTF_8),
                info = "docverse-connect-e2ee-v1".toByteArray(Charsets.UTF_8),
                length = 32
            )
        } finally {
            rawSecret.fill(0)
        }
    }

    fun encryptMessage(sessionKey: ByteArray, plaintext: String, sessionCode: String): String {
        if (plaintext.isBlank()) return ""
        val packed = PureVaultCrypto.aesGcmEncrypt(
            sessionKey,
            plaintext.toByteArray(Charsets.UTF_8),
            sessionCode.toByteArray(Charsets.UTF_8)
        )
        return Base64.getEncoder().encodeToString(packed)
    }

    fun decryptMessage(sessionKey: ByteArray, cipherB64: String, sessionCode: String): String {
        if (cipherB64.isBlank()) return ""
        val packed = Base64.getDecoder().decode(cipherB64)
        val plain = PureVaultCrypto.aesGcmDecrypt(
            sessionKey,
            packed,
            sessionCode.toByteArray(Charsets.UTF_8)
        )
        return String(plain, Charsets.UTF_8)
    }

    fun encryptStreamWithSessionKey(
        sessionKey: ByteArray,
        input: InputStream,
        output: OutputStream,
        chunkSize: Int = 256 * 1024
    ) {
        val dos = DataOutputStream(output)
        dos.write(STREAM_MAGIC)
        val buffer = ByteArray(chunkSize)
        var chunkIndex = 0L

        var currentCount = readUpTo(input, buffer)
        while (true) {
            if (currentCount == 0 && chunkIndex > 0L) break
            val nextProbe = if (currentCount == chunkSize) ByteArray(chunkSize) else ByteArray(0)
            val nextCount = if (currentCount == chunkSize) readUpTo(input, nextProbe) else 0
            val isFinal = nextCount == 0

            val slice = if (currentCount == buffer.size) buffer else buffer.copyOf(currentCount)
            val aad = ByteBuffer.allocate(9).putLong(chunkIndex).put(if (isFinal) 1.toByte() else 0.toByte()).array()
            val encrypted = PureVaultCrypto.aesGcmEncrypt(sessionKey, slice, aad)

            dos.writeInt(encrypted.size)
            dos.writeByte(if (isFinal) 1 else 0)
            dos.write(encrypted)

            if (isFinal) break
            chunkIndex++
            System.arraycopy(nextProbe, 0, buffer, 0, nextCount)
            currentCount = nextCount
        }
        dos.flush()
    }

    fun decryptStreamWithSessionKey(
        sessionKey: ByteArray,
        input: InputStream,
        output: OutputStream
    ) {
        val dis = DataInputStream(input)
        val magic = ByteArray(4)
        dis.readFully(magic)
        require(magic.contentEquals(STREAM_MAGIC)) { "Invalid E2EE transfer header" }

        var chunkIndex = 0L
        var sawFinal = false
        while (!sawFinal) {
            val len: Int
            val finalFlag: Byte
            val packed: ByteArray
            try {
                len = dis.readInt()
                require(len in 28..(512 * 1024)) { "Invalid transfer chunk size" }
                finalFlag = dis.readByte()
                packed = ByteArray(len)
                dis.readFully(packed)
            } catch (e: EOFException) {
                throw SecurityException("Transfer stream truncated", e)
            }
            val aad = ByteBuffer.allocate(9).putLong(chunkIndex).put(finalFlag).array()
            val plain = PureVaultCrypto.aesGcmDecrypt(sessionKey, packed, aad)
            if (plain.isNotEmpty()) output.write(plain)
            if (finalFlag.toInt() == 1) sawFinal = true
            chunkIndex++
        }
        output.flush()
    }

    private fun readUpTo(input: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n == -1) break
            off += n
        }
        return off
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(effectiveSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val result = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val copyLen = minOf(previous.size, length - offset)
            System.arraycopy(previous, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        prk.fill(0)
        return result
    }
}
