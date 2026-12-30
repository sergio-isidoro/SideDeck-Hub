package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val version: String,
    val htmlUrl: String,
    val notes: String,
    val apkName: String?,
    val apkUrl: String?,
    val shaUrl: String?
)

data class FetchResult(
    val release: ReleaseInfo?,
    val etag: String?,
    val notModified: Boolean = false
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data class UpToDate(val checkedAtMs: Long) : AppUpdateState()
    data class Available(val release: ReleaseInfo, val checkedAtMs: Long) : AppUpdateState()
    data class Downloading(val release: ReleaseInfo, val progress: Float?) : AppUpdateState()
    data class ReadyToInstall(val release: ReleaseInfo, val apkPath: String, val needsPermission: Boolean) : AppUpdateState()
    data class Error(val message: String, val release: ReleaseInfo? = null) : AppUpdateState()
}

object VersionComparator {
    private val digitsRegex = Regex("\\d+")

    fun parseTuple(version: String): List<Int> {
        val nums = digitsRegex.findAll(version).take(4).mapNotNull { it.value.toIntOrNull() }.toList()
        return if (nums.isEmpty()) listOf(0) else nums
    }

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val a = parseTuple(remoteVersion)
        val b = parseTuple(currentVersion)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }
}

class AppUpdater(private val appContext: Context) {

    companion object {
        const val REPO = "sergio-isidoro/SideDeck-Hub"
        const val RELEASES_LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"
        const val RELEASES_LIST_API = "https://api.github.com/repos/$REPO/releases?per_page=20"
        const val RELEASES_HTML = "https://github.com/$REPO/releases"
        const val DOWNLOAD_PREFIX = "https://github.com/$REPO/releases/download/"
        const val CHECK_INTERVAL_MS = 12 * 3600_000L

        private val assetVersionRegex = Regex("(?<![0-9a-zA-Z])[vV]?(\\d+(?:\\.\\d+){1,3})(?![0-9])")
        private val assetExtRegex = Regex("\\.(apk|exe)$", RegexOption.IGNORE_CASE)
        private val tagPcVersionRegex = Regex("(?<![0-9a-zA-Z])pc[-_]?[vV]?(\\d+(?:\\.\\d+){1,3})(?![0-9])", RegexOption.IGNORE_CASE)
        private val tagAppVersionRegex = Regex("(?<![0-9a-zA-Z])app[-_]?[vV]?(\\d+(?:\\.\\d+){1,3})(?![0-9])", RegexOption.IGNORE_CASE)

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun extractVersionFromAssetName(assetName: String): String? {
            val stem = assetName.replace(assetExtRegex, "")
            return assetVersionRegex.find(stem)?.groupValues?.getOrNull(1)
        }

        fun extractComponentVersionFromTag(tag: String, component: String): String? {
            val regex = when (component.lowercase()) {
                "pc" -> tagPcVersionRegex
                "app" -> tagAppVersionRegex
                else -> return null
            }
            return regex.find(tag)?.groupValues?.getOrNull(1)
        }

        fun resolveTagVersionForApp(tag: String): String {
            val appVer = extractComponentVersionFromTag(tag, "app")
            if (!appVer.isNullOrBlank()) return appVer
            if (!extractComponentVersionFromTag(tag, "pc").isNullOrBlank()) return ""
            return assetVersionRegex.find(tag)?.groupValues?.getOrNull(1).orEmpty()
        }

        private fun parseReleaseObject(obj: JsonObject): ReleaseInfo {
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val tagVersion = resolveTagVersionForApp(tag)
            val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: RELEASES_HTML
            val notes = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().take(600)

            val assetsMap = linkedMapOf<String, String>()
            val assetsArr = obj["assets"] as? JsonArray
            assetsArr?.forEach { el ->
                val asset = el as? JsonObject ?: return@forEach
                val name = asset["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isNotEmpty() && url.startsWith(DOWNLOAD_PREFIX)) {
                    assetsMap[name] = url
                }
            }

            val preferredApks = assetsMap.keys.filter {
                it.lowercase().startsWith("sidedeck") && it.lowercase().endsWith(".apk")
            }
            val apkCandidates = preferredApks.ifEmpty {
                assetsMap.keys.filter { it.lowercase().endsWith(".apk") }
            }

            var apkName: String? = null
            var resolvedVersion = ""
            for (candidate in apkCandidates) {
                val candidateVersion = extractVersionFromAssetName(candidate) ?: tagVersion
                if (candidateVersion.isBlank()) continue
                if (apkName == null || VersionComparator.isNewer(candidateVersion, resolvedVersion)) {
                    apkName = candidate
                    resolvedVersion = candidateVersion
                }
            }

            val apkUrl = apkName?.let { assetsMap[it] }
            val shaUrl = apkName?.let { assetsMap["$it.sha256"] }

            return ReleaseInfo(
                version = resolvedVersion,
                htmlUrl = htmlUrl,
                notes = notes,
                apkName = apkName,
                apkUrl = apkUrl,
                shaUrl = shaUrl
            )
        }

        fun parseLatestReleaseJson(rawJson: String): ReleaseInfo {
            val obj = json.parseToJsonElement(rawJson) as? JsonObject
                ?: throw IOException("Invalid release JSON")
            return parseReleaseObject(obj)
        }

        fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02X".format(it.toInt() and 0xFF) }
        }

