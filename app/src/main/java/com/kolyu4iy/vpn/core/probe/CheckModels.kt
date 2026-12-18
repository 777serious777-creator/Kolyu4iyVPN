package com.kolyu4iy.vpn.core.probe

import com.kolyu4iy.vpn.core.ExitInfo

/** A host that the diagnostics screen can probe (standard or user-entered). */
data class ProbeTarget(val host: String, val url: String)

/** Outcome of one HTTPS reachability probe. */
data class EndpointProbe(
    val reachable: Boolean,
    val ms: Long,
    val httpCode: Int? = null,
    val note: String? = null,
)

/** One target probed through the VPN tunnel (null when VPN is off) and directly. */
data class TargetCheck(
    val target: ProbeTarget,
    val viaTunnel: EndpointProbe? = null,
    val direct: EndpointProbe? = null,
)

/** Where Cloudflare saw traffic leaving, via the tunnel and directly. */
data class ExitCheck(
    val viaTunnel: ExitInfo?,
    val direct: ExitInfo?,
)

/** Full report of one "Проверить всё" / custom-target run. */
data class CheckReport(
    val ranAt: Long,
    val vpnConnected: Boolean,
    val exit: ExitCheck,
    val targets: List<TargetCheck>,
    val custom: TargetCheck? = null,
)

/** Steer-like list of targets for "Куда пойдёт запрос" plus custom domain/IP parsing. */
object ProbeTargets {
    val STANDARD: List<ProbeTarget> = listOf(
        ProbeTarget("youtube.com", "https://www.youtube.com/"),
        ProbeTarget("instagram.com", "https://www.instagram.com/"),
        ProbeTarget("discord.com", "https://discord.com/"),
        ProbeTarget("chatgpt.com", "https://chatgpt.com/"),
        ProbeTarget("gemini.google.com", "https://gemini.google.com/"),
        ProbeTarget("speedtest.net", "https://www.speedtest.net/"),
        ProbeTarget("telegram.org", "https://telegram.org/"),
        ProbeTarget("api.telegram.org", "https://api.telegram.org/"),
        ProbeTarget("t.me", "https://t.me/"),
        ProbeTarget("ozon.ru", "https://www.ozon.ru/"),
    )

    private val V4_PATTERN = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /**
     * Accepts a domain, IPv4/IPv6 literal, host:port or URL (http/https) and builds an HTTPS
     * probe target. Returns null for malformed input. Cleartext HTTP is never used because
     * Android blocks it by default; IP literals are still checked over HTTPS and a certificate
     * mismatch still proves that the endpoint answered.
     */
    fun parseCustom(raw: String): ProbeTarget? {
        val input = raw.trim()
        if (input.isEmpty() || input.length > 200) return null
        if (input.any { it.isWhitespace() || it.isISOControl() }) return null
        var rest = input
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd >= 0) {
            val scheme = rest.substring(0, schemeEnd).lowercase()
            if (scheme != "http" && scheme != "https") return null
            rest = rest.substring(schemeEnd + 3)
        }
        rest = rest.substringBefore('#')
        if (rest.isEmpty()) return null
        val authority = rest.substringBefore('/').substringBefore('?')
        if (authority.isEmpty() || authority.startsWith("@") || authority.contains("\\")) return null

        val host: String
        val hostPortion: String
        val restAfterHost: String
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close <= 1) return null
            host = authority.substring(1, close)
            if (!isValidIpv6(host)) return null
            val after = authority.substring(close + 1)
            if (after.isNotEmpty()) {
                if (!after.startsWith(":") || !isValidPort(after.substring(1))) return null
            }
            hostPortion = authority
            restAfterHost = rest.substring(authority.length)
        } else if (authority.count { it == ':' } >= 2) {
            // Bare IPv6 literal without brackets.
            if (!isValidIpv6(authority)) return null
            host = authority
            hostPortion = "[$authority]"
            restAfterHost = rest.substring(authority.length)
        } else {
            val colon = authority.lastIndexOf(':')
            if (colon == 0) return null
            if (colon > 0) {
                val port = authority.substring(colon + 1)
                if (!isValidPort(port)) return null
                host = authority.substring(0, colon)
            } else {
                host = authority
            }
            if (V4_PATTERN.matches(host)) {
                if (host.split('.').any { it.toIntOrNull() !in 0..255 }) return null
            } else if (Regex("^\\d+(\\.\\d+)*$").matches(host)) {
                // Looks like an IPv4 with the wrong number of groups (e.g. 1.2.3.4.5).
                return null
            } else if (!isValidHostname(host)) {
                return null
            }
            hostPortion = authority
            restAfterHost = rest.substring(authority.length)
        }
        val tail = if (restAfterHost.isEmpty() || restAfterHost.startsWith("/") || restAfterHost.startsWith("?")) {
            restAfterHost
        } else {
            "/"
        }
        return ProbeTarget(host = host, url = "https://$hostPortion$tail")
    }

    private fun isValidPort(port: String): Boolean = port.toIntOrNull() in 1..65535

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (host.equals("localhost", ignoreCase = true)) return true
        if (host.startsWith('.') || host.endsWith('.') || host.startsWith('-') || host.endsWith('-')) return false
        if (!host.contains('.')) return false
        return host.split('.').all { label ->
            label.isNotEmpty() && label.length <= 63 && !label.startsWith('-') && !label.endsWith('-') &&
                label.all { it.isLetterOrDigit() || it == '-' }
        }
    }

    private fun isValidIpv6(host: String): Boolean =
        host.length in 2..45 && host.count { it == ':' } >= 2 &&
            host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
}

enum class CheckTone { GOOD, WARN, BAD, NEUTRAL }

data class TargetVerdict(val text: String, val tone: CheckTone)

/** Turns raw probe outcomes of one target into a plain-language verdict. */
object CheckVerdicts {
    fun of(check: TargetCheck): TargetVerdict {
        val tunnel = check.viaTunnel
        val tunnelOk = tunnel?.reachable == true
        val directOk = check.direct?.reachable == true
        return when {
            tunnel == null && check.direct == null ->
                TargetVerdict("Недоступно ни через туннель, ни напрямую", CheckTone.BAD)
            tunnel == null -> when {
                directOk -> TargetVerdict("Доступно напрямую · VPN выключен", CheckTone.NEUTRAL)
                else -> TargetVerdict("Недоступно напрямую · включите VPN и проверьте снова", CheckTone.BAD)
            }
            tunnelOk && !directOk -> TargetVerdict("Работает через туннель · напрямую недоступно", CheckTone.GOOD)
            tunnelOk && directOk -> TargetVerdict("Работает через туннель и напрямую", CheckTone.GOOD)
            !tunnelOk && directOk -> TargetVerdict("Напрямую работает · через туннель нет", CheckTone.WARN)
            else -> TargetVerdict("Недоступно ни через туннель, ни напрямую", CheckTone.BAD)
        }
    }
}
