package com.kolyu4iy.vpn.core

import android.content.Context
import androidx.core.content.edit
import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.Cps
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.awg.WarpConfig
import com.kolyu4iy.vpn.core.awg.hexToBytes
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.core.warp.WarpAccount
import org.json.JSONArray
import org.json.JSONObject

/** A WARP route that passed the traffic check recently, remembered for instant reconnects and backups. */
data class RememberedRoute(
    val endpoint: String,
    val maskId: String,
    val jc: Int,
    val jmin: Int,
    val jmax: Int,
    val i1Hex: String?,
    val sni: String?,
    val pingMs: Long,
    val mtu: Int = WarpConfig.DEFAULT_MTU,
    val savedAt: Long = System.currentTimeMillis(),
    /** AmneziaWG 2.0 CPS chains I1..I5; empty for the older presets that store [i1Hex]. */
    val cps: List<String> = emptyList(),
    /** Where the last verified check saw traffic leaving Cloudflare. */
    val exitCountry: String? = null,
    val exitColo: String? = null,
    val exitIp: String? = null,
    /**
     * True when the route carried real WARP traffic. Backups discovered by handshake probes are
     * stored with false and get promoted once a real connection through them is verified.
     */
    val verified: Boolean = true,
) {
    fun toParams(): AwgParams {
        val mode = MaskMode.fromId(maskId)
        if (mode == MaskMode.PLAIN) {
            return AwgParams(mode, jc = 0, jmin = 0, jmax = 0, i1 = null)
        }
        val legacyI1 = i1Hex?.let { runCatching { it.hexToBytes() }.getOrNull() }
        return AwgParams(
            mode = mode,
            jc = jc,
            jmin = jmin,
            jmax = jmax,
            i1 = legacyI1 ?: cps.firstOrNull()?.let { Cps.evaluate(it) },
            cps = cps,
        )
    }

    /** True when the last check showed a Russian WARP egress (likely to keep local blocks). */
    val isRuExit: Boolean get() = RoutePool.isRuExit(exitCountry, exitColo)

    fun toJson(): String = JSONObject()
        .put("endpoint", endpoint)
        .put("maskId", maskId)
        .put("jc", jc)
        .put("jmin", jmin)
        .put("jmax", jmax)
        .put("i1Hex", i1Hex ?: JSONObject.NULL)
        .put("sni", sni ?: JSONObject.NULL)
        .put("pingMs", pingMs)
        .put("mtu", mtu)
        .put("savedAt", savedAt)
        .put("cps", JSONArray(cps))
        .put("exitCountry", exitCountry ?: JSONObject.NULL)
        .put("exitColo", exitColo ?: JSONObject.NULL)
        .put("exitIp", exitIp ?: JSONObject.NULL)
        .put("verified", verified)
        .toString()

    companion object {
        fun fromJson(raw: String?): RememberedRoute? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(raw)
                val cps = o.optJSONArray("cps")?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        array.optString(index).takeIf { it.isNotBlank() }
                    }
                }.orEmpty()
                RememberedRoute(
                    endpoint = o.getString("endpoint"),
                    maskId = o.optString("maskId", "quic"),
                    jc = o.optInt("jc"),
                    jmin = o.optInt("jmin"),
                    jmax = o.optInt("jmax"),
                    i1Hex = o.optNullableString("i1Hex"),
                    sni = o.optNullableString("sni"),
                    pingMs = o.optLong("pingMs"),
                    mtu = o.optInt("mtu", WarpConfig.DEFAULT_MTU).takeIf { it in 576..1500 } ?: WarpConfig.DEFAULT_MTU,
                    savedAt = o.optLong("savedAt"),
                    cps = cps,
                    exitCountry = o.optNullableString("exitCountry"),
                    exitColo = o.optNullableString("exitColo"),
                    exitIp = o.optNullableString("exitIp"),
                    verified = if (o.has("verified")) o.optBoolean("verified", true) else true,
                )
            }.getOrNull()
        }

        private fun JSONObject.optNullableString(key: String): String? =
            if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    }
}

enum class DnsPreset(val id: String, val title: String, val servers: List<String>) {
    CLOUDFLARE("cloudflare", "Cloudflare", listOf("1.1.1.1", "1.0.0.1")),
    GOOGLE("google", "Google", listOf("8.8.8.8", "8.8.4.4")),
    QUAD9("quad9", "Quad9", listOf("9.9.9.9", "149.112.112.112")),
    ADGUARD("adguard", "AdGuard", listOf("94.140.14.14", "94.140.15.15")),
    OPENDNS("opendns", "OpenDNS", listOf("208.67.222.222", "208.67.220.220"));

