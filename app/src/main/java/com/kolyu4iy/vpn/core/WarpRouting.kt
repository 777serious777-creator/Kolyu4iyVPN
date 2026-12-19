package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.probe.EndpointScanner
import com.kolyu4iy.vpn.core.probe.WarpEndpoints

/**
 * Orders probe hits for the real connection attempts: IPv4 edges from families that have not
 * just failed the traffic check come first, IPv6 last, fastest first within each group.
 * IPv6 needs a working IPv6 path under the tunnel and is often filtered harder, so it stays a
 * late fallback rather than the first choice.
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
                { WarpEndpoints.familyOf(it.endpoint) == WarpEndpoints.V6_FAMILY },
                { WarpEndpoints.familyOf(it.endpoint) in failedFamilies },
                { it.rttMs },
            )
        )
        .toList()

/** Final message when no WARP route passed the traffic check. */
internal fun warpFailureMessage(sawHandshake: Boolean, lastFailure: String?): String = when {
    sawHandshake ->
        "Рукопожатие с WARP проходит, но трафик через туннель не идёт: сеть, похоже, блокирует передачу данных. " +
            "Попробуйте другую маскировку, переключитесь на другую сеть (Wi-Fi / мобильный интернет) или импортируйте свой конфиг."
    lastFailure != null ->
        "$lastFailure Попробуйте ещё раз, выберите другую маскировку или переключитесь на другую сеть."
    else ->
        "Не удалось найти доступный сервер WARP. Попробуйте другую маскировку или переключитесь на другую сеть (Wi-Fi / мобильный интернет)."
}
