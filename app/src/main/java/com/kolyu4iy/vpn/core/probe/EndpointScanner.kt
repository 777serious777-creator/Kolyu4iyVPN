/*
 * Cloudflare WARP endpoint catalog and parallel AmneziaWG handshake scanner.
 * Adapted from ByeByeRKN (Copyright alexus282, Apache-2.0), see THIRD_PARTY_NOTICES.md.
 */
package com.kolyu4iy.vpn.core.probe

import com.kolyu4iy.vpn.core.awg.AwgParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Cloudflare WARP UDP endpoints. The lists are tuned for networks where common WARP ports are
 * filtered: many alternative ports and several address ranges are tried, IPv4 and IPv6 alike.
 */
object WarpEndpoints {
    const val HOST = "engage.cloudflareclient.com"

    val ports = listOf(
        500, 854, 859, 864, 878, 880, 890, 891, 894, 903, 908, 928, 934, 939, 942, 943, 945, 946,
        955, 968, 987, 988, 1002, 1010, 1014, 1018, 1070, 1074, 1180, 1387, 1701, 1843, 2371, 2408,
        2506, 3138, 3476, 3581, 3854, 4177, 4198, 4233, 4500, 5279, 5956, 7103, 7152, 7156, 7281,
        7559, 8319, 8742, 8854, 8886,
    )

    /** Core Cloudflare WARP ranges that Steer prefers when ordering probe hits. */
    val corePrefixes = listOf(
        "162.159.192.", "162.159.193.", "162.159.195.",
        "188.114.96.", "188.114.97.", "188.114.98.", "188.114.99.",
    )

    /** Ports Steer weights more heavily because they are commonly open on mobile networks. */
    val steerPorts = listOf(2408, 500, 1701, 4500)

    val prefixes = corePrefixes + listOf(
        "8.6.112.", "8.34.70.", "8.34.146.", "8.35.211.", "8.39.125.", "8.39.204.",
        "8.39.214.", "8.47.69.",
    )

    val v6Prefixes = listOf(
        "2606:4700:d0::a29f:c0", "2606:4700:d1::a29f:c0",
        "2606:4700:d0::a29f:c3", "2606:4700:d1::a29f:c3",
    )

    val wellKnown = listOf(
        "162.159.192.1:2408", "162.159.192.1:500", "162.159.192.1:1701", "162.159.192.1:4500",
        "162.159.193.5:2408", "162.159.193.5:4500",
        "162.159.195.1:500", "162.159.195.1:2408",
        "188.114.96.1:2408", "188.114.97.1:4500", "188.114.98.1:2408",
        "8.39.214.1:2408",
        "[2606:4700:d0::a29f:c001]:2408", "[2606:4700:d0::a29f:c001]:4500",
        "[2606:4700:d1::a29f:c001]:2408",
    )

    /**
     * Steer's expanded edge catalog: every WARP /24 range and the important ports first, with
     * extra anycast edges from 162.159.193/195, 188.114.96-99 and 8.x.
     */
    val steerWellKnown = (
        wellKnown + listOf(
            "162.159.193.1:2408", "162.159.193.1:500", "162.159.193.1:1701", "162.159.193.1:4500",
            "162.159.192.1:854", "162.159.193.5:1701", "162.159.195.1:4500", "162.159.195.1:1701",
            "188.114.96.1:500", "188.114.96.1:1701", "188.114.97.1:2408", "188.114.97.1:500",
            "188.114.98.1:4500", "188.114.98.1:1701", "188.114.99.1:2408", "188.114.99.1:500",
            "8.34.70.1:2408", "8.34.70.1:500", "8.34.146.1:1701", "8.39.125.1:4500",
            "8.39.204.1:1701", "8.47.69.1:2408", "8.47.69.1:4500",
            "[2606:4700:d0::a29f:c003]:2408", "[2606:4700:d1::a29f:c001]:4500",
        )
    ).distinct()

    fun priorityFor(steer: Boolean): List<String> = if (steer) steerWellKnown else wellKnown

    /** True when [endpoint] belongs to one of Cloudflare's primary WARP anycast ranges. */
    fun isCoreEdge(endpoint: String): Boolean = runCatching {
        val host = hostOf(endpoint)
        corePrefixes.any { host.startsWith(it) }
    }.getOrDefault(false)

    val quicSni = listOf(
        "yandex.ru", "ya.ru", "vk.com", "ozon.ru", "mail.ru", "rutube.ru",
        "wildberries.ru", "avito.ru", "gosuslugi.ru", "dzen.ru",
        "digikala.com", "aparat.com", "divar.ir", "snapp.ir", "torob.com",
    )

    private const val FIRST_HOST = 1
    private const val LAST_HOST = 254

