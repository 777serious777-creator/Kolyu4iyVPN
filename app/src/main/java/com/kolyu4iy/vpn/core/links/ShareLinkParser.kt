package com.kolyu4iy.vpn.core.links

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

enum class LinkProtocol(val label: String, val schemes: List<String>) {
    VLESS("VLESS", listOf("vless")),
    VMESS("VMess", listOf("vmess")),
    SHADOWSOCKS("Shadowsocks", listOf("ss")),
    TROJAN("Trojan", listOf("trojan")),
    HYSTERIA2("Hysteria2", listOf("hysteria2", "hy2")),
    WIREGUARD("WireGuard", listOf("wg")),
    UNKNOWN("Ссылка", emptyList());

    companion object {
        fun fromScheme(scheme: String?): LinkProtocol {
            val s = scheme?.lowercase().orEmpty()
            return entries.firstOrNull { p -> p.schemes.any { it == s } } ?: UNKNOWN
        }
    }
}

data class ParsedLink(
    val protocol: LinkProtocol,
    val name: String,
    val host: String,
    val port: Int?,
    val original: String,
)

object ShareLinkParser {
    fun parse(line: String): ParsedLink? {
        val raw = line.trim().trim('\uFEFF')
        if (raw.isBlank() || raw.startsWith("#")) return null
        val scheme = raw.substringBefore("://", missingDelimiterValue = "").lowercase()
        val protocol = LinkProtocol.fromScheme(scheme)
        if (protocol == LinkProtocol.UNKNOWN && !raw.contains("://")) return null
        return when (protocol) {
            LinkProtocol.VMESS -> parseVmess(raw)
            else -> parseUriLike(raw, protocol)
        }
    }

    fun parseSubscription(text: String): List<ParsedLink> {
        val decoded = decodeMaybeBase64(text.trim())
        return decoded.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { parse(it) }
            .toList()
    }

    fun decodeMaybeBase64(text: String): String {
        val compact = text.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        if (compact.contains("://")) return text
        val bytes = runCatching { Base64.getUrlDecoder().decode(padBase64(compact)) }
            .recoverCatching { Base64.getDecoder().decode(compact) }
            .getOrNull() ?: return text
        val decoded = runCatching { String(bytes, StandardCharsets.UTF_8) }.getOrNull() ?: return text
        return if (decoded.contains("://") || decoded.contains("ps")) decoded else text
    }

    private fun padBase64(value: String): String {
        val rem = value.length % 4
        return if (rem == 0) value else value + "=".repeat(4 - rem)
    }

    private fun parseVmess(raw: String): ParsedLink? {
        val payload = raw.substringAfter("://", "")
        if (payload.isBlank()) return null
        val jsonText = runCatching {
            String(Base64.getUrlDecoder().decode(padBase64(payload.trim())), StandardCharsets.UTF_8)
        }.recoverCatching {
            String(Base64.getDecoder().decode(payload.trim()), StandardCharsets.UTF_8)
        }.getOrNull() ?: return parseUriLike(raw, LinkProtocol.VMESS)
        val host = jsonField(jsonText, "add")
        val port = jsonField(jsonText, "port").toIntOrNull()
        val name = jsonField(jsonText, "ps").ifBlank { host.ifBlank { "VMess" } }
        return ParsedLink(LinkProtocol.VMESS, name, host, port, raw)
    }

    private fun jsonField(json: String, key: String): String {
        val regex = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(?:\"([^\"]*)\"|([0-9]+))")
        val m = regex.find(json) ?: return ""
        return (m.groups[1]?.value ?: m.groups[2]?.value ?: "").trim()
    }

    private fun parseUriLike(raw: String, protocol: LinkProtocol): ParsedLink? {
        return runCatching {
            val uri = URI(raw)
            val host = uri.host?.trim().orEmpty().ifBlank {
                raw.substringAfter("@", "").substringBefore(":").substringBefore("/").substringBefore("?")
            }
            val port = if (uri.port > 0) uri.port else null
            val fragment = uri.fragment?.let { decode(it) }?.trim().orEmpty()
            val name = fragment.ifBlank {
                when {
                    host.isNotBlank() && port != null -> "$host:$port"
                    host.isNotBlank() -> host
                    else -> protocol.label
                }
            }
            ParsedLink(protocol, name, host, port, raw)
        }.getOrNull() ?: runCatching {
            val after = raw.substringAfter("://")
            val host = after.substringAfter("@").substringBefore(":").substringBefore("/").substringBefore("?")
            val name = decode(raw.substringAfter("#", "")).ifBlank { host.ifBlank { protocol.label } }
            ParsedLink(protocol, name, host, null, raw)
        }.getOrNull()
    }

    private fun decode(value: String): String = runCatching {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }.getOrDefault(value)
}
