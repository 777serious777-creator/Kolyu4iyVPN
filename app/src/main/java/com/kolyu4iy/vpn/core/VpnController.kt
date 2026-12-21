package com.kolyu4iy.vpn.core

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.awg.WarpConfig
import com.kolyu4iy.vpn.core.engine.SteerRuntime
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.core.probe.CheckReport
import com.kolyu4iy.vpn.core.probe.ConnectivityProbe
import com.kolyu4iy.vpn.core.probe.EndpointScanner
import com.kolyu4iy.vpn.core.probe.HandshakeProbe
import com.kolyu4iy.vpn.core.probe.ProbeTarget
import com.kolyu4iy.vpn.core.probe.WarpEndpoints
import com.kolyu4iy.vpn.core.warp.StarterAccounts
import com.kolyu4iy.vpn.core.warp.WarpAccount
import com.kolyu4iy.vpn.core.warp.WarpApi
import com.kolyu4iy.vpn.core.warp.WarpApiException
import com.kolyu4iy.vpn.core.warp.WarpPlusResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.amnezia.awg.backend.BackendException
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.Key
import java.io.BufferedReader
import java.io.StringReader
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed interface VpnStatus {
    data object Disconnected : VpnStatus
    data object Disconnecting : VpnStatus
    data class Preparing(
        val stage: String,
        val profileId: String? = null,
        val profileName: String? = null,
    ) : VpnStatus
    data class Connected(
        val profileId: String,
        val profileName: String,
        val endpoint: String,
        val pingMs: Long?,
        val maskSummary: String,
        val since: Long,
        val isWarp: Boolean,
        /**
         * True for WARP only when real traffic was seen leaving through Cloudflare WARP, i.e. the
         * trace request bound to the VPN network came back with warp=on. A handshake that worked
         * without traffic leaves this false. Non-WARP profiles are verified by their handshake.
         */
        val verified: Boolean = false,
        val exit: ExitInfo? = null,
        /** What per-app routing was actually applied when the tunnel came up. */
        val routingSummary: String = "",
    ) : VpnStatus
    data class Failed(val message: String) : VpnStatus
}

data class Traffic(val rxBytes: Long = 0, val txBytes: Long = 0)

/**
 * Owns the single AmneziaWG tunnel: registers WARP, finds reachable edges, checks that traffic
 * really flows through WARP before declaring the connection protected, fails over to other
 * edges / MTU sizes / masks when it does not, and publishes live status and statistics.
 *
 * The verification and failover model follows ByeByeRKN (Apache-2.0), see THIRD_PARTY_NOTICES.md.
 */
