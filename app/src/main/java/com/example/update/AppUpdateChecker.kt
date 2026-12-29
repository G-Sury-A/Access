package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val latestVersion: String,
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?
) {
    val preferredOpenUrl: String
        get() = apkDownloadUrl?.takeIf { it.isNotBlank() } ?: releaseUrl
}

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
    data object Skipped : AppUpdateCheckResult
    data object Throttled : AppUpdateCheckResult
    data class Error(val message: String) : AppUpdateCheckResult
}

/**
 * Lightweight, zero-dependency GitHub Releases update checker for Access.
 * Queries the public repository `G-Sury-A/Access` latest release endpoint,
 * compares semantic versions against `BuildConfig.VERSION_NAME`, and honors
 * user "Skip Version" preferences and a 6-hour automatic check cooldown.
 */
object AppUpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/G-Sury-A/Access/releases/latest"
    private const val PREFS_NAME = "access_app_updates"
    private const val KEY_LAST_CHECKED_MS = "last_checked_ms"
    private const val KEY_SKIPPED_TAG = "skipped_tag"
    private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60_000L
    private const val CONNECT_TIMEOUT_MS = 7_000
    private const val READ_TIMEOUT_MS = 7_000

    suspend fun checkForUpdate(
        context: Context,
        currentVersion: String = BuildConfig.VERSION_NAME,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastChecked = prefs.getLong(KEY_LAST_CHECKED_MS, 0L)
        if (!force && lastChecked > 0L && (nowMs - lastChecked) < AUTO_CHECK_INTERVAL_MS) {
            return@withContext AppUpdateCheckResult.Throttled
        }

        val info = try {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Access-Android/$currentVersion")
            }
            val code = conn.responseCode
            prefs.edit().putLong(KEY_LAST_CHECKED_MS, nowMs).apply()
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                conn.disconnect()
                return@withContext AppUpdateCheckResult.UpToDate
            }
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext AppUpdateCheckResult.Error("HTTP $code while checking updates")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            parseLatestReleaseJson(body)
        } catch (e: Exception) {
            return@withContext AppUpdateCheckResult.Error(
                e.localizedMessage ?: "Unable to check for updates"
            )
        } ?: return@withContext AppUpdateCheckResult.UpToDate

        if (!isNewerVersion(info.latestVersion, currentVersion)) {
            return@withContext AppUpdateCheckResult.UpToDate
        }

        val skippedTag = prefs.getString(KEY_SKIPPED_TAG, null)
        if (!force && skippedTag == info.tagName) {
            return@withContext AppUpdateCheckResult.Skipped
        }

        AppUpdateCheckResult.UpdateAvailable(info)
    }

    fun skipVersion(context: Context, tagName: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SKIPPED_TAG, tagName)
            .apply()
    }

    fun openUpdateLink(context: Context, info: AppUpdateInfo): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.preferredOpenUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    internal fun parseLatestReleaseJson(rawJson: String): AppUpdateInfo? {
        if (rawJson.isBlank()) return null
        if (extractJsonBoolean(rawJson, "draft") == true || extractJsonBoolean(rawJson, "prerelease") == true) {
            return null
        }
        val tagName = extractJsonString(rawJson, "tag_name")?.trim().orEmpty()
        if (tagName.isBlank()) return null
        val htmlUrl = extractJsonString(rawJson, "html_url")?.trim().orEmpty()
        if (htmlUrl.isBlank()) return null

        val cleanVersion = normalizeVersion(tagName)
        val title = extractJsonString(rawJson, "name")?.trim().takeUnless { it.isNullOrBlank() }
            ?: "Access $tagName"
        val notes = extractJsonString(rawJson, "body")?.trim().orEmpty().let {
            if (it.length > 500) it.take(497).trimEnd() + "…" else it
        }

        // Find the first https:// .apk download URL in the assets block (if present)
        val apkRegex = Regex(""""browser_download_url"\s*:\s*"(https://[^"]+\.apk)"""", RegexOption.IGNORE_CASE)
        val apkUrl = apkRegex.find(rawJson)?.groupValues?.getOrNull(1)

        return AppUpdateInfo(
            latestVersion = cleanVersion,
            tagName = tagName,
            title = title,
            releaseNotes = notes,
            releaseUrl = htmlUrl,
            apkDownloadUrl = apkUrl
        )
    }

    private fun extractJsonBoolean(json: String, key: String): Boolean? {
        val m = Regex(""""$key"\s*:\s*(true|false)""").find(json) ?: return null
        return m.groupValues[1] == "true"
    }

    private fun extractJsonString(json: String, key: String): String? {
        val marker = Regex(""""$key"\s*:\s*"""").find(json) ?: return null
        val sb = StringBuilder()
        var i = marker.range.last + 1
        while (i < json.length) {
            val c = json[i]
            if (c == '\\' && i + 1 < json.length) {
                when (val next = json[i + 1]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '"', '\\', '/' -> sb.append(next)
                    else -> sb.append(next)
                }
                i += 2
            } else if (c == '"') {
                return sb.toString()
            } else {
                sb.append(c)
                i++
            }
        }
        return null
    }

    internal fun isNewerVersion(candidate: String, current: String): Boolean {
        val candParts = parseVersionNumbers(candidate)
        val currParts = parseVersionNumbers(current)
        if (candParts.isEmpty()) return false
        val maxLen = maxOf(candParts.size, currParts.size)
        for (i in 0 until maxLen) {
            val a = candParts.getOrElse(i) { 0 }
            val b = currParts.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun normalizeVersion(tag: String): String {
        return tag.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    private fun parseVersionNumbers(raw: String): List<Int> {
        val normalized = normalizeVersion(raw)
        if (normalized.isBlank()) return emptyList()
        return normalized.split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: return emptyList() }
    }
}
