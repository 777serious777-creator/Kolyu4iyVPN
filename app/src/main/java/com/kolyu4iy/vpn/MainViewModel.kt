package com.kolyu4iy.vpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kolyu4iy.vpn.core.AppRoutingMode
import com.kolyu4iy.vpn.core.AppSettings
import com.kolyu4iy.vpn.core.ConfigGenerator
import com.kolyu4iy.vpn.core.CustomServerRequest
import com.kolyu4iy.vpn.core.DnsPreset
import com.kolyu4iy.vpn.core.FailoverSensitivity
import com.kolyu4iy.vpn.core.GeneratedCustomConfig
import com.kolyu4iy.vpn.core.Profile
import com.kolyu4iy.vpn.core.ProfileKind
import com.kolyu4iy.vpn.core.RememberedRoute
import com.kolyu4iy.vpn.core.RoutingPlan
import com.kolyu4iy.vpn.core.VpnStatus
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.core.probe.CheckReport
import com.kolyu4iy.vpn.core.probe.ProbeTarget
import com.kolyu4iy.vpn.core.update.GitHubUpdater
import com.kolyu4iy.vpn.core.update.UpdateChecker
import com.kolyu4iy.vpn.core.update.UpdateState
import com.kolyu4iy.vpn.core.warp.WarpAccount
import com.kolyu4iy.vpn.core.warp.WarpExternalSource
import com.kolyu4iy.vpn.core.links.ShareLinkParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class MessageKind { INFO, SUCCESS, ERROR }

sealed interface UiEvent {
    data class Message(val text: String, val kind: MessageKind = MessageKind.INFO) : UiEvent
    data class RequestVpnPermission(val intent: Intent) : UiEvent
    data class InstallUpdate(val file: File) : UiEvent
}

/** What to run once the user grants the Android VPN permission. */
sealed interface PendingAction {
    data class Connect(val profile: Profile) : PendingAction
    data class Warp(
        val engine: WarpEngine,
        val sni: String?,
        /** Account fetched from the third-party web generator, used instead of registering. */
        val externalAccount: WarpAccount? = null,
    ) : PendingAction
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as Kolyu4iyApp
    val controller = app.controller
    val store = app.profileStore
    val prefs = app.preferences

    val status: StateFlow<VpnStatus> = controller.status
    val traffic = controller.traffic
    val profiles = store.profiles
    val activeId = store.activeId
    val warpPlus = controller.warpPlus
    val awgVersion = controller.awgVersion
    val routePool: StateFlow<List<RememberedRoute>> = controller.routePool

    private val _settings = MutableStateFlow(prefs.settings)
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _routingPlan = MutableStateFlow(controller.routingPlan())
    val routingPlan: StateFlow<RoutingPlan> = _routingPlan.asStateFlow()

    private val _checkReport = MutableStateFlow<CheckReport?>(null)
    val checkReport: StateFlow<CheckReport?> = _checkReport.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val updater = GitHubUpdater(application)
    private var updateJob: Job? = null

