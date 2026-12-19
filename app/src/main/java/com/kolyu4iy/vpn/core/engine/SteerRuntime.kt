package com.kolyu4iy.vpn.core.engine

import android.net.Network
import com.kolyu4iy.vpn.core.ExitInfo
import com.kolyu4iy.vpn.core.probe.EndpointScanner
import com.kolyu4iy.vpn.core.probe.WarpEndpoints
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Independent Steer-like WARP engine runtime for Android.
 *
 * This is NOT the native OpenWrt Steer C core and does not embed Steer source code.
 * It reimplements the practical strategy that makes Steer reliable on bad networks:
 * prioritize stable Cloudflare ports/families, verify real tunnel traffic, score routes by
 * health (trace success + HTTPS reachability + latency/loss), and prefer routes that keep
 * working over routes that only complete a handshake.
 */
object SteerRuntime {

    /** Primary WARP UDP ports used by Steer first (wg/warp common ports). */
    val PRIMARY_PORTS: List<Int> = listOf(2408, 500, 1701, 4500)

    /** Secondary ports tried after primary ports. */
    val FALLBACK_PORTS: List<Int> = listOf(894, 908, 928, 934, 939, 942, 955, 968, 987)

    data class HealthSample(
        val ok: Boolean,
        val ms: Long,
        val exit: ExitInfo? = null,
        val note: String? = null,
    )

    data class HealthReport(
        val passed: Boolean,
        val score: Int,
        val traceOk: Int,
        val httpOk: Int,
        val avgMs: Long,
        val exit: ExitInfo?,
        val summary: String,
    )

    fun portRank(endpoint: String): Int {
        val port = endpoint.substringAfterLast(':').toIntOrNull() ?: return 99
        val primary = PRIMARY_PORTS.indexOf(port)
        if (primary >= 0) return primary
        val fallback = FALLBACK_PORTS.indexOf(port)
        if (fallback >= 0) return 10 + fallback
        return 50
    }

    fun familyRank(endpoint: String, preferCoreEdges: Boolean): Int {
        val core = if (preferCoreEdges && WarpEndpoints.isCoreEdge(endpoint)) 0 else 1
        val ipv6Penalty = if (endpoint.startsWith("[")) 1 else 0
        return core * 2 + ipv6Penalty
    }

    /** Steer-like ordering: family quality, Steer port class, then RTT. Failed families go last. */
    fun rankHits(
        hits: List<EndpointScanner.Hit>,
        failedFamilies: Set<String> = emptySet(),
        excludeEndpoint: String? = null,
        preferCoreEdges: Boolean = true,
    ): List<EndpointScanner.Hit> = hits
        .filter { it.endpoint != excludeEndpoint }
        .sortedWith(
            compareBy<EndpointScanner.Hit> { failedFamilies.contains(WarpEndpoints.familyOf(it.endpoint)) }
                .thenBy { familyRank(it.endpoint, preferCoreEdges) }
                .thenBy { portRank(it.endpoint) }
                .thenBy { it.rttMs }
        )

    /**
     * Real tunnel health check through an already-bound VPN network client.
     * Requires actual Cloudflare trace (warp=on) and at least one independent HTTPS 204.
     */
    fun assess(client: OkHttpClient, attempts: Int = 3): HealthReport {
        val traces = ArrayList<HealthSample>(attempts)
        val https = ArrayList<HealthSample>(attempts)
        var exit: ExitInfo? = null
        repeat(attempts) { index ->
            val trace = traceOnce(client)
            traces += trace
            if (trace.exit?.warp == true) exit = trace.exit
            https += http204Once(client)
            if (index < attempts - 1) Thread.sleep(250)
        }
        val traceOk = traces.count { it.ok && it.exit?.warp == true }
        val httpOk = https.count { it.ok }
        val okLatencies = (traces.filter { it.ok } + https.filter { it.ok }).map { it.ms }
        val avgMs = if (okLatencies.isEmpty()) 9999L else okLatencies.average().roundToLong()
        val lossPenalty = (attempts - traceOk) * 18 + (attempts - httpOk) * 8
        val latencyPenalty = (avgMs / 150).toInt().coerceAtMost(20)
        val score = (100 - lossPenalty - latencyPenalty).coerceIn(0, 100)
        // Real protection requires trace warp=on. HTTPS 204 is a secondary liveness signal;
        // on some networks cp.cloudflare.com is blocked, so do not fail a good trace-only route.
        val passed = traceOk >= 2 && (httpOk >= 1 || traceOk == attempts) && score >= 40
        val summary = "trace /, https /, ms, score "
        return HealthReport(passed, score, traceOk, httpOk, avgMs, exit, summary)
    }

    fun traceOnce(client: OkHttpClient): HealthSample {
        val started = System.nanoTime()
        return try {
            val req = Request.Builder().url(TRACE_URL).header("User-Agent", UA).get().build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val info = ExitInfo.parse(body)
                val ok = resp.isSuccessful && info?.warp == true
                HealthSample(ok = ok, ms = elapsedMs(started), exit = info, note = if (ok) null else "warp!=on")
            }
        } catch (t: Throwable) {
            HealthSample(ok = false, ms = elapsedMs(started), note = t.javaClass.simpleName)
        }
    }

    fun http204Once(client: OkHttpClient): HealthSample {
        val started = System.nanoTime()
        return try {
            val req = Request.Builder().url(GENERATE_204_URL).header("User-Agent", UA).get().build()
            client.newCall(req).execute().use { resp ->
                // 204 is expected; some networks return 200 with empty body.
                val ok = resp.isSuccessful
                HealthSample(ok = ok, ms = elapsedMs(started), note = if (ok) null else "http ")
            }
        } catch (t: Throwable) {
            HealthSample(ok = false, ms = elapsedMs(started), note = t.javaClass.simpleName)
        }
    }

    fun newBoundClient(network: Network): OkHttpClient = OkHttpClient.Builder()
        .socketFactory(network.socketFactory)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private fun elapsedMs(started: Long): Long = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0)

    private const val TRACE_URL = "https://1.1.1.1/cdn-cgi/trace"
    private const val GENERATE_204_URL = "https://cp.cloudflare.com/generate_204"
    private const val UA = "Kolyu4iyVPN/SteerRuntime"
}

