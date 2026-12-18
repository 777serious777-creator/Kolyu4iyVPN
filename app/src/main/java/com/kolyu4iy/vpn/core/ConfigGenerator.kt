package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.Masks
import com.kolyu4iy.vpn.core.awg.QuicMask
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.Key
import org.amnezia.awg.crypto.KeyFormatException
import org.amnezia.awg.crypto.KeyPair
import java.io.BufferedReader
import java.io.StringReader
import java.util.Locale

enum class PacketMask(val id: String, val title: String) {
    NONE("none", "Без маски"),
    QUIC("quic", "QUIC / HTTPS"),
    STUN("stun", "STUN / WebRTC"),
    DNS("dns", "DNS-запрос"),
    SIP("sip", "SIP / телефония");

    companion object {
        fun fromId(id: String?): PacketMask = entries.firstOrNull { it.id == id } ?: NONE
    }
}

/** Everything needed to generate a client configuration for an AmneziaWG/WireGuard server. */
data class CustomServerRequest(
    val name: String = "",
    val host: String = "",
    val port: Int = 51820,
    val serverPublicKey: String = "",
    val presharedKey: String = "",
    val address: String = "10.8.0.2/32",
    val dns: String = "1.1.1.1, 1.0.0.1",
    val mtu: Int = 1280,
    val jc: Int = 4,
    val jmin: Int = 40,
    val jmax: Int = 70,
    val s1: Int = 0,
    val s2: Int = 0,
    val h1: Long = 1,
    val h2: Long = 2,
    val h3: Long = 3,
    val h4: Long = 4,
    val mask: PacketMask = PacketMask.QUIC,
    val sni: String? = null,
)

data class GeneratedCustomConfig(
    val config: String,
    val endpoint: String,
    val clientPublicKey: String,
    val serverSnippet: String,
    val obfuscationSummary: String,
)

data class ParsedImportedConfig(
    val endpoint: String,
    val host: String,
    val port: Int,
    val obfuscationSummary: String,
)

object ConfigGenerator {

    /** Validates and inspects a wg-quick/AmneziaWG `.conf` without modifying it. */
    @Throws(Exception::class)
    fun parseImported(text: String): ParsedImportedConfig {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n').trim() + "\n"
        require(normalized.contains("[Interface]", ignoreCase = true)) { "В конфигурации нет секции [Interface]" }
        require(normalized.contains("[Peer]", ignoreCase = true)) { "В конфигурации нет секции [Peer]" }
        val config = Config.parse(BufferedReader(StringReader(normalized)))
        val peer = config.peers.firstOrNull() ?: throw IllegalArgumentException("В конфигурации нет пира [Peer]")
        val endpoint = peer.endpoint.orElse(null) ?: throw IllegalArgumentException("В секции [Peer] не указан Endpoint")
        return ParsedImportedConfig(
            endpoint = endpoint.toString(),
            host = endpoint.host,
            port = endpoint.port,
            obfuscationSummary = describeObfuscation(normalized),
        )
    }

    fun describeObfuscation(config: String): String {
        fun value(key: String): String? = config.lines()
            .firstOrNull { it.substringBefore('=').trim().equals(key, ignoreCase = true) }
            ?.substringAfter('=')?.trim()
        val jc = value("Jc")
        val i1 = value("I1")
        val i2 = value("I2")
        return when {
            jc != null && i2 != null -> "AmneziaWG 2.0 · Jc $jc · I1–I5"
            jc != null && i1 != null -> "Jc $jc · I1-маска"
            jc != null -> "AmneziaWG · Jc $jc"
            i1 != null -> "AmneziaWG · I1-маска"
            else -> "WireGuard / AmneziaWG"
        }
    }

