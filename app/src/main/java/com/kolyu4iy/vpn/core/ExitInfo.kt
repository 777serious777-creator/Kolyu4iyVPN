package com.kolyu4iy.vpn.core

/** Where traffic leaves Cloudflare, parsed from a cdn-cgi/trace response. */
data class ExitInfo(
    val ip: String = "",
    val colo: String = "",
    val loc: String = "",
    val warp: Boolean = false,
) {
    companion object {
        /**
         * Parses the `key=value` lines of `https://1.1.1.1/cdn-cgi/trace`. Returns null when the
         * response is not a trace (no colo), e.g. a captive portal or an error page.
         */
        fun parse(body: String): ExitInfo? {
            val fields = body.lineSequence()
                .mapNotNull { line ->
                    val i = line.indexOf('=')
                    if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
                }
                .toMap()
            val colo = fields["colo"]?.takeIf { it.isNotBlank() } ?: return null
            val warpValue = fields["warp"].orEmpty()
            return ExitInfo(
                ip = fields["ip"].orEmpty(),
                colo = colo,
                loc = fields["loc"].orEmpty(),
                warp = warpValue == "on" || warpValue == "plus",
            )
        }
    }
}
