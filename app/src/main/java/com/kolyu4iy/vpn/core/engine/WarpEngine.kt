package com.kolyu4iy.vpn.core.engine

import com.kolyu4iy.vpn.core.awg.MaskMode

/**
 * WARP connection engines available in the app.
 *
 * All engines run on top of the bundled AmneziaWG/WireGuard core (`libwg-go`) and always keep
 * the honest traffic verification: a WARP session is reported as protected only after a trace
 * request really came back through the tunnel with `warp=on`.
 *
 * [STEER] is a Kotlin implementation of the Steer `warpbox` strategy, not the native Steer
 * router core (which is a separate OpenWrt/Linux C project): expanded Cloudflare edge pools and
 * ports, RTT-ranked selection, pool repair, Russian-exit avoidance and a second confirming trace.
 * See `THIRD_PARTY_NOTICES.md` for attribution and scope.
 */
enum class WarpEngine(
    val id: String,
    val title: String,
    val shortTitle: String,
    /** One-line description shown in selector hints and detail cards. */
    val summary: String,
    val primaryMask: MaskMode,
    /** Concrete masks tried in order. Each later mask is a fallback for the previous one. */
    val maskLadder: List<MaskMode>,
    /** Steer-style expanded edge catalog, longer budget and pool maintenance. */
    val steerStrategy: Boolean = false,
) {
    STEER(
        id = "steer",
        title = "Steer",
        shortTitle = "STEER",
        summary = "Новый Steer-подобный движок (с нуля): расширенный пул Cloudflare, приоритет портов 2408/500/1701/4500, выбор по RTT и классу порта, реальная проверка здоровья туннеля (несколько trace warp=on + HTTPS 204 + оценка потерь/задержки), лечение пула и обход RU-выходов. Лестница: AWG 2.0 → QUIC → STUN → WireGuard → HEAVY.",
        primaryMask = MaskMode.AUTO,
        maskLadder = listOf(MaskMode.AWG2, MaskMode.QUIC, MaskMode.STUN, MaskMode.PLAIN, MaskMode.HEAVY),
        steerStrategy = true,
    ),
    AWG2(
        id = "awg2",
        title = "AmneziaWG 2.0",
        shortTitle = "AWG 2.0",
        summary = "AmneziaWG 2.0: динамический QUIC-пакет I1–I5 и лёгкий junk для WARP 2.0. Если не подошло — QUIC-маска и чистый WireGuard.",
        primaryMask = MaskMode.AWG2,
        maskLadder = listOf(MaskMode.AWG2, MaskMode.QUIC, MaskMode.PLAIN),
    ),
    QUIC(
        id = "quic",
        title = "QUIC / HTTPS",
        shortTitle = "QUIC",
        summary = "Маска первого пакета под HTTP/3 ClientHello с выбранным сайтом (SNI). Запасные варианты — AWG 2.0, WireGuard и STUN.",
        primaryMask = MaskMode.QUIC,
        maskLadder = listOf(MaskMode.QUIC, MaskMode.AWG2, MaskMode.PLAIN, MaskMode.STUN),
    ),
    WG(
        id = "wg",
        title = "Чистый WireGuard",
        shortTitle = "WG",
        summary = "WireGuard без обфускации: меньше всего заголовков и максимальная совместимость там, где WireGuard не блокируется. Если нет — QUIC и AWG 2.0.",
        primaryMask = MaskMode.PLAIN,
        maskLadder = listOf(MaskMode.PLAIN, MaskMode.QUIC, MaskMode.AWG2),
    ),
    STUN(
        id = "stun",
        title = "STUN / WebRTC",
        shortTitle = "STUN",
        summary = "Маска первого пакета под STUN Binding Request (WebRTC). Полезна, когда QUIC-маска не проходит; запасные — QUIC, AWG 2.0 и WireGuard.",
        primaryMask = MaskMode.STUN,
        maskLadder = listOf(MaskMode.STUN, MaskMode.QUIC, MaskMode.AWG2, MaskMode.PLAIN),
    ),
    DNS(
        id = "dns",
        title = "DNS-маска",
        shortTitle = "DNS",
        summary = "Маска первого пакета под обычный DNS-запрос — неприметно для простого DPI. Запасные варианты — QUIC и WireGuard.",
        primaryMask = MaskMode.DNS,
        maskLadder = listOf(MaskMode.DNS, MaskMode.QUIC, MaskMode.PLAIN),
    ),
    SIP(
        id = "sip",
        title = "SIP / телефония",
        shortTitle = "SIP",
        summary = "Маска первого пакета под SIP OPTIONS от интернет-телефонии. Запасные варианты — QUIC и WireGuard.",
        primaryMask = MaskMode.SIP,
        maskLadder = listOf(MaskMode.SIP, MaskMode.QUIC, MaskMode.PLAIN),
    ),
    HEAVY(
        id = "heavy",
        title = "Тяжёлая (HEAVY)",
        shortTitle = "HEAVY",
        summary = "До 120 мусорных пакетов перед рукопожатием. Для самого жёсткого DPI, но требует больше времени; запасные — QUIC и WireGuard.",
        primaryMask = MaskMode.HEAVY,
        maskLadder = listOf(MaskMode.HEAVY, MaskMode.QUIC, MaskMode.PLAIN),
    );

    /** First concrete mask of the ladder. */
    val firstMask: MaskMode get() = maskLadder.first()

    /** True when the ladder can use a user-supplied QUIC SNI. */
    val supportsSni: Boolean get() = maskLadder.any { it.usesQuicSni }

    /** Steer accepts any verified route already in the pool, other engines only their ladder. */
    fun acceptsMaskId(maskId: String): Boolean {
        val mask = MaskMode.fromId(maskId)
        if (mask == MaskMode.AUTO) return false
        return steerStrategy || mask in maskLadder
    }

    fun masks(): List<MaskMode> = maskLadder

    /** Mask id written to the legacy `setting_warp_mask_mode` key for downgrade safety. */
    val legacyMaskId: String get() = if (this == STEER) MaskMode.AUTO.id else primaryMask.id

    // -------- Search policy (pure values so it can be unit-tested) --------

    /** Time budget for the WARP search. Steer gets a little longer to walk its expanded catalog. */
    val searchBudgetMs: Long get() = if (steerStrategy) STEER_SEARCH_BUDGET_MS else STANDARD_SEARCH_BUDGET_MS

    /** Maximum real connection attempts across all masks of this engine. */
    val maxVerifyAttempts: Int get() = if (steerStrategy) STEER_MAX_VERIFY_ATTEMPTS else STANDARD_MAX_VERIFY_ATTEMPTS

    /** Endpoint/param pairs probed in one parallel batch. */
    val endpointsPerBatch: Int get() = if (steerStrategy) STEER_ENDPOINTS_PER_BATCH else STANDARD_ENDPOINTS_PER_BATCH

    /** Probe batches per mask before moving on. */
    val batchesPerMode: Int get() = if (steerStrategy) STEER_BATCHES_PER_MODE else STANDARD_BATCHES_PER_MODE

    /** Real connection attempts allowed for one mask. */
    val maxRoutesPerMode: Int get() = if (steerStrategy) STEER_MAX_ROUTES_PER_MODE else STANDARD_MAX_ROUTES_PER_MODE

    /** Consecutive successful trace checks required before a WARP session counts as verified. */
    val traceConfirmations: Int get() = if (steerStrategy) STEER_TRACE_CONFIRMATIONS else STANDARD_TRACE_CONFIRMATIONS

    /** Steer drops stale unverified entries and duplicate routes before using the pool. */
    val repairPool: Boolean get() = steerStrategy

    /** Prefer core Cloudflare edge ranges when ordering probe hits. */
    val preferCoreEdges: Boolean get() = steerStrategy

    /** Steer samples the expanded edge catalog and port set. */
    val useExpandedCatalog: Boolean get() = steerStrategy

    val displayLabel: String get() = if (title.equals(shortTitle, ignoreCase = true)) title else "$title · $shortTitle"

    companion object {
        const val STANDARD_SEARCH_BUDGET_MS = 120_000L
        const val STEER_SEARCH_BUDGET_MS = 150_000L
        const val STANDARD_MAX_VERIFY_ATTEMPTS = 18
        const val STEER_MAX_VERIFY_ATTEMPTS = 24
        const val STANDARD_ENDPOINTS_PER_BATCH = 64
        const val STEER_ENDPOINTS_PER_BATCH = 80
        const val STANDARD_BATCHES_PER_MODE = 3
        const val STEER_BATCHES_PER_MODE = 4
        const val STANDARD_MAX_ROUTES_PER_MODE = 5
        const val STEER_MAX_ROUTES_PER_MODE = 6
        const val STANDARD_TRACE_CONFIRMATIONS = 2
        const val STEER_TRACE_CONFIRMATIONS = 3

        /** Unknown or empty ids fall back to the default Steer engine. */
        fun fromId(id: String?): WarpEngine =
            entries.firstOrNull { it.id == id?.trim()?.lowercase() } ?: STEER

        /** Maps the pre-engine setting `setting_warp_mask_mode` to the matching engine. */
        fun fromLegacyMask(mask: MaskMode): WarpEngine = when (mask) {
            MaskMode.AUTO -> STEER
            MaskMode.AWG2 -> AWG2
            MaskMode.QUIC -> QUIC
            MaskMode.STUN -> STUN
            MaskMode.DNS -> DNS
            MaskMode.SIP -> SIP
            MaskMode.HEAVY -> HEAVY
            MaskMode.PLAIN -> WG
        }
    }
}