    val activeProfile: StateFlow<Profile?> = combine(profiles, activeId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var pendingAction: PendingAction? = null
    private var lastAction: PendingAction? = null

    init {
        if (prefs.settings.autoCheckUpdates && updateRepoOrNull() != null) {
            viewModelScope.launch {
                delay(1500)
                if (_updateState.value is UpdateState.Idle) checkForUpdates(manual = false)
            }
        }
    }

    fun message(text: String, kind: MessageKind = MessageKind.INFO) {
        _events.tryEmit(UiEvent.Message(text, kind))
    }

    // ---------------------------------------------------------------- main power flow

    fun onPowerClick() {
        when (status.value) {
            is VpnStatus.Connected, is VpnStatus.Disconnecting -> {
                controller.disconnect()
                return
            }
            is VpnStatus.Preparing -> {
                controller.cancelPending()
                return
            }
            else -> Unit
        }
        val profile = activeProfile.value
        if (profile != null) connect(profile) else generateWarpAndConnect(prefs.warpEngine, null)
    }

    /** Repeats whatever failed last (used by the "Повторить" button on the error card). */
    fun retryLast() {
        val action = lastAction
        if (action != null) runWithPermission(action) else onPowerClick()
    }

    fun dismissError() = controller.dismissError()

    fun connect(profile: Profile) {
        store.setActive(profile.id)
        if (!profile.isWireGuardConfig) {
            message(
                "${profile.protocolLabel ?: "Эта ссылка"} сохранена в профилях. " +
                    "Встроенный движок подключает WARP/AmneziaWG/WireGuard конфиги; " +
                    "для VLESS/VMess/SS/Trojan/Hysteria2 используйте импорт .conf/WG или внешний Xray/Sing-box клиент, " +
                    "а ссылку можно скопировать из профиля.",
                MessageKind.ERROR,
            )
            return
        }
        runWithPermission(PendingAction.Connect(profile))
    }

    fun generateWarpAndConnect(engine: WarpEngine, sni: String?) {
        runWithPermission(PendingAction.Warp(engine, sni?.trim()?.ifEmpty { null }))
    }

    private fun runWithPermission(action: PendingAction) {
        lastAction = action
        val intent = VpnService.prepare(getApplication())
        if (intent != null) {
            pendingAction = action
            _events.tryEmit(UiEvent.RequestVpnPermission(intent))
        } else {
            execute(action)
        }
    }

    fun onVpnPermissionResult(granted: Boolean) {
        val action = pendingAction
        pendingAction = null
        if (granted && action != null) {
            execute(action)
        } else if (!granted) {
            message("Без разрешения Android на VPN подключение невозможно", MessageKind.ERROR)
        }
    }

    private fun execute(action: PendingAction) {
        when (action) {
            is PendingAction.Connect -> controller.connect(action.profile)
            is PendingAction.Warp -> {
                val external = action.externalAccount
                if (external != null) {
                    controller.generateWarpAndConnectWithAccount(external, action.engine, action.sni)
                } else {
                    controller.generateWarpAndConnect(action.engine, action.sni)
                }
            }
        }
    }

    // ---------------------------------------------------------------- settings

    private fun refreshSettings() {
        _settings.value = prefs.settings
        refreshRoutingPlan()
    }

    /** Re-reads the effective per-app routing plan (depends on installed packages). */
    fun refreshRoutingPlan() {
        _routingPlan.value = controller.routingPlan()
    }

    fun setMtu(value: Int) {
        prefs.mtu = value
        refreshSettings()
    }

    fun setIpv6(enabled: Boolean) {
        prefs.ipv6Enabled = enabled
        refreshSettings()
    }

    fun setDns(preset: DnsPreset) {
        prefs.dnsPreset = preset
        refreshSettings()
    }

    fun setAvoidRuExit(enabled: Boolean) {
        prefs.avoidRuExit = enabled
        refreshSettings()
    }

    fun setAutoFailover(enabled: Boolean) {
        prefs.autoFailover = enabled
        refreshSettings()
    }

    fun setFailoverSensitivity(value: FailoverSensitivity) {
        prefs.failoverSensitivity = value
        refreshSettings()
    }

    fun setPoolSize(value: Int) {
        prefs.poolSize = value
        controller.trimRoutePool()
        refreshSettings()
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.autoCheckUpdates = enabled
        refreshSettings()
    }

    fun setUpdateRepo(value: String) {
        prefs.updateRepo = value
        refreshSettings()
    }

    fun setRoutingMode(mode: AppRoutingMode) {
        prefs.routingMode = mode
        refreshSettings()
    }

    fun setSelectedServices(ids: Set<String>) {
        prefs.selectedServices = ids
        refreshSettings()
    }

    fun setAutoTunnelCheck(enabled: Boolean) {
        prefs.autoTunnelCheck = enabled
        refreshSettings()
    }

    /** Strict server policy: drop unverified routes immediately when it is switched on. */
    fun setVerifiedOnlyRoutes(enabled: Boolean) {
        prefs.verifiedOnlyRoutes = enabled
        controller.trimRoutePool()
        refreshSettings()
        message(
            if (enabled) "Только проверенные серверы: неподтверждённые маршруты удалены"
            else "Разрешены серверы без подтверждения трафика",
        )
    }

    fun setWarpEngine(engine: WarpEngine) {
        prefs.warpEngine = engine
        refreshSettings()
        message("Движок WARP: ${engine.title}")
    }

    fun applyTelegramPreset() {
        prefs.warpEngine = WarpEngine.STEER
        prefs.mtu = 1200
        prefs.ipv6Enabled = false
        prefs.dnsPreset = com.kolyu4iy.vpn.core.DnsPreset.CLOUDFLARE
        prefs.avoidRuExit = true
        prefs.autoFailover = true
        prefs.failoverSensitivity = com.kolyu4iy.vpn.core.FailoverSensitivity.FAST
        prefs.autoTunnelCheck = true
        val selected = prefs.selectedServices.toMutableSet()
        selected += "telegram"
        prefs.selectedServices = com.kolyu4iy.vpn.core.ServiceCatalog.normalizeIds(selected)
        refreshSettings()
        refreshRoutingPlan()
        message(
            "Пресет для Telegram применён: движок Steer, IPv4, MTU 1200, DNS Cloudflare, без RU-выхода, быстрый failover. Переподключите VPN.",
            MessageKind.SUCCESS,
        )
    }

    fun clearRoutePool() {
        controller.clearRoutePool()
        message("Резервные маршруты очищены")
    }

    // ---------------------------------------------------------------- Steer-like tunnel actions

    fun restartTunnels() {
        controller.restartTunnels()
        message("Перезапускаем туннели…")
    }

    fun changeEntryPoints() {
        controller.changeEntryPoints()
        message("Меняем точки входа…")
    }

    fun newWarpKeys() {
        controller.newKeys()
        message("Создаём новые ключи WARP…")
    }

    // ---------------------------------------------------------------- diagnostics ("Проверка")

    /** Runs the full Steer-like check (exit + standard targets, plus [custom] if given). */
    fun runCheck(custom: ProbeTarget?) {
        viewModelScope.launch {
            val report = controller.runFullCheck(custom)
            _checkReport.value = report
        }
    }

    // ---------------------------------------------------------------- in-app updates

    private fun updateRepoOrNull(): String? =
        UpdateChecker.normalizeRepo(prefs.updateRepo.ifBlank { BuildConfig.UPDATE_REPO })

    fun checkForUpdates(manual: Boolean = true) {
        val repo = updateRepoOrNull()
        if (repo == null) {
            val text = "Укажите репозиторий GitHub в формате «владелец/репозиторий» в настройках обновлений"
            _updateState.value = UpdateState.Failed(text)
            if (manual) message(text, MessageKind.ERROR)
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.lastUpdateCheckAt < 6L * 60L * 60L * 1000L) return
        if (manual && now < prefs.updateRateLimitedUntil) {
            val mins = ((prefs.updateRateLimitedUntil - now) / 60000L).coerceAtLeast(1)
            val text = "GitHub ограничил частоту проверок. Попробуйте через $mins мин."
            _updateState.value = UpdateState.Failed(text)
            message(text, MessageKind.ERROR)
            return
        }
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            _updateState.value = UpdateState.Checking
            val fetched = withContext(Dispatchers.IO) { runCatching { updater.fetchLatest(repo) } }
            fetched.onSuccess { info ->
                prefs.lastUpdateCheckAt = System.currentTimeMillis()
                prefs.updateRateLimitedUntil = 0L
                if (UpdateChecker.isNewer(info.versionName, info.versionCode, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)) {
                    _updateState.value = UpdateState.Available(info)
                    if (manual) message("Доступно обновление ${info.displayVersion}", MessageKind.SUCCESS)
                } else {
                    _updateState.value = UpdateState.UpToDate(BuildConfig.VERSION_NAME)
                    if (manual) message("Установлена последняя версия ${BuildConfig.VERSION_NAME}", MessageKind.SUCCESS)
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val text = UpdateChecker.describeError(error)
                if (text.contains("ограничил частоту", ignoreCase = true)) {
                    prefs.updateRateLimitedUntil = System.currentTimeMillis() + 10L * 60L * 1000L
                }
                _updateState.value = UpdateState.Failed(text)
                if (manual) message("Не удалось проверить обновления: $text", MessageKind.ERROR)
            }
        }
    }

    fun downloadUpdate() {
        val available = _updateState.value as? UpdateState.Available ?: return
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            _updateState.value = UpdateState.Downloading(available.info, 0)
            try {
                val file = withContext(Dispatchers.IO) {
                    updater.download(available.info) { percent ->
                        _updateState.value = UpdateState.Downloading(available.info, percent)
                    }
                }
                _updateState.value = UpdateState.Ready(available.info, file)
                _events.tryEmit(UiEvent.InstallUpdate(file))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val text = UpdateChecker.describeError(e, fallback = "Не удалось скачать обновление")
                _updateState.value = UpdateState.Failed(text)
                message(text, MessageKind.ERROR)
            }
        }
    }

