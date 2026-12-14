package com.nicitaacom.supamera

import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import org.json.JSONObject

internal const val SUPAMERA_PACKAGE = "com.nicitaacom.supamera"
internal const val LATEST_RELEASE =
    "https://api.github.com/repos/nicitaacom/Supamera/releases/latest"
private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val MAX_APK_BYTES = 64L * 1024 * 1024

internal fun updateDue(lastCheck: Long, now: Long) =
    lastCheck <= 0 || now < lastCheck || now - lastCheck >= DAY_MS

private val stableVersion = Regex("""[0-9]{1,9}\.[0-9]{1,9}\.[0-9]{1,9}""")

private fun newer(candidate: String, installed: String): Boolean {
    if (!stableVersion.matches(candidate) || !stableVersion.matches(installed)) return false
    val parts = candidate.split('.').zip(installed.split('.'))
    for ((next, current) in parts) {
        val order = next.toInt().compareTo(current.toInt())
        if (order != 0) return order > 0
    }
    return false
}

internal data class ReleaseApk(val version: String, val size: Long, val sha256: String) {
    // Never follow a download URL supplied by the release description or another asset.
    val url = "https://github.com/nicitaacom/Supamera/releases/download/v$version/Supamera.apk"

    fun download(input: InputStream, output: OutputStream) {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = copyBounded(DigestInputStream(input, digest), output, size)
        check(bytes == size && digest.digest().joinToString("") { "%02x".format(it) } == sha256)
    }
}

internal fun copyBounded(input: InputStream, output: OutputStream, limit: Long): Long {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return total
        total += count
        check(total <= limit)
        output.write(buffer, 0, count)
    }
}

internal fun latestApk(json: String, installed: String): ReleaseApk? {
    val release = JSONObject(json)
    if (release.getBoolean("draft") || release.getBoolean("prerelease")) return null
    val tag = release.getString("tag_name")
    if (!tag.startsWith('v') || !newer(tag.drop(1), installed)) return null
    val assets = release.getJSONArray("assets")
    for (i in 0 until assets.length()) {
        val asset = assets.getJSONObject(i)
        if (asset.getString("name") != "Supamera.apk" || asset.getString("state") != "uploaded")
            continue
        val size = asset.getLong("size")
        val digest = asset.optString("digest")
        if (size !in 1..MAX_APK_BYTES || !digest.matches(Regex("sha256:[0-9a-f]{64}"))) return null
        return ReleaseApk(tag.drop(1), size, digest.substringAfter(':'))
    }
    return null
}

internal data class ApkIdentity(
    val packageName: String,
    val version: String,
    val code: Long,
    val signer: ByteArray,
) {
    fun accepts(candidate: ApkIdentity, releaseVersion: String) =
        packageName == SUPAMERA_PACKAGE &&
            candidate.packageName == packageName &&
            candidate.version == releaseVersion &&
            newer(candidate.version, version) &&
            candidate.code > code &&
            signer.isNotEmpty() &&
            signer.contentEquals(candidate.signer)
}
