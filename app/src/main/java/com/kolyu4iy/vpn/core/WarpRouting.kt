package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.engine.SteerRuntime
import com.kolyu4iy.vpn.core.probe.EndpointScanner
import com.kolyu4iy.vpn.core.probe.WarpEndpoints

/**
 * Orders probe hits for the real connection attempts: IPv4 edges from families that have not
 * just failed the traffic check come first, IPv6 last, fastest first within each group.
 * IPv6 needs a working IPv6 path under the tunnel and is often filtered harder, so it stays a
 * late fallback rather than the first choice.
 *
 * In Steer mode (preferCoreEdges) we also prefer Steer primary ports (2408/500/1701/4500),
 * then fallback ports, then the rest — matching the practical Steer/OpenWrt selection order.
 */
internal fun orderWarpCandidates(
    hits: List<EndpointScanner.Hit>,
    failedFamilies: Set<String> = emptySet(),
    excludeEndpoint: String? = null,
    preferCoreEdges: Boolean = false,
): List<EndpointScanner.Hit> =
    hits.asSequence()
        .filter { it.endpoint != excludeEndpoint }
        .sortedWith(
            compareBy<EndpointScanner.Hit>(
                { preferCoreEdges && !WarpEndpoints.isCoreEdge(it.endpoint) },
                { if (preferCoreEdges) SteerRuntime.portRank(it.endpoint) else 0 },
                { WarpEndpoints.familyOf(it.endpoint) == WarpEndpoints.V6_FAMILY },
                { WarpEndpoints.familyOf(it.endpoint) in failedFamilies },
                { it.rttMs },
            )
        )
        .toList()

/**
 * How long the search may keep looking for a non-RU exit once a verified Russian-exit route is
 * already known. Without this bound a network where every WARP route exits in Russia spends the
 * whole engine budget (up to 150 s) rejecting working routes before falling back to one of them.
 */
internal const val RU_FALLBACK_SEARCH_MS = 8_000L

/** A new tunnel attempt is only started while at least this much of the search window is left. */
internal const val MIN_ATTEMPT_WINDOW_MS = 2_000L

/**
 * Deadline for the current search: the engine budget, or a short window after the first working
 * Russian-exit route was found while "avoid RU exit" is on. The verified RU route stays the
 * fallback, so the search for another exit is bounded instead of burning the whole budget.
 */
internal fun searchDeadlineMs(
    budgetDeadlineMs: Long,
    firstRuFallbackAtMs: Long?,
    avoidRuExit: Boolean,
    ruSearchMs: Long = RU_FALLBACK_SEARCH_MS,
): Long = if (!avoidRuExit || firstRuFallbackAtMs == null) {
    budgetDeadlineMs
} else {
    minOf(budgetDeadlineMs, firstRuFallbackAtMs + ruSearchMs)
}

/** Remaining time to wait for a handshake, clamped to the search window; null when it is over. */
internal fun handshakeWaitMs(nowMs: Long, searchDeadlineMs: Long?, maxMs: Long): Long? {
    if (searchDeadlineMs == null) return maxMs
    val remaining = searchDeadlineMs - nowMs
    return if (remaining <= 0L) null else minOf(maxMs, remaining)
}

/** True while there is still enough of the search window left to start a new tunnel attempt. */
internal fun hasAttemptWindow(
    nowMs: Long,
    deadlineMs: Long,
    minWindowMs: Long = MIN_ATTEMPT_WINDOW_MS,
): Boolean = deadlineMs - nowMs >= minWindowMs

/**
 * Saved Russian-exit candidates are skipped once one verified RU fallback is already known:
 * verifying more of them would only repeat the same exit and delay the connection.
 */
internal fun skipExtraRuPoolCandidate(
    avoidRuExit: Boolean,
    hasVerifiedRuFallback: Boolean,
    routeIsRuExit: Boolean,
): Boolean = avoidRuExit && hasVerifiedRuFallback && routeIsRuExit

/**
 * Final message when no WARP route passed the traffic check. In [verifiedOnly] mode
 * handshake-only routes are not used at all, so the message says that plainly.
 */
internal fun warpFailureMessage(
    sawHandshake: Boolean,
    lastFailure: String?,
    verifiedOnly: Boolean = false,
): String = when {
    sawHandshake && verifiedOnly ->
        "Рукопожатие с WARP проходит, но ни один сервер не пропустил трафик через туннель. " +
            "Строгий режим не использует непроверенные серверы: попробуйте другой движок, другую маскировку, " +
            "другую сеть (Wi-Fi / мобильный интернет) или свой конфиг."
    sawHandshake ->
        "Рукопожатие с WARP проходит, но трафик через туннель не идёт: сеть, похоже, блокирует передачу данных. " +
            "Попробуйте другую маскировку, переключитесь на другую сеть (Wi-Fi / мобильный интернет) или импортируйте свой конфиг."
    lastFailure != null ->
        "$lastFailure Попробуйте ещё раз, выберите другую маскировку или переключитесь на другую сеть."
    else ->
        "Не удалось найти доступный сервер WARP. Попробуйте другую маскировку или переключитесь на другую сеть (Wi-Fi / мобильный интернет)."
}
