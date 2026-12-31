package ai.antigem.data.updater

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Permanent self-hosted MAHDI AI ALMAS update manifests (GitHub raw first, jsDelivr mirror fallback). */
private val FEEDS = listOf(
    "https://raw.githubusercontent.com/zxcvbnm0099/MAHDI-AI-ALMAS/main/update.json",
    "https://cdn.jsdelivr.net/gh/zxcvbnm0099/MAHDI-AI-ALMAS@main/update.json",
)
private const val PERMANENT_APK_URL = "https://github.com/zxcvbnm0099/MAHDI-AI-ALMAS/releases/latest/download/mahdi-ai-almas.apk"
private const val RELEASES_LATEST = "https://github.com/zxcvbnm0099/MAHDI-AI-ALMAS/releases/latest/download"
private val versionPattern = Regex("""[0-9]+\.[0-9]+\.[0-9]+(?:-(?:beta|alpha)\.[1-9][0-9]*|-MAHDI-ALMAS)?""")
private val shaPattern = Regex("[a-fA-F0-9]{64}")
private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class LegacyAsset(val size: Long, val sha256: String)

@Serializable
private data class LegacyRelease(
    @SerialName("version_code") val code: Int,
    @SerialName("version_name") val name: String,
    @SerialName("published_at") val publishedAt: String = "",
    val changelog: List<String>,
    val assets: Map<String, LegacyAsset> = emptyMap(),
    @SerialName("min_supported_version_code") val minimum: Int = 0,
    @SerialName("is_critical") val critical: Boolean = false
)

/** MAHDI AI ALMAS update.json manifest schema. */
@Serializable
private data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val appName: String = "MAHDI AI ALMAS",
    val apkUrl: String = PERMANENT_APK_URL,
    val mirrorUrls: List<String> = emptyList(),
    val sha256: String,
    val sizeBytes: Long,
    val changelog: List<String> = emptyList(),
    val force: Boolean = false,
)

/** Construct download URLs only from validated release data. */
class PublishedApk internal constructor(
    version: String,
    suffix: String,
    val size: Long,
    val sha256: String,
    val urls: List<String>
) {
    init {
        require(versionPattern.matches(version) && suffix in setOf("", "-chroot", "-x86_64"))
        require(size in 1..Int.MAX_VALUE.toLong() && shaPattern.matches(sha256))
        require(urls.isNotEmpty() && urls.all { it.startsWith("https://") })
    }

    val url: String get() = urls.first()

    internal suspend fun copyVerified(input: InputStream, output: OutputStream, progress: suspend (Long) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            count += read
            if (count > size) throw InvalidApk()
            digest.update(buffer, 0, read)
            output.write(buffer, 0, read)
            progress(count)
        }
        if (count != size || digest.digest().toHexString() != sha256.lowercase()) throw InvalidApk()
    }
}

internal class InvalidApk : IOException("APK does not match the published release")
internal class ReleaseHttpError(val status: Int) : IOException("Failed to fetch release metadata (HTTP $status)")