    /** Builds a varied batch: well-known endpoints first, then random hosts, ports and families. */
    fun sample(count: Int, random: Random = Random.Default, steer: Boolean = false): List<String> {
        val result = LinkedHashSet<String>(if (steer) steerWellKnown else wellKnown)
        val families = prefixes.shuffled(random)
        var next = 0
        var draws = 0
        while (result.size < count && draws++ < count * 20) {
            // Steer concentrates on the four popular WARP ports while still sampling alternatives.
            val port = if (steer && random.nextInt(4) != 0) {
                steerPorts.random(random)
            } else {
                ports.random(random)
            }
            result += if (v6Prefixes.isNotEmpty() && random.nextInt(if (steer) 7 else 5) == 0) {
                val suffix = "%02x".format(random.nextInt(FIRST_HOST, LAST_HOST + 1))
                "[${v6Prefixes.random(random)}$suffix]:$port"
            } else {
                "${families[next++ % families.size]}${random.nextInt(FIRST_HOST, LAST_HOST + 1)}:$port"
            }
        }
        return result.toList()
    }

    fun hostOf(endpoint: String): String {
        val separator = endpoint.lastIndexOf(':')
        require(separator > 0) { "endpoint must be host:port" }
        return endpoint.substring(0, separator).removePrefix("[").removeSuffix("]")
    }

    fun portOf(endpoint: String): Int = endpoint.substring(endpoint.lastIndexOf(':') + 1).toInt()

    /** Group key used to deprioritise address ranges that just failed the traffic check. */
    const val V6_FAMILY = "ipv6"

    /** Address family key: the /24 for IPv4, [V6_FAMILY] for IPv6. */
    fun familyOf(endpoint: String): String {
        val host = hostOf(endpoint)
        if (':' in host) return V6_FAMILY
        return host.substringBeforeLast('.', host) + "."
    }

    fun isLiteral(host: String): Boolean =
        ':' in host || (host.isNotEmpty() && host.all { it.isDigit() || it == '.' })

    fun resolve(endpoint: String): InetSocketAddress {
        val host = hostOf(endpoint)
        val port = portOf(endpoint)
        return try {
            InetSocketAddress(InetAddress.getByName(host), port)
        } catch (_: Exception) {
            InetSocketAddress.createUnresolved(host, port)
        }
    }

    /** Returns a copy of [endpoint] with its port replaced. */
    fun withPort(endpoint: String, port: Int): String {
        val host = hostOf(endpoint)
        return if (':' in host) "[$host]:$port" else "$host:$port"
    }
}

class EndpointScanner(
    private val probe: HandshakeProbe,
    private val resolve: (String) -> InetSocketAddress = WarpEndpoints::resolve,
) {
    class Hit(val endpoint: String, val params: AwgParams, val rttMs: Long)

    /**
     * Probes endpoint/obfuscation pairs in parallel and returns those that answered, fastest
     * first. Each probe sends exactly what AmneziaWG would send when connecting (I1, junk,
     * handshake initiation) and waits for the server's handshake response.
     *
     * [budgetMs] bounds the whole scan: probes run in waves of [PARALLELISM], no new wave starts
     * once the budget is spent, and every probe timeout is clamped to the time that is left.
     * Hits found before that are still returned.
     */
    suspend fun scan(
        routes: List<Pair<String, AwgParams>>,
        budgetMs: Long? = null,
        onProgress: (done: Int, total: Int, found: Int) -> Unit = { _, _, _ -> },
    ): List<Hit> = coroutineScope {
        if (routes.isEmpty()) return@coroutineScope emptyList()
        val hits = Collections.synchronizedList(mutableListOf<Hit>())
        val done = AtomicInteger(0)
        val total = routes.size
        val deadlineNanos = budgetMs?.let { System.nanoTime() + it.coerceAtLeast(0L) * 1_000_000L }
        var index = 0
        while (index < total) {
            val remainingMs = deadlineNanos?.let { (it - System.nanoTime()) / 1_000_000L }
            if (remainingMs != null && remainingMs <= 0L) break
            val probeTimeout = if (remainingMs != null) {
                remainingMs.coerceAtMost(TIMEOUT_MS.toLong()).coerceAtLeast(1L).toInt()
            } else {
                TIMEOUT_MS
            }
            val wave = routes.subList(index, minOf(index + PARALLELISM, total))
            index += wave.size
            wave.map { (endpoint, params) ->
                async(Dispatchers.IO) {
                    val rtt = runCatching {
                        probe.probe(resolve(endpoint), params, probeTimeout)
                    }.getOrNull()
                    if (rtt != null) hits.add(Hit(endpoint, params, rtt))
                    onProgress(done.incrementAndGet(), total, hits.size)
                }
            }.awaitAll()
        }
        hits.sortedBy { it.rttMs }
    }

    companion object {
        const val PARALLELISM = 32
        const val TIMEOUT_MS = 1800
    }
}
