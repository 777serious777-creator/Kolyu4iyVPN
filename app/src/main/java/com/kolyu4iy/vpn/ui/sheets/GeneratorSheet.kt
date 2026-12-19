package com.kolyu4iy.vpn.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.core.CustomServerRequest
import com.kolyu4iy.vpn.core.GeneratedCustomConfig
import com.kolyu4iy.vpn.core.PacketMask
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.ui.components.ChoiceChip
import com.kolyu4iy.vpn.ui.components.GhostButton
import com.kolyu4iy.vpn.ui.components.GlassCard
import com.kolyu4iy.vpn.ui.components.IconTile
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.NoticeBox
import com.kolyu4iy.vpn.ui.components.SectionTitle
import com.kolyu4iy.vpn.ui.components.SheetHeader
import com.kolyu4iy.vpn.ui.components.inkFieldColors
import com.kolyu4iy.vpn.ui.copyPlain
import com.kolyu4iy.vpn.ui.theme.Amber
import com.kolyu4iy.vpn.ui.theme.JetBrainsMono
import com.kolyu4iy.vpn.ui.theme.Lime
import com.kolyu4iy.vpn.ui.theme.Manrope
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.Teal
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary

@Composable
fun GeneratorSheet(vm: MainViewModel, onClose: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    LaunchedEffect(tab) { scroll.scrollTo(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .verticalScroll(scroll),
    ) {
        SheetHeader("Генератор", "AmneziaWG-конфигурация за пару секунд", onClose)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("WARP · бесплатно", selected = tab == 0, onClick = { tab = 0 })
            ChoiceChip("Свой сервер", selected = tab == 1, onClick = { tab = 1 })
        }
        Spacer(Modifier.height(16.dp))
        if (tab == 0) WarpTab(vm, onClose) else CustomTab(vm, onClose)
    }
}