/** Discovery only reads metadata. The first APK request belongs to the user's download action. */
internal class PublishedUpdates(
    private val client: OkHttpClient,
    private val installedCode: Int,
    private val installedName: String,
    private val alpha: Boolean,
    private val installedBeta: Boolean,
    private val includeBeta: Boolean
) {
    private fun read(url: String): JsonObject {
        val request = Request.Builder().url(url)
            .header("User-Agent", "MAHDI-AI-ALMAS-Updater/$installedName")
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ReleaseHttpError(response.code)
            json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
        }
    }

    /** Reads the first reachable manifest across the primary raw URL and the jsDelivr mirror. */
    private fun readFeed(): JsonObject {
        var last: Exception? = null
        for (feed in FEEDS) {
            try {
                return read(feed)
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: ReleaseHttpError(404)
    }

    private fun parseManifest(feed: JsonObject): UpdateManifest? {
        val code = feed["versionCode"]?.jsonPrimitive?.intOrNull ?: return null
        val name = feed["versionName"]?.jsonPrimitive?.contentOrNull ?: return null
        val sha = feed["sha256"]?.jsonPrimitive?.contentOrNull ?: return null
        val size = feed["sizeBytes"]?.jsonPrimitive?.longOrNull ?: return null
        val apkUrl = feed["apkUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") } ?: PERMANENT_APK_URL
        val mirrors = (feed["mirrorUrls"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { u -> u.startsWith("https://") } }.orEmpty()
        val changelog = (feed["changelog"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val force = feed["force"]?.jsonPrimitive?.booleanOrNull ?: false
        val appName = feed["appName"]?.jsonPrimitive?.contentOrNull ?: "MAHDI AI ALMAS"
        require(versionPattern.matches(name) && code > 0 && shaPattern.matches(sha)) { "Invalid update manifest" }
        // Keep both permanent release/latest URLs and any explicit mirrors, deduplicated.
        val releaseUrls = (listOf(apkUrl, "$RELEASES_LATEST/mahdi-ai-almas.apk", PERMANENT_APK_URL) + mirrors).distinct()
        return UpdateManifest(code, name, appName, apkUrl, mirrors, sha, size, changelog, force).copy(
            mirrorUrls = releaseUrls
        )
    }

    private fun latestManifest(): UpdateManifest? {
        val feed = readFeed()
        parseManifest(feed)?.let { return it }
        // Legacy published.json feed fallback: pick the highest matching channel.
        if (alpha) return feed["alpha"]?.let { entry(it.jsonObject, "alpha").toManifest() }
        val stable = entry(feed, "stable")
        if (!installedBeta && !includeBeta) return stable.toManifest()
        val preview = feed["beta"]?.let { entry(it.jsonObject, "beta") } ?: return stable.toManifest()
        return (if (preview.code > stable.code) preview else stable).toManifest()
    }

    private fun entry(block: JsonObject, channel: String): LegacyRelease {
        val release = json.decodeFromJsonElement<LegacyRelease>(block)
        val actual = release.name.substringAfter('-', "stable").substringBefore('.')
        require(versionPattern.matches(release.name) && actual == channel && release.code > 0) { "Invalid $channel release" }
        return release
    }

    private fun LegacyRelease.toManifest(): UpdateManifest {
        val asset = assets.entries.firstOrNull()?.value
        require(asset != null) { "Missing APK in legacy release" }
        val url = "$RELEASES_LATEST/mahdi-ai-almas.apk"
        return UpdateManifest(
            versionCode = code,
            versionName = name,
            apkUrl = url,
            mirrorUrls = listOf(url, PERMANENT_APK_URL),
            sha256 = asset.sha256,
            sizeBytes = asset.size,
            changelog = changelog,
            force = critical || minimum > 0
        )
    }

    fun checkForUpdates(suffix: String): AppUpdateInfo? {
        val manifest = latestManifest() ?: return null
        if (manifest.versionCode <= installedCode) return null
        val urls = (listOf(manifest.apkUrl) + manifest.mirrorUrls + PERMANENT_APK_URL).distinct()
            .filter { it.startsWith("https://") }
        val apk = PublishedApk(manifest.versionName, suffix, manifest.sizeBytes, manifest.sha256, urls)
        return AppUpdateInfo(
            versionCode = manifest.versionCode,
            versionName = manifest.versionName,
            currentVersionCode = installedCode,
            currentVersionName = installedName,
            apk = apk,
            changelog = manifest.changelog,
            isCritical = manifest.force,
            installedBeta = installedBeta
        )
    }

    // Only for a user-requested switch to the chroot build.
    fun findChrootBuild(): PublishedApk {
        val manifest = latestManifest() ?: throw IOException("No published release")
        val urls = (listOf(manifest.apkUrl) + manifest.mirrorUrls + PERMANENT_APK_URL).distinct()
            .filter { it.startsWith("https://") }
        return PublishedApk(manifest.versionName, "-chroot", manifest.sizeBytes, manifest.sha256, urls)
    }
}
