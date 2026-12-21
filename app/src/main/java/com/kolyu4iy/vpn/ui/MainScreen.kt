package com.kolyu4iy.vpn.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolyu4iy.vpn.BuildConfig
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.MessageKind
import com.kolyu4iy.vpn.UiEvent
import com.kolyu4iy.vpn.core.ConfigGenerator
import com.kolyu4iy.vpn.core.Profile
import com.kolyu4iy.vpn.core.ProfileKind
import com.kolyu4iy.vpn.core.Traffic
import com.kolyu4iy.vpn.core.VpnStatus
import com.kolyu4iy.vpn.core.update.UpdateState
import com.kolyu4iy.vpn.ui.components.Badge
import com.kolyu4iy.vpn.ui.components.GhostButton
import com.kolyu4iy.vpn.ui.components.GlassCard
import com.kolyu4iy.vpn.ui.components.IconTile
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.PowerButton
import com.kolyu4iy.vpn.ui.components.QuickTile
import com.kolyu4iy.vpn.ui.sheets.CheckSheet
import com.kolyu4iy.vpn.ui.sheets.GeneratorSheet
import com.kolyu4iy.vpn.ui.sheets.ImportSheet
import com.kolyu4iy.vpn.ui.sheets.ProfilesSheet
import com.kolyu4iy.vpn.ui.sheets.SettingsSheet
import com.kolyu4iy.vpn.ui.sheets.WebConfigSheet
import com.kolyu4iy.vpn.ui.theme.Amber
import com.kolyu4iy.vpn.ui.theme.Ink
import com.kolyu4iy.vpn.ui.theme.JetBrainsMono
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.Sky
import com.kolyu4iy.vpn.ui.theme.Teal
import com.kolyu4iy.vpn.ui.theme.Violet
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary
import com.kolyu4iy.vpn.ui.theme.Unbounded
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private enum class MainSheet { Profiles, Generator, Import, Settings, Check, WebConfig }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val status by vm.status.collectAsStateWithLifecycle()
    val traffic by vm.traffic.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val activeId by vm.activeId.collectAsStateWithLifecycle()
    val warpPlus by vm.warpPlus.collectAsStateWithLifecycle()
    val routePool by vm.routePool.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val activeProfile = remember(profiles, activeId) {
        profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
    }
    val backupCount = (routePool.size - 1).coerceAtLeast(0)

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<MainSheet?>(null) }

    // ---- APK update installation (permission + FileProvider intent) ----
    var pendingInstallFile by remember { mutableStateOf<File?>(null) }
    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val file = pendingInstallFile
        pendingInstallFile = null
        if (file != null) {
            if (canInstallPackages(context)) {
                launchApkInstall(context, file)?.let { vm.message(it, MessageKind.ERROR) }
            } else {
                vm.message(
                    "Разрешение на установку обновлений не выдано. Разрешите установку из этого источника и нажмите «Установить» ещё раз.",
                    MessageKind.ERROR,
                )
            }
        }
    }

    // ---- VPN consent + notification permission (Android 13+) ----
    var pendingVpnIntent by remember { mutableStateOf<Intent?>(null) }
    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        vm.onVpnPermissionResult(result.resultCode == Activity.RESULT_OK)
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        pendingVpnIntent?.let { vpnPermissionLauncher.launch(it) }
        pendingVpnIntent = null
    }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            if (event is UiEvent.RequestVpnPermission) {
                val needsNotification = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
                if (needsNotification) {
                    pendingVpnIntent = event.intent
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    vpnPermissionLauncher.launch(event.intent)
                }
            }
        }
    }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.Message -> scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(event.text, duration = SnackbarDuration.Short)
                }
                is UiEvent.InstallUpdate -> {
                    val file = event.file
                    if (canInstallPackages(context)) {
                        launchApkInstall(context, file)?.let { vm.message(it, MessageKind.ERROR) }
                    } else {
                        pendingInstallFile = file
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            "package:${context.packageName}".toUri(),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { installPermissionLauncher.launch(intent) }.onFailure { error ->
                            pendingInstallFile = null
                            vm.message(
                                "Не удалось открыть настройки разрешения установки: ${error.message ?: "ошибка"}",
                                MessageKind.ERROR,
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        AuroraBackground(status)
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.systemBars,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = Color(0xFF17243F),
                        contentColor = TextPrimary,
                        actionColor = Lime,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(10.dp),
                    )
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopBar(warpPlus = warpPlus, onSettings = { sheet = MainSheet.Settings })
                Spacer(Modifier.height(12.dp))
                StatusPill(status)
                UpdateBanner(
                    state = updateState,
                    onDownload = vm::downloadUpdate,
                    onInstall = vm::installReadyUpdate,
                )
                PowerSection(
                    status = status,
                    activeProfile = activeProfile,
                    onPower = vm::onPowerClick,
                    onRetry = vm::retryLast,
                    onDismiss = vm::dismissError,
                )
                Spacer(Modifier.height(12.dp))
                ProfileCard(
                    profile = activeProfile,
                    status = status,
                    backupCount = backupCount,
                    onClick = { sheet = MainSheet.Profiles },
                )
                Spacer(Modifier.height(12.dp))
                StatsRow(status = status, traffic = traffic, fallbackPing = activeProfile?.pingMs)
                Spacer(Modifier.height(12.dp))
                QuickActions(
                    profileCount = profiles.size,
                    onProfiles = { sheet = MainSheet.Profiles },
                    onGenerate = { sheet = MainSheet.Generator },
                    onImport = { sheet = MainSheet.Import },
                    onCheck = { sheet = MainSheet.Check },
                )
                Spacer(Modifier.height(12.dp))
                WebGeneratorCard(onOpen = { sheet = MainSheet.WebConfig })
                Spacer(Modifier.height(18.dp))
                TunnelActions(
                    status = status,
                    onRestart = vm::restartTunnels,
                    onChangeEntry = vm::changeEntryPoints,
                    onNewKeys = vm::newWarpKeys,
                )
                Spacer(Modifier.height(18.dp))
                Footer(vm)
                Spacer(Modifier.height(20.dp))
            }
        }

        val currentSheet = sheet
        if (currentSheet != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { sheet = null },
                sheetState = sheetState,
                containerColor = Color(0xFF0C1528),
                contentColor = TextPrimary,
                scrimColor = Color(0xCC03060D),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.22f)) },
            ) {
                when (currentSheet) {
                    MainSheet.Profiles -> ProfilesSheet(
                        vm = vm,
                        onClose = { sheet = null },
                        onOpenGenerator = { sheet = MainSheet.Generator },
                        onOpenImport = { sheet = MainSheet.Import },
                    )
                    MainSheet.Generator -> GeneratorSheet(vm = vm, onClose = { sheet = null })
                    MainSheet.Import -> ImportSheet(vm = vm, onClose = { sheet = null })
                    MainSheet.Settings -> SettingsSheet(vm = vm, onClose = { sheet = null })
                    MainSheet.Check -> CheckSheet(vm = vm, onClose = { sheet = null })
                    MainSheet.WebConfig -> WebConfigSheet(vm = vm, onClose = { sheet = null })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ background

@Composable
private fun AuroraBackground(status: VpnStatus) {
    val connected = status is VpnStatus.Connected
    val verified = (status as? VpnStatus.Connected)?.verified == true
    val busy = status is VpnStatus.Preparing || status is VpnStatus.Disconnecting
    val error = status is VpnStatus.Failed
    val accent = when {
        connected && verified -> Lime
        connected -> Amber
        busy -> Teal
        error -> Rose
        else -> Color(0xFF5B8CFF)
    }
    val transition = rememberInfiniteTransition(label = "aurora")
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "phase",
    )
    val strength by animateFloatAsState(if (connected) 1f else 0.65f, label = "strength")

    Canvas(Modifier.fillMaxSize()) {
        drawRect(brush = Brush.verticalGradient(listOf(Color(0xFF0A1124), Ink, Color(0xFF05070F))))

        val topCenter = Offset(size.width * (0.88f + 0.08f * phase), size.height * (0.08f + 0.04f * phase))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.22f * strength), Teal.copy(alpha = 0.06f * strength), Color.Transparent),
                center = topCenter,
                radius = size.width * 0.9f,
            ),
            radius = size.width * 0.9f,
            center = topCenter,
        )

        val leftCenter = Offset(size.width * (0.02f - 0.04f * phase), size.height * 0.58f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF3B5BFF).copy(alpha = 0.15f), Color.Transparent),
                center = leftCenter,
                radius = size.width * 0.75f,
            ),
            radius = size.width * 0.75f,
            center = leftCenter,
        )

        // Faint dot grid gives the ink background some texture.
        val step = 34.dp.toPx()
        var y = step * 0.5f
        while (y < size.height) {
            var x = step * 0.5f
            while (x < size.width) {
                drawCircle(color = Color.White.copy(alpha = 0.035f), radius = 1.1.dp.toPx(), center = Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

// ------------------------------------------------------------------ top bar

@Composable
private fun TopBar(warpPlus: Boolean, onSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Kolyu4iy",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    ),
                    color = TextPrimary,
                )
                Text(
                    "VPN",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    ),
                    color = Lime,
                )
            }
            Text(
                "AmneziaWG · обфускация трафика",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (warpPlus) {
            Badge("WARP+", Lime)
            Spacer(Modifier.width(8.dp))
        }
        IconButton(
            onClick = onSettings,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = "Настройки", tint = TextPrimary, modifier = Modifier.size(21.dp))
        }
    }
}

