package com.kolyu4iy.vpn.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolyu4iy.vpn.BuildConfig
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.core.AppRoutingMode
import com.kolyu4iy.vpn.core.AppSettings
import com.kolyu4iy.vpn.core.DnsPreset
import com.kolyu4iy.vpn.core.FailoverSensitivity
import com.kolyu4iy.vpn.core.RememberedRoute
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.core.ServiceCatalog
import com.kolyu4iy.vpn.core.VpnStatus
import com.kolyu4iy.vpn.core.update.UpdateInfo
import com.kolyu4iy.vpn.core.update.UpdateState
import com.kolyu4iy.vpn.ui.components.Badge
import com.kolyu4iy.vpn.ui.components.ChoiceChip
import com.kolyu4iy.vpn.ui.components.GhostButton
import com.kolyu4iy.vpn.ui.components.GlassCard
import com.kolyu4iy.vpn.ui.components.IconTile
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.NoticeBox
import com.kolyu4iy.vpn.ui.components.SectionTitle
import com.kolyu4iy.vpn.ui.components.SheetHeader
import com.kolyu4iy.vpn.ui.components.inkFieldColors
import com.kolyu4iy.vpn.ui.theme.Amber
import com.kolyu4iy.vpn.ui.theme.Ink
import com.kolyu4iy.vpn.ui.theme.JetBrainsMono
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.Manrope
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.Teal
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary
import com.kolyu4iy.vpn.ui.theme.Unbounded
import java.util.Locale