        fun parseReleasesJson(rawJson: String): ReleaseInfo? {
            val el = json.parseToJsonElement(rawJson)
            val list = when (el) {
                is JsonArray -> el.mapNotNull { it as? JsonObject }
                is JsonObject -> listOf(el)
                else -> throw IOException("Invalid releases JSON")
            }

            var best: ReleaseInfo? = null
            for (obj in list) {
                val draft = obj["draft"]?.jsonPrimitive?.booleanOrNull == true
                val prerelease = obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true
                if (draft || prerelease) continue

                val info = parseReleaseObject(obj)
                if (info.apkUrl.isNullOrBlank() || info.shaUrl.isNullOrBlank() || info.version.isBlank()) continue

                if (best == null || VersionComparator.isNewer(info.version, best.version)) {
                    best = info
                }
            }
            return best
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val userAgent = "SideDeckHub-Android/${BuildConfig.VERSION_NAME}"

    fun fetchLatestReleaseConditional(etag: String?): FetchResult {
        val reqBuilder = Request.Builder()
            .url(RELEASES_LIST_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", userAgent)
        if (!etag.isNullOrBlank()) {
            reqBuilder.header("If-None-Match", etag)
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val respEtag = resp.header("ETag")
            if (resp.code == 304) {
                return FetchResult(release = null, etag = respEtag ?: etag, notModified = true)
            }
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}")
            }
            val body = resp.body?.string() ?: throw IOException("Empty response")
            return FetchResult(release = parseReleasesJson(body), etag = respEtag, notModified = false)
        }
    }

    fun fetchLatestRelease(): ReleaseInfo? = fetchLatestReleaseConditional(null).release

    fun downloadAndVerifyApk(
        release: ReleaseInfo,
        onProgress: (Float?) -> Unit
    ): File {
        val apkName = release.apkName ?: throw IOException("Release has no APK")
        val apkUrl = release.apkUrl ?: throw IOException("Release has no APK URL")
        if (!apkUrl.startsWith(DOWNLOAD_PREFIX)) {
            throw IOException("Unexpected APK download host")
        }

        val shaUrl = release.shaUrl ?: throw IOException("Release missing SHA-256 checksum")
        if (!shaUrl.startsWith(DOWNLOAD_PREFIX)) {
            throw IOException("Unexpected checksum download host")
        }
        val expectedSha256: String
        val shaReq = Request.Builder()
            .url(shaUrl)
            .header("User-Agent", userAgent)
            .build()
        client.newCall(shaReq).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} ($apkName.sha256)")
            val token = resp.body?.string().orEmpty()
                .trim()
                .split(Regex("\\s+"))
                .firstOrNull()
                .orEmpty()
                .uppercase()
            if (token.length != 64 || !token.all { it in '0'..'9' || it in 'A'..'F' }) {
                throw IOException("Invalid SHA-256 file")
            }
            expectedSha256 = token
        }

        val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        val safeName = File(apkName).name
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name != safeName) {
                old.delete()
            }
        }
        val partFile = File(updatesDir, "$safeName.part")
        val finalFile = File(updatesDir, safeName)
        if (finalFile.isFile) {
            val cachedHash = try { computeFileSha256(finalFile) } catch (_: Exception) { "" }
            if (cachedHash == expectedSha256) {
                onProgress(1f)
                return finalFile
            }
        }
        if (partFile.exists()) partFile.delete()

        val digest = MessageDigest.getInstance("SHA-256")
        val req = Request.Builder()
            .url(apkUrl)
            .header("User-Agent", userAgent)
            .build()

        onProgress(null)
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty APK stream")
                val total = body.contentLength()
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    partFile.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            } else {
                                onProgress(null)
                            }
                        }
                    }
                }
            }

            val actual = digest.digest().joinToString("") { "%02X".format(it.toInt() and 0xFF) }
            if (actual != expectedSha256) {
                partFile.delete()
                throw IOException("SHA-256 mismatch")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            return finalFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    fun canRequestPackageInstalls(context: Context = appContext): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.isFile) return false
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