// ------------------------------------------------------------------ status + power

@Composable
private fun StatusPill(status: VpnStatus) {
    val (label, color) = when (status) {
        is VpnStatus.Connected -> if (status.verified) "ЗАЩИЩЕНО" to Lime else "ТРАФИК НЕ ПРОВЕРЕН" to Amber
        is VpnStatus.Disconnected -> "НЕ ПОДКЛЮЧЕНО" to TextSecondary
        is VpnStatus.Preparing -> "ПОДКЛЮЧЕНИЕ" to Teal
        is VpnStatus.Disconnecting -> "ОТКЛЮЧЕНИЕ" to Amber
        is VpnStatus.Failed -> "ОШИБКА" to Rose
    }
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(color.copy(alpha = 0.12f), shape)
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .padding(horizontal = 15.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulsingDot(
            color = color,
            pulsing = status is VpnStatus.Connected || status is VpnStatus.Preparing,
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp), color = color)
    }
}

@Composable
private fun PulsingDot(color: Color, pulsing: Boolean) {
    val transition = rememberInfiniteTransition(label = "dot")
    val alpha by transition.animateFloat(
        initialValue = 1f, targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "dotAlpha",
    )
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = if (pulsing) alpha else 1f))
    )
}

@Composable
private fun PowerSection(
    status: VpnStatus,
    activeProfile: Profile?,
    onPower: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val connected = status is VpnStatus.Connected
    val verified = (status as? VpnStatus.Connected)?.verified == true
    val busy = status is VpnStatus.Preparing || status is VpnStatus.Disconnecting
    val error = status is VpnStatus.Failed
    val since = (status as? VpnStatus.Connected)?.since

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connected, since) {
        while (connected) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        PowerButton(
            connected = connected,
            degraded = connected && !verified,
            busy = busy,
            error = error,
            onClick = onPower,
            buttonSize = 238.dp,
        )
        when (status) {
            is VpnStatus.Connected -> {
                val elapsed = (now - status.since).coerceAtLeast(0)
                val accent = if (status.verified) Lime else Amber
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        formatDuration(elapsed),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                        ),
                        color = accent,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (status.verified) "Трафик зашифрован · ${status.endpoint}"
                    else "Рукопожатие прошло · трафик не подтверждён",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            is VpnStatus.Preparing -> {
                Text(
                    status.stage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Teal,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.heightIn(min = 44.dp).padding(horizontal = 8.dp),
                )
            }
            is VpnStatus.Disconnecting -> {
                Text(
                    "Отключаем туннель…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Amber,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.heightIn(min = 44.dp),
                )
            }
            is VpnStatus.Failed -> {
                Spacer(Modifier.height(4.dp))
                ErrorCard(message = status.message, onRetry = onRetry, onDismiss = onDismiss)
            }
            is VpnStatus.Disconnected -> {
                Text(
                    if (activeProfile == null) "Одно нажатие — создадим WARP-конфиг и подключимся"
                    else "Нажмите, чтобы подключиться",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.heightIn(min = 44.dp),
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        background = listOf(Rose.copy(alpha = 0.18f), Rose.copy(alpha = 0.06f)),
        border = listOf(Rose.copy(alpha = 0.45f), Rose.copy(alpha = 0.12f)),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = Rose, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = Color(0xFFFFD5DC),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                text = "Повторить", onClick = onRetry, icon = Icons.Rounded.Refresh,
                modifier = Modifier.weight(1f), tint = Rose, borderColor = Rose.copy(alpha = 0.4f),
                background = Rose.copy(alpha = 0.08f),
            )
            GhostButton(
                text = "Скрыть", onClick = onDismiss,
                modifier = Modifier.weight(1f), tint = TextSecondary,
            )
        }
    }
}

