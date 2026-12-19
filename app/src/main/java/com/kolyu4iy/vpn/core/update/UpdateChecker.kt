package com.kolyu4iy.vpn.core.update

import android.content.Context
import com.kolyu4iy.vpn.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A newer (or equal) release found on GitHub. */
data class UpdateInfo(
    val repo: String,
    val tagName: String,
    val versionName: String,
    val versionCode: Int?,
    val apkName: String,
    val apkUrl: String,
    val sha256: String?,
    val sizeBytes: Long,
    val releaseNotes: String,
    val htmlUrl: String,
) {
    /** "v1.0.3" -> "1.0.3" for display. */
    val displayVersion: String get() = versionName.trim().removePrefix("v").removePrefix("V")
}

class UpdateCheckException(message: String) : Exception(message)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val versionName: String) : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

private data class ReleaseAsset(
    val name: String,
    val url: String,
    val size: Long,
    val digest: String,
)

/** Pure parsing/version helpers, unit-tested without Android. */
object UpdateChecker {
    private val REPO_PART = Regex("^[A-Za-z0-9_.-]+$")
    private val VERSION = Regex("(\\d+(?:\\.\\d+){1,3})")
    private val SHA256 = Regex("^[0-9a-fA-F]{64}$")
    private val VERSION_CODE = Regex("""(?i)version[_ ]?code\D{0,4}(\d+)""")
    private val SHA_IN_TEXT = Regex("""(?i)sha-?256[:\s]+([0-9a-f]{64})""")
    private val VERSION_IN_NAME = Regex("""(?i)v?(\d+(?:\.\d+){1,3})""")

