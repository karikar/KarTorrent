package hu.kartorrent.data

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdateCheckerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val releaseJson = """
        {
          "tag_name": "v1.1",
          "html_url": "https://github.com/karikar/KarTorrent/releases/tag/v1.1",
          "body": "Új funkciók",
          "assets": [
            {"name": "notes.txt", "browser_download_url": "https://example.test/notes.txt"},
            {"name": "KarTorrent-1.1.apk", "browser_download_url": "https://example.test/KarTorrent-1.1.apk"}
          ]
        }
    """.trimIndent()

    @Test
    fun newerVersionIsDetected() {
        assertTrue(isNewerVersion("1.1", "1.0"))
        assertTrue(isNewerVersion("v2.0", "1.9.9"))
    }

    @Test
    fun numericComparisonNotLexicographic() {
        assertTrue(isNewerVersion("1.10", "1.9"))
        assertFalse(isNewerVersion("1.9", "1.10"))
    }

    @Test
    fun sameOrOlderVersionIsNotNewer() {
        assertFalse(isNewerVersion("1.0", "1.0"))
        assertFalse(isNewerVersion("v1.0", "1.0"))
        assertFalse(isNewerVersion("1.0", "1.1"))
    }

    @Test
    fun parseReleaseTakesApkAsset() {
        val info = parseRelease(releaseJson)!!
        assertEquals("1.1", info.version)
        assertEquals("Új funkciók", info.notes)
        assertEquals("https://example.test/KarTorrent-1.1.apk", info.apkUrl)
        assertEquals("https://github.com/karikar/KarTorrent/releases/tag/v1.1", info.pageUrl)
    }

    @Test
    fun parseReleaseWithoutApkIsNull() {
        val json = """{"tag_name":"v1.1","assets":[{"name":"notes.txt","browser_download_url":"x"}]}"""
        assertNull(parseRelease(json))
    }

    @Test
    fun latestReturnsNullOn404() {
        server.enqueue(MockResponse().setResponseCode(404))
        val checker = UpdateChecker(apiUrl = server.url("/latest").toString())
        assertNull(checker.latest())
    }

    @Test
    fun latestParsesReleaseAndSendsUserAgent() {
        server.enqueue(MockResponse().setBody(releaseJson))
        val checker = UpdateChecker(apiUrl = server.url("/latest").toString())
        val info = checker.latest()!!
        assertEquals("1.1", info.version)
        val req = server.takeRequest()
        assertEquals("/latest", req.path)
        assertEquals("KarTorrent-Updater", req.getHeader("User-Agent"))
    }

    @Test(expected = java.io.IOException::class)
    fun latestThrowsOnServerError() {
        server.enqueue(MockResponse().setResponseCode(500))
        UpdateChecker(apiUrl = server.url("/latest").toString()).latest()
    }

    @Test
    fun downloadWritesFile() {
        server.enqueue(MockResponse().setBody("APKDATA"))
        val dest = java.io.File.createTempFile("kt-update", ".apk")
        dest.delete()
        val file = UpdateChecker().download(server.url("/app.apk").toString(), dest)
        assertEquals("APKDATA", file.readText())
        file.delete()
    }
}