// ------------------------------------------------------------------ profile card

internal fun iconFor(kind: ProfileKind): ImageVector = when (kind) {
    ProfileKind.WARP -> Icons.Rounded.Bolt
    ProfileKind.CUSTOM -> Icons.Rounded.Router
    ProfileKind.IMPORTED -> Icons.Rounded.Description
    ProfileKind.LINK -> Icons.Rounded.Link
}

internal fun colorFor(kind: ProfileKind): Color = when (kind) {
    ProfileKind.WARP -> Lime
    ProfileKind.CUSTOM -> Teal
    ProfileKind.IMPORTED -> Sky
    ProfileKind.LINK -> Amber
}

@Composable
private fun ProfileCard(profile: Profile?, status: VpnStatus, backupCount: Int, onClick: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        if (profile == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.AutoAwesome, Lime)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Профиль ещё не создан", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Приложение само зарегистрирует бесплатный WARP, подберёт маскировку и сервер. Или добавьте свой сервер во вкладке «Генератор».",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = TextSecondary,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextMuted)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(iconFor(profile.kind), colorFor(profile.kind))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("АКТИВНЫЙ ПРОФИЛЬ", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.width(8.dp))
                        Badge(profile.kind.label, colorFor(profile.kind))
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        profile.endpoint,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 11.sp),
                        color = Teal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        profile.obfuscationSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = "Открыть профили", tint = TextMuted)
            }
            if (status is VpnStatus.Connected && status.profileId == profile.id) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val exit = status.exit
                    val verifiedWarp = status.isWarp && status.verified
                    val (dotColor, text) = when {
                        !status.isWarp -> Teal to "Туннель активен · рукопожатие прошло"
                        verifiedWarp && exit?.warp == true -> Lime to "Выход: ${exit.ip} · ${exit.colo} (${exit.loc}) · WARP"
                        verifiedWarp && exit != null -> Amber to "Выход: ${exit.ip} · ${exit.colo} (${exit.loc}) · не WARP"
                        verifiedWarp -> Lime to "Трафик идёт через WARP"
                        else -> Amber to "Рукопожатие есть, но трафик через туннель не идёт"
                    }
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 11.sp),
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (status.isWarp && (backupCount > 0 || status.verified)) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = if (backupCount > 0) Teal else TextMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            if (backupCount > 0) {
                                "Автопереключение: в запасе ещё $backupCount ${routeWord(backupCount)}"
                            } else {
                                "Запасных маршрутов пока нет — при обрыве подберём новый"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = if (backupCount > 0) Teal else TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ stats

@Composable
private fun StatsRow(status: VpnStatus, traffic: Traffic, fallbackPing: Long?) {
    val ping = (status as? VpnStatus.Connected)?.pingMs ?: fallbackPing
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatCard(
            modifier = Modifier.weight(1f), icon = Icons.Rounded.ArrowDownward, tint = Teal,
            label = "Принято", value = ConfigGenerator.formatBytes(traffic.rxBytes),
        )
        StatCard(
            modifier = Modifier.weight(1f), icon = Icons.Rounded.ArrowUpward, tint = Lime,
            label = "Отправлено", value = ConfigGenerator.formatBytes(traffic.txBytes),
        )
        StatCard(
            modifier = Modifier.weight(1f), icon = Icons.Rounded.Speed, tint = Sky,
            label = "Пинг", value = if (ping != null && ping > 0) "$ping мс" else "—",
        )
    }
}

