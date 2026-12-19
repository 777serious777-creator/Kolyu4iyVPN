package com.kolyu4iy.vpn.ui.sheets

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.core.Profile
import com.kolyu4iy.vpn.core.VpnStatus
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.ui.colorFor
import com.kolyu4iy.vpn.ui.components.Badge
import com.kolyu4iy.vpn.ui.components.GhostButton
import com.kolyu4iy.vpn.ui.components.GlassCard
import com.kolyu4iy.vpn.ui.components.IconTile
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.SheetHeader
import com.kolyu4iy.vpn.ui.copyPlain
import com.kolyu4iy.vpn.ui.iconFor
import com.kolyu4iy.vpn.ui.theme.Amber
import com.kolyu4iy.vpn.ui.theme.JetBrainsMono
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.Sky
import com.kolyu4iy.vpn.ui.theme.Teal
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary

@Composable
fun ProfilesSheet(
    vm: MainViewModel,
    onClose: () -> Unit,
    onOpenGenerator: () -> Unit,
    onOpenImport: () -> Unit,
) {
    val context = LocalContext.current
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val activeId by vm.activeId.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val active = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SheetHeader("Профили", "Нажмите на профиль, чтобы подключиться", onClose)
        Spacer(Modifier.height(16.dp))

        if (profiles.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
                IconTile(Icons.Rounded.Layers, Sky, size = 48.dp)
                Spacer(Modifier.height(12.dp))
                Text("Пока нет профилей", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Создайте конфигурацию WARP в одно нажатие, сгенерируйте конфиг для своего сервера или импортируйте готовый .conf.",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = TextSecondary,
                )
            }
            Spacer(Modifier.height(16.dp))
            NeonButton(
                text = "Создать WARP и подключить",
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onClose()
                    vm.generateWarpAndConnect(vm.prefs.warpEngine, null)
                },
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(
                    text = "Свой сервер", icon = Icons.Rounded.Code,
                    modifier = Modifier.weight(1f), onClick = onOpenGenerator,
                )
                GhostButton(
                    text = "Импорт .conf", icon = Icons.Rounded.Description,
                    modifier = Modifier.weight(1f), onClick = onOpenImport,
                )
            }
        } else {
            profiles.forEach { profile ->
                val isActive = profile.id == active?.id
                ProfileRow(
                    profile = profile,
                    isActive = isActive,
                    status = status,
                    onConnect = {
                        if (!(isActive && (status as? VpnStatus.Connected)?.profileId == profile.id)) {
                            vm.connect(profile)
                        }
                        onClose()
                    },
                    onDelete = { vm.deleteProfile(profile) },
                    onCopyConfig = {
                        context.copyPlain("Kolyu4iyVPN config", profile.config)
                        vm.message("Конфигурация «${profile.name}» скопирована")
                    },
                    onCopySnippet = profile.serverSnippet?.let { snippet ->
                        {
                            context.copyPlain("Kolyu4iyVPN server", snippet)
                            vm.message("Сниппет для сервера скопирован")
                        }
                    },
                )
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton(
                    text = "Генератор", icon = Icons.Rounded.AutoAwesome,
                    modifier = Modifier.weight(1f), onClick = onOpenGenerator,
                )
                GhostButton(
                    text = "Импорт", icon = Icons.Rounded.Description,
                    modifier = Modifier.weight(1f), onClick = onOpenImport,
                )
            }
        }
    }
}

@Composable
private fun ProfileRow(
    profile: Profile,
    isActive: Boolean,
    status: VpnStatus,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
    onCopyConfig: () -> Unit,
    onCopySnippet: (() -> Unit)?,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val connected = status is VpnStatus.Connected && status.profileId == profile.id

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        corner = 20.dp,
        background = if (isActive) listOf(Color(0xFF172A2C), Color(0xFF0C1822)) else listOf(Color(0xFF15213B), Color(0xFF0C1527)),
        border = if (isActive) listOf(Lime.copy(alpha = 0.45f), Lime.copy(alpha = 0.08f))
        else listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f)),
        contentPadding = PaddingValues(14.dp),
        onClick = if (confirmDelete) null else onConnect,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(iconFor(profile.kind), colorFor(profile.kind))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (connected) {
                        Spacer(Modifier.width(8.dp))
                        val verified = (status as? VpnStatus.Connected)?.verified == true
                        if (verified) Badge("В СЕТИ", Lime) else Badge("НЕТ ТРАФИКА", Amber)
                    } else if (isActive) {
                        Spacer(Modifier.width(8.dp))
                        Badge("АКТИВЕН", Teal)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    profile.endpoint,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 11.sp),
                    color = Teal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val meta = buildString {
                    append(profile.obfuscationSummary)
                    profile.pingMs?.let { if (it > 0) append(" · $it мс") }
                }
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
        Spacer(Modifier.height(4.dp))
        if (confirmDelete) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Удалить профиль?",
                    style = MaterialTheme.typography.bodySmall,
                    color = Rose,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Отмена", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                }
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) {
                    Text("Удалить", color = Rose, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold))
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RowAction(Icons.Rounded.ContentCopy, "Копировать конфиг", onCopyConfig)
                if (onCopySnippet != null) {
                    RowAction(Icons.Rounded.Code, "Копировать сниппет для сервера", onCopySnippet)
                }
                Spacer(Modifier.weight(1f))
                RowAction(Icons.Rounded.Delete, "Удалить профиль", { confirmDelete = true }, tint = Rose.copy(alpha = 0.85f))
            }
        }
    }
}

@Composable
private fun RowAction(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = TextMuted) {
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
    }
}