    /** Re-triggers installation of an already downloaded update (for example after granting permission). */
    fun installReadyUpdate() {
        val ready = _updateState.value as? UpdateState.Ready ?: return
        _events.tryEmit(UiEvent.InstallUpdate(ready.file))
    }

    // ---------------------------------------------------------------- web generator (third-party)

    /**
     * Fetches a ready WARP account from the third-party web generator and then runs the same
     * verified WARP search as a built-in connection (honest traffic check included). If the web
     * source is unreachable, falls back to the built-in WARP generator/registration.
     */
    fun importWarpFromWebGenerator() {
        val s = controller.status.value
        if (s is VpnStatus.Preparing || s is VpnStatus.Connected || s is VpnStatus.Disconnecting) return
        viewModelScope.launch {
            val fetched = withContext(Dispatchers.IO) {
                runCatching { WarpExternalSource().fetchAccount() }
            }
            val external = fetched.getOrNull()
            if (external == null) {
                val error = fetched.exceptionOrNull()
                if (error is CancellationException) throw error
                val detail = error?.message?.takeIf { it.isNotBlank() } ?: "нет соединения"
                message("Web-источник недоступен ($detail). Пробую встроенный WARP…", MessageKind.ERROR)
                generateWarpAndConnect(prefs.warpEngine, null)
                return@launch
            }
            val account = WarpAccount(
                id = "external",
                token = "",
                privateKey = external.privateKey,
                peerPublicKey = external.peerPublicKey,
                addressV4 = external.clientIpv4,
                addressV6 = external.clientIpv6.ifBlank { "2606:4700:110:8867:3f4a:907:2f98:56d5" },
                starter = true,
            )
            message("Аккаунт из web-генератора получен, подбираю сервер и проверяю трафик…", MessageKind.SUCCESS)
            runWithPermission(PendingAction.Warp(prefs.warpEngine, null, account))
        }
    }
    // ---------------------------------------------------------------- custom server

