package com.example.data

import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class VaultKeyPair(
    val encKey: ByteArray,
    val macKey: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VaultKeyPair) return false
        return encKey.contentEquals(other.encKey) && macKey.contentEquals(other.macKey)
    }

    override fun hashCode(): Int {
        return 31 * encKey.contentHashCode() + macKey.contentHashCode()
    }
}

data class EncryptedEnvelope(
    val v: Int = 2,
    val iv: String,
    val ct: String,
    val tag: String
) {
    fun toJsonString(): String {
        val obj = JSONObject()
        obj.put("v", v)
        obj.put("iv", iv)
        obj.put("ct", ct)
        obj.put("tag", tag)
        return obj.toString()
    }

    companion object {
        fun fromJsonString(json: String): EncryptedEnvelope {
            val obj = JSONObject(json)
            val iv = obj.optString("iv", "")
            val ct = obj.optString("ct", "")
            val tag = obj.optString("tag", "")
            if (iv.isEmpty() || ct.isEmpty() || tag.isEmpty()) {
                throw IllegalArgumentException("Datos cifrados inválidos.")
            }
            return EncryptedEnvelope(
                v = obj.optInt("v", 2),
                iv = iv,
                ct = ct,
                tag = tag
            )
        }
    }
}

/**
 * Byte-for-byte compatible implementation of the web app's crypto-vault.js:
 * PBKDF2-HMAC-SHA256 (10,000 iterations, 64 bytes) + HMAC-SHA256 Stream-CTR + Encrypt-then-MAC.
 */
object CryptoVault {

    private const val APP_SALT = "EstasMuyLejos::Vault::2026"
    private const val PBKDF2_ITERATIONS = 10_000
    private val secureRandom = SecureRandom()

    /**
     * Exact encrypted GitHub vault configuration from vault-config.js so Android
     * unlocks with the same secret PIN and stays 100% synchronized with the web app.
     */
    const val DEFAULT_ENCRYPTED_VAULT_CONFIG_JSON =
        """{"v":2,"iv":"iC9QhPU00xTrN7Fk+ToE5A==","ct":"LLcGg5w6s5C/6afD3Evxg3COyCPqnc2J8JDDO/5t6CBYKg8LxE4WqNqw2zbeXyfa6Ln21tSvWvN3MNGQXNZhn/U1N8CWGwG88kjPNMsVPIqRrTvbFlEyXY1XQEbIxrSZ4TzihVnLiLaRVwGjNQCIj/OHcDL/pTQnyxyKd34urur31q7A6NR5vRq3hcrYvOHdAV710b+LkKbTvfW/ZKW/KWIZpS5bvDalDQ==","tag":"30vWAFI6cKZheiI0omds5X6C0c1TRpRL5jsIyxe+h9c="}"""

    fun deriveKeys(pin: String): VaultKeyPair {
        val cleanPin = pin.trim().toByteArray(Charsets.UTF_8)
        val saltBytes = APP_SALT.toByteArray(Charsets.UTF_8)
        val dk = pbkdf2HmacSha256(cleanPin, saltBytes, PBKDF2_ITERATIONS, 64)
        return VaultKeyPair(
            encKey = dk.copyOfRange(0, 32),
            macKey = dk.copyOfRange(32, 64)
        )
    }

    fun encryptJsonString(plainJson: String, keyPair: VaultKeyPair): EncryptedEnvelope {
        val iv = ByteArray(16)
        secureRandom.nextBytes(iv)
        val plainBytes = plainJson.toByteArray(Charsets.UTF_8)
        val ct = xorKeystream(keyPair.encKey, iv, plainBytes)

        val macInput = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, macInput, 0, iv.size)
        System.arraycopy(ct, 0, macInput, iv.size, ct.size)
        val tag = hmacSha256(keyPair.macKey, macInput)

