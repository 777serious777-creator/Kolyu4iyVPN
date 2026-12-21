package com.kolyu4iy.vpn.core

import android.content.Context
import androidx.core.content.edit
import com.kolyu4iy.vpn.core.awg.MaskMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ProfileKind(val label: String) {
    WARP("WARP"),
    CUSTOM("Свой сервер"),
    IMPORTED("Импорт"),
    LINK("Ссылка/подписка"),
}

/**
 * A saved profile. For WARP/CUSTOM/IMPORTED this stores an AmneziaWG/WireGuard config ([config]
 * contains the private key, so it never leaves app-private storage unless explicitly exported).
 * For [ProfileKind.LINK] it stores the original share link/subscription item; such profiles are
 * managed/imported in-app but are not connected by the built-in WireGuard backend.
 */
data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: ProfileKind,
    val config: String,
    val endpoint: String,
    val maskId: String,
    val obfuscationSummary: String,
    val createdAt: Long = System.currentTimeMillis(),
    val pingMs: Long? = null,
    val clientPublicKey: String? = null,
    val serverSnippet: String? = null,
    val sourceLink: String? = null,
    val protocolLabel: String? = null,
) {
    val maskMode: MaskMode get() = MaskMode.fromId(maskId)
    val isWireGuardConfig: Boolean get() = kind != ProfileKind.LINK

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("kind", kind.name)
        .put("config", config)
        .put("endpoint", endpoint)
        .put("maskId", maskId)
        .put("obfuscationSummary", obfuscationSummary)
        .put("createdAt", createdAt)
        .put("pingMs", pingMs ?: JSONObject.NULL)
        .put("clientPublicKey", clientPublicKey ?: JSONObject.NULL)
        .put("serverSnippet", serverSnippet ?: JSONObject.NULL)
        .put("sourceLink", sourceLink ?: JSONObject.NULL)
        .put("protocolLabel", protocolLabel ?: JSONObject.NULL)

    companion object {
        fun fromJson(obj: JSONObject): Profile = Profile(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = obj.getString("name"),
            kind = runCatching { ProfileKind.valueOf(obj.optString("kind")) }.getOrDefault(ProfileKind.IMPORTED),
            config = obj.getString("config"),
            endpoint = obj.optString("endpoint"),
            maskId = obj.optString("maskId", "auto"),
            obfuscationSummary = obj.optString("obfuscationSummary", "AmneziaWG"),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            pingMs = if (obj.isNull("pingMs")) null else obj.optLong("pingMs"),
            clientPublicKey = if (obj.isNull("clientPublicKey")) null else obj.optString("clientPublicKey"),
            serverSnippet = if (obj.isNull("serverSnippet")) null else obj.optString("serverSnippet"),
            sourceLink = if (obj.isNull("sourceLink")) null else obj.optString("sourceLink"),
            protocolLabel = if (obj.isNull("protocolLabel")) null else obj.optString("protocolLabel"),
        )
    }
}

/** Persistent list of configurations plus the id of the currently selected one. */
class ProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("profiles_v1", Context.MODE_PRIVATE)
    private val lock = Any()

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _activeId = MutableStateFlow(prefs.getString(KEY_ACTIVE, null))
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    private fun loadProfiles(): List<Profile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                runCatching { Profile.fromJson(array.getJSONObject(index)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(profiles: List<Profile>) {
        val array = JSONArray()
        profiles.forEach { array.put(it.toJson()) }
        prefs.edit { putString(KEY_PROFILES, array.toString()) }
    }

    fun add(profile: Profile, makeActive: Boolean = true): Profile = synchronized(lock) {
        val current = _profiles.value.toMutableList()
        current.removeAll { it.id == profile.id }
        current.add(0, profile)
        _profiles.value = current
        persist(current)
        if (makeActive) setActiveInternal(profile.id)
        profile
    }

    fun update(profile: Profile) = synchronized(lock) {
        val current = _profiles.value.map { if (it.id == profile.id) profile else it }
        _profiles.value = current
        persist(current)
    }

    fun delete(id: String) = synchronized(lock) {
        val current = _profiles.value.filterNot { it.id == id }
        _profiles.value = current
        persist(current)
        if (_activeId.value == id) {
            setActiveInternal(current.firstOrNull()?.id)
        }
    }

    fun setActive(id: String?) = synchronized(lock) {
        if (id == null || _profiles.value.any { it.id == id }) setActiveInternal(id)
    }

    private fun setActiveInternal(id: String?) {
        _activeId.value = id
        prefs.edit { putString(KEY_ACTIVE, id) }
    }

    fun uniqueName(base: String): String {
        val existing = _profiles.value.map { it.name }.toSet()
        if (base !in existing) return base
        var n = 2
        while ("$base $n" in existing) n++
        return "$base $n"
    }

    companion object {
        private const val KEY_PROFILES = "profiles"
        private const val KEY_ACTIVE = "active_id"
    }
}
