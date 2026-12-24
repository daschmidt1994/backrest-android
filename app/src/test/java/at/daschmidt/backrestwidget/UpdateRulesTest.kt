package at.daschmidt.backrestwidget

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {

    private fun asset(name: String, size: Long = 325_043) = JSONObject()
        .put("name", name)
        .put("size", size)
        .put("browser_download_url", "https://github.com/daschmidt1994/backrest-android/releases/download/v0.7.0/$name")

    private fun release(tag: String = "v0.7.0", vararg assets: JSONObject = arrayOf(asset("backrest-widget-0.7.0.apk"))) =
        JSONObject()
            .put("tag_name", tag)
            .put("draft", false)
            .put("prerelease", false)
            .put("html_url", "https://github.com/daschmidt1994/backrest-android/releases/tag/$tag")
            .put("body", "**Neu**\n- Update in der App")
            .put("assets", JSONArray(assets.toList()))

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(UpdateRules.isNewer("v0.7.0", "0.6.1"))
        assertTrue(UpdateRules.isNewer("0.10.0", "0.9.9"))
        assertTrue(UpdateRules.isNewer("1.0", "0.99.99"))
        assertFalse(UpdateRules.isNewer("0.6.1", "0.6.1"))
        assertFalse(UpdateRules.isNewer("0.6.0", "0.6.1"))
        assertFalse(UpdateRules.isNewer("0.7", "0.7.0"))
    }

    @Test
    fun ignoresPreReleaseAndGarbageVersions() {
        assertNull(UpdateRules.versionParts("v0.8.0-rc1"))
        assertNull(UpdateRules.versionParts("latest"))
        assertNull(UpdateRules.versionParts(""))
        assertFalse(UpdateRules.isNewer("v0.8.0-rc1", "0.6.1"))
        assertEquals(listOf(0, 7, 0), UpdateRules.versionParts("v0.7.0"))
    }

    @Test
    fun parsesReleaseWithChecksumAsset() {
        val r = UpdateRules.parseRelease(
            release(
                "v0.7.0",
                asset("backrest-widget-0.7.0.apk"),
                asset("backrest-widget-0.7.0.apk.sha256", 90),
            ),
        )
        assertNotNull(r)
        r!!
        assertEquals("0.7.0", r.version)
        assertEquals("backrest-widget-0.7.0.apk", r.apkName)
        assertEquals(325_043L, r.apkSize)
        assertTrue(r.sha256Url!!.endsWith(".apk.sha256"))
        assertEquals(r, AppRelease.fromJson(r.toJson()))
    }

    @Test
    fun olderReleaseWithoutChecksumStillParses() {
        val r = UpdateRules.parseRelease(release("v0.6.1", asset("backrest-widget-0.6.1.apk")))
        assertNull(r!!.sha256Url)
        assertEquals(r, AppRelease.fromJson(r.toJson()))
    }

    @Test
    fun skipsDraftsPreReleasesAndReleasesWithoutApk() {
        assertNull(UpdateRules.parseRelease(release().put("draft", true)))
        assertNull(UpdateRules.parseRelease(release().put("prerelease", true)))
        assertNull(UpdateRules.parseRelease(release("v0.7.0", asset("notes.txt"))))
        assertNull(UpdateRules.parseRelease(release("nightly")))
    }

    @Test
    fun rejectsNonHttpsDownloads() {
        val plain = asset("backrest-widget-0.7.0.apk").put("browser_download_url", "http://example.com/a.apk")
        assertNull(UpdateRules.parseRelease(release("v0.7.0", plain)))
    }

    @Test
    fun readsSha256File() {
        val hex = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
        assertEquals(hex, UpdateRules.parseSha256("${hex.uppercase()}  backrest-widget-0.7.0.apk\n"))
        assertNull(UpdateRules.parseSha256("not found"))
    }

    @Test
    fun checksAtMostEveryTwelveHours() {
        val now = 1_800_000_000_000L
        assertTrue(UpdateRules.checkDue(0, now))
        assertFalse(UpdateRules.checkDue(now - 3600_000L, now))
        assertTrue(UpdateRules.checkDue(now - UpdateRules.CHECK_INTERVAL_MS, now))
        // Clock moved backwards: check instead of waiting for a long time.
        assertTrue(UpdateRules.checkDue(now + 3600_000L, now))
    }

    @Test
    fun archiveMustBeThisAppNewerAndSameSigner() {
        val pkg = "at.daschmidt.backrestwidget"
        val key = setOf("aa")
        assertNull(UpdateRules.archiveProblem(pkg, pkg, 10, 9, key, key))
        assertNotNull(UpdateRules.archiveProblem("evil.app", pkg, 10, 9, key, key))
        assertNotNull(UpdateRules.archiveProblem(null, pkg, 10, 9, key, key))
        assertNotNull(UpdateRules.archiveProblem(pkg, pkg, 9, 9, key, key))
        assertNotNull(UpdateRules.archiveProblem(pkg, pkg, 10, 9, setOf("bb"), key))
        // Certificates not reported by the system: the installer still enforces the signer.
        assertNull(UpdateRules.archiveProblem(pkg, pkg, 10, 9, emptySet(), key))
    }

    @Test
    fun notesBecomePlainText() {
        assertEquals("Neu\n• Update in der App", UpdateRules.plainNotes("**Neu**\n- Update in der App <!-- x -->\n"))
    }
}
