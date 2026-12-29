package com.theprotector.mt5.license

import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Shared codec for unambiguous Device Codes (`PRT-XXXXXX`) and ECDSA P-256 Approval Codes.
 * Alphabet strictly excludes `0`, `O`, `1`, and `I` to avoid visual confusion.
 */
object LicenseCodec {
    const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ" // 32 chars (5 bits each)
    private const val PAYLOAD_VERSION: Byte = 1
    private const val TOTAL_PACKET_BYTES = 1 + 1 + 4 + 64 // version + days + serial(u32) + raw ECDSA r||s

    private val decodeLookup = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { idx, ch ->
            this[ch.code] = idx
            this[ch.lowercaseChar().code] = idx
        }
    }

    data class DecodedApproval(
        val version: Int,
        val days: Int,
        val serial: Long,
        val rawSignature64: ByteArray
    )

    fun deriveDeviceCode(androidId: String): String {
        val clean = androidId.trim().lowercase().ifEmpty { "UNKNOWN_DEVICE" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("THE_PROTECTOR_DEVICE_V1|$clean".toByteArray(Charsets.UTF_8))
        val sixChars = StringBuilder(6)
        // Take first 30 bits mapped cleanly into 6 unambiguous 5-bit Base32 chars
        val bits = ((digest[0].toInt() and 0xFF) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        for (i in 0 until 6) {
            val idx = (bits ushr (27 - i * 5)) and 0x1F
            sixChars.append(ALPHABET[idx])
        }
        return "PRT-$sixChars"
    }

    fun normalizeDeviceCode(input: String): String? {
        val stripped = input.trim().uppercase().replace("-", "").replace(" ", "")
        val suffix = when {
            stripped.startsWith("PRT") && stripped.length == 9 -> stripped.substring(3)
            stripped.length == 6 -> stripped
            else -> return null
        }
        if (suffix.any { it.code >= 128 || decodeLookup[it.code] < 0 }) return null
        return "PRT-$suffix"
    }

    fun canonicalPayload(deviceCode: String, days: Int, serial: Long): ByteArray {
        val normalized = normalizeDeviceCode(deviceCode)
            ?: throw IllegalArgumentException("Invalid Device Code")
        return "PRT1|$normalized|$days|$serial".toByteArray(Charsets.UTF_8)
    }

    fun encodeApprovalCode(days: Int, serial: Long, rawSig64: ByteArray): String {
        require(LicensePlan.fromDays(days) != null) { "Plan must be 7, 14, or 30 days" }
        require(rawSig64.size == 64) { "ECDSA raw signature must be 64 bytes" }
        val buffer = ByteBuffer.allocate(TOTAL_PACKET_BYTES)
        buffer.put(PAYLOAD_VERSION)
        buffer.put(days.toByte())
        buffer.putInt((serial and 0xFFFFFFFFL).toInt())
        buffer.put(rawSig64)
        val encoded = base32Encode(buffer.array())
        return encoded.chunked(4).joinToString("-")
    }

    fun decodeApprovalCode(input: String): DecodedApproval? {
        val cleaned = input.uppercase().replace("-", "").replace(" ", "").replace("\n", "").replace("\r", "")
        if (cleaned.isEmpty()) return null
        val bytes = base32Decode(cleaned) ?: return null
        if (bytes.size != TOTAL_PACKET_BYTES) return null
        val buf = ByteBuffer.wrap(bytes)
        val version = buf.get().toInt() and 0xFF
        if (version != PAYLOAD_VERSION.toInt()) return null
        val days = buf.get().toInt() and 0xFF
        if (LicensePlan.fromDays(days) == null) return null
        val serial = buf.int.toLong() and 0xFFFFFFFFL
        val sig = ByteArray(64)
        buf.get(sig)
        return DecodedApproval(
            version = version,
            days = days,
            serial = serial,
            rawSignature64 = sig
        )
    }

    fun base32Encode(data: ByteArray): String {
        val out = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                out.append(ALPHABET[(buffer ushr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            out.append(ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return out.toString()
    }

    fun base32Decode(str: String): ByteArray? {
        val expectedBytes = (str.length * 5) / 8
        val out = ByteArray(expectedBytes)
        var buffer = 0
        var bitsLeft = 0
        var outIdx = 0
        for (ch in str) {
            if (ch.code >= 128) return null
            val v = decodeLookup[ch.code]
            if (v < 0) return null
            buffer = (buffer shl 5) or v
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                if (outIdx < out.size) {
                    out[outIdx++] = ((buffer ushr bitsLeft) and 0xFF).toByte()
                }
            }
        }
        return out
    }

    /**
     * Converts ASN.1 DER ECDSA signature (`SEQUENCE { INTEGER r, INTEGER s }`)
     * into fixed 64-byte raw `r || s` representation.
     */
    fun derToRaw64(der: ByteArray): ByteArray {
        var idx = 0
        require(der[idx++].toInt() == 0x30) { "Invalid DER sequence" }
        var seqLen = der[idx++].toInt() and 0xFF
        if (seqLen and 0x80 != 0) {
            val lenBytes = seqLen and 0x7F
            seqLen = 0
            repeat(lenBytes) { seqLen = (seqLen shl 8) or (der[idx++].toInt() and 0xFF) }
        }
        require(der[idx++].toInt() == 0x02) { "Invalid DER r integer" }
        val rLen = der[idx++].toInt() and 0xFF
        val rBytes = der.copyOfRange(idx, idx + rLen)
        idx += rLen

        require(der[idx++].toInt() == 0x02) { "Invalid DER s integer" }
        val sLen = der[idx++].toInt() and 0xFF
        val sBytes = der.copyOfRange(idx, idx + sLen)

        val out = ByteArray(64)
        copyUnsignedFixed32(rBytes, out, 0)
        copyUnsignedFixed32(sBytes, out, 32)
        return out
    }

    /**
     * Converts fixed 64-byte raw `r || s` representation back into ASN.1 DER
     * so `java.security.Signature("SHA256withECDSA")` can verify it natively on API 26+.
     */
    fun raw64ToDer(raw: ByteArray): ByteArray {
        require(raw.size == 64) { "Expected 64-byte raw signature" }
        val rEnc = encodeDerInteger(raw.copyOfRange(0, 32))
        val sEnc = encodeDerInteger(raw.copyOfRange(32, 64))
        val bodyLen = 2 + rEnc.size + 2 + sEnc.size
        val out = ByteArray(2 + bodyLen)
        var pos = 0
        out[pos++] = 0x30
        out[pos++] = bodyLen.toByte()
        out[pos++] = 0x02
        out[pos++] = rEnc.size.toByte()
        rEnc.copyInto(out, pos)
        pos += rEnc.size
        out[pos++] = 0x02
        out[pos++] = sEnc.size.toByte()
        sEnc.copyInto(out, pos)
        return out
    }

    private fun copyUnsignedFixed32(src: ByteArray, dest: ByteArray, destOffset: Int) {
        var start = 0
        while (start < src.size - 1 && src[start].toInt() == 0) start++
        val len = src.size - start
        require(len <= 32) { "ECDSA integer exceeds 32 bytes" }
        src.copyInto(dest, destOffset + (32 - len), start, src.size)
    }

    private fun encodeDerInteger(unsigned32: ByteArray): ByteArray {
        var start = 0
        while (start < unsigned32.size - 1 && unsigned32[start].toInt() == 0) start++
        val needLeadingZero = (unsigned32[start].toInt() and 0x80) != 0
        val len = unsigned32.size - start
        return if (needLeadingZero) {
            ByteArray(1 + len).also {
                it[0] = 0
                unsigned32.copyInto(it, 1, start, unsigned32.size)
            }
        } else {
            unsigned32.copyOfRange(start, unsigned32.size)
        }
    }
}
