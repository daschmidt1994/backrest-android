package at.daschmidt.backrestwidget

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class UpdateException(message: String) : IOException(message)

/** A published app release on GitHub with its APK. */
data class AppRelease(
    val tag: String,
    val version: String,
    val notes: String,
    val pageUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    /** `<apk>.sha256` asset; older releases have none. */
    val sha256Url: String?,
) {
    fun toJson(): String = JSONObject()
        .put("tag", tag).put("version", version).put("notes", notes).put("pageUrl", pageUrl)
        .put("apkName", apkName).put("apkUrl", apkUrl).put("apkSize", apkSize).put("sha256Url", sha256Url ?: "")
        .toString()

    companion object {
        fun fromJson(text: String): AppRelease = JSONObject(text).run {
            AppRelease(
                getString("tag"), getString("version"), optString("notes"), optString("pageUrl"),
                getString("apkName"), getString("apkUrl"), optLong("apkSize"), optString("sha256Url").ifEmpty { null },
            )
        }
    }
}

/** Version and release decisions, free of Android APIs so they can be unit tested. */
object UpdateRules {
    /** Check GitHub at most this often in the background. */
    const val CHECK_INTERVAL_MS = 12 * 3600_000L

    /** Anything larger than this is not our ~300 KB APK. */
    const val MAX_APK_BYTES = 50L * 1024 * 1024

    /** "v0.7.0" → [0, 7, 0]; null for anything that is not a plain release version. */
    fun versionParts(version: String): List<Int>? {
        val core = version.trim().removePrefix("v").removePrefix("V")
        if (core.isEmpty() || core.contains('-') || core.contains('+')) return null
        val parts = core.split('.')
        if (parts.size > 4) return null
        return parts.map { part -> part.toIntOrNull()?.takeIf { it >= 0 } ?: return null }
    }

