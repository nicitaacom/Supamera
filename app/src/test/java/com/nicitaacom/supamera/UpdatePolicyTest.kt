package com.nicitaacom.supamera

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class UpdatePolicyTest {
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val release =
        """
        {
          "tag_name": "v1.0.13", "draft": false, "prerelease": false,
          "assets": [
            {"name": "Supamera.sha256"},
            {"name": "Supamera.apk", "state": "uploaded", "size": 3,
             "digest": "sha256:$digest", "browser_download_url": "https://example.org/other.apk"}
          ]
        }
    """
            .trimIndent()

    @Test
    fun onceIn24HoursAcrossOpenings() {
        val now = 1_800_000_000_000L
        assertTrue(updateDue(0, now))
        assertFalse(updateDue(now, now))
        assertFalse(updateDue(now, now + 86_399_999))
        assertTrue(updateDue(now, now + 86_400_000))
        assertTrue(updateDue(now, now - 1)) // Clock was corrected backwards.
    }

    @Test
    fun selectOnlyNewerStableSupamera() {
        val next = latestApk(release, "1.0.9")!!
        assertEquals("1.0.13", next.version)
        assertEquals(
            "https://github.com/nicitaacom/Supamera/releases/download/v1.0.13/Supamera.apk",
            next.url,
        )
        for (installed in listOf("1.0.13", "1.0.14", "1.1.0", "2.0.0", "unknown")) assertNull(
            latestApk(release, installed)
        )
        for (tag in
            listOf("v1.0", "v1.0.14-rc1", "v1.0.14/other", "1.0.14", "v1.0.9999999999")) assertNull(
            latestApk(release.replace("v1.0.13", tag), "1.0.12")
        )
        for ((key, replacement) in
            listOf(
                "false" to "true",
                "Supamera.apk" to "Supamera Lab.apk",
                "uploaded" to "starter",
                "sha256:" to "sha1:",
                digest to "abc",
                "size\": 3" to "size\": 0",
                "size\": 3" to "size\": 70000000",
            )) assertNull(latestApk(release.replace(key, replacement), "1.0.12"))
    }

    @Test
    fun requireExactAssetSizeAndDigest() {
        val next = latestApk(release, "1.0.12")!!
        val output = ByteArrayOutputStream()
        next.download("abc".byteInputStream(), output)
        assertEquals("abc", output.toString())
        for (bytes in listOf("", "ab", "abd", "abcd")) {
            output.reset()
            assertThrows(IllegalStateException::class.java) {
                next.download(bytes.byteInputStream(), output)
            }
            assertTrue(output.size() <= next.size)
        }
    }

    @Test
    fun samePackageAndSignerWithHigherCode() {
        val local = ApkIdentity(SUPAMERA_PACKAGE, "1.0.12", 13, byteArrayOf(1, 2, 3))
        val update = local.copy(version = "1.0.13", code = 14, signer = local.signer.clone())
        assertTrue(local.accepts(update, "1.0.13"))
        assertFalse(local.accepts(update, "1.0.14"))
        assertFalse(local.accepts(update.copy(version = "1.0.11"), "1.0.11"))
        assertFalse(local.accepts(update.copy(code = 13), "1.0.13"))
        assertFalse(local.accepts(update.copy(code = 12), "1.0.13"))
        assertFalse(local.accepts(update.copy(signer = byteArrayOf(1, 2)), "1.0.13"))
        val lab = "$SUPAMERA_PACKAGE.debug"
        assertFalse(local.accepts(update.copy(packageName = lab), "1.0.13"))
        assertFalse(local.copy(packageName = lab).accepts(update.copy(packageName = lab), "1.0.13"))
    }
}
