/*
 * Cloudflare WARP client API helper.
 * Adapted from ByeByeRKN (Copyright alexus282, Apache-2.0), see THIRD_PARTY_NOTICES.md.
 */
package com.kolyu4iy.vpn.core.warp

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.amnezia.awg.crypto.KeyPair
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

data class WarpAccount(
    val id: String,
    val token: String,
    val privateKey: String,
    val peerPublicKey: String,
    val addressV4: String,
    val addressV6: String,
    /** True when this device was registered ahead of time and saved as a fallback in [StarterAccounts]. */
    val starter: Boolean = false,
) {
    fun toJson(): String = JSONObject()
        .put("id", id).put("token", token)
        .put("privateKey", privateKey).put("peerPublicKey", peerPublicKey)
        .put("addressV4", addressV4).put("addressV6", addressV6)
        .put("starter", starter)
        .toString()

    companion object {
        fun fromJson(json: String): WarpAccount = JSONObject(json).run {
            WarpAccount(
                getString("id"), getString("token"), getString("privateKey"),
                getString("peerPublicKey"), getString("addressV4"), getString("addressV6"),
                starter = optBoolean("starter", false),
            )
        }
    }
}

data class WarpPlusResult(val accountType: String, val warpPlus: Boolean)

/** [httpCode] is set when the server answered, i.e. the network path itself worked. */
class WarpApiException(
    message: String,
    cause: Throwable? = null,
    val httpCode: Int? = null,
    val apiMessage: String? = null,
) : IOException(message, cause)

/**
 * Registers a free device with Cloudflare's WARP client API, the same calls the official client
 * makes. The private key is generated locally and never leaves the device.
 *
 * Russian ISPs may drop the TLS handshake to api.cloudflareclient.com by SNI, while
 * zero-trust-client.cloudflareclient.com serves the same API. Each host is tried directly first,
 * then with a split ClientHello as a last resort.
 */
class WarpApi(private val hosts: List<String> = DEFAULT_HOSTS) {
    private val direct = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .build()
    private val split = direct.newBuilder()
        .socketFactory(SplitHelloSocketFactory())
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * Registers a new device. With [budgetMs] > 0 the whole registration gives up after that
     * many milliseconds so a blocked mobile network falls back to a saved account quickly.
     */
    fun register(onRetry: () -> Unit = {}, budgetMs: Long = 0L): WarpAccount =
        viaAnyRoute(onRetry, budgetMs) { client, host ->
            register(client, "https://$host/$API_VERSION/")
        }

    fun applyLicense(account: WarpAccount, license: String): WarpPlusResult =
        viaAnyRoute({}, budgetMs = 0L) { client, host ->
            val body = JSONObject().put("license", license)
            val reply = call(client, "https://$host/$API_VERSION/", "PUT", "reg/${account.id}/account", body, account.token)
                .unwrapped()
            WarpPlusResult(reply.optString("account_type"), reply.optBoolean("warp_plus"))
        }

    private fun <T> viaAnyRoute(
        onRetry: () -> Unit = {},
        budgetMs: Long = 0L,
        block: (OkHttpClient, String) -> T,
    ): T {
        // Both hosts are tried directly first, then both with the split ClientHello, so one dead
        // host does not eat the whole registration budget and an SNI-only block gets a fallback.
        val attempts = hosts.map { it to direct } + hosts.map { it to split }
        val deadlineNanos = if (budgetMs > 0L) System.nanoTime() + budgetMs * 1_000_000L else Long.MAX_VALUE
        var lastError: WarpApiException? = null
        for ((index, attempt) in attempts.withIndex()) {
            val remainingMs = if (deadlineNanos == Long.MAX_VALUE) Long.MAX_VALUE
            else (deadlineNanos - System.nanoTime()) / 1_000_000L
            if (budgetMs > 0L && remainingMs < MIN_ATTEMPT_MS) break
            if (index > 0) onRetry()
            val (host, baseClient) = attempt
            val client = if (budgetMs > 0L) {
                val callMs = remainingMs.coerceAtMost(ATTEMPT_CALL_TIMEOUT_MS)
                baseClient.newBuilder()
                    .connectTimeout(callMs.coerceAtMost(ATTEMPT_CONNECT_TIMEOUT_MS), TimeUnit.MILLISECONDS)
                    .readTimeout(callMs, TimeUnit.MILLISECONDS)
                    .callTimeout(callMs, TimeUnit.MILLISECONDS)
                    .build()
            } else {
                baseClient
            }
            try {
                return block(client, host)
            } catch (e: WarpApiException) {
                // The server answered with an error: another route will not change that.
                if (e.httpCode != null) throw e
                lastError = e
            } catch (e: Exception) {
                lastError = WarpApiException(e.message ?: e.javaClass.simpleName, e)
            }
        }
        throw lastError ?: WarpApiException("No API hosts configured")
    }