class VpnController(
    context: Context,
    private val prefs: AppPreferences,
    private val store: ProfileStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val backend: GoBackend by lazy { GoBackend(appContext) }
    private val tunnelMutex = Mutex()
    private val warpApi = WarpApi()
    // No connection reuse: after a tunnel swap an old connection may point at another data centre.
    private val traceClient = OkHttpClient.Builder()
        .connectTimeout(TRACE_CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
        .callTimeout(TRACE_TIMEOUT_S, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .build()

    private val _status = MutableStateFlow<VpnStatus>(VpnStatus.Disconnected)
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    private val _traffic = MutableStateFlow(Traffic())
    val traffic: StateFlow<Traffic> = _traffic.asStateFlow()

    private val _awgVersion = MutableStateFlow("3.1")
    val awgVersion: StateFlow<String> = _awgVersion.asStateFlow()

    private val _warpPlus = MutableStateFlow(prefs.warpAccountType != "free")
    val warpPlus: StateFlow<Boolean> = _warpPlus.asStateFlow()

    private val _routePool = MutableStateFlow(
        freshPool(prefs.routePool).filter { !prefs.settings.verifiedOnlyRoutes || it.verified },
    )
    /** Active route first, then backup routes kept for automatic failover. */
    val routePool: StateFlow<List<RememberedRoute>> = _routePool.asStateFlow()

    private var connectJob: Job? = null
    private var monitorJob: Job? = null
    private var tunnelCheckJob: Job? = null

    /** Consecutive searches in which Android refused to bring the interface up; two in a row abort. */
    private var establishFailures = 0

    /** Last WARP engine and SNI, reused when a stalled session has to fail over to another edge. */
    @Volatile
    private var lastWarpEngine: WarpEngine = prefs.warpEngine

    @Volatile
    private var lastWarpSni: String? = null

    /** True while we tear the tunnel down ourselves, so onStateChange(DOWN) is not treated as revocation. */
    @Volatile
    private var selfStopping = false

    private val tunnel = object : Tunnel {
        override fun getName(): String = TUNNEL_NAME

        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN && !selfStopping) onTunnelLost()
        }
    }

    init {
        GoBackend.setForegroundNotification(object : GoBackend.ForegroundNotification {
            override fun id(): Int = NotificationHelper.NOTIFICATION_ID
            override fun build(context: Context) = NotificationHelper.buildOngoing(context, "Подключение…")
        })
        scope.launch {
            _awgVersion.value = runCatching { backend.version }.getOrDefault("3.1")
        }
    }

    // ---------------------------------------------------------------- public API

    /**
     * Connects using an existing saved profile. Permission must already be granted.
     * Saved WARP profiles go through the same verified search as a fresh WARP connection, so a
     * route that stopped carrying traffic is replaced instead of silently reported as connected.
     */
    fun connect(profile: Profile) {
        connectJob?.cancel()
        establishFailures = 0
        if (!profile.isWireGuardConfig) {
            _status.value = VpnStatus.Failed(
                "${profile.protocolLabel ?: "Эта ссылка"} сохранена, но встроенный движок этого профиля не поддерживает подключение " +
                    "vless/vmess/ss/trojan/hysteria2. Используйте WARP/AmneziaWG/WireGuard профиль или внешний Xray/Sing-box клиент.",
            )
            return
        }
        if (profile.kind == ProfileKind.WARP) {
            connectJob = scope.launch {
                _status.value = VpnStatus.Disconnecting
                bringDownInternal()
                _status.value = VpnStatus.Preparing(
                    "Проверяем сервер ${profile.endpoint}…",
                    profile.id, profile.name,
                )
                try {
                    generateWarpAndConnectInternal(prefs.warpEngine, sni = null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "WARP connect failed", e)
                    bringDownInternal()
                    fail(friendlyError(e))
                }
            }
            return
        }
        connectJob = scope.launch {
            _status.value = VpnStatus.Disconnecting
            bringDownInternal()
            _status.value = VpnStatus.Preparing("Подключаемся к ${profile.endpoint}…", profile.id, profile.name)
            try {
                connectWithProfile(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Connect failed", e)
                bringDownInternal()
                fail(friendlyError(e))
            }
        }
    }

    /** Registers/reuses a WARP account, finds an edge that carries traffic and connects with [engine]. */
    fun generateWarpAndConnect(engine: WarpEngine, sni: String?) {
        startWarpConnection(engine, sni, externalAccount = null)
    }

    /**
     * Uses a WARP account fetched from the third-party web generator. Traffic still goes through
     * the same real WARP search and verification as a built-in account.
     */
    fun generateWarpAndConnectWithAccount(account: WarpAccount, engine: WarpEngine, sni: String?) {
        startWarpConnection(engine, sni, externalAccount = account)
    }

    private fun startWarpConnection(engine: WarpEngine, sni: String?, externalAccount: WarpAccount?) {
        connectJob?.cancel()
        establishFailures = 0
        val normalizedSni = sni?.trim()?.takeIf { it.isNotEmpty() }
        lastWarpEngine = engine
        lastWarpSni = normalizedSni
        connectJob = scope.launch {
            _status.value = VpnStatus.Disconnecting
            bringDownInternal()
            _status.value = VpnStatus.Preparing(
                if (externalAccount != null) "Готовим WARP-аккаунт из web-генератора…"
                else "Готовим WARP-аккаунт…"
            )
            try {
                generateWarpAndConnectInternal(
                    engine = engine,
                    sni = normalizedSni,
                    externalAccount = externalAccount,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "WARP engine ${engine.id} failed", e)
                bringDownInternal()
                fail(friendlyError(e))
            }
        }
    }
    fun connectCustom(profile: Profile) = connect(profile)

    fun disconnect() {
        connectJob?.cancel()
        connectJob = scope.launch {
            _status.value = VpnStatus.Disconnecting
            delay(60)
            bringDownInternal()
            _status.value = VpnStatus.Disconnected
        }
    }

    /** Cancels an in-flight generation/connection and returns to the idle state. */
    fun cancelPending() {
        disconnect()
    }

    /** Hides the error card on the main screen. */
    fun dismissError() {
        if (_status.value is VpnStatus.Failed) _status.value = VpnStatus.Disconnected
    }

    /** Clears the saved WARP account; [keepLicense] keeps a stored WARP+ key for the new account. */
    fun resetWarpAccount(keepLicense: Boolean = false) {
        prefs.clearWarpAccount(keepLicense = keepLicense)
        _warpPlus.value = false
        _routePool.value = emptyList()
    }

    /** Resolves what per-app routing applies right now, based on installed packages. */
    fun routingPlan(): RoutingPlan {
        val settings = prefs.settings
        val pm = appContext.packageManager
        return AppRouting.plan(
            mode = settings.routingMode,
            selectedServiceIds = settings.selectedServices,
            isInstalled = { pkg -> ServiceCatalog.isInstalled(pm, pkg) },
            ownPackage = appContext.packageName,
        )
    }

    /** Removes all remembered/backup WARP routes without touching the account or settings. */
    fun clearRoutePool() {
        updatePool(emptyList())
    }

    /** Steer-like "Перезапустить туннели": close the current tunnel set and search again. */
    fun restartTunnels() {
        if (connectJob?.isActive == true) return
        connectJob = scope.launch {
            _status.value = VpnStatus.Disconnecting
            bringDownInternal()
            _status.value = VpnStatus.Preparing("Перезапускаем туннели…")
            try {
                generateWarpAndConnectInternal(lastWarpEngine, lastWarpSni)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Tunnel restart failed", e)
                bringDownInternal()
                fail(friendlyError(e))
            }
        }
    }

    /**
     * Steer-like "Сменить точки входа": the current active endpoint is excluded from the
     * search and a new one is picked (the old route stays available as a fallback).
     */
    fun changeEntryPoints() {
        if (connectJob?.isActive == true) return
        val exclude = (_status.value as? VpnStatus.Connected)?.endpoint
        connectJob = scope.launch {
            _status.value = VpnStatus.Disconnecting
            bringDownInternal()
            _status.value = VpnStatus.Preparing("Сменяем точки входа…")
            try {
                generateWarpAndConnectInternal(lastWarpEngine, lastWarpSni, excludeEndpoint = exclude)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Entry point change failed", e)
                bringDownInternal()
                fail(friendlyError(e))
            }
        }
    }

    /** Steer-like "Новые ключи": regenerate the WARP account (keeping a WARP+ key) and reconnect. */
    fun newKeys() {
        if (connectJob?.isActive == true) return
        connectJob = scope.launch {
            _status.value = VpnStatus.Disconnecting
            bringDownInternal()
            _status.value = VpnStatus.Preparing("Создаём новые WARP-ключи…")
            try {
                resetWarpAccount(keepLicense = true)
                generateWarpAndConnectInternal(lastWarpEngine, lastWarpSni)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "New WARP keys failed", e)
                bringDownInternal()
                fail(friendlyError(e))
            }
        }
    }

    /**
     * Steer-like "Проверить всё": runs exit checks (where our traffic leaves) and probes the
     * standard blocked-service targets plus [customTarget] through the VPN tunnel and directly.
     */
    suspend fun runFullCheck(customTarget: ProbeTarget? = null): CheckReport {
        val probe = ConnectivityProbe(appContext)
        return probe.run(customTarget = customTarget, customOnly = false, onProgress = { })
    }

    /**
     * Prunes expired routes, enforces the configured pool size and, in the strict
     * [AppSettings.verifiedOnlyRoutes] mode, drops routes that never carried real WARP traffic.
     */
    fun trimRoutePool() {
        val limit = prefs.settings.poolSize
        val strict = prefs.settings.verifiedOnlyRoutes
        val pool = prefs.routePool
        val fresh = freshPool(pool).filter { !strict || it.verified }
        val trimmed = fresh.take(limit)
        if (trimmed != pool) updatePool(trimmed)
    }

    fun applyWarpPlusKey(key: String, onResult: (Result<String>) -> Unit) {
        val license = key.trim()
        if (!WarpApi.isLicense(license)) {
            onResult(Result.failure(IllegalArgumentException("Формат ключа: XXXXXXXX-XXXXXXXX-XXXXXXXX")))
            return
        }
        scope.launch {
            val account = prefs.warpAccount
            if (account == null) {
                prefs.warpPlusKey = license
                onResult(Result.success("Ключ сохранён и применится при первой регистрации WARP"))
                return@launch
            }
            val result = runCatching { warpApi.applyLicense(account, license) }
            result.onSuccess { info ->
                prefs.warpAccountType = info.accountType.ifBlank { if (info.warpPlus) "plus" else "free" }
                _warpPlus.value = info.warpPlus || info.accountType != "free"
                onResult(Result.success(describeLicense(info)))
            }.onFailure { error ->
                onResult(Result.failure(IllegalStateException(friendlyWarpError(error))))
            }
        }
    }

    fun forgetWarpPlusKey() {
        prefs.warpPlusKey = null
    }

    val warpPlusKey: String? get() = prefs.warpPlusKey
    val warpAccountType: String get() = prefs.warpAccountType

    // ---------------------------------------------------------------- WARP search + failover

    private data class WarpRoute(
        val endpoint: String,
        val params: AwgParams,
        val rttMs: Long,
        val mtu: Int = WarpConfig.DEFAULT_MTU,
    )

    private sealed interface BringUp {
        data class Connected(val exit: ExitInfo?) : BringUp
        data object HandshakeOnly : BringUp
        data class Failed(val message: String) : BringUp
    }

    private enum class RouteAttempt { CONNECTED, RU_SKIPPED, FAILED }

    /**
     * One climb up the ladder: saved route pool first (active route, then backups), then the
     * chosen mask(s) over fresh WARP edges. A route only counts as connected after
     * [attemptBringUp] has seen real traffic leave through WARP. Working routes with a Russian
     * exit are kept as a last-resort fallback while another exit is searched for. Handshake-only
     * routes get one MTU ladder; if nothing passes the traffic check, a verified Russian-exit
     * route is restored, and otherwise the first route that at least completed the handshake
     * is shown honestly as unverified.
     */
    private suspend fun generateWarpAndConnectInternal(
        engine: WarpEngine,
        sni: String?,
        excludeEndpoint: String? = null,
        externalAccount: WarpAccount? = null,
    ) {
        val job = coroutineContext[Job]
        fun stage(text: String, profile: Profile? = null) {
            if (job?.isActive == true) _status.value = VpnStatus.Preparing(text, profile?.id, profile?.name)
        }
        lastWarpEngine = engine
        lastWarpSni = sni

        val settings = prefs.settings
        val account = externalAccount ?: ensureWarpAccount { stage(it) }
        fun persistExternalAccount() {
            if (externalAccount == null) return
            if (prefs.warpAccount?.privateKey == account.privateKey) return
            prefs.warpAccount = account
            prefs.starterOnlyUntil = 0L
        }
        val probe = HandshakeProbe(
            privateKey = Key.fromBase64(account.privateKey).bytes,
            peerPublic = Key.fromBase64(account.peerPublicKey).bytes,
            protect = { socket -> GoBackend.protectSocket(socket) },
        )
        val scanner = EndpointScanner(probe)

        val deadline = SystemClock.elapsedRealtime() + engine.searchBudgetMs
        // Set when the first working route with a Russian exit is found while avoiding RU exits.
        // From then on the search for another exit is bounded, so a network where every WARP
        // route exits in Russia still connects quickly instead of burning the whole engine budget.
        var firstRuFallbackAt: Long? = null
        fun activeDeadline(): Long = searchDeadlineMs(
            budgetDeadlineMs = deadline,
            firstRuFallbackAtMs = firstRuFallbackAt,
            avoidRuExit = settings.avoidRuExit,
        )

        val handshakeOnly = mutableListOf<WarpRoute>()
        val ruFallbacks = mutableListOf<Pair<WarpRoute, ExitInfo>>()
        var mtuRetriesLeft = MTU_RETRY_CANDIDATES
        var sawHandshake = false
        var lastFailure: String? = null
        var attempts = 0
        val failedFamilies = HashSet<String>()
        val tried = HashSet<String>()

        fun canAttempt() = attempts < engine.maxVerifyAttempts &&
            hasAttemptWindow(SystemClock.elapsedRealtime(), activeDeadline())
        fun isRuExit(exit: ExitInfo?): Boolean = exit != null && RoutePool.isRuExit(exit.loc, exit.colo)
        fun routeKey(route: WarpRoute): String = "${route.endpoint}|${route.params.mode.id}|${route.mtu}"

        /** Returns true once a verified tunnel is up and published as Connected. */
        suspend fun tryRoute(route: WarpRoute, confirms: Int): RouteAttempt {
            if (route.endpoint == excludeEndpoint) return RouteAttempt.FAILED
            val startMtu = settings.fixedMtu ?: route.mtu
            val ladder = WarpConfig.mtuSteps(startMtu, allowLadder = settings.fixedMtu == null && mtuRetriesLeft > 0)
            var stepsRun = 0
            var ruSkipped = false
            for ((stepIndex, mtu) in ladder.withIndex()) {
                coroutineContext.ensureActive()
                if (stepIndex > 0 && !canAttempt()) break
                val candidate = route.copy(mtu = mtu)
                if (!tried.add(routeKey(candidate))) continue
                val profile = buildWarpProfile(account, candidate)
                val note = if (stepIndex > 0) " · MTU $mtu" else ""
                stage("Подключаемся к ${candidate.endpoint}$note…", profile)
                attempts++
                stepsRun++
                when (
                    val outcome = attemptBringUp(
                        profile,
                        checkTraffic = true,
                        keepServiceOnFailure = true,
                        confirmations = confirms,
                        searchDeadline = activeDeadline(),
                    )
                ) {
                    is BringUp.Connected -> {
                        val exit = outcome.exit
                        if (settings.avoidRuExit && isRuExit(exit) && exit != null) {
                            // The tunnel works, but the egress is in Russia. Keep it as a verified
                            // fallback and look for a route that leaves through another country,
                            // but only for a short bounded window (see RU_FALLBACK_SEARCH_MS).
                            sawHandshake = true
                            val place = listOf(exit.colo, exit.loc).filter { it.isNotBlank() }.joinToString(" · ")
                            lastFailure = "Выход через Россию ($place): других рабочих маршрутов не нашлось."
                            Log.i(TAG, "Route ${candidate.endpoint} exits in RU ($place); keeping it as fallback")
                            if (ruFallbacks.none { routeKey(it.first) == routeKey(candidate) }) {
                                ruFallbacks += candidate to exit
                                if (firstRuFallbackAt == null) firstRuFallbackAt = SystemClock.elapsedRealtime()
                            }
                            rememberBackup(candidate, sni, exit, verified = true)
                            stage("Выход через Россию ($place) · ищем сервер с другим выходом…", profile)
                            bringDownInternal(stopService = false)
                            ruSkipped = true
                            break
                        }
                        persistExternalAccount()
                        rememberAndSave(profile, candidate, sni, exit)
                        return RouteAttempt.CONNECTED
                    }
                    BringUp.HandshakeOnly -> {
                        sawHandshake = true
                        failedFamilies += WarpEndpoints.familyOf(candidate.endpoint)
                        val key = routeKey(candidate)
                        if (handshakeOnly.none { routeKey(it) == key }) handshakeOnly += candidate
                        lastFailure = "Рукопожатие с ${candidate.endpoint} прошло, но трафик через WARP не идёт."
                        stage("Рукопожатие есть, но трафик не идёт · пробуем другой сервер…", profile)
                    }
                    is BringUp.Failed -> {
                        lastFailure = outcome.message
                        // A smaller MTU cannot help a handshake that never happened.
                        break
                    }
                }
            }
            if (stepsRun > 1) mtuRetriesLeft = (mtuRetriesLeft - 1).coerceAtLeast(0)
            return if (ruSkipped) RouteAttempt.RU_SKIPPED else RouteAttempt.FAILED
        }

        // Fast path: routes that already passed verification, active first, then backups.
        // Steer repairs the pool first; the strict verified-only policy repairs it for every
        // engine and drops every route that never carried real WARP traffic.
        // Russian-exit routes (known from an earlier check) go last when avoiding RU is enabled.
        val strict = settings.verifiedOnlyRoutes
        val usablePool = if (engine.repairPool || strict) {
            val stored = prefs.routePool
            val repaired = RoutePool.repair(
                pool = stored,
                engine = engine,
                maxAgeMs = REMEMBERED_MAX_AGE_MS,
                limit = settings.poolSize,
                verifiedOnly = strict,
            )
            if (repaired != stored) updatePool(repaired)
            repaired
        } else {
            freshPool(prefs.routePool)
        }
        val poolCandidates = RoutePool.usableFor(
            pool = usablePool,
            engine = engine,
            excludeEndpoints = setOfNotNull(excludeEndpoint),
            maxAgeMs = REMEMBERED_MAX_AGE_MS,
            verifiedOnly = strict,
        ).let { list ->
            if (settings.avoidRuExit) list.sortedWith(compareBy({ it.isRuExit }, { !it.verified }))
            else list.sortedBy { !it.verified }
        }
        for (entry in poolCandidates) {
            coroutineContext.ensureActive()
            if (!canAttempt()) break
            // Once one Russian-exit route is verified, further RU pool entries add nothing:
            // the fresh search below is bounded and the first fallback is already known.
            if (skipExtraRuPoolCandidate(settings.avoidRuExit, ruFallbacks.isNotEmpty(), entry.isRuExit)) continue
            stage("Проверяем сохранённый сервер ${entry.endpoint}…")
            val params = entry.toParams()
            val scanBudget = activeDeadline() - SystemClock.elapsedRealtime()
            val hit = scanner.scan(listOf(entry.endpoint to params), budgetMs = scanBudget).firstOrNull()
            if (hit == null) {
                updatePool(RoutePool.remove(prefs.routePool, entry))
                continue
            }
            if (!canAttempt()) break
            val route = WarpRoute(hit.endpoint, hit.params, hit.rttMs, entry.mtu)
            when (tryRoute(route, engine.traceConfirmations)) {
                RouteAttempt.CONNECTED -> return
                RouteAttempt.RU_SKIPPED -> Unit
                // A timeout caused by the search window ending (not a dead route) keeps the entry.
                RouteAttempt.FAILED -> if (canAttempt()) updatePool(RoutePool.remove(prefs.routePool, entry))
            }
        }

        val modes = engine.maskLadder.distinct()
        val priorityEndpoints = WarpEndpoints.priorityFor(engine.useExpandedCatalog)
        // Families where edges already answered the probe are left to the next mask: data
        // packets are identical for every mask, so a different family is the better next bet.
        val reachedFamilies = HashSet<String>()
        for ((modeIndex, mode) in modes.withIndex()) {
            coroutineContext.ensureActive()
            if (!canAttempt()) break
            val params = mode.params(sni)
            val confirms = engine.traceConfirmations
            var routesInMode = 0
            val seen = HashSet<String>()
            for (batch in 0 until engine.batchesPerMode) {
                coroutineContext.ensureActive()
                if (!canAttempt() || routesInMode >= engine.maxRoutesPerMode) break
                val endpoints = WarpEndpoints.sample(
                    engine.endpointsPerBatch,
                    steer = engine.useExpandedCatalog,
                ).filter {
                    it !in priorityEndpoints && seen.add(it) &&
                        WarpEndpoints.familyOf(it) !in reachedFamilies
                }
                val batchEndpoints = buildList {
                    if (batch == 0) {
                        addAll(priorityEndpoints.filter { WarpEndpoints.familyOf(it) !in reachedFamilies })
                    }
                    addAll(endpoints)
                }
                if (batchEndpoints.isEmpty()) continue
                val modeLabel = if (modes.size > 1) " ${modeIndex + 1}/${modes.size}" else ""
                stage("${engine.shortTitle} · подбор сервера$modeLabel · маскировка ${mode.title}…")
                var lastShown = -1
                val scanBudget = activeDeadline() - SystemClock.elapsedRealtime()
                if (scanBudget <= 0L) break
                val hits = scanner.scan(batchEndpoints.map { it to params }, budgetMs = scanBudget) { done, total, found ->
                    if (job?.isActive == true && (done == total || done - lastShown >= 6 || found > 0)) {
                        lastShown = done
                        _status.value = VpnStatus.Preparing(
                            "${engine.shortTitle} · ${mode.title}$modeLabel · проверено $done из $total"
                        )
                    }
                }
                val usable = hits.filter { it.endpoint != excludeEndpoint }
                if (usable.isEmpty()) continue
                reachedFamilies += usable.map { WarpEndpoints.familyOf(it.endpoint) }
                val remaining = usable.toMutableList()
                while (remaining.isNotEmpty() && routesInMode < engine.maxRoutesPerMode && canAttempt()) {
                    coroutineContext.ensureActive()
                    // Re-ranked after every failure so another family is tried before repeating a bad one.
                    val next = orderWarpCandidates(
                        remaining,
                        failedFamilies,
                        excludeEndpoint,
                        preferCoreEdges = engine.preferCoreEdges,
                    ).firstOrNull() ?: break
                    remaining.remove(next)
                    routesInMode++
                    when (
                        tryRoute(
                            WarpRoute(next.endpoint, next.params, next.rttMs),
                            confirms = confirms,
                        )
                    ) {
                        RouteAttempt.CONNECTED -> {
                            // Keep other live edges from this batch as instant-failover backups.
                            addBackupCandidates(remaining, sni, excludeEndpoint, engine)
                            return
                        }
                        RouteAttempt.RU_SKIPPED -> Unit
                        RouteAttempt.FAILED -> Unit
                    }
                }
            }
        }

        coroutineContext.ensureActive()
        // A verified route with a Russian exit is still better than no connection at all.
        for ((route, _) in ruFallbacks.take(MAX_SETTLE_ATTEMPTS)) {
            coroutineContext.ensureActive()
            val profile = buildWarpProfile(account, route)
            stage("Другого выхода не нашлось · подключаемся через ${route.endpoint}…", profile)
            Log.i(TAG, "Non-RU search window is over; connecting to verified RU fallback ${route.endpoint}")
            val outcome = attemptBringUp(
                profile,
                checkTraffic = true,
                keepServiceOnFailure = true,
                confirmations = engine.traceConfirmations,
            )
            if (outcome is BringUp.Connected) {
                persistExternalAccount()
                rememberAndSave(profile, route, sni, outcome.exit)
                return
            }
        }

        // Nothing carried traffic. With strict verified-only servers the handshake-only routes are
        // not used at all; otherwise restore the first one that completed the handshake and let
        // the UI say plainly that traffic is not confirmed.
        if (!strict) {
            for (route in handshakeOnly.take(MAX_SETTLE_ATTEMPTS)) {
                coroutineContext.ensureActive()
                val profile = buildWarpProfile(account, route)
                stage("Трафик не подтверждён · пробуем удержать ${route.endpoint}…", profile)
                val outcome = attemptBringUp(profile, checkTraffic = false, keepServiceOnFailure = true)
                if (outcome is BringUp.Connected) {
                    store.add(profile, makeActive = true)
                    return
                }
            }
        }
        throw IllegalStateException(warpFailureMessage(sawHandshake, lastFailure, strict))
    }

    /**
     * Uses the saved WARP account. When none exists (or a starter account is due for an upgrade)
     * Cloudflare's registration API is tried with a short budget; if the network blocks it, a
     * pre-generated [StarterAccounts] device is used instead so mobile-data users still connect.
     */
    private suspend fun ensureWarpAccount(stage: (String) -> Unit): WarpAccount {
        val saved = prefs.warpAccount
        val now = System.currentTimeMillis()
        if (saved != null && (!saved.starter || prefs.starterOnlyUntil > now)) return saved
        if (saved == null && prefs.starterOnlyUntil > now) {
            stage("Готовим готовый WARP-аккаунт…")
            return activateStarterAccount(stage)
        }

        stage(if (saved == null) "Регистрируем бесплатный WARP-аккаунт…" else "Обновляем WARP-аккаунт…")
        val registered = try {
            warpApi.register(
                onRetry = { stage("Пробуем резервный маршрут к Cloudflare…") },
                budgetMs = REGISTRATION_BUDGET_MS,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "WARP registration unavailable, keeping starter fallback", e)
            if (saved != null) {
                prefs.starterOnlyUntil = now + STARTER_RETRY_WINDOW_MS
                return saved
            }
            stage("API WARP недоступен из сети · используем готовый WARP-аккаунт…")
            return activateStarterAccount(stage)
        }

        prefs.warpAccount = registered
        prefs.starterOnlyUntil = 0L
        val license = prefs.warpPlusKey
        if (license != null) {
            stage("Активируем WARP+…")
            runCatching { warpApi.applyLicense(registered, license) }.onSuccess { info ->
                prefs.warpAccountType = info.accountType.ifBlank { if (info.warpPlus) "plus" else "free" }
                _warpPlus.value = info.warpPlus || info.accountType != "free"
            }
        }
        return registered
    }

    private fun activateStarterAccount(stage: (String) -> Unit): WarpAccount {
        val index = prefs.starterAccountIndex
        val account = StarterAccounts.pick(index)
        prefs.starterAccountIndex = index + 1
        prefs.warpAccount = account
        prefs.starterOnlyUntil = System.currentTimeMillis() + STARTER_RETRY_WINDOW_MS
        prefs.warpAccountType = "free"
        _warpPlus.value = false
        stage("Готовый WARP-аккаунт готов · подбираем сервер…")
        return account
    }

    private fun buildWarpProfile(account: WarpAccount, route: WarpRoute): Profile {
        val settings = prefs.settings
        val config = WarpConfig.render(
            account = account,
            endpoint = route.endpoint,
            params = route.params,
            dns = settings.dns.servers,
            mtu = route.mtu,
            ipv6 = settings.ipv6,
        )
        val summary = buildString {
            if (route.params.mode == MaskMode.PLAIN) {
                append("WireGuard · без обфускации")
            } else {
                append("Jc ${route.params.jc} · ${route.params.jmin}–${route.params.jmax}")
                when {
                    route.params.cps.isNotEmpty() -> append(" · ${route.params.mode.shortTitle} · I1–I5")
                    route.params.i1 != null -> append(" · ${route.params.mode.shortTitle}-маска")
                    else -> append(" · ${route.params.mode.shortTitle}")
                }
            }
            if (route.mtu != WarpConfig.DEFAULT_MTU) append(" · MTU ${route.mtu}")
            if (!settings.ipv6) append(" · IPv4")
        }
        val existing = store.profiles.value.firstOrNull {
            it.kind == ProfileKind.WARP && it.endpoint == route.endpoint &&
                it.config.contains("PrivateKey = ${account.privateKey}")
        }
        return existing?.copy(
            config = config,
            maskId = route.params.mode.id,
            obfuscationSummary = summary,
            pingMs = route.rttMs,
        ) ?: Profile(
            name = store.uniqueName("WARP · ${route.params.mode.shortTitle}"),
            kind = ProfileKind.WARP,
            config = config,
            endpoint = route.endpoint,
            maskId = route.params.mode.id,
            obfuscationSummary = summary,
            pingMs = route.rttMs,
        )
    }

    private fun routeToRemembered(route: WarpRoute, sni: String?, exit: ExitInfo?, verified: Boolean): RememberedRoute =
        RememberedRoute(
            endpoint = route.endpoint,
            maskId = route.params.mode.id,
            jc = route.params.jc,
            jmin = route.params.jmin,
            jmax = route.params.jmax,
            i1Hex = route.params.i1Hex(),
            sni = sni,
            pingMs = route.rttMs,
            mtu = route.mtu,
            cps = route.params.cps,
            exitCountry = exit?.loc?.takeIf { it.isNotBlank() },
            exitColo = exit?.colo?.takeIf { it.isNotBlank() },
            exitIp = exit?.ip?.takeIf { it.isNotBlank() },
            verified = verified,
        )

    private fun rememberAndSave(profile: Profile, route: WarpRoute, sni: String?, exit: ExitInfo?) {
        store.add(profile, makeActive = true)
        val entry = routeToRemembered(route, sni, exit, verified = true)
        updatePool(RoutePool.upsert(prefs.routePool, entry, promote = true, limit = prefs.settings.poolSize))
    }

    /** Stores a route without making it active: RU fallbacks and unverified handshake backups. */
    private fun rememberBackup(route: WarpRoute, sni: String?, exit: ExitInfo?, verified: Boolean) {
        val entry = routeToRemembered(route, sni, exit, verified)
        updatePool(RoutePool.upsert(prefs.routePool, entry, promote = false, limit = prefs.settings.poolSize))
    }

    /**
     * Adds other live edges from the batch that just succeeded as unverified backups ("по
     * рукопожатию") for builds where the strict verified-only policy is turned off. In strict
     * mode nothing is stored until it has actually carried WARP traffic.
     */
    private fun addBackupCandidates(
        hits: List<EndpointScanner.Hit>,
        sni: String?,
        excludeEndpoint: String?,
        engine: WarpEngine,
    ) {
        if (prefs.settings.verifiedOnlyRoutes) return
        val limit = prefs.settings.poolSize
        val current = freshPool(prefs.routePool)
        val needed = limit - current.size
        if (needed <= 0 || hits.isEmpty()) return
        val existingEndpoints = current.mapTo(HashSet()) { it.endpoint }
        val ordered = orderWarpCandidates(
            hits,
            excludeEndpoint = excludeEndpoint,
            preferCoreEdges = engine.preferCoreEdges,
        )
            .filter { it.endpoint !in existingEndpoints }
        if (ordered.isEmpty()) return
        val picked = ArrayList<EndpointScanner.Hit>()
        val seenFamilies = HashSet<String>()
        for (hit in ordered) {
            if (picked.size >= needed) break
            if (seenFamilies.add(WarpEndpoints.familyOf(hit.endpoint))) picked += hit
        }
        for (hit in ordered) {
            if (picked.size >= needed) break
            if (picked.none { it.endpoint == hit.endpoint }) picked += hit
        }
        if (picked.isEmpty()) return
        var pool = current
        for (hit in picked) {
            val route = RememberedRoute(
                endpoint = hit.endpoint,
                maskId = hit.params.mode.id,
                jc = hit.params.jc,
                jmin = hit.params.jmin,
                jmax = hit.params.jmax,
                i1Hex = hit.params.i1Hex(),
                sni = sni,
                pingMs = hit.rttMs,
                mtu = prefs.settings.fixedMtu ?: WarpConfig.DEFAULT_MTU,
                cps = hit.params.cps,
                verified = false,
            )
            pool = RoutePool.upsert(pool, route, promote = false, limit = limit)
        }
        updatePool(pool)
    }

    private fun freshPool(pool: List<RememberedRoute>): List<RememberedRoute> {
        val now = System.currentTimeMillis()
        return pool.filter { now - it.savedAt < REMEMBERED_MAX_AGE_MS }
    }

    private fun updatePool(pool: List<RememberedRoute>) {
        val strict = prefs.settings.verifiedOnlyRoutes
        val fresh = freshPool(pool).filter { !strict || it.verified }
        prefs.routePool = fresh
        _routePool.value = fresh
    }

    // ---------------------------------------------------------------- tunnel lifecycle

    private suspend fun connectWithProfile(profile: Profile) {
        when (val outcome = attemptBringUp(profile, checkTraffic = false)) {
            is BringUp.Connected -> Unit
            is BringUp.Failed -> fail(outcome.message)
            BringUp.HandshakeOnly -> fail("Сервер ${profile.endpoint} не пропускает трафик.")
        }
    }

    /**
     * Brings the tunnel up with [profile], waits for the first handshake and, for WARP profiles
     * with [checkTraffic], checks that real traffic reaches Cloudflare through the tunnel before
     * reporting Connected. On failure the tunnel is closed; with [keepServiceOnFailure] the
     * foreground VpnService stays alive so the next failover attempt can reuse it.
     *
     * [searchDeadline] (elapsedRealtime) bounds the handshake wait of search attempts, so a
     * silent server cannot hold the whole search past its budget.
     */
    private suspend fun attemptBringUp(
        profile: Profile,
        checkTraffic: Boolean = profile.kind == ProfileKind.WARP,
        keepServiceOnFailure: Boolean = false,
        confirmations: Int = 1,
        searchDeadline: Long? = null,
    ): BringUp {
        if (handshakeWaitMs(SystemClock.elapsedRealtime(), searchDeadline, HANDSHAKE_TIMEOUT_MS) == null) {
            return BringUp.Failed(SEARCH_TIME_UP)
        }
        val routing = routingPlan()
        val routedConfig = if (routing.restrictsApps) {
            AppRouting.injectIncludedApplications(profile.config, routing.includedPackages)
        } else {
            profile.config
        }
        val config = try {
            Config.parse(BufferedReader(StringReader(routedConfig.trim() + "\n")))
        } catch (e: Exception) {
            return BringUp.Failed("В конфигурации «${profile.name}» есть ошибка: ${e.message ?: "не удалось разобрать файл"}")
        }

        val started = establish { backend.setState(tunnel, Tunnel.State.UP, config) == Tunnel.State.UP }
        if (!started) {
            bringDownInternal(stopService = !keepServiceOnFailure)
            return BringUp.Failed("Android не разрешил создать VPN-интерфейс. Проверьте, что разрешение VPN выдано, и попробуйте снова.")
        }

        _status.value = VpnStatus.Preparing("Ожидаем рукопожатие с сервером…", profile.id, profile.name)
        NotificationHelper.update(appContext, "Подключение к ${profile.endpoint}…")

        val handshakeBudget = handshakeWaitMs(SystemClock.elapsedRealtime(), searchDeadline, HANDSHAKE_TIMEOUT_MS)
        if (handshakeBudget == null) {
            bringDownInternal(stopService = !keepServiceOnFailure)
            return BringUp.Failed(SEARCH_TIME_UP)
        }
        val handshakeOk = waitForHandshake(handshakeBudget)
        coroutineContext.ensureActive()
        if (!handshakeOk) {
            bringDownInternal(stopService = !keepServiceOnFailure)
            val searchExpired = searchDeadline != null && SystemClock.elapsedRealtime() >= searchDeadline
            return BringUp.Failed(
                if (searchExpired) SEARCH_TIME_UP else "Сервер ${profile.endpoint} не ответил на подключение."
            )
        }

        var exit: ExitInfo? = null
        if (checkTraffic) {
            _status.value = VpnStatus.Preparing(
                "Рукопожатие есть · проверяем, идёт ли трафик через WARP…",
                profile.id, profile.name,
            )
            exit = probeWarpTraffic(confirmations)
            coroutineContext.ensureActive()
            if (exit != null) {
                // Stability soak: a server that drops right after the first trace is not
                // "working", so wait briefly and require one more live trace before reporting
                // the session as protected and saving the route into the pool.
                delay(STABILITY_GAP_MS)
                val recheck = probeWarpTraffic(1)
                if (recheck == null) {
                    Log.i(TAG, "Traffic through ${profile.endpoint} dropped during stability window")
                    bringDownInternal(stopService = !keepServiceOnFailure)
                    return BringUp.HandshakeOnly
                }
                exit = recheck
            } else {
                Log.i(TAG, "Handshake with ${profile.endpoint} succeeded but no WARP traffic flowed")
                bringDownInternal(stopService = !keepServiceOnFailure)
                return BringUp.HandshakeOnly
            }
        }

        val isWarp = profile.kind == ProfileKind.WARP
        _traffic.value = Traffic()
        _status.value = VpnStatus.Connected(
            profileId = profile.id,
            profileName = profile.name,
            endpoint = profile.endpoint,
            pingMs = profile.pingMs,
            maskSummary = profile.obfuscationSummary,
            since = System.currentTimeMillis(),
            isWarp = isWarp,
            verified = if (isWarp) exit != null else true,
            exit = exit,
            routingSummary = routing.summary,
        )
        NotificationHelper.update(
            appContext,
            if (isWarp && exit == null) "Рукопожатие есть · трафик не подтверждён · ${profile.endpoint}"
            else "Соединение защищено · ${profile.endpoint}",
        )
        startMonitor(profile)
        startTunnelCheck()
        return BringUp.Connected(exit)
    }

    /**
     * Brings a VPN interface up, retrying while Android finishes tearing down the previous one
     * ("Cannot set address" during quick swaps). Backend errors that are not about timing are
     * rethrown; two failed routes in a row mean the interface itself cannot come up.
     */
    private suspend fun establish(block: () -> Boolean): Boolean {
        var last: Exception? = null
        for (attempt in 1..ESTABLISH_TRIES) {
            coroutineContext.ensureActive()
            try {
                val up = tunnelMutex.withLock {
                    selfStopping = true
                    try {
                        withContext(Dispatchers.IO) { block() }
                    } finally {
                        selfStopping = false
                    }
                }
                if (up) {
                    establishFailures = 0
                    return true
                }
                last = IllegalStateException("VPN interface did not come up")
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendException) {
                throw e
            } catch (e: Exception) {
                if (e.refusesBackgroundStart()) throw e
                last = e
                Log.w(TAG, "establish failed (${e.message}), try $attempt of $ESTABLISH_TRIES")
            }
            if (attempt < ESTABLISH_TRIES) delay(ESTABLISH_RETRY_MS * attempt)
        }
        if (++establishFailures >= MAX_ESTABLISH_FAILURES) {
            throw last ?: IllegalStateException("VPN interface did not come up")
        }
        return false
    }

    /** Android won't start a service for an app in the background; only the user can go on from there. */
    private fun Throwable.refusesBackgroundStart(): Boolean =
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && this is ForegroundServiceStartNotAllowedException) ||
            (this is IllegalStateException && message?.contains("Not allowed to start service") == true)

    private suspend fun waitForHandshake(timeoutMs: Long = HANDSHAKE_TIMEOUT_MS): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            coroutineContext.ensureActive()
            val hs = withContext(Dispatchers.IO) { runCatching { backend.getLastHandshake(tunnel) }.getOrDefault(-1L) }
            if (hs > 0L) return true
            if (hs == -3L) return false // tunnel went away
            delay(180)
        }
        return false
    }

    // ---------------------------------------------------------------- traffic verification

    /**
     * True only when a trace request sent through the tunnel reports Cloudflare WARP traffic.
     * The TLS handshake to 1.1.1.1 also needs full-size packets, which makes this an MTU check.
     *
     * For Steer engine this also runs an independent Steer-like health assessment (trace + HTTPS
     * 204 + latency/loss score) through the same VPN network, so a route that only "sometimes"
     * answers trace is not reported as protected.
     */
    private suspend fun probeWarpTraffic(confirmations: Int = 1): ExitInfo? {
        val need = confirmations.coerceAtLeast(1)
        var streak = 0
        val rounds = need + 1
        var lastExit: ExitInfo? = null
        for (round in 0 until rounds) {
            coroutineContext.ensureActive()
            val info = currentExit()
            if (info?.warp == true) {
                streak++
                lastExit = info
                if (streak >= need) {
                    if (lastWarpEngine.steerStrategy) {
                        val health = withContext(Dispatchers.IO) { steerHealthCheck() }
                        if (health == null) return null
                        return health.exit ?: lastExit
                    }
                    return info
                }
                // Require consecutive confirmations so a single stray response is not enough.
                delay(CONFIRM_GAP_MS)
            } else {
                streak = 0
                if (round == 0) delay(700)
            }
        }
        return null
    }

    /** Steer-like real traffic health check over the active VPN network. */
    private suspend fun steerHealthCheck(): SteerRuntime.HealthReport? {
        val network = awaitVpnNetwork() ?: return null
        val client = SteerRuntime.newBoundClient(network)
        val report = SteerRuntime.assess(client, attempts = 3)
        Log.i(TAG, "Steer health: ${report.summary}, passed=${report.passed}")
        return report.takeIf { it.passed }
    }

    /**
     * Asks Cloudflare where our traffic leaves, over sockets bound to the VPN network. Unbound
     * sockets can slip out through the physical network while Android switches tunnels, which
     * reads as warp=off with our real address; that case gets one more try.
     *
     * The request goes to an address, not a name: a lookup through a tunnel that carries nothing
     * cannot be interrupted and held this check for 19 s instead of the timeout.
     */
    private suspend fun currentExit(): ExitInfo? {
        var info: ExitInfo? = null
        for (attempt in 1..TRACE_TRIES) {
            val network = awaitVpnNetwork() ?: return null
            val started = System.currentTimeMillis()
            info = traceVia(network)
            if (info?.warp == true) return info
            // A slow failure is a real one; a fast one is the old VPN network going away.
            if (info == null && System.currentTimeMillis() - started > FAST_FAILURE_MS) return null
            if (attempt < TRACE_TRIES) delay(TRACE_RETRY_MS)
        }
        return info
    }

    private fun traceVia(network: Network): ExitInfo? = runCatching {
        val client = traceClient.newBuilder().socketFactory(network.socketFactory).build()
        val request = Request.Builder().url(TRACE_URL).build()
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful) ExitInfo.parse(response.body?.string().orEmpty()) else null
        }
    }.getOrNull()

    private suspend fun awaitVpnNetwork(): Network? {
        val deadline = System.currentTimeMillis() + VPN_NETWORK_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            @Suppress("DEPRECATION") // allNetworks is the simplest way to list current networks
            val vpn = connectivity.allNetworks.firstOrNull {
                connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
            if (vpn != null) return vpn
            delay(100)
        }
        return null
    }

    // ---------------------------------------------------------------- monitor + stall failover

    private fun startMonitor(profile: Profile) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val sensitivity = prefs.settings.failoverSensitivity
            val stallDetector = StallDetector(
                windowMs = sensitivity.windowMs,
                minTxBytes = sensitivity.minTxBytes,
                maxHandshakeAgeSec = sensitivity.maxHandshakeAgeSec,
            )
            var tick = 0
            while (isActive) {
                delay(1000)
                val current = _status.value
                if (current !is VpnStatus.Connected || current.profileId != profile.id) break
                val stats = runCatching { withContext(Dispatchers.IO) { backend.getStatistics(tunnel) } }.getOrNull()
                val hs = runCatching { withContext(Dispatchers.IO) { backend.getLastHandshake(tunnel) } }.getOrDefault(0L)
                if (hs == -3L) {
                    // The service was torn down without our involvement.
                    if (!selfStopping) failSilentlyDisconnected()
                    break
                }
                val traffic = stats?.let { Traffic(it.totalRx(), it.totalTx()) }
                if (traffic != null) _traffic.value = traffic
                if (++tick % MONITOR_EVERY_S != 0) continue
                if (!current.isWarp || !current.verified || traffic == null) continue

                val suspicion = stallDetector.update(
                    System.currentTimeMillis(), traffic.rxBytes, traffic.txBytes, hs.coerceAtLeast(0),
                ) ?: continue
                Log.i(TAG, "WARP session suspicious: $suspicion; re-checking traffic")
                val fresh = probeWarpTraffic(lastWarpEngine.traceConfirmations)
                val still = _status.value
                if (still !is VpnStatus.Connected || still.profileId != profile.id) break
                if (fresh != null) {
                    // Counters alone can be misleading; traffic does flow.
                    stallDetector.reset()
                    _status.value = still.copy(exit = fresh)
                } else {
                    Log.i(TAG, "WARP session stopped carrying traffic ($suspicion); failover=${prefs.settings.autoFailover}")
                    if (!prefs.settings.autoFailover) {
                        // Automatic failover is off: stay honest about the broken session instead
                        // of switching routes behind the user's back.
                        _status.value = still.copy(verified = false)
                        NotificationHelper.update(appContext, "Трафик через WARP не идёт · ${still.endpoint}")
                        break
                    }
                    failoverAfterStall(profile)
                    break
                }
            }
        }
    }

    /** Replaces a verified WARP session that stopped carrying traffic with another route. */
    private fun failoverAfterStall(profile: Profile) {
        if (connectJob?.isActive == true) return
        // The stalled route is no longer trustworthy: drop it so the backup pool takes over.
        updatePool(RoutePool.removeEndpoint(prefs.routePool, profile.endpoint))
        connectJob = scope.launch {
            monitorJob?.cancel()
            monitorJob = null
            _status.value = VpnStatus.Preparing(
                "Связь через ${profile.endpoint} прервалась · подбираем новый сервер…",
                profile.id, profile.name,
            )
            try {
                // Keeps the VpnService alive while the config is swapped.
                bringDownInternal(stopService = false)
                generateWarpAndConnectInternal(lastWarpEngine, lastWarpSni, excludeEndpoint = profile.endpoint)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Failover after stall failed", e)
                bringDownInternal()
                fail(friendlyError(e))
            }
        }
    }

    private suspend fun bringDownInternal(stopService: Boolean = true) {
        monitorJob?.cancel()
        monitorJob = null
        tunnelCheckJob?.cancel()
        tunnelCheckJob = null
        var stopped = false
        var wasUp = false
        tunnelMutex.withLock {
            wasUp = runCatching { withContext(Dispatchers.IO) { backend.getState(tunnel) == Tunnel.State.UP } }.getOrDefault(false)
            if (wasUp) {
                selfStopping = true
                try {
                    if (stopService) {
                        runCatching { withContext(Dispatchers.IO) { backend.setState(tunnel, Tunnel.State.DOWN, null) } }
                    } else {
                        // Keeps the foreground service alive for the next failover attempt.
                        runCatching { withContext(Dispatchers.IO) { backend.closeTunnelKeepService(tunnel) } }
                    }
                    stopped = true
                } finally {
                    selfStopping = false
                }
            }
        }
        if (stopService) {
            // Also stops a service that was kept alive between failed attempts.
            runCatching { withContext(Dispatchers.IO) { GoBackend.stopIdleService() } }
        }
        // Give a stopped VpnService time to be destroyed before the next attempt starts it again.
        if (wasUp && stopService) delay(SERVICE_SETTLE_MS)
        _traffic.value = Traffic()
        if (stopped && stopService) NotificationHelper.cancel(appContext)
    }

    /** Called by GoBackend when the VPN service is revoked (another VPN, system, Always-on off). */
    private fun onTunnelLost() {
        if (_status.value is VpnStatus.Disconnected || _status.value is VpnStatus.Disconnecting) return
        scope.launch {
            monitorJob?.cancel()
            monitorJob = null
            tunnelCheckJob?.cancel()
            tunnelCheckJob = null
            _traffic.value = Traffic()
            _status.value = VpnStatus.Disconnected
            NotificationHelper.cancel(appContext)
        }
    }

    private fun fail(message: String) {
        _status.value = VpnStatus.Failed(message)
        NotificationHelper.cancel(appContext)
    }

    private fun failSilentlyDisconnected() {
        _traffic.value = Traffic()
        _status.value = VpnStatus.Disconnected
        NotificationHelper.cancel(appContext)
    }

    // ---------------------------------------------------------------- periodic tunnel check

    /**
     * True when any non-VPN network has internet access (used to skip the periodic check).
     */
    private fun hasInternet(): Boolean {
        val cm = connectivity ?: return false
        return runCatching {
            val nets = cm.allNetworks
            nets.any { net ->
                val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: return@any false
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@any false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }.getOrDefault(false)
    }

    /**
     * Every 10 minutes while a verified WARP session is up, re-checks that the active route
     * still carries traffic through WARP (a trace bound to the VPN network). A dead route is
     * replaced: it is dropped from the pool and a new entry point is picked. The check is
     * skipped when there is no internet.
     */
    private fun startTunnelCheck() {
        if (!prefs.settings.autoTunnelCheck) return
        tunnelCheckJob?.cancel()
        tunnelCheckJob = scope.launch {
            var nextCheck = System.currentTimeMillis() + TUNNEL_CHECK_INTERVAL_MS
            while (isActive) {
                delay(1000)
                val current = _status.value
                if (current !is VpnStatus.Connected || !current.isWarp || !current.verified) break
                if (System.currentTimeMillis() < nextCheck) continue
                nextCheck = System.currentTimeMillis() + TUNNEL_CHECK_INTERVAL_MS
                if (!hasInternet()) continue
                coroutineContext.ensureActive()
                val still = runCatching { probeWarpTraffic(lastWarpEngine.traceConfirmations) }.getOrNull()
                val statusNow = _status.value
                if (statusNow !is VpnStatus.Connected || statusNow.profileId != current.profileId) break
                if (still != null) {
                    val connected = statusNow as? VpnStatus.Connected
                    if (connected == null) break
                    if (connected.exit?.warp != true) {
                        _status.value = connected.copy(exit = still)
                    }
                    continue
                }
                // The active route no longer carries traffic: replace it with a new entry point.
                val endpoint = current.endpoint
                Log.i(TAG, "Periodic WARP check: route $endpoint no longer carries traffic; replacing")
                updatePool(RoutePool.removeEndpoint(prefs.routePool, endpoint))
                connectJob?.cancel()
                connectJob = scope.launch {
                    _status.value = VpnStatus.Disconnecting
                    bringDownInternal()
                    _status.value = VpnStatus.Preparing("Маршрут $endpoint перестал нести трафик · подбираем новый…")
                    try {
                        generateWarpAndConnectInternal(lastWarpEngine, lastWarpSni, excludeEndpoint = endpoint)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w(TAG, "Periodic tunnel replacement failed", e)
                        bringDownInternal()
                        fail(friendlyError(e))
                    }
                }
                break
            }
        }
    }

    // ---------------------------------------------------------------- error mapping

    private fun friendlyBackendError(error: BackendException): String {
        return when (error.reason) {
            BackendException.Reason.VPN_NOT_AUTHORIZED ->
                "Нет разрешения на VPN. Нажмите «Подключить» и подтвердите запрос Android."
            BackendException.Reason.TUN_CREATION_ERROR ->
                "Android не смог создать VPN-интерфейс. Возможно, уже работает другой VPN — отключите его и повторите."
            BackendException.Reason.UNABLE_TO_START_VPN ->
                "Не удалось запустить VPN-сервис. Попробуйте ещё раз."
            BackendException.Reason.DNS_RESOLUTION_FAILURE ->
                "Не удалось определить адрес сервера. Проверьте интернет-соединение."
            BackendException.Reason.GO_ACTIVATION_ERROR_CODE ->
                "Ядро AmneziaWG не смогло поднять туннель. Проверьте параметры конфигурации."
            else -> error.message ?: "Ошибка VPN-ядра"
        }
    }

    private fun friendlyWarpError(error: Throwable): String {
        if (error is WarpApiException) {
            val detail = error.apiMessage ?: error.message
            return "Cloudflare WARP API недоступен из вашей сети ($detail). Приложение всё равно попробует подключиться через готовый WARP-аккаунт."
        }
        return "Cloudflare WARP недоступен из вашей сети (${error.message ?: "нет соединения"}). Проверьте подключение или попробуйте другую сеть."
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is WarpApiException -> friendlyWarpError(error)
        is BackendException -> friendlyBackendError(error)
        is IllegalStateException -> error.message ?: "Не удалось создать конфигурацию"
        else -> if (error.refusesBackgroundStart()) {
            "Android запретил запускать VPN из фона. Откройте приложение и нажмите «Подключить» ещё раз."
        } else error.message ?: "Не удалось подключиться"
    }

    private fun describeLicense(info: WarpPlusResult): String = when {
        info.warpPlus -> "WARP+ активирован"
        info.accountType.isNotBlank() && info.accountType != "free" -> "Ключ принят · тип аккаунта: ${info.accountType}"
        else -> "Ключ принят, но WARP+ не активирован. Проверьте ключ."
    }

    companion object {
        private const val TAG = "Kolyu4iy/Vpn"
        private const val TUNNEL_NAME = "Kolyu4iyVPN"
        private const val HANDSHAKE_TIMEOUT_MS = 7_000L
        private const val REGISTRATION_BUDGET_MS = 12_000L
        private val STARTER_RETRY_WINDOW_MS = TimeUnit.MINUTES.toMillis(15)
        private const val MTU_RETRY_CANDIDATES = 2
        private const val MAX_SETTLE_ATTEMPTS = 3
        private val REMEMBERED_MAX_AGE_MS = TimeUnit.DAYS.toMillis(7)

        private const val TRACE_URL = "https://1.1.1.1/cdn-cgi/trace"
        private const val TRACE_CONNECT_TIMEOUT_S = 3L
        private const val TRACE_TIMEOUT_S = 4L
        private const val TRACE_TRIES = 3
        private const val TRACE_RETRY_MS = 1_000L
        private const val FAST_FAILURE_MS = 2_000L
        private const val VPN_NETWORK_WAIT_MS = 4_000L
        private const val CONFIRM_GAP_MS = 800L
        private const val STABILITY_GAP_MS = 1_500L
        private const val SEARCH_TIME_UP = "Время поиска истекло."

        private const val ESTABLISH_TRIES = 5
        private const val ESTABLISH_RETRY_MS = 400L
        private const val MAX_ESTABLISH_FAILURES = 2
        private const val SERVICE_SETTLE_MS = 800L
        private const val MONITOR_EVERY_S = 5
        private val TUNNEL_CHECK_INTERVAL_MS = TimeUnit.MINUTES.toMillis(10)
    }
}
