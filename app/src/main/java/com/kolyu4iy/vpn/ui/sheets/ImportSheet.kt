package com.kolyu4iy.vpn.ui.sheets

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kolyu4iy.vpn.MainViewModel
import com.kolyu4iy.vpn.ui.components.GhostButton
import com.kolyu4iy.vpn.ui.components.NeonButton
import com.kolyu4iy.vpn.ui.components.NoticeBox
import com.kolyu4iy.vpn.ui.components.SheetHeader
import com.kolyu4iy.vpn.ui.components.inkFieldColors
import com.kolyu4iy.vpn.ui.readClipboard
import com.kolyu4iy.vpn.ui.theme.JetBrainsMono
import com.kolyu4iy.vpn.ui.theme.Manrope
import com.kolyu4iy.vpn.ui.theme.Rose
import com.kolyu4iy.vpn.ui.theme.Teal
import com.kolyu4iy.vpn.ui.theme.TextMuted
import com.kolyu4iy.vpn.ui.theme.TextPrimary
import com.kolyu4iy.vpn.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val MAX_IMPORT_BYTES = 64 * 1024

@Composable
fun ImportSheet(vm: MainViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            reading = true
            error = null
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            readLimited(input, MAX_IMPORT_BYTES)
                        } ?: throw IllegalArgumentException("Не удалось открыть файл")
                    }
                }
                reading = false
                loaded.onSuccess { content ->
                    text = content
                    error = null
                    if (name.isBlank()) {
                        val display = runCatching {
                            context.contentResolver.query(
                                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                            )?.use { cursor ->
                                if (cursor.moveToFirst()) cursor.getString(0) else null
                            }
                        }.getOrNull()
                        name = display?.substringBeforeLast('.')?.take(40).orEmpty()
                    }
                }.onFailure { error = it.message ?: "Не удалось прочитать файл" }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        SheetHeader("Импорт конфигурации", "Вставьте .conf (AmneziaWG/WireGuard) или ссылки vless/vmess/ss/trojan/hy2 / подписку", onClose)
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Название профиля (необязательно)", style = MaterialTheme.typography.bodySmall) },
            placeholder = { Text("например, Домашний сервер", style = MaterialTheme.typography.bodySmall) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = Manrope, color = TextPrimary),
            colors = inkFieldColors(),
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton(
                text = "Из буфера",
                icon = Icons.Rounded.ContentPaste,
                modifier = Modifier.weight(1f),
                onClick = {
                    val clip = context.readClipboard()?.trim()
                    if (clip.isNullOrEmpty()) {
                        error = "Буфер обмена пуст"
                    } else {
                        text = clip
                        error = null
                    }
                },
            )
            GhostButton(
                text = if (reading) "Читаем…" else "Из файла",
                icon = Icons.Rounded.FolderOpen,
                modifier = Modifier.weight(1f),
                enabled = !reading,
                onClick = {
                    runCatching { picker.launch(arrayOf("*/*")) }
                        .onFailure { error = "На устройстве не найдено приложение для выбора файлов" }
                },
            )
        }
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                error = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Конфиг / ссылка / подписка", style = MaterialTheme.typography.bodySmall) },
            placeholder = {
                Text(
                    "[Interface] ...\nили vless://... / vmess://... / ss://... / trojan://... / hysteria2://...\nили base64-подписка",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono, fontSize = 12.sp, lineHeight = 18.sp),
                )
            },
            minLines = 8,
            maxLines = 14,
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = JetBrainsMono, fontSize = 12.sp, lineHeight = 18.sp, color = TextPrimary,
            ),
            colors = inkFieldColors(),
            shape = RoundedCornerShape(14.dp),
        )

        error?.let {
            Spacer(Modifier.height(10.dp))
            NoticeBox(text = it, color = Rose)
        }

        Spacer(Modifier.height(16.dp))
        NeonButton(
            text = "Импортировать и подключить",
            icon = Icons.Rounded.Bolt,
            modifier = Modifier.fillMaxWidth(),
            enabled = !reading,
            onClick = {
                val failure = vm.importConfigOrLinks(text, name, connectNow = true)
                if (failure == null) onClose() else error = failure
            },
        )
        Spacer(Modifier.height(8.dp))
        GhostButton(
            text = "Только сохранить",
            modifier = Modifier.fillMaxWidth(),
            enabled = !reading,
            onClick = {
                val failure = vm.importConfigOrLinks(text, name, connectNow = false)
                if (failure == null) onClose() else error = failure
            },
        )

        Spacer(Modifier.height(14.dp))
        NoticeBox(
            "WG/AmneziaWG конфиги подключаются встроенным движком. Ссылки vless/vmess/ss/trojan/hysteria2 и подписки сохраняются в профилях для управления/копирования; их in-app подключение требует встроенного Xray/Sing-box ядра (в этой сборке не bundled).",
            color = Teal,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Поддерживаются: .conf AmneziaWG/WireGuard, ссылки vless/vmess/ss/trojan/hysteria2/hy2, base64-подписки.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal),
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun readLimited(input: InputStream, limit: Int): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
        if (out.size() > limit) throw IllegalArgumentException("Файл слишком большой (максимум 64 КБ)")
    }
    return out.toString("UTF-8")
}