@Composable
private fun StatCard(modifier: Modifier, icon: ImageVector, tint: Color, label: String, value: String) {
    GlassCard(
        modifier = modifier,
        corner = 20.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 13.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            ),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = TextMuted, maxLines = 1)
    }
}

// ------------------------------------------------------------------ quick actions + footer

@Composable
private fun QuickActions(
    profileCount: Int,
    onProfiles: () -> Unit,
    onGenerate: () -> Unit,
    onImport: () -> Unit,
    onCheck: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickTile(
            icon = Icons.Rounded.Layers, title = "Профили",
            caption = if (profileCount == 0) "пока пусто" else "$profileCount сохранено",
            tint = Sky, onClick = onProfiles,
        )
        QuickTile(
            icon = Icons.Rounded.AutoAwesome, title = "Генератор", caption = "WARP и свой сервер",
            tint = Lime, onClick = onGenerate,
        )
        QuickTile(
            icon = Icons.Rounded.Description, title = "Импорт", caption = "файл .conf",
            tint = Teal, onClick = onImport,
        )
        QuickTile(
            icon = Icons.Rounded.Search, title = "Проверка", caption = "Куда пойдёт запрос",
            tint = Violet, onClick = onCheck,
        )
    }
}

@Composable
private fun WebGeneratorCard(onOpen: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Sky, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Web-генератор WARP", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    "Готовый конфиг с warp-generation-config (как на сайте) + настройки",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = TextMuted,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        androidx.compose.material3.OutlinedButton(
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text("Открыть web-генератор")
        }
    }
}

