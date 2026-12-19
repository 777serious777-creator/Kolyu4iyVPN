package com.kolyu4iy.vpn.core.warp

import com.kolyu4iy.vpn.core.Profile
import com.kolyu4iy.vpn.core.ProfileKind
import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.WarpConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fetches a ready WARP account/config from the public warp-generation-config web generator's
 * worker endpoints (third-party). Used as an alternative source when direct registration fails.
 */
class WarpExternalSource {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    data class ExternalAccount(
        val privateKey: String,
        val peerPublicKey: String,
        val clientIpv4: String,
        val clientIpv6: String,
    )

    fun fetchAccount(): ExternalAccount {
        var last: Throwable? = null
        for (url in ENDPOINTS) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Kolyu4iyVPN")
                    .header("Accept", "application/json")
                    .header("X-Client", "WARP")
                    .build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val json = JSONObject(body)
                    val priv = json.optString("privKey").trim()
                    val pub = json.optString("peer_pub").trim()
                    val v4 = json.optString("client_ipv4").trim()
                    val v6 = json.optString("client_ipv6").trim()
                    if (priv.isBlank() || pub.isBlank() || v4.isBlank()) {
                        throw IOException("bad config payload")
                    }
                    return ExternalAccount(priv, pub, v4, v6)
                }
            } catch (t: Throwable) {
                last = t
            }
        }
        throw last ?: IOException("No endpoints")
    }

    fun buildProfile(
        name: String,
        endpoint: String,
        account: ExternalAccount,
        params: AwgParams,
        mtu: Int = WarpConfig.DEFAULT_MTU,
        ipv6: Boolean = true,
        dns: List<String> = listOf("1.1.1.1", "1.0.0.1"),
    ): Profile {
        val fakeAccount = WarpAccount(
            id = "external",
            token = "",
            privateKey = account.privateKey,
            peerPublicKey = account.peerPublicKey,
            addressV4 = account.clientIpv4,
            addressV6 = account.clientIpv6.ifBlank { "2606:4700:110:8867:3f4a:907:2f98:56d5" },
            starter = true,
        )
        val config = WarpConfig.render(
            account = fakeAccount,
            endpoint = endpoint,
            params = params,
            dns = dns,
            mtu = mtu,
            ipv6 = ipv6,
        )
        return Profile(
            name = name,
            kind = ProfileKind.WARP,
            config = config,
            endpoint = endpoint,
            maskId = params.mode.id,
            obfuscationSummary = params.mode.summary,
            pingMs = null,
        )
    }

    companion object {
        val ENDPOINTS = listOf(
            "https://warp-workers.warp-api.cfd",
            "https://warp-sub.warp-api.cfd",
            "https://warp-vercel-chi.warp-api.cfd",
            "https://warp-vercel-murex.warp-api.cfd",
            "https://warp-netlify.warp-api.cfd",
        )
    }
}
