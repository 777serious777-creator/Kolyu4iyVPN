package com.kolyu4iy.vpn.ui.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.core.AppSettings
import com.kolyu4iy.vpn.core.DnsPreset
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.ui.components.GlassCard
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.SheetHeader
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary

@Composable
fun WebConfigSheet(vm: MainViewModel, onClose: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SheetHeader(
            title = "Web-генератор WARP",
            subtitle = "Аккаунт из источника warp-generation-config (сторонний сервис) + проверенный подбор сервера выбранным движком. Настройки применяются перед получением.",
            onClose = onClose,
        )

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("DNS", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            DnsPreset.entries.forEach { preset ->
                OptionRow(
                    title = preset.title,
                    subtitle = preset.servers.joinToString(", "),
                    selected = settings.dns == preset,
                    onClick = { vm.setDns(preset) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("MTU", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            AppSettings.MTU_OPTIONS.forEach { mtu ->
                val label = if (mtu == AppSettings.MTU_AUTO) "Авто (1280 → 1200 → 1100)" else mtu.toString()
                OptionRow(
                    title = label,
                    subtitle = if (mtu == 1200 || mtu == 1160) "Часто помогает Telegram/нестабильным сетям" else "",
                    selected = settings.mtu == mtu,
                    onClick = { vm.setMtu(mtu) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Движок и маскировка", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            WarpEngine.entries.forEach { engine ->
                OptionRow(
                    title = engine.title,
                    subtitle = engine.summary,
                    selected = settings.warpEngine == engine,
                    onClick = { vm.setWarpEngine(engine) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text("Сеть", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            OptionRow(
                title = if (settings.ipv6) "IPv4 + IPv6" else "Только IPv4",
                subtitle = if (settings.ipv6) "Оба адреса внутри туннеля" else "Рекомендуется при проблемах с Telegram/сетью",
                selected = true,
                onClick = { vm.setIpv6(!settings.ipv6) },
            )
            Text(
                "Нажмите, чтобы переключить режим IPv6.",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = TextMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Spacer(Modifier.height(16.dp))
        NeonButton(
            text = "Получить конфиг и подключить",
            onClick = {
                onClose()
                vm.importWarpFromWebGenerator()
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))
        Text(
            "Источник аккаунта: публичные worker-эндпоинты warp-generation-config (сторонний сервис). Подбор сервера и проверка трафика выполняются на устройстве; если web-источник недоступен, приложение автоматически перейдёт на встроенный WARP.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = TextMuted,
        )
    }
}

@Composable
private fun OptionRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        color = if (selected) Lime.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                color = if (selected) Lime else TextPrimary,
            )
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp), color = TextSecondary)
            }
        }
    }
}