// ------------------------------------------------------------------ WARP tab

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WarpTab(vm: MainViewModel, onClose: () -> Unit) {
    var engineId by rememberSaveable { mutableStateOf(WarpEngine.STEER.id) }
    var sni by rememberSaveable { mutableStateOf("") }
    val engine = WarpEngine.fromId(engineId)

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        background = listOf(Color(0xFF17291F), Color(0xFF0B1622)),
        border = listOf(Lime.copy(alpha = 0.35f), Lime.copy(alpha = 0.06f)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Bolt, Lime)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Бесплатный WARP от Cloudflare", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    "Без своего сервера и ручной регистрации",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Приложение зарегистрирует устройство (или возьмёт сохранённый аккаунт), соберёт конфиг под выбранный движок, найдёт доступный сервер WARP и сразу подключится. Приватный ключ создаётся на устройстве и никуда не отправляется.",
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = TextSecondary,
        )
    }

    Spacer(Modifier.height(18.dp))
    SectionTitle("Движок и маскировка")
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WarpEngine.entries.forEach { item ->
            ChoiceChip(
                text = item.shortTitle,
                selected = item.id == engine.id,
                onClick = { engineId = item.id },
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    NoticeBox(text = engine.summary, color = Teal)
    Spacer(Modifier.height(8.dp))
    Text(
        "Лестница масок: " + engine.maskLadder.joinToString(" → ") { it.title },
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
        color = TextMuted,
    )

    if (engine.supportsSni) {
        Spacer(Modifier.height(14.dp))
        FormField(
            value = sni,
            onValueChange = { sni = it.trim() },
            label = "SNI для QUIC-маски (необязательно)",
            modifier = Modifier.fillMaxWidth(),
            placeholder = "например, yandex.ru",
            supporting = "Если оставить пустым, выберется популярный сайт случайно",
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done,
        )
    }

    Spacer(Modifier.height(18.dp))
    SectionTitle("Что произойдёт")
    Spacer(Modifier.height(10.dp))
    StepRow("1", "Аккаунт WARP: регистрация нового или использование сохранённого")
    Spacer(Modifier.height(8.dp))
    StepRow("2", "Подбор сервера и маскировки движком ${engine.title}: ${engine.maskLadder.joinToString(" → ") { it.shortTitle }}")
    Spacer(Modifier.height(8.dp))
    StepRow(
        "3",
        if (engine.traceConfirmations > 1) {
            "Подключение через libwg-go и ${engine.traceConfirmations} последовательные проверки, что трафик реально идёт через WARP (warp=on)"
        } else {
            "Подключение через libwg-go и проверка, что трафик реально идёт через WARP (warp=on)"
        },
    )

    Spacer(Modifier.height(20.dp))
    NeonButton(
        text = "Сгенерировать и подключить",
        icon = Icons.Rounded.AutoAwesome,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            onClose()
            vm.generateWarpAndConnect(engine, sni.trim().ifEmpty { null })
        },
    )
    Spacer(Modifier.height(10.dp))
    androidx.compose.material3.OutlinedButton(
        onClick = {
            onClose()
            vm.importWarpFromWebGenerator()
        },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    ) {
        Text("Взять конфиг из web-генератора (warp-generation-config)")
    }
    Text(
        "Первый запуск может занять до минуты: регистрация WARP и проверка серверов. Доступность WARP зависит от вашего оператора связи.",
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
        color = TextMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun StepRow(number: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(Lime.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                color = Lime,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
            color = TextSecondary,
            modifier = Modifier.weight(1f),
        )
    }
}

// ------------------------------------------------------------------ custom server tab

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomTab(vm: MainViewModel, onClose: () -> Unit) {
    val context = LocalContext.current

    var name by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("51820") }
    var serverKey by rememberSaveable { mutableStateOf("") }
    var psk by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("10.8.0.2/32") }
    var dns by rememberSaveable { mutableStateOf("1.1.1.1, 1.0.0.1") }
    var mtu by rememberSaveable { mutableStateOf("1280") }

    var maskId by rememberSaveable { mutableStateOf(PacketMask.QUIC.id) }
    var sni by rememberSaveable { mutableStateOf("") }

    var advanced by rememberSaveable { mutableStateOf(false) }
    var jc by rememberSaveable { mutableStateOf("4") }
    var jmin by rememberSaveable { mutableStateOf("40") }
    var jmax by rememberSaveable { mutableStateOf("70") }
    var s1 by rememberSaveable { mutableStateOf("0") }
    var s2 by rememberSaveable { mutableStateOf("0") }
    var h1 by rememberSaveable { mutableStateOf("1") }
    var h2 by rememberSaveable { mutableStateOf("2") }
    var h3 by rememberSaveable { mutableStateOf("3") }
    var h4 by rememberSaveable { mutableStateOf("4") }

    var error by remember { mutableStateOf<String?>(null) }
    var showConfig by remember { mutableStateOf(false) }
    var generated by remember { mutableStateOf<Pair<CustomServerRequest, GeneratedCustomConfig>?>(null) }

    val mask = PacketMask.fromId(maskId)

    fun generate() {
        val request = try {
            CustomServerRequest(
                name = name,
                host = host,
                port = port.trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Порт должен быть числом от 1 до 65535"),
                serverPublicKey = serverKey,
                presharedKey = psk,
                address = address,
                dns = dns,
                mtu = mtu.trim().toIntOrNull() ?: throw IllegalArgumentException("MTU должен быть числом"),
                jc = jc.intOr("Jc"),
                jmin = jmin.intOr("Jmin"),
                jmax = jmax.intOr("Jmax"),
                s1 = s1.intOr("S1"),
                s2 = s2.intOr("S2"),
                h1 = h1.longOr("H1"),
                h2 = h2.longOr("H2"),
                h3 = h3.longOr("H3"),
                h4 = h4.longOr("H4"),
                mask = PacketMask.fromId(maskId),
                sni = sni.trim().ifEmpty { null },
            )
        } catch (e: IllegalArgumentException) {
            error = e.message ?: "Проверьте введённые значения"
            return
        }
        vm.generateCustom(request)
            .onSuccess {
                generated = request to it
                showConfig = false
                error = null
            }
            .onFailure { error = it.message ?: "Не удалось сгенерировать конфигурацию" }
    }

    SectionTitle("Сервер")
    Spacer(Modifier.height(8.dp))
    FormField(
        value = host, onValueChange = { host = it.trim() },
        label = "Адрес сервера (IP или домен)", modifier = Modifier.fillMaxWidth(),
        placeholder = "vpn.example.com", keyboardType = KeyboardType.Uri,
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FormField(
            value = name, onValueChange = { name = it },
            label = "Название профиля", modifier = Modifier.weight(1f), placeholder = "Мой сервер",
        )
        FormField(
            value = port, onValueChange = { port = it.filter { ch -> ch.isDigit() }.take(5) },
            label = "Порт", modifier = Modifier.width(96.dp), keyboardType = KeyboardType.Number,
        )
    }
    Spacer(Modifier.height(8.dp))
    FormField(
        value = serverKey, onValueChange = { serverKey = it.trim() },
        label = "Публичный ключ сервера", modifier = Modifier.fillMaxWidth(),
        placeholder = "44 символа base64", mono = true,
    )
    Spacer(Modifier.height(8.dp))
    FormField(
        value = psk, onValueChange = { psk = it.trim() },
        label = "PresharedKey (необязательно)", modifier = Modifier.fillMaxWidth(), mono = true,
    )

    Spacer(Modifier.height(18.dp))
    SectionTitle("Клиент в туннеле")
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FormField(
            value = address, onValueChange = { address = it.trim() },
            label = "Адрес клиента", modifier = Modifier.weight(1f), placeholder = "10.8.0.2/32", mono = true,
        )
        FormField(
            value = mtu, onValueChange = { mtu = it.filter { ch -> ch.isDigit() }.take(4) },
            label = "MTU", modifier = Modifier.width(92.dp), keyboardType = KeyboardType.Number,
        )
    }
    Spacer(Modifier.height(8.dp))
    FormField(
        value = dns, onValueChange = { dns = it },
        label = "DNS через запятую", modifier = Modifier.fillMaxWidth(),
        placeholder = "1.1.1.1, 1.0.0.1", mono = true,
    )

    Spacer(Modifier.height(18.dp))
    SectionTitle("Маскировка AmneziaWG")
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PacketMask.entries.forEach { item ->
            ChoiceChip(
                text = item.title,
                selected = item.id == mask.id,
                onClick = { maskId = item.id },
            )
        }
    }
    if (mask == PacketMask.QUIC) {
        Spacer(Modifier.height(10.dp))
        FormField(
            value = sni, onValueChange = { sni = it.trim() },
            label = "SNI для QUIC-маски (необязательно)", modifier = Modifier.fillMaxWidth(),
            placeholder = "yandex.ru", keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done,
        )
    }

    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { advanced = !advanced }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Расширенные параметры",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (advanced) "Свернуть" else "Jc, S1/S2, H1–H4",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Icon(
            imageVector = if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = TextMuted,
        )
    }
    if (advanced) {
        Spacer(Modifier.height(4.dp))
        NoticeBox(
            "Сервер должен использовать те же Jc/Jmin/Jmax, S1/S2, H1–H4 и I1. По умолчанию — заголовки 1–4 как у WireGuard и лёгкий junk-пресет.",
            color = Amber,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(jc, { jc = it }, "Jc", Modifier.weight(1f))
            NumberField(jmin, { jmin = it }, "Jmin", Modifier.weight(1f))
            NumberField(jmax, { jmax = it }, "Jmax", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(s1, { s1 = it }, "S1", Modifier.weight(1f))
            NumberField(s2, { s2 = it }, "S2", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(h1, { h1 = it }, "H1", Modifier.weight(1f))
            NumberField(h2, { h2 = it }, "H2", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(h3, { h3 = it }, "H3", Modifier.weight(1f))
            NumberField(h4, { h4 = it }, "H4", Modifier.weight(1f))
        }
    }

    error?.let {
        Spacer(Modifier.height(12.dp))
        NoticeBox(text = it, color = Rose)
    }

    Spacer(Modifier.height(16.dp))
    NeonButton(
        text = "Сгенерировать конфигурацию",
        icon = Icons.Rounded.Bolt,
        modifier = Modifier.fillMaxWidth(),
        onClick = { generate() },
    )

    generated?.let { (request, result) ->
        Spacer(Modifier.height(20.dp))
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            background = listOf(Color(0xFF13291F), Color(0xFF0B1622)),
            border = listOf(Teal.copy(alpha = 0.40f), Teal.copy(alpha = 0.06f)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.CheckCircle, Teal)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Конфигурация готова", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${result.endpoint} · ${result.obfuscationSummary}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Публичный ключ клиента — добавьте его в [Peer] на сервере:",
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                result.clientPublicKey,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 12.sp),
                color = Teal,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(
                    text = "Копировать конфиг", icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        context.copyPlain("Kolyu4iyVPN config", result.config)
                        vm.message("Конфигурация скопирована")
                    },
                )
                GhostButton(
                    text = "Для сервера", icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        context.copyPlain("Kolyu4iyVPN server", result.serverSnippet)
                        vm.message("Сниппет для сервера скопирован")
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            NoticeBox(
                "Чтобы подключение заработало, сервер должен знать публичный ключ клиента и использовать те же параметры маскировки. Готовый сниппет — на кнопке «Для сервера».",
                color = Amber,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showConfig = !showConfig }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Показать текст конфигурации",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (showConfig) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextMuted,
                )
            }
            if (showConfig) {
                val previewShape = RoundedCornerShape(14.dp)
                SelectionContainer {
                    Text(
                        text = result.config,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMono, fontSize = 11.sp, lineHeight = 17.sp,
                        ),
                        color = TextSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(previewShape)
                            .background(Color(0xFF070D1A), previewShape)
                            .border(1.dp, Color.White.copy(alpha = 0.08f), previewShape)
                            .padding(12.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            NeonButton(
                text = "Сохранить и подключить",
                icon = Icons.Rounded.Bolt,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onClose()
                    vm.saveAndConnectCustom(request, result)
                },
            )
            Spacer(Modifier.height(8.dp))
            GhostButton(
                text = "Только сохранить",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    vm.saveCustomOnly(request, result)
                    onClose()
                },
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Text(
        "Ключи создаются на устройстве. Конфигурация заработает только с сервером, на котором добавлен публичный ключ клиента и совпадают параметры AmneziaWG.",
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
        color = TextMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun NumberField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier) {
    FormField(
        value = value,
        onValueChange = { onValueChange(it.filter { ch -> ch.isDigit() }.take(10)) },
        label = label,
        modifier = modifier,
        mono = true,
        keyboardType = KeyboardType.Number,
    )
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    mono: Boolean = false,
    supporting: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        placeholder = placeholder?.let {
            { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        supportingText = supporting?.let {
            {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = TextMuted,
                )
            }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            fontFamily = if (mono) JetBrainsMono else Manrope,
            fontSize = if (mono) 13.sp else 14.sp,
            color = TextPrimary,
        ),
        colors = inkFieldColors(),
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
    )
}

private fun String.intOr(field: String): Int =
    trim().toIntOrNull() ?: throw IllegalArgumentException("Поле $field должно быть целым числом")

private fun String.longOr(field: String): Long =
    trim().toLongOrNull() ?: throw IllegalArgumentException("Поле $field должно быть целым числом")

