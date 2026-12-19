package com.kolyu4iy.vpn.core.awg

import java.security.SecureRandom

/** What AmneziaWG sends as I1, the first datagram of a handshake. */
enum class FirstPacket { NONE, QUIC, DNS, STUN, SIP }

/**
 * AmneziaWG obfuscation profiles that work against a stock WireGuard endpoint such as Cloudflare
 * WARP: only client-side junk (Jc/Jmin/Jmax) and client-only signature packets I1..I5 are used.
 * S1..S4 stay 0 and H1..H4 keep the standard message types 1..4, otherwise a stock WireGuard
 * server would not understand the handshake.
 *
 * [AWG2] is the AmneziaWG 2.0 WARP preset: dynamic QUIC I1 (`<r 32>` is regenerated on every
 * send) plus extra I2..I5 signature packets and the light Jc/Jmin/Jmax ranges of WARP 2.0.
 * Older modes send a single static I1 (or none) and keep their original junk ranges.
 *
 * Junk sizes are ranges, so every generated configuration gets its own numbers and there is no
 * fixed pattern for DPI to learn.
 */
enum class MaskMode(
    val id: String,
    val title: String,
    val shortTitle: String,
    val summary: String,
    val junkCount: IntRange,
    val junkMin: IntRange,
    val junkSpread: IntRange,
    val firstPacket: FirstPacket,
) {
    AUTO(
        id = "auto",
        title = "Авто",
        shortTitle = "АВТО",
        summary = "AmneziaWG 2.0 (QUIC I1–I5) → QUIC → STUN → тяжёлая. Подбирается под ваш оператор.",
        junkCount = 4..8, junkMin = 10..40, junkSpread = 20..60, firstPacket = FirstPacket.QUIC,
    ),
    AWG2(
        id = "awg2",
        title = "AmneziaWG 2.0",
        shortTitle = "AWG 2.0",
        summary = "Профиль WARP на AmneziaWG 2.0: динамический QUIC-пакет I1, сигнатурные пакеты I2–I5 и лёгкий junk (Jc 4–8).",
        junkCount = 4..8, junkMin = 10..40, junkSpread = 20..60, firstPacket = FirstPacket.QUIC,
    ),
    QUIC(
        id = "quic",
        title = "QUIC / HTTPS",
        shortTitle = "QUIC",
        summary = "Первый пакет выглядит как HTTP/3-запрос к популярному сайту. Лучший выбор в большинстве случаев.",
        junkCount = 3..6, junkMin = 40..64, junkSpread = 20..60, firstPacket = FirstPacket.QUIC,
    ),
    STUN(
        id = "stun",
        title = "STUN / WebRTC",
        shortTitle = "STUN",
        summary = "Первый пакет как проверка соединения WebRTC. Помогает, если QUIC-маска не проходит.",
        junkCount = 3..6, junkMin = 40..64, junkSpread = 20..60, firstPacket = FirstPacket.STUN,
    ),
    DNS(
        id = "dns",
        title = "DNS-запрос",
        shortTitle = "DNS",
        summary = "Первый пакет как обычный DNS-запрос. Незаметен для простых DPI.",
        junkCount = 3..6, junkMin = 40..64, junkSpread = 20..60, firstPacket = FirstPacket.DNS,
    ),
    SIP(
        id = "sip",
        title = "SIP / телефония",
        shortTitle = "SIP",
        summary = "Первый пакет как SIP OPTIONS от интернет-телефонии.",
        junkCount = 3..6, junkMin = 40..64, junkSpread = 20..60, firstPacket = FirstPacket.SIP,
    ),
    HEAVY(
        id = "heavy",
        title = "Тяжёлая",
        shortTitle = "HEAVY",
        summary = "До 120 мусорных пакетов перед рукопожатием. Для самого жёсткого DPI, но требует больше времени.",
        junkCount = 60..120, junkMin = 20..40, junkSpread = 300..800, firstPacket = FirstPacket.NONE,
    ),
    PLAIN(
        id = "plain",
        title = "WireGuard (без обфускации)",
        shortTitle = "WG",
        summary = "Чистый WireGuard без мусорных и сигнатурных пакетов. Быстрее всего и помогает там, где AmneziaWG-заголовки не нужны или режутся.",
        junkCount = 0..0, junkMin = 0..0, junkSpread = 0..0, firstPacket = FirstPacket.NONE,
    );

    /** Concrete presets tried when this mode is selected. AUTO expands into a short ladder. */
    fun expanded(): List<MaskMode> = when (this) {
        AUTO -> listOf(AWG2, QUIC, STUN, HEAVY, PLAIN)
        else -> listOf(this)
    }

    /** True when the mode uses the SNI field of the UI for its QUIC mask. */
    val usesQuicSni: Boolean get() = firstPacket == FirstPacket.QUIC

    fun params(sni: String? = null): AwgParams {
        val source = if (this == AUTO) AWG2 else this
        if (source == PLAIN) return AwgParams(source, jc = 0, jmin = 0, jmax = 0, i1 = null)
        val jc = source.junkCount.pick()
        val jmin = source.junkMin.pick()
        val jmax = (jmin + source.junkSpread.pick()).coerceAtMost(MAX_JUNK)
        if (source == AWG2) {
            val specs = Awg2Warp.specs(sni)
            return AwgParams(source, jc, jmin, jmax, i1 = Cps.evaluate(specs.first()), cps = specs)
        }
        val i1 = when (source.firstPacket) {
            FirstPacket.NONE -> null
            FirstPacket.QUIC -> QuicMask.build(sni?.takeIf { it.isNotBlank() } ?: QuicMask.randomSni())
            FirstPacket.DNS -> Masks.dnsQuery()
            FirstPacket.STUN -> Masks.stunBindingRequest()
            FirstPacket.SIP -> Masks.sipOptions().toByteArray()
        }
        return AwgParams(source, jc, jmin, jmax, i1)
    }

    companion object {
        /** AmneziaWG rejects junk packets larger than this. */
        const val MAX_JUNK = 1280

        private val random = SecureRandom()

        private fun IntRange.pick(): Int =
            if (first == last) first else first + random.nextInt(last - first + 1)

        fun fromId(id: String?): MaskMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/**
 * A concrete obfuscation setup: preset, randomized junk sizes and the generated signature
 * packets. [cps] holds AmneziaWG 2.0 I1..I5 chains (evaluated fresh on every send so `<r>` tags
 * vary); older presets use the static [i1] packet instead.
 */
class AwgParams(
    val mode: MaskMode,
    val jc: Int,
    val jmin: Int,
    val jmax: Int,
    val i1: ByteArray?,
    val cps: List<String> = emptyList(),
) {
    val hasI1: Boolean get() = i1 != null || cps.isNotEmpty()

    /** Signature packets to send before the junk packets, in I1..I5 order. */
    fun signaturePackets(): List<ByteArray> =
        if (cps.isNotEmpty()) {
            cps.take(5).mapNotNull { Cps.evaluate(it)?.takeIf { packet -> packet.isNotEmpty() } }
        } else {
            listOfNotNull(i1)
        }

    fun configLines(): List<String> = buildList {
        if (jc > 0) {
            add("Jc = $jc")
            add("Jmin = $jmin")
            add("Jmax = $jmax")
        }
        if (jc > 0 || hasI1) {
            add("S1 = 0")
            add("S2 = 0")
            if (cps.isNotEmpty()) {
                add("S3 = 0")
                add("S4 = 0")
            }
            add("H1 = 1")
            add("H2 = 2")
            add("H3 = 3")
            add("H4 = 4")
        }
        if (cps.isNotEmpty()) {
            cps.take(5).forEachIndexed { index, spec -> add("I${index + 1} = $spec") }
        } else {
            i1?.let { add("I1 = <b 0x${it.toHex()}>") }
        }
    }

    fun i1Hex(): String? = i1?.toHex()
}

fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val sb = StringBuilder(size * 2)
    for (b in this) {
        sb.append(digits[(b.toInt() shr 4) and 0xf]).append(digits[b.toInt() and 0xf])
    }
    return sb.toString()
}

fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "odd hex length" }
    return ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