@Composable
fun SettingsSheet(vm: MainViewModel, onClose: () -> Unit) {
    val status by vm.status.collectAsStateWithLifecycle()
    val warpPlus by vm.warpPlus.collectAsStateWithLifecycle()
    val awgVersion by vm.awgVersion.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val routePool by vm.routePool.collectAsStateWithLifecycle()
    val routingPlan by vm.routingPlan.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()

    var keyInput by rememberSaveable { mutableStateOf("") }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var repoInput by rememberSaveable { mutableStateOf(vm.prefs.updateRepo.ifBlank { BuildConfig.UPDATE_REPO }) }

    // Re-read the stored account whenever a reset happens (refresh) or WARP+ state changes.
    val account = remember(refresh, warpPlus) { vm.prefs.warpAccount }
    val storedKey = remember(refresh, warpPlus) { vm.controller.warpPlusKey }
    val accountType = remember(refresh, warpPlus) { vm.controller.warpAccountType }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SheetHeader("Настройки", "WARP, совместимость, резерв и обновления", onClose)
        Spacer(Modifier.height(16.dp))

        val connected = status as? VpnStatus.Connected
        if (connected != null) {
            SectionTitle("Текущее соединение")
            Spacer(Modifier.height(8.dp))
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                KeyValueRow("Профиль", connected.profileName)
                KeyValueRow("Сервер", connected.endpoint, mono = true, valueColor = Teal)
                KeyValueRow("Движок WARP", settings.warpEngine.title)
                KeyValueRow("Маскировка", connected.maskSummary)
                connected.pingMs?.let { if (it > 0) KeyValueRow("Задержка", "$it мс", mono = true) }
                val exit = connected.exit
                if (exit != null) {
                    if (exit.ip.isNotBlank()) KeyValueRow("Внешний IP", exit.ip, mono = true, valueColor = Lime)
                    if (exit.loc.isNotBlank() || exit.colo.isNotBlank()) {
                        KeyValueRow("Расположение", listOf(exit.loc, exit.colo).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                }
                if (connected.isWarp) {
                    KeyValueRow(
                        "Трафик через WARP",
                        if (connected.verified) "подтверждён" else "не подтверждён",
                        valueColor = if (connected.verified) Lime else Amber,
                    )
                    KeyValueRow(
                        "Резервные маршруты",
                        "${(routePool.size - 1).coerceAtLeast(0)} готово · пул ${routePool.size} из ${settings.poolSize}",
                        valueColor = if (routePool.size > 1) Teal else TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        SectionTitle("Соединение и совместимость")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            ChipSelector(
                label = "MTU",
                options = AppSettings.MTU_OPTIONS.map { it to if (it == AppSettings.MTU_AUTO) "Авто" else it.toString() },
                selected = settings.mtu,
                onSelect = vm::setMtu,
                hint = "Авто перебирает 1280 → 1200 → 1100, если трафик не проходит. Фиксированный MTU 1200 или 1160 часто помогает Telegram и нестабильным сетям.",
            )
            ChipSelector(
                label = "IPv6 внутри туннеля",
                options = listOf(true to "Вкл", false to "Только IPv4"),
                selected = settings.ipv6,
                onSelect = vm::setIpv6,
                hint = "Если сайты или Telegram не открываются через WARP, попробуйте «Только IPv4»: часть сетей режет IPv6 внутри туннеля.",
            )
            ChipSelector(
                label = "DNS",
                options = DnsPreset.entries.map { it to it.title },
                selected = settings.dns,
                onSelect = vm::setDns,
                hint = "DNS-серверы, которые Android использует внутри VPN-туннеля.",
            )
            ChipSelector(
                label = "Движок WARP",
                options = WarpEngine.entries.map { it to it.title },
                selected = settings.warpEngine,
                onSelect = vm::setWarpEngine,
                hint = settings.warpEngine.summary,
            )
            Text(
                "Лестница масок: " + settings.warpEngine.maskLadder.joinToString(" → ") { it.title } +
                    " · лимит попыток ${settings.warpEngine.maxVerifyAttempts}, проверок трафика ${settings.warpEngine.traceConfirmations}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = Teal,
                modifier = Modifier.padding(top = 5.dp),
            )
            ChipSelector(
                label = "Выход WARP",
                options = listOf(true to "Избегать Россию", false to "Любой выход"),
                selected = settings.avoidRuExit,
                onSelect = vm::setAvoidRuExit,
                hint = "Российские точки выхода WARP могут сохранять местные блокировки. При включённой опции приложение ищет другой выход, а российский оставляет запасным: если другого выхода нет, поиск ограничивается несколькими секундами и приложение подключается через проверенный российский выход (выход показывается честно). «Любой выход» подключает первый проверенный сервер сразу.",
            )
            ChipSelector(
                label = "Автопереключение при обрыве",
                options = listOf(true to "Вкл", false to "Выкл"),
                selected = settings.autoFailover,
                onSelect = vm::setAutoFailover,
                hint = "Если проверенный трафик перестал идти, приложение само перейдёт на резервный маршрут или подберёт новый сервер.",
            )
            ChipSelector(
                label = "Только проверенные серверы",
                options = listOf(true to "Вкл", false to "Выкл"),
                selected = settings.verifiedOnlyRoutes,
                onSelect = vm::setVerifiedOnlyRoutes,
                hint = "Вкл (рекомендуется): в пул попадают и используются только серверы, которые реально пропустили трафик WARP (warp=on), с паузой на стабильность. Серверы «по рукопожатию» удаляются и не показываются как рабочие. Выкл — разрешает янтарный резерв без проверки трафика.",
            )
            ChipSelector(
                label = "Реакция на обрыв",
                options = FailoverSensitivity.entries.map { it to it.title },
                selected = settings.failoverSensitivity,
                onSelect = vm::setFailoverSensitivity,
                hint = "«Быстро» переключает маршрут раньше, «Терпеливо» — реже реагирует на короткие заминки.",
            )
            ChipSelector(
                label = "Маршрутов в пуле (включая активный)",
                options = (AppSettings.MIN_POOL_SIZE..AppSettings.MAX_POOL_SIZE).map { it to it.toString() },
                selected = settings.poolSize,
                onSelect = vm::setPoolSize,
                hint = "Сколько рабочих WARP-маршрутов помнить: один активный и остальные как резерв для мгновенного переключения.",
            )
            Spacer(Modifier.height(12.dp))
            GhostButton(
                text = "Применить пресет для Telegram",
                onClick = vm::applyTelegramPreset,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            NoticeBox(
                "Если Telegram не открывается через WARP: нажмите пресет выше (IPv4, MTU 1200, DNS Cloudflare, без RU-выхода, быстрый failover), затем переподключите VPN. В режиме «Только выбранные сервисы» убедитесь, что Telegram отмечен. Часть операторов блокирует Telegram по IP даже через зарубежный WARP-выход — тогда поможет только собственный сервер (вкладка «Генератор») или другой конфиг.",
                color = Teal,
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("Маршрутизация")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            ChipSelector(
                label = "Режим маршрутизации",
                options = listOf(AppRoutingMode.ALL to "Весь интернет", AppRoutingMode.SELECTED to "Только выбранные сервисы"),
                selected = settings.routingMode,
                onSelect = vm::setRoutingMode,
                hint = "Android режет трафик по пакетам приложений, а не по доменам. «Только выбранные сервисы» включает только выбранные сервисы (и само приложение), остальные приложения продолжат через обычный интернет.",
            )
            routingPlan.summary.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    routingPlan.summary,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = if (routingPlan.restrictsApps) Teal else TextMuted,
                )
            }
            if (settings.routingMode == AppRoutingMode.SELECTED && "telegram" !in settings.selectedServices) {
                Spacer(Modifier.height(8.dp))
                NoticeBox("Telegram не выбран — его трафик не пойдёт через VPN в этом режиме. Отметьте «Telegram» или нажмите пресет для Telegram выше.", color = Amber)
            }
            if (settings.routingMode == AppRoutingMode.SELECTED) {
                val context = LocalContext.current
                val installedIds = remember { ServiceCatalog.installedServiceIds(context.packageManager) }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Выбранные сервисы (✓ — установлен):",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = TextSecondary,
                )
                ServiceCatalog.presets.forEach { preset ->
                    val selected = settings.selectedServices.contains(preset.id)
                    val installed = preset.id in installedIds
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChoiceChip(
                            text = preset.title + (if (installed) " ✓" else ""),
                            selected = selected,
                            onClick = {
                                val next = if (selected) settings.selectedServices - preset.id
                                else settings.selectedServices + preset.id
                                vm.setSelectedServices(next)
                            },
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (installed) "установлен" else "не установлен",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                            color = if (installed) Teal else TextMuted,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            ChipSelector(
                label = "Автопроверка туннелей",
                options = listOf(true to "Вкл", false to "Выкл"),
                selected = settings.autoTunnelCheck,
                onSelect = vm::setAutoTunnelCheck,
                hint = "Раз в 10 минут проверяет, что активный маршрут WARP по-прежнему несёт трафик, и заменяет мёртвый маршрут новой точкой входа.",
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("Резервные маршруты")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Layers, Teal)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (routePool.isEmpty()) "Пул пока пуст"
                        else "В пуле ${routePool.size} из ${settings.poolSize}",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (settings.verifiedOnlyRoutes) {
                            "Строгий режим: в пуле только маршруты, которые реально пропускали трафик WARP (warp=on). Серверы без подтверждения не используются и удаляются при сбое."
                        } else {
                            "«Трафик проверен» — маршрут реально пропускал трафик; «по рукопожатию» — ответил на пробу и ждёт проверки при переключении."
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                        color = TextSecondary,
                    )
                }
            }
            if (routePool.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                routePool.forEachIndexed { index, route ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    PoolRouteRow(index, route, settings.avoidRuExit)
                }
                Spacer(Modifier.height(12.dp))
                GhostButton(
                    text = "Очистить резервные маршруты",
                    modifier = Modifier.fillMaxWidth(),
                    tint = Rose,
                    borderColor = Rose.copy(alpha = 0.35f),
                    background = Rose.copy(alpha = 0.08f),
                    onClick = vm::clearRoutePool,
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("Обновления")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Download, Lime)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Kolyu4iyVPN ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Обновления приходят из GitHub Releases: приложение проверит новую версию, скачает APK и проверит его контрольную сумму.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                        color = TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = repoInput,
                onValueChange = { value ->
                    repoInput = value.take(120)
                    vm.setUpdateRepo(repoInput)
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Репозиторий GitHub (владелец/репозиторий)", style = MaterialTheme.typography.bodySmall) },
                placeholder = {
                    Text("например, nik01/Kolyu4iyVPN", style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 12.sp))
                },
                leadingIcon = { Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono, fontSize = 13.sp, color = TextPrimary),
                colors = inkFieldColors(),
                shape = RoundedCornerShape(14.dp),
            )
            ChipSelector(
                label = "Проверять автоматически при запуске",
                options = listOf(true to "Вкл", false to "Выкл"),
                selected = settings.autoCheckUpdates,
                onSelect = vm::setAutoCheckUpdates,
            )
            Spacer(Modifier.height(6.dp))
            NeonButton(
                text = if (updateState is UpdateState.Checking) "Проверяем…" else "Проверить обновления",
                icon = Icons.Rounded.Refresh,
                modifier = Modifier.fillMaxWidth(),
                enabled = repoInput.isNotBlank(),
                loading = updateState is UpdateState.Checking,
                onClick = {
                    vm.setUpdateRepo(repoInput)
                    vm.checkForUpdates(manual = true)
                },
            )
            UpdateStatusBlock(
                state = updateState,
                onDownload = vm::downloadUpdate,
                onInstall = vm::installReadyUpdate,
                onRetryCheck = { vm.checkForUpdates(manual = true) },
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("Cloudflare WARP")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Public, Lime)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("WARP-аккаунт", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when {
                            account == null -> "Ещё не зарегистрирован — создастся при первом подключении"
                            account.starter -> "ID ${account.id.take(8)}… · готовый стартовый аккаунт (API WARP был недоступен из сети)"
                            else -> "ID ${account.id.take(8)}… · ${typeLabel(accountType, warpPlus)}"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                        color = TextSecondary,
                    )
                }
                if (warpPlus) {
                    Spacer(Modifier.width(8.dp))
                    Badge("WARP+", Lime)
                }
            }

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it.trim().uppercase(Locale.US).take(26) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Ключ WARP+ (необязательно)", style = MaterialTheme.typography.bodySmall) },
                placeholder = {
                    Text("XXXXXXXX-XXXXXXXX-XXXXXXXX", style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 12.sp))
                },
                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono, fontSize = 13.sp, color = TextPrimary),
                colors = inkFieldColors(),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NeonButton(
                    text = "Применить",
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.weight(1f),
                    enabled = keyInput.isNotBlank(),
                    onClick = {
                        vm.applyWarpPlusKey(keyInput.trim())
                    },
                )
                GhostButton(
                    text = "Убрать ключ",
                    modifier = Modifier.weight(1f),
                    enabled = storedKey != null,
                    onClick = {
                        vm.forgetWarpPlusKey()
                        refresh++
                    },
                )
            }
            if (storedKey != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Сохранённый ключ: ${shortKey(storedKey)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 11.sp),
                    color = TextMuted,
                )
            }
            Spacer(Modifier.height(12.dp))
            NoticeBox(
                "Если мобильный интернет или провайдер блокирует API регистрации Cloudflare, приложение автоматически возьмёт готовый стартовый WARP-аккаунт — подключаться можно сразу, без Wi-Fi. Раз в 15 минут приложение пробует заново зарегистрировать собственный аккаунт; кнопка сброса делает это немедленно.",
                color = Teal,
            )
            Spacer(Modifier.height(12.dp))
            GhostButton(
                text = if (confirmReset) "Нажмите ещё раз, чтобы сбросить" else "Сбросить WARP-аккаунт",
                modifier = Modifier.fillMaxWidth(),
                tint = Rose,
                borderColor = Rose.copy(alpha = if (confirmReset) 0.7f else 0.35f),
                background = Rose.copy(alpha = if (confirmReset) 0.16f else 0.08f),
                onClick = {
                    if (confirmReset) {
                        confirmReset = false
                        vm.resetWarpAccount()
                        keyInput = ""
                        refresh++
                    } else {
                        confirmReset = true
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Сброс удаляет сохранённый аккаунт WARP, ключ WARP+, запомненный маршрут и весь резерв. При следующем подключении приложение попробует зарегистрировать новый аккаунт или возьмёт следующий готовый.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = TextMuted,
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("О приложении")
        Spacer(Modifier.height(8.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Brush.linearGradient(listOf(Lime, Teal))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "K",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = Unbounded, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
                        ),
                        color = Ink,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Kolyu4iyVPN ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Ядро AmneziaWG $awgVersion · libwg-go",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Движки WARP: Steer (расширенный пул точек входа Cloudflare, порты 2408/500/1701/4500, выбор по RTT, лечение пула, обход российских выходов и двойное подтверждение трафика), AmneziaWG 2.0, QUIC/HTTPS, STUN/WebRTC, DNS, SIP, HEAVY и чистый WireGuard без обфускации. Все движки работают через libwg-go и честную проверку трафика warp=on.",
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            NoticeBox(
                "Приложение для личного использования. Бесплатный WARP предоставляет Cloudflare; скорость и доступность зависят от вашего оператора связи. Приватные ключи хранятся только на устройстве.",
                color = Amber,
            )
            Spacer(Modifier.height(14.dp))
            SectionTitle("Открытый исходный код")
            Spacer(Modifier.height(6.dp))
            Text(
                "AmneziaWG for Android — Apache-2.0\nByeByeRKN (alexus282) — Apache-2.0, фрагменты кода\nSteer (splify2/steer) — GPL-3.0, идея стратегии WARP-движка (Kotlin-реализация, не встроенное C-ядро)\nШрифты Manrope, Unbounded, JetBrains Mono — SIL OFL 1.1",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 17.sp),
                color = TextMuted,
            )
        }
        Spacer(Modifier.height(6.dp))
    }
}

// ------------------------------------------------------------------ update status

@Composable
private fun UpdateStatusBlock(
    state: UpdateState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onRetryCheck: () -> Unit,
) {
    when (state) {
        UpdateState.Idle -> {
            Spacer(Modifier.height(10.dp))
            Text(
                "Укажите репозиторий и нажмите «Проверить обновления». Для установки Android попросит разрешить установку приложений из этого источника.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = TextMuted,
            )
        }
        UpdateState.Checking -> {
            Spacer(Modifier.height(10.dp))
            Text("Проверяем релизы на GitHub…", style = MaterialTheme.typography.bodySmall, color = Teal)
        }
        is UpdateState.UpToDate -> {
            Spacer(Modifier.height(10.dp))
            NoticeBox("Установлена последняя версия ${state.versionName}.", color = Lime)
        }
        is UpdateState.Available -> {
            Spacer(Modifier.height(12.dp))
            NoticeBox(
                "Доступно обновление ${state.info.displayVersion} · ${formatUpdateSize(state.info.sizeBytes)}",
                color = Lime,
            )
            UpdateReleaseNotes(state.info)
            Spacer(Modifier.height(10.dp))
            NeonButton(
                text = "Скачать и установить",
                icon = Icons.Rounded.Download,
                modifier = Modifier.fillMaxWidth(),
                onClick = onDownload,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (state.info.sha256 != null) "SHA-256 релиза будет проверен после загрузки."
                else "Релиз не содержит SHA-256 — файл будет проверен только по размеру.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = TextMuted,
            )
        }
        is UpdateState.Downloading -> {
            Spacer(Modifier.height(12.dp))
            NoticeBox("Загрузка обновления ${state.info.displayVersion}… ${state.percent}%", color = Teal)
        }
        is UpdateState.Ready -> {
            Spacer(Modifier.height(12.dp))
            NoticeBox(
                "Обновление ${state.info.displayVersion} скачано" +
                    if (state.info.sha256 != null) " · SHA-256 проверен" else "",
                color = Lime,
            )
            Spacer(Modifier.height(10.dp))
            NeonButton(
                text = "Установить обновление",
                icon = Icons.Rounded.Download,
                modifier = Modifier.fillMaxWidth(),
                onClick = onInstall,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Если установка не началась, разрешите установку неизвестных приложений для Kolyu4iyVPN в настройках Android и нажмите кнопку ещё раз.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = TextMuted,
            )
        }
        is UpdateState.Failed -> {
            Spacer(Modifier.height(12.dp))
            NoticeBox(state.message, color = Rose)
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Попробовать снова",
                icon = Icons.Rounded.Refresh,
                modifier = Modifier.fillMaxWidth(),
                tint = Rose,
                borderColor = Rose.copy(alpha = 0.35f),
                background = Rose.copy(alpha = 0.08f),
                onClick = onRetryCheck,
            )
        }
    }
}