    fun isNewer(candidate: String, installed: String): Boolean {
        val a = versionParts(candidate) ?: return false
        val b = versionParts(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The release from a GitHub `releases/latest` answer; null for drafts, pre-releases or releases without APK. */
    fun parseRelease(json: JSONObject): AppRelease? {
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
        val tag = json.optString("tag_name")
        versionParts(tag) ?: return null
        val assets = json.optJSONArray("assets") ?: return null
        val all = (0 until assets.length()).map { assets.getJSONObject(it) }
        val apk = all.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
        val apkName = apk.optString("name")
        val apkUrl = apk.optString("browser_download_url")
        if (!apkUrl.startsWith("https://")) return null
        val sha = all.firstOrNull { it.optString("name") == "$apkName.sha256" }
            ?.optString("browser_download_url")?.takeIf { it.startsWith("https://") }
        return AppRelease(
            tag = tag,
            version = tag.removePrefix("v").removePrefix("V"),
            notes = json.optString("body"),
            pageUrl = json.optString("html_url"),
            apkName = apkName,
            apkUrl = apkUrl,
            apkSize = apk.optLong("size"),
            sha256Url = sha,
        )
    }

    /** First SHA-256 hex digest in a `sha256sum` style file. */
    fun parseSha256(text: String): String? = Regex("\\b[0-9a-fA-F]{64}\\b").find(text)?.value?.lowercase()

    fun checkDue(lastCheckMs: Long, nowMs: Long): Boolean =
        nowMs - lastCheckMs >= CHECK_INTERVAL_MS || nowMs < lastCheckMs

    /**
     * Problem with a downloaded file, or null when it may be installed. Certificates are
     * SHA-256 hex digests; an empty set means the system did not report them, then
     * Android's installer still refuses an update signed with another key.
     */
    fun archiveProblem(
        packageName: String?,
        expectedPackage: String,
        versionCode: Long,
        installedVersionCode: Long,
        certs: Set<String>,
        installedCerts: Set<String>,
    ): String? = when {
        packageName != expectedPackage -> "Die Datei ist nicht diese App ($packageName)"
        versionCode <= installedVersionCode -> "Die Datei ist nicht neuer als die installierte Version"
        certs.isNotEmpty() && installedCerts.isNotEmpty() && certs.intersect(installedCerts).isEmpty() ->
            "Die Datei ist mit einem anderen Schlüssel signiert"
        else -> null
    }

    /** Release notes as plain text for a TextView. */
    fun plainNotes(markdown: String): String = markdown
        .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        .replace("**", "")
        .lines().joinToString("\n") { line ->
            val t = line.trimEnd()
            if (t.trimStart().startsWith("- ")) t.replaceFirst("- ", "• ") else t
        }.trim()
}

/** Checks GitHub for a newer release, downloads and verifies it and hands it to Android's installer. */
object Updater {
    private const val REPO = "daschmidt1994/backrest-android"
    const val ACTION_INSTALL_STATUS = "at.daschmidt.backrestwidget.INSTALL_STATUS"

    fun installedVersion(context: Context): String = packageInfo(context, 0).versionName ?: "0"

    fun isNewerThanInstalled(context: Context, release: AppRelease): Boolean =
        UpdateRules.isNewer(release.version, installedVersion(context))

    /** Newest release, also stored in [Settings.availableUpdate] when it is newer than this app. Blocking. */
    fun check(context: Context, settings: Settings): AppRelease? {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        val release = try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            when (val status = conn.responseCode) {
                200 -> UpdateRules.parseRelease(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
                404 -> null
                else -> throw UpdateException("GitHub antwortet mit HTTP $status")
            }
        } finally {
            conn.disconnect()
        }
        settings.lastUpdateCheckMs = System.currentTimeMillis()
        settings.availableUpdate = release?.takeIf { isNewerThanInstalled(context, it) }
        return release
    }

    /** Background check from the refresh worker: at most every 12 h, one notification per release. */
    fun checkIfDue(context: Context, settings: Settings) {
        if (!UpdateRules.checkDue(settings.lastUpdateCheckMs, System.currentTimeMillis())) return
        val release = runCatching { check(context, settings) }.getOrNull() ?: return
        if (isNewerThanInstalled(context, release) && release.tag != settings.notifiedUpdateTag) {
            settings.notifiedUpdateTag = release.tag
            Notifier.updateAvailable(context, settings, release)
        }
    }

    /** Download [release] into the cache and verify size, checksum, package, version and signer. Blocking. */
    fun download(context: Context, release: AppRelease, onProgress: (Long, Long) -> Unit): File {
        val expectedSha = release.sha256Url?.let {
            UpdateRules.parseSha256(fetchText(it)) ?: throw UpdateException("Prüfsumme der Datei nicht lesbar")
        }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            if (conn.responseCode != 200) throw UpdateException("Download fehlgeschlagen (HTTP ${conn.responseCode})")
            val total = release.apkSize.takeIf { it > 0 } ?: conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                        if (done > UpdateRules.MAX_APK_BYTES) throw UpdateException("Datei ist unerwartet groß")
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        onProgress(done, total)
                    }
                }
            }
            if (release.apkSize > 0 && done != release.apkSize) throw UpdateException("Download unvollständig")
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (expectedSha != null && actual != expectedSha) {
            file.delete()
            throw UpdateException("Prüfsumme stimmt nicht – Datei verworfen")
        }
        verify(context, file)
        return file
    }

    private fun verify(context: Context, file: File) {
        val archive = archiveInfo(context, file) ?: run {
            file.delete()
            throw UpdateException("Die Datei ist keine gültige App")
        }
        val installed = packageInfo(context, signatureFlag())
        UpdateRules.archiveProblem(
            archive.packageName, context.packageName,
            versionCode(archive), versionCode(installed),
            signers(archive), signers(installed),
        )?.let {
            file.delete()
            throw UpdateException(it)
        }
    }

    /** Hand [file] to the system installer; the result comes back to [UpdateActivity]. */
    fun install(activity: Activity, file: File) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(activity.packageName)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("update.apk", 0, file.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val intent = Intent(activity, UpdateActivity::class.java)
                .setAction(ACTION_INSTALL_STATUS)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            // The installer adds the status extras, so the intent must stay mutable.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getActivity(activity, id, intent, flags).intentSender)
        }
    }

    private fun fetchText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            if (conn.responseCode != 200) throw UpdateException("Prüfsumme nicht abrufbar (HTTP ${conn.responseCode})")
            return conn.inputStream.bufferedReader().use { it.readText() }.take(4096)
        } finally {
            conn.disconnect()
        }
    }

    private fun signatureFlag(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    private fun packageInfo(context: Context, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, flags)
        }

    private fun archiveInfo(context: Context, file: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(signatureFlag().toLong()))
        } else {
            @Suppress("DEPRECATION") context.packageManager.getPackageArchiveInfo(file.path, signatureFlag())
        }

    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()

    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            @Suppress("DEPRECATION") info.signatures
        }
        return signatures.orEmpty().map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