    private fun register(client: OkHttpClient, baseUrl: String): WarpAccount {
        val keyPair = KeyPair()
        val registration = call(
            client, baseUrl, "POST", "reg",
            JSONObject()
                .put("install_id", "")
                .put("tos", Instant.now().toString())
                .put("key", keyPair.publicKey.toBase64())
                .put("fcm_token", "")
                .put("type", "ios")
                .put("locale", "en_US"),
        ).unwrapped()
        val id = registration.optString("id")
        val token = registration.optString("token")
        if (id.isBlank() || token.isBlank()) throw WarpApiException("WARP API returned no device id")

        val updated = call(
            client, baseUrl, "PATCH", "reg/$id",
            JSONObject().put("warp_enabled", true), token,
        ).unwrapped()
        val config = updated.optJSONObject("config") ?: throw WarpApiException("WARP API returned no config")
        val peer = config.getJSONArray("peers").getJSONObject(0)
        val addresses = config.getJSONObject("interface").getJSONObject("addresses")
        return WarpAccount(
            id = id,
            token = token,
            privateKey = keyPair.privateKey.toBase64(),
            peerPublicKey = peer.getString("public_key"),
            addressV4 = addresses.getString("v4"),
            addressV6 = addresses.getString("v6"),
        )
    }

    /** The current API answers with the object itself; the old one wraps it in "result". */
    private fun JSONObject.unwrapped(): JSONObject = optJSONObject("result") ?: this

    private fun call(
        client: OkHttpClient,
        baseUrl: String,
        method: String,
        path: String,
        body: JSONObject,
        token: String? = null,
    ): JSONObject {
        val request = Request.Builder()
            .url(baseUrl + path)
            .header("User-Agent", "CloudflareWarp/1.0")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .method(method, body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiMessage = runCatching {
                        val errors = JSONObject(text).optJSONArray("errors") ?: return@runCatching null
                        val first = errors.opt(0)
                        when (first) {
                            is JSONObject -> first.optString("message").takeIf { it.isNotBlank() }
                            is String -> first
                            else -> null
                        }
                    }.getOrNull()
                    throw WarpApiException(
                        "HTTP ${response.code}: ${apiMessage ?: text.take(200)}",
                        httpCode = response.code,
                        apiMessage = apiMessage,
                    )
                }
                return JSONObject(text)
            }
        } catch (e: WarpApiException) {
            throw e
        } catch (e: Exception) {
            throw WarpApiException(e.message ?: e.javaClass.simpleName, e)
        }
    }

    companion object {
        private const val API_VERSION = "v0i1909051800"
        private const val MIN_ATTEMPT_MS = 700L
        private const val ATTEMPT_CALL_TIMEOUT_MS = 6_000L
        private const val ATTEMPT_CONNECT_TIMEOUT_MS = 4_000L
        private val LICENSE = Regex("""^[A-Za-z0-9]{8}-[A-Za-z0-9]{8}-[A-Za-z0-9]{8}$""")
        val DEFAULT_HOSTS = listOf("zero-trust-client.cloudflareclient.com", "api.cloudflareclient.com")

        /** WARP+ keys look like xxxxxxxx-xxxxxxxx-xxxxxxxx. */
        fun isLicense(key: String): Boolean = LICENSE.matches(key.trim())
    }
}