@Composable
private fun UpdateReleaseNotes(info: UpdateInfo) {
    val notes = info.releaseNotes.trim()
    if (notes.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    Text(
        notes.take(700) + if (notes.length > 700) "…" else "",
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
        color = TextSecondary,
    )
}

private fun formatUpdateSize(bytes: Long): String =
    if (bytes <= 0L) "размер неизвестен" else String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))

// ------------------------------------------------------------------ setting widgets

@Composable
private fun <T> ChipSelector(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    hint: String? = null,
) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, title) ->
                ChoiceChip(
                    text = title,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                )
            }
        }
        if (hint != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = TextMuted,
            )
        }
    }
}

@Composable
private fun PoolRouteRow(index: Int, route: RememberedRoute, avoidRu: Boolean) {
    val accent = when {
        index == 0 -> Lime
        avoidRu && route.isRuExit -> Amber
        else -> Teal
    }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Badge("${index + 1}", accent)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                route.endpoint,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            val details = buildList {
                add(if (index == 0) "активный" else "резерв")
                add(if (route.verified) "трафик проверен" else "по рукопожатию")
                route.maskId.takeIf { it.isNotBlank() }?.let { add(it.uppercase(Locale.US)) }
                route.exitColo?.takeIf { it.isNotBlank() }?.let { add(it) }
                route.exitCountry?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (route.pingMs > 0) add("${route.pingMs} мс")
            }.joinToString(" · ")
            Text(
                details,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = TextMuted,
            )
        }
    }
}

@Composable
private fun KeyValueRow(key: String, value: String, mono: Boolean = false, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            key,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            modifier = Modifier.width(112.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (mono) JetBrainsMono else Manrope,
                fontSize = if (mono) 11.sp else 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = valueColor,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun typeLabel(accountType: String, warpPlus: Boolean): String = when {
    warpPlus -> "WARP+ активен"
    accountType.isBlank() || accountType == "free" -> "бесплатный тариф"
    else -> "тариф $accountType"
}

private fun shortKey(key: String): String =
    if (key.length <= 10) key else key.take(4) + "…" + key.takeLast(4)
