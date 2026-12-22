package hu.kartorrent.data

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Élő teszt: a valódi qBittorrent-szerver ellen fut.
 * Csak akkor fut le, ha a QB_URL környezeti változó be van állítva
 * (különben kihagyja, nem bukik el). Futtatás: tools\proba.ps1 -Mit Teszt -QbUrl ...
 */
class QbLiveTest {

    @Test
    fun loginAndReadFromRealServer() {
        val url = System.getenv("QB_URL")
        assumeTrue("Élő teszt kihagyva: állítsd be a QB_URL, QB_USER, QB_PASS változókat", !url.isNullOrBlank())

        val api = QbApi(url!!, System.getenv("QB_USER").orEmpty(), System.getenv("QB_PASS").orEmpty())
        api.login()
        assertTrue("A verziószám 'v'-vel kezdődik", api.version().startsWith("v"))
        api.transferInfo()
        api.torrents()
        api.categories()
    }
}
