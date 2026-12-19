package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.engine.WarpEngine

/**
 * Pure helpers for the router-like WARP route pool: the active route first, then verified
 * backups that were found earlier. They make failover deterministic and are unit-tested.
 */
object RoutePool {
    /**
     * Cloudflare datacentres located in Russia. A WARP egress through them usually keeps local
     * blocks (Telegram and others), so automatic selection prefers another country when possible.
     */
    val RU_COLOS = setOf(
        "DME", "LED", "SVX", "ROV", "KUF", "KZN", "PEE", "CEK", "OVB", "KJA", "IKT",
        "VVO", "KHV", "MMK", "ARH", "RTW", "UUS", "PKC", "MJZ", "NVR", "VOG", "STW",
        "MRV", "OGZ", "GRV", "ESL", "MCX",
    )

    /** Unverified handshake-only backups expire sooner than routes that carried real traffic. */
    const val UNVERIFIED_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    fun isRuExit(country: String?, colo: String?): Boolean =
        country?.trim()?.equals("RU", ignoreCase = true) == true ||
            colo?.trim()?.uppercase() in RU_COLOS

    /** Two pool entries are the same route when endpoint and mask match. */
    fun keyOf(route: RememberedRoute): String = "${route.endpoint}|${route.maskId}"

    /**
     * Inserts or refreshes [route]. With [promote] it becomes the first entry, otherwise an
     * existing entry keeps its position and new ones are appended. The list is capped at [limit].
     */
    fun upsert(
        pool: List<RememberedRoute>,
        route: RememberedRoute,
        promote: Boolean,
        limit: Int,
    ): List<RememberedRoute> {
        val key = keyOf(route)
        val result = pool.toMutableList()
        val existingIndex = result.indexOfFirst { keyOf(it) == key }
        if (promote) {
            if (existingIndex >= 0) result.removeAt(existingIndex)
            result.add(0, route)
        } else if (existingIndex >= 0) {
            result[existingIndex] = route
        } else {
            result.add(route)
        }
        return result.take(limit.coerceAtLeast(1))
    }

    fun remove(pool: List<RememberedRoute>, route: RememberedRoute): List<RememberedRoute> {
        val key = keyOf(route)
        return pool.filterNot { keyOf(it) == key }
    }

    fun removeEndpoint(pool: List<RememberedRoute>, endpoint: String): List<RememberedRoute> =
        pool.filterNot { it.endpoint == endpoint }

    /**
     * Routes that can be tried right now: fresh enough, not explicitly excluded and matching the
     * requested mask mode (AUTO accepts every mask). Stored order is preserved.
     */
    fun usableFor(
        pool: List<RememberedRoute>,
        maskMode: MaskMode,
        excludeEndpoints: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long,
        verifiedOnly: Boolean = false,
    ): List<RememberedRoute> = pool.filter { route ->
        route.endpoint !in excludeEndpoints &&
            nowMs - route.savedAt < maxAgeMs &&
            (!verifiedOnly || route.verified) &&
            (maskMode == MaskMode.AUTO || route.maskId == maskMode.id)
    }

    /**
     * Engine-aware usability: Steer accepts every concrete route in the pool, other engines only
     * routes whose mask is part of their ladder. Order is preserved.
     */
    fun usableFor(
        pool: List<RememberedRoute>,
        engine: WarpEngine,
        excludeEndpoints: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long,
        verifiedOnly: Boolean = false,
    ): List<RememberedRoute> = pool.filter { route ->
        route.endpoint !in excludeEndpoints &&
            nowMs - route.savedAt < maxAgeMs &&
            (!verifiedOnly || route.verified) &&
            engine.acceptsMaskId(route.maskId)
    }

    /**
     * Steer-style pool maintenance: drops malformed endpoints, expired routes, stale unverified
     * handshake-only entries, masks outside [engine] and duplicates (same endpoint + mask).
     * Stored order is preserved and the list is capped at [limit].
     */
    fun repair(
        pool: List<RememberedRoute>,
        engine: WarpEngine,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long,
        limit: Int,
        unverifiedMaxAgeMs: Long = UNVERIFIED_MAX_AGE_MS,
        verifiedOnly: Boolean = false,
    ): List<RememberedRoute> {
        val seen = HashSet<String>()
        val result = ArrayList<RememberedRoute>(minOf(pool.size, limit.coerceAtLeast(1)))
        val cap = limit.coerceAtLeast(1)
        for (route in pool) {
            if (result.size >= cap) break
            if (!isValidEndpoint(route.endpoint)) continue
            val age = nowMs - route.savedAt
            if (age >= maxAgeMs) continue
            if (verifiedOnly && !route.verified) continue
            if (!route.verified && age >= unverifiedMaxAgeMs) continue
            if (!engine.acceptsMaskId(route.maskId)) continue
            if (!seen.add(keyOf(route))) continue
            result += route
        }
        return result
    }

    /** Accepts host:port and [ipv6]:port with a valid 1..65535 port. */
    fun isValidEndpoint(endpoint: String): Boolean {
        val separator = endpoint.lastIndexOf(':')
        if (separator <= 0 || separator == endpoint.lastIndex) return false
        val host = endpoint.substring(0, separator).removePrefix("[").removeSuffix("]")
        if (host.isBlank() || host.any { it.isWhitespace() }) return false
        val port = endpoint.substring(separator + 1).toIntOrNull() ?: return false
        return port in 1..65535
    }

    /**
     * Builds the persisted pool: primary first, then backups, then any untouched old pool entries.
     * Duplicates (same endpoint and mask) are dropped and the list is capped at [limit].
     */
    fun compose(
        primary: RememberedRoute,
        backups: List<RememberedRoute> = emptyList(),
        keepExisting: List<RememberedRoute> = emptyList(),
        limit: Int,
    ): List<RememberedRoute> {
        val result = LinkedHashMap<String, RememberedRoute>()
        result[keyOf(primary)] = primary
        backups.forEach { result.putIfAbsent(keyOf(it), it) }
        keepExisting.forEach { result.putIfAbsent(keyOf(it), it) }
        return result.values.take(limit.coerceAtLeast(1))
    }

    /** Puts the currently active route first and keeps the rest as backups. */
    fun promote(pool: List<RememberedRoute>, endpoint: String, maskId: String, limit: Int): List<RememberedRoute> {
        val index = pool.indexOfFirst { it.endpoint == endpoint && it.maskId == maskId }
        if (index <= 0) return pool.take(limit.coerceAtLeast(1))
        val result = pool.toMutableList()
        val route = result.removeAt(index)
        result.add(0, route)
        return result.take(limit.coerceAtLeast(1))
    }
}