    /**
     * Builds a client configuration and the matching server-side snippet. Keys are generated on
     * the device. The server must know [GeneratedCustomConfig.clientPublicKey] and use the same
     * obfuscation parameters, otherwise the handshake will not complete.
     */
    fun generateCustom(request: CustomServerRequest): GeneratedCustomConfig {
        val host = request.host.trim().removePrefix("[").removeSuffix("]")
        require(host.isNotEmpty()) { "Укажите адрес сервера" }
        require(!host.any { it.isWhitespace() } && "://" !in host && "/" !in host) { "Адрес сервера указан неверно" }
        require(request.port in 1..65535) { "Порт должен быть от 1 до 65535" }

        val endpointHost = if (':' in host) "[$host]" else host
        val endpoint = "$endpointHost:${request.port}"

        val serverKey = parseKey(request.serverPublicKey, "Публичный ключ сервера")
        val preShared = request.presharedKey.trim().takeIf { it.isNotEmpty() }?.let { parseKey(it, "PresharedKey") }

        val address = request.address.trim()
        require(address.isNotEmpty()) { "Укажите адрес клиента, например 10.8.0.2/32" }
        val dns = request.dns.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        require(dns.isNotEmpty()) { "Укажите хотя бы один DNS-сервер" }
        dns.forEach {
            val ok = runCatching { java.net.InetAddress.getByName(it) }.isSuccess && (it.count { c -> c == '.' } == 3 || ':' in it)
            require(ok) { "DNS «$it» указан неверно" }
        }
        require(request.mtu in 576..1500) { "MTU должен быть от 576 до 1500" }

        require(request.jc in 0..128) { "Jc должен быть от 0 до 128" }
        if (request.jc > 0) {
            require(request.jmin in 0..1279) { "Jmin должен быть от 0 до 1279" }
            require(request.jmax in (request.jmin + 1)..1280) { "Jmax должен быть больше Jmin и не больше 1280" }
        }
        require(request.s1 in 0..1132 && request.s2 in 0..1132) { "S1 и S2 должны быть от 0 до 1132" }
        require(request.s1 + 56 != request.s2) { "S2 не должен быть равен S1 + 56" }
        val headers = listOf(request.h1, request.h2, request.h3, request.h4)
        headers.forEach { require(it in 1..0x7FFFFFFFL) { "H1–H4 должны быть положительными 32-битными числами" } }
        require(headers.distinct().size == 4) { "H1, H2, H3 и H4 должны различаться" }

        val i1 = when (request.mask) {
            PacketMask.NONE -> null
            PacketMask.QUIC -> QuicMask.build(request.sni?.takeIf { it.isNotBlank() } ?: QuicMask.randomSni())
            PacketMask.STUN -> Masks.stunBindingRequest()
            PacketMask.DNS -> Masks.dnsQuery()
            PacketMask.SIP -> Masks.sipOptions().toByteArray()
        }

        val keyPair = KeyPair()
        val privateKey = keyPair.privateKey.toBase64()
        val publicKey = keyPair.publicKey.toBase64()

        val clientLines = mutableListOf<String>()
        clientLines += "[Interface]"
        clientLines += "PrivateKey = $privateKey"
        clientLines += "Address = $address"
        clientLines += "DNS = ${dns.joinToString(", ")}"
        clientLines += "MTU = ${request.mtu}"
        val obfuscation = obfuscationLines(
            jc = request.jc, jmin = request.jmin, jmax = request.jmax,
            s1 = request.s1, s2 = request.s2,
            h1 = request.h1, h2 = request.h2, h3 = request.h3, h4 = request.h4,
            i1Hex = i1?.let { hex(it) },
        )
        clientLines += obfuscation
        clientLines += ""
        clientLines += "[Peer]"
        clientLines += "PublicKey = ${serverKey.toBase64()}"
        if (preShared != null) clientLines += "PresharedKey = ${preShared.toBase64()}"
        clientLines += "AllowedIPs = 0.0.0.0/0, ::/0"
        clientLines += "Endpoint = $endpoint"
        clientLines += "PersistentKeepalive = 25"
        val configText = clientLines.joinToString("\n") + "\n"

        // Fail early with a readable error if the native parser rejects the generated text.
        Config.parse(BufferedReader(StringReader(configText)))

        val serverSnippet = buildString {
            appendLine("# 1. Добавьте в секцию [Interface] сервера:")
            obfuscation.forEach { appendLine(it) }
            appendLine()
            appendLine("# 2. Добавьте в секцию [Peer] на сервере для этого клиента:")
            appendLine("PublicKey = $publicKey")
            if (preShared != null) appendLine("PresharedKey = ${preShared.toBase64()}")
            appendLine("AllowedIPs = 10.8.0.2/32, fd00::2/128")
            append("# После изменений перезапустите интерфейс AmneziaWG на сервере.")
        }

        val summary = buildString {
            if (request.jc > 0) append("Jc ${request.jc} · ") else if (i1 == null) append("WireGuard · ")
            if (i1 != null) append(request.mask.title) else if (request.jc > 0) append("AWG")
            if (request.s1 != 0 || request.s2 != 0) append(" · S1/S2")
        }.trim().trimEnd('·').trim()

        return GeneratedCustomConfig(
            config = configText,
            endpoint = endpoint,
            clientPublicKey = publicKey,
            serverSnippet = serverSnippet,
            obfuscationSummary = summary.ifEmpty { "WireGuard" },
        )
    }

    private fun obfuscationLines(
        jc: Int, jmin: Int, jmax: Int, s1: Int, s2: Int,
        h1: Long, h2: Long, h3: Long, h4: Long, i1Hex: String?,
    ): List<String> = buildList {
        if (jc > 0) {
            add("Jc = $jc")
            add("Jmin = $jmin")
            add("Jmax = $jmax")
        }
        val nonDefaultHeaders = !(s1 == 0 && s2 == 0 && h1 == 1L && h2 == 2L && h3 == 3L && h4 == 4L)
        if (jc > 0 || nonDefaultHeaders || i1Hex != null) {
            add("S1 = $s1")
            add("S2 = $s2")
            add("H1 = $h1")
            add("H2 = $h2")
            add("H3 = $h3")
            add("H4 = $h4")
        }
        if (i1Hex != null) add("I1 = <b 0x$i1Hex>")
    }

    private fun parseKey(raw: String, label: String): Key {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "$label не указан" }
        return try {
            Key.fromBase64(trimmed)
        } catch (e: KeyFormatException) {
            throw IllegalArgumentException("$label должен быть корректным base64-ключом (44 символа)")
        }
    }

    private fun hex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(digits[(b.toInt() shr 4) and 0xf]).append(digits[b.toInt() and 0xf])
        return sb.toString()
    }

    /** Formats a handshake key for display without leaking too much of it. */
    fun shortKey(key: String): String =
        if (key.length <= 14) key else key.take(6) + "…" + key.takeLast(4)

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes Б"
        val units = arrayOf("КБ", "МБ", "ГБ", "ТБ")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (value >= 100) String.format(Locale.US, "%.0f %s", value, units[unit])
        else String.format(Locale.US, "%.1f %s", value, units[unit])
    }
}
