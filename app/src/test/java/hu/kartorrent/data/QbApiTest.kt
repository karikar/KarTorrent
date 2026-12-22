package hu.kartorrent.data

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import hu.kartorrent.ui.trackerStatus
import org.junit.Test

/**
 * Teszt-bot: egy hamis qBittorrent WebUI-t indít (MockWebServer), és ellenőrzi,
 * hogy a kliens helyes végpontokat, paramétereket és hibakezelést használ-e.
 * Futtatás: tools\proba.ps1 -Mit Teszt
 */
class QbApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: QbApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = QbApi(server.url("/").toString(), "admin", "secret")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun ok(body: String = "") = MockResponse().setResponseCode(200).setBody(body)
    private fun forbidden() = MockResponse().setResponseCode(403).setBody("Forbidden")

    @Test
    fun loginSendsCredentialsAndRefererHeader() {
        server.enqueue(ok("Ok."))
        api.login()

        val req = server.takeRequest()
        assertEquals("/api/v2/auth/login", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("username=admin"))
        assertTrue(body.contains("password=secret"))
        // A qBittorrent CSRF-védelme miatt kötelező a Referer
        assertEquals(server.url("/").toString().trimEnd('/'), req.getHeader("Referer"))
    }

    @Test(expected = QbException::class)
    fun loginWithWrongPasswordThrows() {
        server.enqueue(ok("Fails."))
        api.login()
    }

    @Test
    fun torrentListIsParsed() {
        server.enqueue(
            ok(
                """[{"hash":"abc","name":"Teszt.iso","state":"stoppedDL","progress":0.5,
                    "dlspeed":0,"upspeed":0,"size":1000,"eta":8640000,"ratio":0.0,
                    "category":"film","num_seeds":2,"num_leechs":1,"save_path":"/dl"}]"""
            )
        )
        val list = api.torrents()

        assertEquals(1, list.size)
        val t = list[0]
        assertEquals("Teszt.iso", t.name)
        assertEquals("film", t.category)
        assertEquals(0.5, t.progress, 0.0001)
        assertTrue("qBittorrent 5 'stoppedDL' állapot szünetnek számít", t.isPaused)
        assertEquals("/api/v2/torrents/info", server.takeRequest().path)
    }

    @Test
    fun transferInfoReadsSpeedsAndAltSpeedFlag() {
        server.enqueue(
            ok("""{"dl_info_speed":1024,"up_info_speed":2048,"dl_info_data":10,"up_info_data":20,"connection_status":"connected"}""")
        )
        server.enqueue(ok("1"))

        val info = api.transferInfo()

        assertEquals(1024L, info.dlSpeed)
        assertEquals(2048L, info.upSpeed)
        assertEquals("connected", info.connection)
        assertTrue(info.altSpeed)
    }

    @Test
    fun forbiddenResponseTriggersOneReloginAndRetry() {
        server.enqueue(forbidden())   // a munkamenet lejárt
        server.enqueue(ok("Ok."))     // újralépés
        server.enqueue(ok("[]"))      // a kérés megismétlése

        assertTrue(api.torrents().isEmpty())

        assertEquals("/api/v2/torrents/info", server.takeRequest().path)
        assertEquals("/api/v2/auth/login", server.takeRequest().path)
        assertEquals("/api/v2/torrents/info", server.takeRequest().path)
    }

    @Test
    fun persistentForbiddenFailsInsteadOfLooping() {
        server.enqueue(forbidden())
        server.enqueue(ok("Ok."))
        server.enqueue(forbidden())
        try {
            api.torrents()
            fail("Várt kivétel")
        } catch (e: QbException) {
            assertTrue(e.message!!.contains("jogosultság"))
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun newWebUiUsesStopAndStart() {
        server.enqueue(ok("2.11.2"))
        server.enqueue(ok())
        api.setPaused(listOf("h1", "h2"), paused = true)

        assertEquals("/api/v2/app/webapiVersion", server.takeRequest().path)
        val req = server.takeRequest()
        assertEquals("/api/v2/torrents/stop", req.path)
        assertTrue(req.body.readUtf8().contains("h1"))
    }

    @Test
    fun oldWebUiUsesPauseAndResume() {
        server.enqueue(ok("2.9.3"))   // webapiVersion (gyorsítótárazva, csak egyszer kérdezzük)
        server.enqueue(ok())          // pause
        server.enqueue(ok())          // resume
        api.setPaused(listOf("h1"), paused = true)
        api.setPaused(listOf("h1"), paused = false)

        assertEquals("/api/v2/app/webapiVersion", server.takeRequest().path)
        assertEquals("/api/v2/torrents/pause", server.takeRequest().path)
        assertEquals("/api/v2/torrents/resume", server.takeRequest().path)
    }

    @Test
    fun addUrlSendsMultipartWithUrlCategoryAndPausedFlag() {
        server.enqueue(ok("Ok."))
        api.addTorrent(AddSource.Url("magnet:?xt=urn:btih:abc"), category = "film", paused = true)

        val req = server.takeRequest()
        assertEquals("/api/v2/torrents/add", req.path)
        assertTrue(req.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("name=\"urls\""))
        assertTrue(body.contains("magnet:?xt=urn:btih:abc"))
        assertTrue(body.contains("name=\"category\""))
        assertTrue(body.contains("name=\"paused\""))
    }

    @Test
    fun addTorrentFileSendsBinaryPart() {
        server.enqueue(ok("Ok."))
        api.addTorrent(AddSource.File("teszt.torrent", byteArrayOf(1, 2, 3)), category = "", paused = false)

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("name=\"torrents\"; filename=\"teszt.torrent\""))
        assertFalse(body.contains("name=\"category\""))
    }

    @Test
    fun addFailureIsReported() {
        server.enqueue(ok("Fails."))
        try {
            api.addTorrent(AddSource.Url("nem-torrent"), category = "", paused = false)
            fail("Várt kivétel")
        } catch (e: QbException) {
            assertTrue(e.message!!.contains("hozzáadása"))
        }
    }

    @Test
    fun filePriorityIsSentForOneFile() {
        server.enqueue(ok())
        api.setFilePriority("hash1", index = 3, priority = 0)

        val req = server.takeRequest()
        assertEquals("/api/v2/torrents/filePrio", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("id=3"))
        assertTrue(body.contains("priority=0"))
    }

    @Test
    fun addSendsChosenSavePathToServer() {
        server.enqueue(ok("Ok."))
        api.addTorrent(AddSource.Url("magnet:?xt=urn:btih:abc"), category = "", paused = false, savePath = "/data/filmek")

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("name=\"savepath\""))
        assertTrue(body.contains("/data/filmek"))
    }

    @Test
    fun addWithoutSavePathOmitsField() {
        server.enqueue(ok("Ok."))
        api.addTorrent(AddSource.Url("magnet:?xt=urn:btih:abc"), category = "", paused = false)

        assertFalse(server.takeRequest().body.readUtf8().contains("name=\"savepath\""))
    }

    @Test
    fun savePathOptionsListsDefaultCategoriesAndTorrentPathsWithoutDuplicates() {
        server.enqueue(ok("""{"save_path":"/dl"}"""))
        server.enqueue(ok("""{"film":{"name":"film","savePath":"/dl/film"},"zene":{"name":"zene","savePath":"/dl"}}"""))
        server.enqueue(ok("""[{"save_path":"/dl/egyeb"},{"save_path":"/dl"},{"save_path":""}]"""))

        assertEquals(listOf("/dl", "/dl/film", "/dl/egyeb"), api.savePathOptions())
    }

    @Test
    fun trackersAreParsed() {
        server.enqueue(
            ok(
                """[{"url":"udp://tracker.example:80/announce","status":2,"tier":0,
                    "num_seeds":12,"num_leeches":3,"num_peers":15,"msg":""}]"""
            )
        )
        val list = api.trackers("h1")

        assertEquals(1, list.size)
        assertEquals("udp://tracker.example:80/announce", list[0].url)
        assertEquals("Működik", trackerStatus(list[0].status))
        assertEquals(12, list[0].seeds)
        assertEquals(3, list[0].leeches)
        assertEquals("/api/v2/torrents/trackers", server.takeRequest().path!!.substringBefore('?'))
    }

    @Test
    fun peersAreReadFromTorrentPeersMapSortedByAddress() {
        server.enqueue(
            ok(
                """{"full_update":true,"peers":{
                    "5.6.7.8:51413":{"client":"qBittorrent 5.0","progress":0.5,"dl_speed":100,
                        "up_speed":0,"country":"Hungary","connection":"BT","flags":"D"},
                    "1.2.3.4:6881":{"client":"","progress":1.0,"dl_speed":0,"up_speed":2000,
                        "country":"","connection":"uTP","flags":"U"}}}"""
            )
        )
        val peers = api.peers("h1")

        assertEquals(listOf("1.2.3.4:6881", "5.6.7.8:51413"), peers.map { it.address })
        assertEquals(2000L, peers[0].upSpeed)
        assertEquals("Hungary", peers[1].country)
        assertEquals("/api/v2/sync/torrentPeers", server.takeRequest().path!!.substringBefore('?'))
    }

    @Test
    fun peersReturnsEmptyWhenNoPeersKey() {
        server.enqueue(ok("""{"full_update":true}"""))
        assertTrue(api.peers("h1").isEmpty())
    }

    @Test
    fun propertiesIncludeGeneralFields() {
        server.enqueue(
            ok(
                """{"save_path":"/dl","total_size":1000,"share_ratio":1.5,"time_elapsed":60,
                    "nb_connections":4,"seeds_total":2,"comment":"c","pieces_num":10,"piece_size":262144,
                    "created_by":"qBittorrent","creation_date":1700000000,"addition_date":1700000100,
                    "completion_date":1700000500,"total_downloaded":900,"total_uploaded":300,
                    "total_wasted":0,"peers_total":7}"""
            )
        )
        val p = api.properties("h1")

        assertEquals(10, p.pieceCount)
        assertEquals("qBittorrent", p.createdBy)
        assertEquals(1700000000L, p.creationDate)
        assertEquals(900L, p.totalDownloaded)
        assertEquals(7, p.peersTotal)
    }

    @Test
    fun defaultSavePathIsReadFromPreferences() {
        server.enqueue(ok("""{"save_path":"/downloads","locale":"hu"}"""))

        assertEquals("/downloads", api.defaultSavePath())
        assertEquals("/api/v2/app/preferences", server.takeRequest().path)
    }
}
