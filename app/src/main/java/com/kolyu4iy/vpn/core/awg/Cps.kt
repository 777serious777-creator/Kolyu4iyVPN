package com.kolyu4iy.vpn.core.awg

import java.io.ByteArrayOutputStream
import java.security.SecureRandom

/**
 * Evaluator for AmneziaWG 2.0 "custom signature packets" (I1..I5). The format mirrors
 * amneziawg-go (device/obf.go and obf_*.go):
 *
 * - `<b 0xHEX>` — static bytes (hex, even length, `0x` prefix optional in the tag);
 * - `<r N>` — N random bytes;
 * - `<rc N>` — N random ASCII letters `[a-zA-Z]`;
 * - `<rd N>` — N random digits `[0-9]`;
 * - `<t>` — 4-byte big-endian current Unix time.
 *
 * Text outside `<...>` is ignored, exactly like in the core. Unknown tags, malformed arguments
 * or a missing `>` make the whole chain invalid. The core only evaluates a chain against empty
 * source data when sending signature packets, so only the tags above are meaningful here.
 */
object Cps {
    private val random = SecureRandom()
    private const val MAX_PACKET = 65_535
    private const val LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"

    /** Evaluates [spec] into a fresh packet, or returns null when the chain is malformed. */
    fun evaluate(spec: String): ByteArray? {
        val out = ByteArrayOutputStream()
        var from = 0
        while (true) {
            val start = spec.indexOf('<', from)
            if (start < 0) break
            val end = spec.indexOf('>', start + 1)
            if (end < 0) return null
            val tag = spec.substring(start + 1, end)
            val parts = tag.trim().split(WHITESPACE).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            val arg = parts.getOrNull(1) ?: ""
            when (parts[0]) {
                "b" -> {
                    val hex = arg.removePrefix("0x")
                    if (hex.isEmpty() || hex.length % 2 != 0) return null
                    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                    if (out.size() + hex.length / 2 > MAX_PACKET) return null
                    out.write(hex.lowercase().hexToBytes())
                }
                "r", "rc", "rd" -> {
                    val n = arg.toIntOrNull() ?: return null
                    if (n < 0 || out.size() + n > MAX_PACKET) return null
                    val bytes = ByteArray(n)
                    when (parts[0]) {
                        "r" -> random.nextBytes(bytes)
                        "rc" -> for (i in bytes.indices) bytes[i] = LETTERS[random.nextInt(LETTERS.length)].code.toByte()
                        else -> for (i in bytes.indices) bytes[i] = DIGITS[random.nextInt(DIGITS.length)].code.toByte()
                    }
                    out.write(bytes)
                }
                "t" -> {
                    if (out.size() + 4 > MAX_PACKET) return null
                    val t = (System.currentTimeMillis() / 1000).toInt()
                    out.write(byteArrayOf((t ushr 24).toByte(), (t ushr 16).toByte(), (t ushr 8).toByte(), t.toByte()))
                }
                else -> return null
            }
            from = end + 1
        }
        return out.toByteArray()
    }

    /** True when [spec] is well-formed and evaluates to a non-empty packet. */
    fun isValid(spec: String): Boolean = evaluate(spec)?.isNotEmpty() == true

    private val WHITESPACE = Regex("\\s+")
}
