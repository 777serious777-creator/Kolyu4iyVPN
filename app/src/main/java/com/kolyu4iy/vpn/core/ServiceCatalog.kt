package com.kolyu4iy.vpn.core

import android.content.pm.PackageManager

/**
 * A service preset for per-app split routing, inspired by Steer's service catalog.
 * Android's VpnService routes by application package, not by domain, so every service maps to
 * the package names of its Android apps (including popular alternative clients where relevant).
 */
data class ServicePreset(
    val id: String,
    val title: String,
    val packages: List<String>,
)

/** Built-in list of services that are commonly blocked or throttled in Russia. */
object ServiceCatalog {
    val presets: List<ServicePreset> = listOf(
        ServicePreset(
            "youtube", "YouTube",
            listOf(
                "com.google.android.youtube",
                "com.google.android.apps.youtube.music",
                "com.google.android.youtube.tv",
                "com.google.android.apps.youtube.kids",
            ),
        ),
        ServicePreset(
            "instagram", "Instagram",
            listOf(
                "com.instagram.android",
                "com.instagram.lite",
                "com.instagram.barcelona",
            ),
        ),
        ServicePreset(
            "telegram", "Telegram",
            listOf(
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.telegram.messenger.beta",
                "org.telegram.plus",
                "org.thunderdog.challegram",
                "tw.nekomimi.nekogram",
                "org.telegram.BifToGram",
                "com.exteragram.messenger",
                "ellipi.messenger",
            ),
        ),
        ServicePreset("whatsapp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b")),
        ServicePreset("discord", "Discord", listOf("com.discord")),
        ServicePreset(
            "tiktok", "TikTok",
            listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
        ),
        ServicePreset(
            "facebook", "Facebook / Messenger",
            listOf("com.facebook.katana", "com.facebook.lite", "com.facebook.orca"),
        ),
        ServicePreset("x", "X (Twitter)", listOf("com.twitter.android")),
        ServicePreset("chatgpt", "ChatGPT", listOf("com.openai.chatgpt")),
        ServicePreset("gemini", "Gemini", listOf("com.google.android.apps.bard")),
        ServicePreset("claude", "Claude", listOf("com.anthropic.claude")),
        ServicePreset(
            "google_play", "Google Play",
            listOf("com.android.vending", "com.google.android.gms", "com.google.android.gsf"),
        ),
        ServicePreset(
            "browsers", "Браузеры",
            listOf(
                "com.android.chrome",
                "com.chrome.beta",
                "com.chrome.dev",
                "com.chrome.canary",
                "org.mozilla.firefox",
                "org.mozilla.firefox_beta",
                "org.mozilla.fenix",
                "com.yandex.browser",
                "com.yandex.browser.lite",
                "com.brave.browser",
                "org.chromium.chrome",
                "com.microsoft.emmx",
                "com.opera.browser",
                "com.opera.browser.beta",
                "com.opera.mini.native",
                "com.duckduckgo.mobile.android",
                "com.vivaldi.browser",
                "com.vivaldi.browser.snapshot",
                "com.ecosia.android",
                "com.kiwibrowser.browser",
            ),
        ),
        ServicePreset("epic", "Epic Games", listOf("com.epicgames.portal", "com.epicgames.fortnite")),
        ServicePreset("steam", "Steam", listOf("com.valvesoftware.android.steam.community")),
        ServicePreset("spotify", "Spotify", listOf("com.spotify.music")),
        ServicePreset("twitch", "Twitch", listOf("tv.twitch.android.app")),
        ServicePreset("roblox", "Roblox", listOf("com.roblox.client")),
    )

    /** Sensible starting selection for "only selected services" mode. */
    val DEFAULT_SERVICE_IDS: Set<String> = setOf("youtube", "instagram", "telegram", "whatsapp", "discord")

    private val byId: Map<String, ServicePreset> = presets.associateBy { it.id }

    fun find(id: String): ServicePreset? = byId[id]

    /** Keeps only known service ids and preserves catalog order. */
    fun normalizeIds(ids: Collection<String>): Set<String> =
        presets.mapNotNullTo(LinkedHashSet()) { preset -> preset.id.takeIf { it in ids } }

    /** Ids of services that have at least one package installed on the device. */
    fun installedServiceIds(packageManager: PackageManager): Set<String> =
        presets.filter { preset -> preset.packages.any { isInstalled(packageManager, it) } }
            .mapTo(LinkedHashSet()) { it.id }

    internal fun isInstalled(packageManager: PackageManager, pkg: String): Boolean =
        runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
}