/** Steer-like tunnel actions: restart all tunnels, change entry points, regenerate keys. */
@Composable
private fun TunnelActions(
    status: VpnStatus,
    onRestart: () -> Unit,
    onChangeEntry: () -> Unit,
    onNewKeys: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Router, Teal)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Туннели и действия",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Text(
                    "Перезапустить туннели · сменить точки входа · новые ключи",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        GhostButton(
            text = "Перезапустить туннели",
            onClick = onRestart,
            icon = Icons.Rounded.Refresh,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Сменить точки входа",
            onClick = onChangeEntry,
            icon = Icons.Rounded.SwapHoriz,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Новые ключи",
            onClick = onNewKeys,
            icon = Icons.Rounded.Autorenew,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Footer(vm: MainViewModel) {
    val version by vm.awgVersion.collectAsStateWithLifecycle()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Ядро AmneziaWG $version · libwg-go",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = TextMuted,
        )
        Text(
            "Kolyu4iyVPN ${com.kolyu4iy.vpn.BuildConfig.VERSION_NAME} · для личного использования",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = TextMuted.copy(alpha = 0.75f),
        )
    }
}

// ------------------------------------------------------------------ in-app update banner

@Composable
private fun UpdateBanner(
    state: UpdateState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {
    when (state) {
        is UpdateState.Available -> UpdateBannerCard(
            title = "Доступно обновление ${state.info.displayVersion}",
            subtitle = "Нажмите, чтобы скачать APK с GitHub и установить поверх текущей версии.",
            accent = Lime,
            buttonText = "Скачать",
            onClick = onDownload,
        )
        is UpdateState.Downloading -> UpdateBannerCard(
            title = "Загрузка обновления ${state.info.displayVersion}… ${state.percent}%",
            subtitle = "Файл проверяется по SHA-256 перед установкой.",
            accent = Teal,
            buttonText = "${state.percent}%",
            onClick = null,
        )
        is UpdateState.Ready -> UpdateBannerCard(
            title = "Обновление ${state.info.displayVersion} готово",
            subtitle = if (state.info.sha256 != null) "SHA-256 проверен · нажмите, чтобы установить" else "Нажмите, чтобы установить",
            accent = Lime,
            buttonText = "Установить",
            onClick = onInstall,
        )
        else -> Unit
    }
}

@Composable
private fun UpdateBannerCard(
    title: String,
    subtitle: String,
    accent: Color,
    buttonText: String,
    onClick: (() -> Unit)?,
) {
    Spacer(Modifier.height(10.dp))
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        border = listOf(accent.copy(alpha = 0.38f), accent.copy(alpha = 0.10f)),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Download, accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = TextSecondary,
                )
            }
            Spacer(Modifier.width(8.dp))
            Badge(buttonText, accent)
        }
    }
}

private fun routeWord(count: Int): String {
    val mod10 = count % 10
    val mod100 = count % 100
    return when {
        mod10 == 1 && mod100 != 11 -> "маршрут"
        mod10 in 2..4 && mod100 !in 12..14 -> "маршрута"
        else -> "маршрутов"
    }
}

// ------------------------------------------------------------------ update installation helpers

private fun canInstallPackages(context: Context): Boolean =
    context.packageManager.canRequestPackageInstalls()

/** Fires the Android package-installer for [file] through our FileProvider. Returns an error text on failure. */
private fun launchApkInstall(context: Context, file: File): String? = try {
    val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    null
} catch (e: Exception) {
    "Не удалось запустить установку APK: ${e.message ?: "нет приложения для установки"}"
}