        return EncryptedEnvelope(
            v = 2,
            iv = Base64Codec.encode(iv),
            ct = Base64Codec.encode(ct),
            tag = Base64Codec.encode(tag)
        )
    }

    fun decryptJsonString(envelope: EncryptedEnvelope, keyPair: VaultKeyPair): String {
        val iv = Base64Codec.decode(envelope.iv)
        val ct = Base64Codec.decode(envelope.ct)
        val tag = Base64Codec.decode(envelope.tag)
        if (iv.size != 16 || tag.size != 32) {
            throw IllegalArgumentException("Formato de sobre cifrado inválido.")
        }

        val macInput = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, macInput, 0, iv.size)
        System.arraycopy(ct, 0, macInput, iv.size, ct.size)
        val expectedTag = hmacSha256(keyPair.macKey, macInput)

        var diff = 0
        for (i in 0 until 32) {
            diff = diff or ((expectedTag[i].toInt() and 0xFF) xor (tag[i].toInt() and 0xFF))
        }
        if (diff != 0) {
            throw SecurityException("Clave secreta incorrecta.")
        }

        val plain = xorKeystream(keyPair.encKey, iv, ct)
        return String(plain, Charsets.UTF_8)
    }

    fun hmacSha256(keyBytes: ByteArray, dataBytes: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        return mac.doFinal(dataBytes)
    }

    private fun pbkdf2HmacSha256(
        passwordBytes: ByteArray,
        saltBytes: ByteArray,
        iterations: Int,
        dkLen: Int
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))

        val hashLen = 32
        val blocks = (dkLen + hashLen - 1) / hashLen
        val out = ByteArray(blocks * hashLen)
        val saltBlock = ByteArray(saltBytes.size + 4)
        System.arraycopy(saltBytes, 0, saltBlock, 0, saltBytes.size)

        for (b in 1..blocks) {
            saltBlock[saltBytes.size] = ((b ushr 24) and 0xFF).toByte()
            saltBlock[saltBytes.size + 1] = ((b ushr 16) and 0xFF).toByte()
            saltBlock[saltBytes.size + 2] = ((b ushr 8) and 0xFF).toByte()
            saltBlock[saltBytes.size + 3] = (b and 0xFF).toByte()

            var u = mac.doFinal(saltBlock)
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in 0 until hashLen) {
                    t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, out, (b - 1) * hashLen, hashLen)
        }

        return out.copyOf(dkLen)
    }

    private fun xorKeystream(encKey: ByteArray, iv16: ByteArray, inputBytes: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(encKey, "HmacSHA256"))

        val out = ByteArray(inputBytes.size)
        val counterInput = ByteArray(20)
        System.arraycopy(iv16, 0, counterInput, 0, 16)

        var blockIdx = 0
        var off = 0
        while (off < inputBytes.size) {
            counterInput[16] = ((blockIdx ushr 24) and 0xFF).toByte()
            counterInput[17] = ((blockIdx ushr 16) and 0xFF).toByte()
            counterInput[18] = ((blockIdx ushr 8) and 0xFF).toByte()
            counterInput[19] = (blockIdx and 0xFF).toByte()
            blockIdx++

            val ks = mac.doFinal(counterInput)
            val rem = minOf(32, inputBytes.size - off)
            for (j in 0 until rem) {
                out[off + j] = (inputBytes[off + j].toInt() xor ks[j].toInt()).toByte()
            }
            off += 32
        }
        return out
    }
}

/**
 * Dependency-free RFC 4648 Base64 codec that works identically across Android API 24+ and JVM tests.
 */
object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in ALPHABET.indices) {
            this[ALPHABET[i].code] = i
        }
    }

    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val hasB1 = i + 1 < input.size
            val hasB2 = i + 2 < input.size
            val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(ALPHABET[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) ALPHABET[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun decode(input: String): ByteArray {
        val clean = buildString(input.length) {
            for (ch in input) {
                if (!ch.isWhitespace()) append(ch)
            }
        }
        if (clean.isEmpty()) return ByteArray(0)
        var pad = 0
        if (clean.endsWith("==")) pad = 2 else if (clean.endsWith("=")) pad = 1

        val outLen = (clean.length / 4) * 3 - pad
        val out = ByteArray(outLen.coerceAtLeast(0))
        var outIdx = 0
        var i = 0
        while (i + 3 < clean.length) {
            val c0 = decodeChar(clean[i])
            val c1 = decodeChar(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') 0 else decodeChar(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') 0 else decodeChar(clean[i + 3])

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < out.size) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < out.size) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < out.size) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun decodeChar(c: Char): Int {
        val code = c.code
        if (code >= 128 || DECODE_TABLE[code] == -1) {
            throw IllegalArgumentException("Invalid Base64 character: $c")
        }
        return DECODE_TABLE[code]
    }
}