    fun generateCustom(request: CustomServerRequest): Result<GeneratedCustomConfig> =
        runCatching { ConfigGenerator.generateCustom(request) }

    /** Saves a generated custom-server profile and connects immediately (asks for VPN permission). */
    fun saveAndConnectCustom(request: CustomServerRequest, generated: GeneratedCustomConfig) {
        val profile = customProfile(request, generated)
        store.add(profile, makeActive = true)
        message("Профиль «${profile.name}» сохранён", MessageKind.SUCCESS)
        runWithPermission(PendingAction.Connect(profile))
    }

    fun saveCustomOnly(request: CustomServerRequest, generated: GeneratedCustomConfig) {
        val profile = customProfile(request, generated)
        store.add(profile, makeActive = true)
        message("Профиль «${profile.name}» сохранён", MessageKind.SUCCESS)
    }

    private fun customProfile(request: CustomServerRequest, generated: GeneratedCustomConfig): Profile {
        val baseName = request.name.trim().ifBlank { "Свой сервер" }
        return Profile(
            name = store.uniqueName(baseName),
            kind = ProfileKind.CUSTOM,
            config = generated.config,
            endpoint = generated.endpoint,
            maskId = request.mask.id,
            obfuscationSummary = generated.obfuscationSummary,
            clientPublicKey = generated.clientPublicKey,
            serverSnippet = generated.serverSnippet,
        )
    }

    // ---------------------------------------------------------------- import