    companion object {
        fun fromId(id: String?): DnsPreset = entries.firstOrNull { it.id == id } ?: CLOUDFLARE
    }
}

/** How eagerly the monitor reacts to suspicious counters. Maps onto [StallDetector] thresholds. */
enum class FailoverSensitivity(
    val id: String,
    val title: String,
    val windowMs: Long,
    val minTxBytes: Long,
    val maxHandshakeAgeSec: Long,
) {
    FAST("fast", "Быстро", 12_000L, 2_048L, 120L),
    BALANCED("balanced", "Баланс", 20_000L, 4_096L, 200L),
    PATIENT("patient", "Терпеливо", 30_000L, 8_192L, 300L);

    companion object {
        fun fromId(id: String?): FailoverSensitivity = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

/** User-tunable connection and update settings, persisted in [AppPreferences]. */
data class AppSettings(
    /** 0 = automatic MTU ladder, otherwise a fixed MTU in bytes. */
    val mtu: Int = MTU_AUTO,
    val ipv6: Boolean = true,
    val dns: DnsPreset = DnsPreset.CLOUDFLARE,
    val avoidRuExit: Boolean = true,
    val autoFailover: Boolean = true,
    val failoverSensitivity: FailoverSensitivity = FailoverSensitivity.BALANCED,
    /** Total number of verified routes kept in the pool: the active one plus backups. */
    val poolSize: Int = DEFAULT_POOL_SIZE,
    val autoCheckUpdates: Boolean = true,
    val updateRepo: String = "",
    /** Whole-device tunnel or only selected service apps. */
    val routingMode: AppRoutingMode = AppRoutingMode.ALL,
    /** Service preset ids selected for [AppRoutingMode.SELECTED]. */
    val selectedServices: Set<String> = ServiceCatalog.DEFAULT_SERVICE_IDS,
    /** Periodically verify that WARP still carries traffic and fail over if it does not. */
    val autoTunnelCheck: Boolean = true,
    /**
     * Strict server policy: only routes that really carried WARP traffic are kept in the pool
     * and used; handshake-only routes are discarded instead of being kept as amber fallbacks.
     */
    val verifiedOnlyRoutes: Boolean = true,
    /** WARP engine: screening strategy and its mask fallback ladder. */
    val warpEngine: WarpEngine = WarpEngine.STEER,
) {
    /** Fixed MTU in bytes, or null when the automatic ladder is selected. */
    val fixedMtu: Int? get() = mtu.takeIf { it > 0 }

    /** Legacy mask view of the selected engine (kept for diagnostics/backward compatibility). */
    val warpMaskMode: MaskMode get() = warpEngine.primaryMask

    companion object {
        const val MTU_AUTO = 0
        const val DEFAULT_POOL_SIZE = 3
        const val MIN_POOL_SIZE = 2
        const val MAX_POOL_SIZE = 5
        val MTU_OPTIONS = listOf(MTU_AUTO, 1280, 1200, 1160, 1100)
    }
}

/** Small key-value settings: WARP account, WARP+ license, route pool and user preferences. */
class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings_v1", Context.MODE_PRIVATE)

    val settings: AppSettings
        get() = AppSettings(
            mtu = prefs.getInt(KEY_MTU, AppSettings.MTU_AUTO)
                .takeIf { it in AppSettings.MTU_OPTIONS } ?: AppSettings.MTU_AUTO,
            ipv6 = prefs.getBoolean(KEY_IPV6, true),
            dns = DnsPreset.fromId(prefs.getString(KEY_DNS, null)),
            avoidRuExit = prefs.getBoolean(KEY_AVOID_RU_EXIT, true),
            autoFailover = prefs.getBoolean(KEY_AUTO_FAILOVER, true),
            failoverSensitivity = FailoverSensitivity.fromId(prefs.getString(KEY_FAILOVER_SENS, null)),
            poolSize = prefs.getInt(KEY_POOL_SIZE, AppSettings.DEFAULT_POOL_SIZE)
                .coerceIn(AppSettings.MIN_POOL_SIZE, AppSettings.MAX_POOL_SIZE),
            autoCheckUpdates = prefs.getBoolean(KEY_AUTO_UPDATE_CHECK, true),
            updateRepo = prefs.getString(KEY_UPDATE_REPO, "").orEmpty(),
            routingMode = AppRoutingMode.fromId(prefs.getString(KEY_ROUTING_MODE, null)),
            selectedServices = selectedServices,
            autoTunnelCheck = prefs.getBoolean(KEY_AUTO_TUNNEL_CHECK, true),
            verifiedOnlyRoutes = prefs.getBoolean(KEY_VERIFIED_ONLY, true),
            warpEngine = readWarpEngine(),
        )

    private fun readWarpEngine(): WarpEngine {
        val stored = prefs.getString(KEY_WARP_ENGINE, null)
        if (!stored.isNullOrBlank()) return WarpEngine.fromId(stored)
        // One-time migration from builds that only stored the mask mode.
        val legacy = MaskMode.fromId(prefs.getString(KEY_WARP_MASK_MODE, null))
        return WarpEngine.fromLegacyMask(legacy)
    }

    var mtu: Int
        get() = settings.mtu
        set(value) {
            val safe = value.takeIf { it in AppSettings.MTU_OPTIONS } ?: AppSettings.MTU_AUTO
            prefs.edit { putInt(KEY_MTU, safe) }
        }

    var ipv6Enabled: Boolean
        get() = settings.ipv6
        set(value) { prefs.edit { putBoolean(KEY_IPV6, value) } }

    var dnsPreset: DnsPreset
        get() = settings.dns
        set(value) { prefs.edit { putString(KEY_DNS, value.id) } }

    var avoidRuExit: Boolean
        get() = settings.avoidRuExit
        set(value) { prefs.edit { putBoolean(KEY_AVOID_RU_EXIT, value) } }

    var autoFailover: Boolean
        get() = settings.autoFailover
        set(value) { prefs.edit { putBoolean(KEY_AUTO_FAILOVER, value) } }

    var failoverSensitivity: FailoverSensitivity
        get() = settings.failoverSensitivity
        set(value) { prefs.edit { putString(KEY_FAILOVER_SENS, value.id) } }

    var poolSize: Int
        get() = settings.poolSize
        set(value) {
            val safe = value.coerceIn(AppSettings.MIN_POOL_SIZE, AppSettings.MAX_POOL_SIZE)
            prefs.edit { putInt(KEY_POOL_SIZE, safe) }
        }

    var autoCheckUpdates: Boolean
        get() = settings.autoCheckUpdates
        set(value) { prefs.edit { putBoolean(KEY_AUTO_UPDATE_CHECK, value) } }

    var updateRepo: String
        get() = settings.updateRepo
        set(value) { prefs.edit { putString(KEY_UPDATE_REPO, value.trim()) } }

    var lastUpdateCheckAt: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK_AT, 0L)
        set(value) { prefs.edit { putLong(KEY_LAST_UPDATE_CHECK_AT, value) } }

    var updateRateLimitedUntil: Long
        get() = prefs.getLong(KEY_UPDATE_RATE_LIMITED_UNTIL, 0L)
        set(value) { prefs.edit { putLong(KEY_UPDATE_RATE_LIMITED_UNTIL, value) } }

    var routingMode: AppRoutingMode
        get() = settings.routingMode
        set(value) { prefs.edit { putString(KEY_ROUTING_MODE, value.id) } }

    var selectedServices: Set<String>
        get() {
            val raw = prefs.getString(KEY_SELECTED_SERVICES, null) ?: return ServiceCatalog.DEFAULT_SERVICE_IDS
            return ServiceCatalog.normalizeIds(raw.split(',').filter { it.isNotBlank() })
        }
        set(value) {
            prefs.edit {
                putString(KEY_SELECTED_SERVICES, ServiceCatalog.normalizeIds(value).joinToString(","))
            }
        }

    var autoTunnelCheck: Boolean
        get() = settings.autoTunnelCheck
        set(value) { prefs.edit { putBoolean(KEY_AUTO_TUNNEL_CHECK, value) } }

    var verifiedOnlyRoutes: Boolean
        get() = settings.verifiedOnlyRoutes
        set(value) { prefs.edit { putBoolean(KEY_VERIFIED_ONLY, value) } }

    /** WARP engine selection, persisted together with the legacy mask key for downgrade safety. */
    var warpEngine: WarpEngine
        get() = settings.warpEngine
        set(value) {
            prefs.edit {
                putString(KEY_WARP_ENGINE, value.id)
                putString(KEY_WARP_MASK_MODE, value.legacyMaskId)
            }
        }

    /** Legacy mask setting: reading maps stored engine to its main mask, writing maps back to engine. */
    var warpMaskMode: MaskMode
        get() = settings.warpMaskMode
        set(value) { warpEngine = WarpEngine.fromLegacyMask(value) }

    var warpAccount: WarpAccount?
        get() = prefs.getString(KEY_ACCOUNT, null)?.let { runCatching { WarpAccount.fromJson(it) }.getOrNull() }
        set(value) {
            prefs.edit {
                if (value == null) remove(KEY_ACCOUNT) else putString(KEY_ACCOUNT, value.toJson())
            }
        }

    var warpPlusKey: String?
        get() = prefs.getString(KEY_WARP_PLUS, null)
        set(value) {
            prefs.edit {
                if (value.isNullOrBlank()) remove(KEY_WARP_PLUS) else putString(KEY_WARP_PLUS, value.trim())
            }
        }

    var warpAccountType: String
        get() = prefs.getString(KEY_ACCOUNT_TYPE, "free") ?: "free"
        set(value) {
            prefs.edit { putString(KEY_ACCOUNT_TYPE, value) }
        }

    /** Verified WARP routes, primary first. Falls back to the legacy single remembered route. */
    var routePool: List<RememberedRoute>
        get() {
            val raw = prefs.getString(KEY_ROUTE_POOL, null)
            if (raw != null) {
                return runCatching {
                    val array = JSONArray(raw)
                    (0 until array.length()).mapNotNull { index ->
                        RememberedRoute.fromJson(array.optString(index))
                    }
                }.getOrDefault(emptyList())
            }
            return listOfNotNull(RememberedRoute.fromJson(prefs.getString(KEY_LAST_ROUTE, null)))
        }
        set(value) {
            prefs.edit {
                if (value.isEmpty()) {
                    remove(KEY_ROUTE_POOL)
                    remove(KEY_LAST_ROUTE)
                } else {
                    val array = JSONArray()
                    value.forEach { array.put(it.toJson()) }
                    putString(KEY_ROUTE_POOL, array.toString())
                    // Keep the legacy key in sync for downgrade safety.
                    putString(KEY_LAST_ROUTE, value.first().toJson())
                }
            }
        }

    /** Backwards-compatible view of the primary route. Setting it replaces the whole pool. */
    var rememberedRoute: RememberedRoute?
        get() = routePool.firstOrNull()
        set(value) { routePool = listOfNotNull(value) }

    /** Index of the next pre-generated starter account to use when Cloudflare registration is blocked. */
    var starterAccountIndex: Int
        get() = prefs.getInt(KEY_STARTER_INDEX, 0)
        set(value) { prefs.edit { putInt(KEY_STARTER_INDEX, value.coerceAtLeast(0)) } }

    /** While this timestamp is in the future, registration is skipped and a starter account is used directly. */
    var starterOnlyUntil: Long
        get() = prefs.getLong(KEY_STARTER_UNTIL, 0L)
        set(value) { prefs.edit { putLong(KEY_STARTER_UNTIL, value) } }

    fun clearRoutePool() {
        prefs.edit {
            remove(KEY_ROUTE_POOL)
            remove(KEY_LAST_ROUTE)
        }
    }

    fun clearWarpAccount(keepLicense: Boolean = false) {
        prefs.edit {
            remove(KEY_ACCOUNT)
            remove(KEY_ACCOUNT_TYPE)
            remove(KEY_LAST_ROUTE)
            remove(KEY_ROUTE_POOL)
            remove(KEY_STARTER_UNTIL)
            if (!keepLicense) remove(KEY_WARP_PLUS)
        }
    }

    companion object {
        private const val KEY_ACCOUNT = "warp_account"
        private const val KEY_WARP_PLUS = "warp_plus_key"
        private const val KEY_ACCOUNT_TYPE = "warp_account_type"
        private const val KEY_LAST_ROUTE = "last_route"
        private const val KEY_ROUTE_POOL = "route_pool"
        private const val KEY_STARTER_INDEX = "starter_account_index"
        private const val KEY_STARTER_UNTIL = "starter_only_until"
        private const val KEY_MTU = "setting_mtu"
        private const val KEY_IPV6 = "setting_ipv6"
        private const val KEY_DNS = "setting_dns"
        private const val KEY_AVOID_RU_EXIT = "setting_avoid_ru_exit"
        private const val KEY_AUTO_FAILOVER = "setting_auto_failover"
        private const val KEY_FAILOVER_SENS = "setting_failover_sensitivity"
        private const val KEY_POOL_SIZE = "setting_pool_size"
        private const val KEY_AUTO_UPDATE_CHECK = "setting_auto_update_check"
        private const val KEY_UPDATE_REPO = "setting_update_repo"
        private const val KEY_LAST_UPDATE_CHECK_AT = "update_last_check_at"
        private const val KEY_UPDATE_RATE_LIMITED_UNTIL = "update_rate_limited_until"
        private const val KEY_ROUTING_MODE = "setting_routing_mode"
        private const val KEY_SELECTED_SERVICES = "setting_selected_services"
        private const val KEY_AUTO_TUNNEL_CHECK = "setting_auto_tunnel_check"
        private const val KEY_VERIFIED_ONLY = "setting_verified_only_routes"
        private const val KEY_WARP_MASK_MODE = "setting_warp_mask_mode"
        private const val KEY_WARP_ENGINE = "setting_warp_engine"
    }
}
