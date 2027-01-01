package co.camilo.readerldx.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun v(name: String) = Version.parse(name)!!

    private fun release(tag: String, prerelease: Boolean = '-' in tag, draft: Boolean = false, digest: String? = "\"sha256:AB12\"", apk: String = "lumbre-$tag.apk") = """
        {"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"html_url":"https://github.com/x/releases/tag/$tag","assets":[
          {"name":"SHA256SUMS.txt","size":91,"digest":"sha256:ff","browser_download_url":"https://github.com/x/SHA256SUMS.txt"},
          {"name":"$apk","size":8615418,"digest":$digest,"browser_download_url":"https://github.com/x/$apk"}]}"""

    private fun newest(installed: String, vararg releases: String) = Release.newest(releases.joinToString(",", "[", "]"), v(installed))

    @Test fun `versions order as semver does`() {
        val ordered = listOf("1.0.0-alpha", "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.1-beta.1", "1.0.1", "1.2.0", "1.10.0", "2.0.0")
        assertEquals(ordered, ordered.shuffled().map(::v).sorted().map { it.name })
        assertEquals(0, v("v1.0.0").compareTo(v("1.0.0")))
    }

    @Test fun `tags that are not versions are ignored`() {
        listOf("nightly", "1.0", "v1.0.0.1", "").forEach { assertNull(Version.parse(it)) }
    }

    @Test fun `finds the newest release whatever the order`() {
        val found = newest("1.0.0", release("v1.0.1"), release("v1.2.0"), release("v1.1.0"))!!
        assertEquals("1.2.0", found.version.name)
        assertEquals("https://github.com/x/lumbre-v1.2.0.apk", found.apkUrl)
        assertEquals("ab12", found.sha256)
        assertEquals(8615418L, found.size)
    }

    @Test fun `nothing when up to date or ahead`() {
        assertNull(newest("1.0.0", release("v1.0.0"), release("v0.9.0")))
        assertNull(newest("1.0.0"))
    }

    @Test fun `a beta moves to the next beta and then to stable`() {
        assertEquals("1.0.0-beta.2", newest("1.0.0-beta.1", release("v1.0.0-beta.2"))!!.version.name)
        assertEquals("1.0.0", newest("1.0.0-beta.2", release("v1.0.0"), release("v1.0.0-beta.2"))!!.version.name)
    }

    @Test fun `stable is never offered a prerelease`() {
        assertNull(newest("1.0.0", release("v1.1.0-beta.1")))
        assertNull(newest("1.0.0", release("v1.1.0", prerelease = true)))
    }

    @Test fun `skips drafts and releases without an APK to verify`() {
        assertTrue(listOf(
            release("v1.1.0", draft = true), release("v1.1.0", digest = null), release("v1.1.0", apk = "lumbre.zip"),
        ).all { newest("1.0.0", it) == null })
    }
}