    /** Imports a .conf (WireGuard/AmneziaWG) or share links/subscription (vless/vmess/ss/trojan/hy2). */
    fun importConfigOrLinks(text: String, name: String?, connectNow: Boolean): String? {
        if (text.isBlank()) return "Вставьте конфиг .conf, ссылку или подписку"
        val trimmed = text.trim()
        val looksLikeLinks = trimmed.lineSequence().any { line ->
            val l = line.trim().lowercase()
            l.startsWith("vless://") || l.startsWith("vmess://") || l.startsWith("ss://") ||
                l.startsWith("trojan://") || l.startsWith("hysteria2://") || l.startsWith("hy2://") ||
                l.startsWith("wg://")
        } || (!trimmed.contains("[Interface]", ignoreCase = true) && ShareLinkParser.decodeMaybeBase64(trimmed).lineSequence().any {
            val l = it.trim().lowercase()
            l.startsWith("vless://") || l.startsWith("vmess://") || l.startsWith("ss://") || l.startsWith("trojan://") || l.startsWith("hysteria2://") || l.startsWith("hy2://")
        })
        if (looksLikeLinks) return importLinks(trimmed, name)

        val parsed = try {
            ConfigGenerator.parseImported(trimmed)
        } catch (e: Exception) {
            return "Не удалось разобрать конфигурацию: ${e.message ?: "неизвестная ошибка"}"
        }
        val baseName = name?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.host.takeIf { it.isNotBlank() && it.length <= 28 }
            ?: "Импорт"
        val profile = Profile(
            name = store.uniqueName(baseName),
            kind = ProfileKind.IMPORTED,
            config = trimmed.replace("\r\n", "\n").trim() + "\n",
            endpoint = parsed.endpoint,
            maskId = "custom",
            obfuscationSummary = parsed.obfuscationSummary,
        )
        store.add(profile, makeActive = true)
        message("Профиль «${profile.name}» добавлен", MessageKind.SUCCESS)
        if (connectNow) runWithPermission(PendingAction.Connect(profile))
        return null
    }

    /** Parses share links/subscription text and stores them as link profiles. */
    fun importLinks(text: String, name: String?): String? {
        val links = ShareLinkParser.parseSubscription(text)
        if (links.isEmpty()) return "Не найдено ссылок. Поддерживаются vless:// vmess:// ss:// trojan:// hysteria2:// hy2:// и подписки (base64)."
        var first: Profile? = null
        for ((index, link) in links.withIndex()) {
            val base = name?.trim()?.takeIf { it.isNotEmpty() }?.let { if (links.size == 1) it else "$it ${index + 1}" }
                ?: link.name.take(40).ifBlank { link.protocol.label }
            val profile = Profile(
                name = store.uniqueName(base),
                kind = ProfileKind.LINK,
                config = link.original,
                endpoint = listOfNotNull(link.host.takeIf { it.isNotBlank() }, link.port?.toString()).joinToString(":"),
                maskId = "link",
                obfuscationSummary = "${link.protocol.label} · ссылка сохранена (требуется внешний Xray/Sing-box движок)",
                sourceLink = link.original,
                protocolLabel = link.protocol.label,
            )
            store.add(profile, makeActive = first == null)
            if (first == null) first = profile
        }
        message(
            if (links.size == 1) "Ссылка «${first?.name}» сохранена" else "Импортировано ссылок: ${links.size}",
            MessageKind.SUCCESS,
        )
        return null
    }

    // ---------------------------------------------------------------- profiles

    fun deleteProfile(profile: Profile) {
        val current = status.value
        if (current is VpnStatus.Connected && current.profileId == profile.id) controller.disconnect()
        store.delete(profile.id)
        message("Профиль «${profile.name}» удалён")
    }

    // ---------------------------------------------------------------- WARP+

    fun applyWarpPlusKey(key: String) {
        controller.applyWarpPlusKey(key) { result ->
            result.onSuccess { message(it, MessageKind.SUCCESS) }
                .onFailure { message(it.message ?: "Не удалось применить ключ", MessageKind.ERROR) }
        }
    }

    fun forgetWarpPlusKey() {
        controller.forgetWarpPlusKey()
        message("Ключ WARP+ удалён с устройства")
    }

    fun resetWarpAccount() {
        controller.resetWarpAccount()
        message("WARP-аккаунт и резервные маршруты сброшены. Новый аккаунт будет создан при следующем подключении")
    }
}