    /**
     * Accepts "owner/repo", full GitHub URLs, trailing slashes and ".git". Returns "owner/repo"
     * or null when the value does not look like a GitHub repository.
     */
    fun normalizeRepo(input: String): String? {
        var value = input.trim()
        if (value.isEmpty()) return null
        val hadScheme = value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)
        value = when {
            value.startsWith("https://", ignoreCase = true) -> value.substring("https://".length)
            value.startsWith("http://", ignoreCase = true) -> value.substring("http://".length)
            else -> value
        }
        val hadWww = value.startsWith("www.", ignoreCase = true)
        if (hadWww) value = value.substring("www.".length)
        if (value.startsWith("github.com/", ignoreCase = true)) {
            value = value.substring("github.com/".length)
        } else if (hadScheme || hadWww) {
            // An explicit URL to some other host (GitLab, a mirror, ...) is not a GitHub repo.
            return null
        }
        value = value.substringBefore('?').substringBefore('#').trimEnd('/')
        if (value.endsWith(".git", ignoreCase = true)) value = value.dropLast(4)
        val parts = value.split('/')
        // A bare URL-like path such as "gitlab.com/owner/repo" has three segments and a dotted host.
        if (parts.size > 2 && parts[0].contains('.')) return null
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        if (!REPO_PART.matches(owner) || !REPO_PART.matches(repo)) return null
        if (owner.startsWith(".") || repo.startsWith(".")) return null
        return "$owner/$repo"
    }

    fun versionParts(name: String): List<Int> {
        val cleaned = name.trim().removePrefix("v").removePrefix("V")
        val match = VERSION.find(cleaned) ?: return emptyList()
        return match.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }
    }

    /**
     * True when the release is newer than the installed build. Uses the release's [latestCode]
     * when it is published (versionCode in the release notes or asset metadata); otherwise
     * compares the dotted version name component by component.
     */
    fun isNewer(latestName: String, latestCode: Int?, currentName: String, currentCode: Int): Boolean {
        if (latestCode != null && latestCode > 0) return latestCode > currentCode
        val latest = versionParts(latestName)
        val current = versionParts(currentName)
        if (latest.isEmpty() || current.isEmpty()) return false
        for (i in 0 until maxOf(latest.size, current.size)) {
            val a = latest.getOrElse(i) { 0 }
            val b = current.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Parses GitHub's `releases/latest` JSON. Throws [UpdateCheckException] with a readable reason. */
    fun parseRelease(repo: String, json: String): UpdateInfo {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw UpdateCheckException("GitHub вернул непонятный ответ")
        }
        val tag = root.optString("tag_name").trim()
        val assetsJson = root.optJSONArray("assets")
        if (tag.isEmpty() && assetsJson == null) {
            val apiMessage = root.optString("message").takeIf { it.isNotBlank() }
            throw UpdateCheckException(apiMessage?.let { "GitHub: $it" } ?: "Релизы не найдены")
        }
        val body = root.optString("body").orEmpty()
        val htmlUrl = root.optString("html_url").orEmpty()
        val apkAssets = buildList {
            if (assetsJson != null) {
                for (i in 0 until assetsJson.length()) {
                    val a = assetsJson.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    val url = a.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                        add(ReleaseAsset(name, url, a.optLong("size"), a.optString("digest")))
                    }
                }
            }
        }
        if (apkAssets.isEmpty()) {
            throw UpdateCheckException("В релизе ${tag.ifBlank { "GitHub" }} нет APK-файла")
        }
        val asset = apkAssets.sortedWith(
            compareBy<ReleaseAsset>(
                { it.name.contains("debug", ignoreCase = true) },
                { !it.name.startsWith("Kolyu4iyVPN", ignoreCase = true) },
            )
        ).first()
        val versionName = tag.ifBlank {
            VERSION_IN_NAME.find(asset.name)?.value?.takeIf { it.any(Char::isDigit) } ?: asset.name.removeSuffix(".apk")
        }
        val versionCode = VERSION_CODE.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val sha256 = parseSha(asset.digest)
            ?: SHA_IN_TEXT.find(body)?.groupValues?.getOrNull(1)?.lowercase()
        return UpdateInfo(
            repo = repo,
            tagName = tag,
            versionName = versionName,
            versionCode = versionCode,
            apkName = asset.name,
            apkUrl = asset.url,
            sha256 = sha256,
            sizeBytes = asset.size,
            releaseNotes = body.trim(),
            htmlUrl = htmlUrl,
        )
    }

    fun parseTagFromReleaseUrl(url: String): String? {
        val clean = url.substringBefore('?').substringBefore('#').trimEnd('/')
        val marker = "/releases/tag/"
        val idx = clean.indexOf(marker)
        if (idx < 0) return null
        val tag = clean.substring(idx + marker.length).substringBefore('/').trim()
        return tag.takeIf { it.isNotBlank() }
    }

    fun parseShaFromReleasePage(html: String): String? =
        SHA_IN_TEXT.find(html)?.groupValues?.getOrNull(1)?.lowercase()

    fun parseVersionCodeFromReleasePage(html: String): Int? =
        VERSION_CODE.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun parseSha(digest: String?): String? {
        val raw = digest?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val hex = if (raw.startsWith("sha256:", ignoreCase = true)) raw.substringAfter(':').trim() else raw
        return hex.takeIf { SHA256.matches(it) }?.lowercase()
    }

    fun describeError(error: Throwable, fallback: String = "Не удалось связаться с GitHub"): String = when (error) {
        is UpdateCheckException -> error.message ?: fallback
        is java.net.UnknownHostException -> "Нет доступа к GitHub. Проверьте интернет."
        is java.net.SocketTimeoutException -> "GitHub не ответил вовремя. Попробуйте позже."
        is IOException -> error.message?.takeIf { it.isNotBlank() } ?: fallback
        else -> error.message?.takeIf { it.isNotBlank() } ?: fallback
    }
}

/** Talks to the GitHub Releases API and downloads/verifies the release APK. */
class GitHubUpdater(context: Context) {
    private val appContext = context.applicationContext
    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    fun fetchLatest(repo: String): UpdateInfo {
        val apiError = try {
            return fetchLatestViaApi(repo)
        } catch (e: UpdateCheckException) {
            e
        } catch (e: IOException) {
            UpdateCheckException(UpdateChecker.describeError(e))
        }
        // Fallback for API rate limits / temporary API errors: use the public releases page redirect.
        return runCatching { fetchLatestViaWeb(repo) }.getOrElse { throw apiError }
    }

