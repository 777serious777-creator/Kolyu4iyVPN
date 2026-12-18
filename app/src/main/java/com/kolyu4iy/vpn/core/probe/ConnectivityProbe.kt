package com.kolyu4iy.vpn.core.probe

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.kolyu4iy.vpn.core.ExitInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Steer-style diagnostics: finds where traffic leaves Cloudflare through the VPN tunnel and
 * directly, and probes popular blocked services both ways. Every probe is a plain HTTPS request
 * with a short timeout; "reachable" means the server answered (including HTTP error pages),
 * while timeouts and connection resets count as unreachable.
 */
class ConnectivityProbe(context: Context) {
    private val connectivity: ConnectivityManager? =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    // No connection reuse: probes target different networks and hosts.
    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .build()

    /**
     * Runs exit checks and target probes. With [customOnly] the standard target list is skipped
     * and only [customTarget] (plus the exit checks) is tested. [onProgress] is called from
     * worker threads with a short human-readable stage text.
     */
    suspend fun run(
        customTarget: ProbeTarget?,
        customOnly: Boolean,
        onProgress: (String) -> Unit,
    ): CheckReport = coroutineScope {
        val (vpn, direct) = findNetworks()
        val tunnelClient = vpn?.let(::boundClient)
        val directClient = when {
            vpn == null -> baseClient // no tunnel: the default network is the direct path
            direct != null -> boundClient(direct)
            else -> null
        }
        onProgress(if (vpn != null) "Проверяем выход через туннель и напрямую…" else "VPN выключен · проверяем прямую доступность…")

        val exitDeferred = async(Dispatchers.IO) {
            ExitCheck(
                viaTunnel = tunnelClient?.let(::fetchExit),
                direct = directClient?.let(::fetchExit),
            )
        }

        val standard = if (customOnly) emptyList() else ProbeTargets.STANDARD
        val targets = if (customTarget != null) standard + customTarget else standard
        val done = AtomicInteger(0)
        val checks = targets.map { target ->
            async(Dispatchers.IO) {
                val via = tunnelClient?.let { probeUrl(it, target.url) }
                val dir = directClient?.let { probeUrl(it, target.url) }
                if (targets.size > 1) {
                    val n = done.incrementAndGet()
                    onProgress("Проверено $n из ${targets.size}…")
                }
                TargetCheck(target, via, dir)
            }
        }.awaitAll()
        val exit = exitDeferred.await()

        CheckReport(
            ranAt = System.currentTimeMillis(),
            vpnConnected = vpn != null,
            exit = exit,
            targets = checks.take(standard.size),
            custom = if (customTarget != null) checks.last() else null,
        )
    }

    /** VPN network (if any) and the best underlying non-VPN internet network. */
    private fun findNetworks(): Pair<Network?, Network?> {
        val cm = connectivity ?: return null to null
        val all = cm.allNetworks
        var vpn: Network? = null
        var direct: Network? = null
        var directScore = -1
        for (network in all) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                if (vpn == null) vpn = network
                continue
            }
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            var score = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) score += 4
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) score += 2
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) score += 2
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) score += 1
            if (score > directScore) {
                directScore = score
                direct = network
            }
        }
        return vpn to direct
    }

    private fun boundClient(network: Network): OkHttpClient =
        baseClient.newBuilder().socketFactory(network.socketFactory).build()

    private fun fetchExit(client: OkHttpClient): ExitInfo? = runCatching {
        val request = Request.Builder().url(TRACE_URL).build()
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful) ExitInfo.parse(response.body?.string().orEmpty()) else null
        }
    }.getOrNull()

    private fun probeUrl(client: OkHttpClient, url: String): EndpointProbe {
        val started = System.nanoTime()
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "*/*")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                EndpointProbe(
                    reachable = true,
                    ms = elapsedMs(started),
                    httpCode = response.code,
                )
            }
        } catch (e: SSLPeerUnverifiedException) {
            // The endpoint answered TLS but the certificate/name differs (e.g. probing a raw IP).
            EndpointProbe(reachable = true, ms = elapsedMs(started), note = "TLS без совпадения сертификата")
        } catch (e: SSLHandshakeException) {
            if (hasCertificateCause(e)) {
                EndpointProbe(reachable = true, ms = elapsedMs(started), note = "TLS-сертификат не совпал")
            } else {
                EndpointProbe(reachable = false, ms = elapsedMs(started), note = e.message)
            }
        } catch (e: Exception) {
            EndpointProbe(reachable = false, ms = elapsedMs(started), note = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun hasCertificateCause(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is CertificateException || current is SSLPeerUnverifiedException) return true
            current = current.cause
            depth++
        }
        return false
    }

    private fun elapsedMs(startedNanos: Long): Long =
        ((System.nanoTime() - startedNanos) / 1_000_000L).coerceAtLeast(0)

    private companion object {
        const val TRACE_URL = "https://1.1.1.1/cdn-cgi/trace"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        const val CONNECT_TIMEOUT_S = 4L
        const val READ_TIMEOUT_S = 5L
        const val CALL_TIMEOUT_S = 7L
    }
}
