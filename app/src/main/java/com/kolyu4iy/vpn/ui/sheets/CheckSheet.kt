package com.kolyu4iy.vpn.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.core.ExitInfo
import com.kolyu4iy.vpn.core.probe.CheckReport
import com.kolyu4iy.vpn.core.probe.CheckTone
import com.kolyu4iy.vpn.core.probe.CheckVerdicts
import com.kolyu4iy.vpn.core.probe.EndpointProbe
import com.kolyu4iy.vpn.core.probe.TargetCheck
import com.kolyu4iy.vpn.core.probe.ProbeTargets
import com.kolyu4iy.vpn.ui.components.GlassCard
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.SheetHeader
import com.kolyu4iy.vpn.ui.components.inkFieldColors
import com.kolyu4iy.vpn.ui.theme.Amber
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary

@Composable
fun CheckSheet(vm: MainViewModel, onClose: () -> Unit) {
    val report by vm.checkReport.collectAsStateWithLifecycle()
    var customInput by rememberSaveable { mutableStateOf("") }
    val customTarget = remember(customInput) { ProbeTargets.parseCustom(customInput) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SheetHeader("Проверка", "Куда пойдёт запрос · проверка через туннель и напрямую", onClose)
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = customInput,
            onValueChange = { customInput = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Свой домен или IP", style = MaterialTheme.typography.bodySmall) },
            placeholder = {
                Text("например, example.com или 1.2.3.4", style = MaterialTheme.typography.bodySmall)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors = inkFieldColors(),
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(10.dp))
        NeonButton(
            text = if (customTarget != null) "Проверить выбранный + стандартные" else "Проверить всё",
            onClick = { vm.runCheck(customTarget) },
        )
        Spacer(Modifier.height(18.dp))

        report?.let { CheckReportContent(report = it) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CheckReportContent(report: CheckReport) {
    val viaExit = report.exit.viaTunnel
    val directExit = report.exit.direct

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
    ) {
        Text(
            if (report.vpnConnected) "VPN включён" else "VPN выключен",
            style = MaterialTheme.typography.titleSmall,
            color = if (report.vpnConnected) Lime else TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Выход через туннель: " + (viaExit?.let { exitInfoText(it) } ?: "нет"),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = TextSecondary,
        )
        Text(
            "Выход напрямую: " + (directExit?.let { exitInfoText(it) } ?: "нет"),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Проверено: ${report.targets.size + (if (report.custom != null) 1 else 0)} целей",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = TextMuted,
        )
    }

    report.targets.forEach { tc -> TargetRow(tc = tc) }
    report.custom?.let { TargetRow(tc = it) }
}

private fun exitInfoText(exit: ExitInfo): String {
    val parts = buildList {
        if (exit.ip.isNotBlank()) add("IP ${exit.ip}")
        if (exit.colo.isNotBlank()) add(exit.colo)
        if (exit.loc.isNotBlank()) add(exit.loc)
    }
    return parts.joinToString(" · ")
}

@Composable
private fun TargetRow(tc: TargetCheck) {
    val verdict = CheckVerdicts.of(tc)
    val toneColor = when (verdict.tone) {
        CheckTone.GOOD -> Lime
        CheckTone.WARN -> Amber
        CheckTone.BAD -> Rose
        CheckTone.NEUTRAL -> TextSecondary
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tc.target.host,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                verdict.text,
                style = MaterialTheme.typography.labelSmall,
                color = toneColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(2.dp))
        val via = tc.viaTunnel
        val direct = tc.direct
        if (via != null || direct != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ProbeLine(label = "туннель", probe = via)
                ProbeLine(label = "прямо", probe = direct)
            }
        }
    }
}

@Composable
private fun ProbeLine(label: String, probe: EndpointProbe?) {
    val style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp)
    if (probe == null) {
        Text("$label: не проверено", style = style, color = TextMuted)
        return
    }
    val text = if (probe.reachable) {
        "${label}: отвечает · ${probe.ms} мс" +
            probe.httpCode?.let { " · HTTP $it" } +
            probe.note?.let { " · $it" }
    } else {
        "${label}: нет"
    }
    Text(text, style = style, color = if (probe.reachable) Lime else Rose)
}
