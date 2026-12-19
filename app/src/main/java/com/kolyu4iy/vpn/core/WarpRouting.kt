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