    private fun fetchLatestViaApi(repo: String): UpdateInfo {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Kolyu4iyVPN/${BuildConfig.VERSION_NAME}")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        apiClient.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val apiMessage = runCatching { JSONObject(text).optString("message") }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                throw UpdateCheckException(
                    when (response.code) {
                        404 -> "Релизы не найдены. Проверьте, что репозиторий «$repo» существует и в нём опубликован релиз."
                        401 -> "Репозиторий «$repo» недоступен без авторизации."
                        403, 429 -> if (apiMessage?.contains("rate limit", ignoreCase = true) == true || response.code == 429) {
                            "GitHub ограничил частоту проверок. Попробуйте позже или используйте кнопку ещё раз чуть позже."
                        } else {
                            "Доступ к репозиторию «$repo» запрещён (HTTP ${response.code})."
                        }
                        else -> "GitHub ответил HTTP ${response.code}${apiMessage?.let { ": $it" }.orEmpty()}"
                    }
                )
            }
            return UpdateChecker.parseRelease(repo, text)
        }
    }

    private fun fetchLatestViaWeb(repo: String): UpdateInfo {
        val request = Request.Builder()
            .url("https://github.com/$repo/releases/latest")
            .header("User-Agent", "Kolyu4iyVPN/${BuildConfig.VERSION_NAME}")
            .build()
        apiClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw UpdateCheckException("Не удалось открыть страницу релизов GitHub (HTTP ${response.code})")
            }
            val finalUrl = response.request.url.toString()
            val tag = UpdateChecker.parseTagFromReleaseUrl(finalUrl)
                ?: throw UpdateCheckException("Не удалось определить последний релиз на GitHub")
            val versionName = tag.removePrefix("v").removePrefix("V")
            val apkName = "Kolyu4iyVPN-$tag.apk"
            val apkUrl = "https://github.com/$repo/releases/download/$tag/$apkName"
            val sha256 = UpdateChecker.parseShaFromReleasePage(body)
            val versionCode = UpdateChecker.parseVersionCodeFromReleasePage(body)
            return UpdateInfo(
                repo = repo,
                tagName = tag,
                versionName = versionName,
                versionCode = versionCode,
                apkName = apkName,
                apkUrl = apkUrl,
                sha256 = sha256,
                sizeBytes = 0L,
                releaseNotes = "",
                htmlUrl = "https://github.com/$repo/releases/tag/$tag",
            )
        }
    }

    /**
     * Downloads the APK into the app cache, verifies its SHA-256 and size when the release
     * provides them, and returns the ready-to-install file.
     */
    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val safeName = info.displayVersion.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update" }
        val part = File(dir, "Kolyu4iyVPN-$safeName.apk.part")
        val target = File(dir, "Kolyu4iyVPN-$safeName.apk")
        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "Kolyu4iyVPN/${BuildConfig.VERSION_NAME}")
            .build()
        try {
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw UpdateCheckException("Не удалось скачать APK (HTTP ${response.code})")
                }
                val body = response.body ?: throw UpdateCheckException("GitHub вернул пустой файл")
                val total = body.contentLength().takeIf { it > 0L } ?: info.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var read = 0L
                var lastPercent = -1
                body.byteStream().use { input ->
                    FileOutputStream(part).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            read += count
                            if (total > 0L) {
                                val percent = ((read * 100) / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
                if (info.sizeBytes > 0L && read != info.sizeBytes) {
                    throw UpdateCheckException("Размер скачанного APK не совпал с указанным в релизе. Обновление отменено.")
                }
                if (info.sha256 != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (!actual.equals(info.sha256, ignoreCase = true)) {
                        throw UpdateCheckException("SHA-256 скачанного APK не совпал с релизом. Обновление отменено.")
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(100)
            target
        } catch (e: Throwable) {
            runCatching { part.delete() }
            if (e is UpdateCheckException) throw e
            if (e is java.io.IOException) throw UpdateCheckException("Не удалось скачать обновление: ${e.message ?: "ошибка сети"}")
            throw e
        }
    }
}
