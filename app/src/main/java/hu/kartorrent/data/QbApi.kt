package hu.kartorrent.data

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class QbException(message: String) : IOException(message)

data class TransferInfo(
    val dlSpeed: Long,
    val upSpeed: Long,
    val dlTotal: Long,
    val upTotal: Long,
    val connection: String,
    val altSpeed: Boolean,
)

data class Torrent(
    val hash: String,
    val name: String,
    val state: String,
    val progress: Double,
    val dlSpeed: Long,
    val upSpeed: Long,
    val size: Long,
    val eta: Long,
    val ratio: Double,
    val category: String,
    val seeds: Int,
    val peers: Int,
    val savePath: String,
) {
    /** qBittorrent 4.x: pausedDL/pausedUP, 5.x: stoppedDL/stoppedUP */
    val isPaused get() = state.startsWith("paused") || state.startsWith("stopped")
    val isError get() = state == "error" || state == "missingFiles"
}

data class TorrentFile(
    val index: Int,
    val name: String,
    val size: Long,
    val progress: Double,
    /** 0 = nem töltődik le, 1 = normál, 6 = magas, 7 = maximális */
    val priority: Int,
)

data class TorrentProps(
    val savePath: String,
    val totalSize: Long,
    val ratio: Double,
    val timeElapsed: Long,
    val peers: Int,
    val seeds: Int,
    val comment: String,
    val pieceCount: Int,
    val pieceSize: Long,
    val createdBy: String,
    /** Unix idő (másodperc), 0 ha ismeretlen */
    val creationDate: Long,
    val additionDate: Long,
    val completionDate: Long,
    val totalDownloaded: Long,
    val totalUploaded: Long,
    val totalWasted: Long,
    val peersTotal: Int,
)

data class Tracker(
    val url: String,
    /** 0 letiltva, 1 még nem kapcsolódott, 2 működik, 3 frissítés folyamatban, 4 nem működik */
    val status: Int,
    val tier: Int,
    val seeds: Int,
    val leeches: Int,
    val peers: Int,
    val message: String,
)

data class Peer(
    /** "ip:port" */
    val address: String,
    val client: String,
    /** 0.0–1.0 */
    val progress: Double,
    val dlSpeed: Long,
    val upSpeed: Long,
    val country: String,
    val connection: String,
    val flags: String,
)

sealed class AddSource {
    data class Url(val url: String) : AddSource()
    class File(val name: String, val bytes: ByteArray) : AddSource()
}

/**
 * Kliens a qBittorrent WebUI "API v2" felületéhez.
 * Belépés után a SID cookie-t a kliens tárolja; lejáratkor egyszer automatikusan újralépünk.
 */
class QbApi(
    baseUrl: String,
    private val username: String,
    private val password: String,
    /** false: a szerver belépés nélkül válaszol, ilyenkor nincs bejelentkezés. */
    private val requiresLogin: Boolean = true,
) {

    private val origin = baseUrl.trim().trimEnd('/')
    private val apiBase = "$origin/api/v2/"
    private val cookies = mutableListOf<Cookie>()
    private var webApiVersion: String? = null

    private val jar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(this@QbApi.cookies) {
                this@QbApi.cookies.removeAll { old -> cookies.any { it.name == old.name } }
                this@QbApi.cookies.addAll(cookies)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            synchronized(this@QbApi.cookies) { this@QbApi.cookies.filter { it.matches(url) } }
    }

    private val http = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // ---------- Alap HTTP ----------

    private fun url(path: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val b = (apiBase + path).toHttpUrl().newBuilder()
        query.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun get(path: String, query: Map<String, String> = emptyMap()): Request.Builder =
        Request.Builder().url(url(path, query))

    private fun post(path: String, vararg fields: Pair<String, String>): Request.Builder {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return Request.Builder().url(url(path)).post(form)
    }

    private fun send(builder: Request.Builder, retryOnAuth: Boolean = true): String {
        val request = builder.header("Referer", origin).build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 403 && retryOnAuth) {
                login()
                return send(builder, retryOnAuth = false)
            }
            if (!resp.isSuccessful) {
                throw QbException(
                    when (resp.code) {
                        403 -> "Nincs jogosultság (ellenőrizd a belépési adatokat)"
                        404 -> "A szerver nem ismeri ezt a műveletet (régi qBittorrent?)"
                        else -> "HTTP ${resp.code}: ${text.take(200)}"
                    }
                )
            }
            return text
        }
    }

    // ---------- Kapcsolat ----------

    fun login() {
        if (!requiresLogin) return
        val text = send(post("auth/login", "username" to username, "password" to password), retryOnAuth = false)
        if (text.trim() != "Ok.") throw QbException("Hibás felhasználónév vagy jelszó")
    }

    fun version(): String = send(get("app/version")).trim()

    private fun webApiVersion(): String =
        webApiVersion ?: send(get("app/webapiVersion")).trim().also { webApiVersion = it }

    /** A WebUI API 2.11-től (qBittorrent 5.0) a pause/resume helyett a stop/start végpontok használatosak. */
    private fun usesStartStop(): Boolean {
        val parts = webApiVersion().split('.').mapNotNull { it.toIntOrNull() }
        return parts.size >= 2 && (parts[0] > 2 || (parts[0] == 2 && parts[1] >= 11))
    }

    // ---------- Globális állapot ----------

    fun transferInfo(): TransferInfo {
        val o = JSONObject(send(get("transfer/info")))
        val alt = send(get("transfer/speedLimitsMode")).trim() == "1"
        return TransferInfo(
            dlSpeed = o.optLong("dl_info_speed"),
            upSpeed = o.optLong("up_info_speed"),
            dlTotal = o.optLong("dl_info_data"),
            upTotal = o.optLong("up_info_data"),
            connection = o.optString("connection_status"),
            altSpeed = alt,
        )
    }

    fun toggleAltSpeed() {
        send(post("transfer/toggleSpeedLimitsMode"))
    }

    fun categories(): List<String> {
        val o = JSONObject(send(get("torrents/categories")))
        return o.keys().asSequence().toList().sorted()
    }

    // ---------- Torrentek ----------

    fun torrents(): List<Torrent> {
        val arr = JSONArray(send(get("torrents/info")))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Torrent(
                hash = o.optString("hash"),
                name = o.optString("name"),
                state = o.optString("state"),
                progress = o.optDouble("progress", 0.0),
                dlSpeed = o.optLong("dlspeed"),
                upSpeed = o.optLong("upspeed"),
                size = o.optLong("size"),
                eta = o.optLong("eta"),
                ratio = o.optDouble("ratio", 0.0),
                category = o.optString("category"),
                seeds = o.optInt("num_seeds"),
                peers = o.optInt("num_leechs"),
                savePath = o.optString("save_path"),
            )
        }
    }

    fun properties(hash: String): TorrentProps {
        val o = JSONObject(send(get("torrents/properties", mapOf("hash" to hash))))
        return TorrentProps(
            savePath = o.optString("save_path"),
            totalSize = o.optLong("total_size"),
            ratio = o.optDouble("share_ratio", 0.0),
            timeElapsed = o.optLong("time_elapsed"),
            peers = o.optInt("nb_connections"),
            seeds = o.optInt("seeds_total"),
            comment = o.optString("comment"),
            pieceCount = o.optInt("pieces_num"),
            pieceSize = o.optLong("piece_size"),
            createdBy = o.optString("created_by"),
            creationDate = o.optLong("creation_date"),
            additionDate = o.optLong("addition_date"),
            completionDate = o.optLong("completion_date"),
            totalDownloaded = o.optLong("total_downloaded"),
            totalUploaded = o.optLong("total_uploaded"),
            totalWasted = o.optLong("total_wasted"),
            peersTotal = o.optInt("peers_total"),
        )
    }

    fun trackers(hash: String): List<Tracker> {
        val arr = JSONArray(send(get("torrents/trackers", mapOf("hash" to hash))))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Tracker(
                url = o.optString("url"),
                status = o.optInt("status"),
                tier = o.optInt("tier"),
                seeds = o.optInt("num_seeds"),
                leeches = o.optInt("num_leeches"),
                peers = o.optInt("num_peers"),
                message = o.optString("msg"),
            )
        }
    }

    /** A "sync/torrentPeers" a peereket címük szerinti objektumban adja vissza. */
    fun peers(hash: String): List<Peer> {
        val root = JSONObject(send(get("sync/torrentPeers", mapOf("hash" to hash, "rid" to "0"))))
        val map = root.optJSONObject("peers") ?: return emptyList()
        return map.keys().asSequence().map { address ->
            val o = map.getJSONObject(address)
            Peer(
                address = address,
                client = o.optString("client"),
                progress = o.optDouble("progress", 0.0),
                dlSpeed = o.optLong("dl_speed"),
                upSpeed = o.optLong("up_speed"),
                country = o.optString("country"),
                connection = o.optString("connection"),
                flags = o.optString("flags"),
            )
        }.sortedBy { it.address }.toList()
    }

    fun files(hash: String): List<TorrentFile> {
        val arr = JSONArray(send(get("torrents/files", mapOf("hash" to hash))))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            TorrentFile(
                index = o.optInt("index"),
                name = o.optString("name"),
                size = o.optLong("size"),
                progress = o.optDouble("progress", 0.0),
                priority = o.optInt("priority"),
            )
        }
    }

    fun setFilePriority(hash: String, index: Int, priority: Int) {
        send(post("torrents/filePrio", "hash" to hash, "id" to index.toString(), "priority" to priority.toString()))
    }

    fun setPaused(hashes: List<String>, paused: Boolean) {
        val endpoint = when {
            usesStartStop() && paused -> "torrents/stop"
            usesStartStop() -> "torrents/start"
            paused -> "torrents/pause"
            else -> "torrents/resume"
        }
        send(post(endpoint, "hashes" to hashes.joinToString("|")))
    }

    fun recheck(hashes: List<String>) {
        send(post("torrents/recheck", "hashes" to hashes.joinToString("|")))
    }

    fun delete(hashes: List<String>, deleteFiles: Boolean) {
        send(
            post(
                "torrents/delete",
                "hashes" to hashes.joinToString("|"),
                "deleteFiles" to deleteFiles.toString(),
            )
        )
    }

    /** A szerver alapértelmezett mentési helye (a qBittorrent gépének fájlrendszerében). */
    fun defaultSavePath(): String =
        JSONObject(send(get("app/preferences"))).optString("save_path")

    /**
     * A szerveren ténylegesen használt mentési helyek, duplikátumok nélkül:
     * először az alapértelmezett, majd a kategóriák helyei, végül a meglévő torrentek helyei.
     */
    fun savePathOptions(): List<String> {
        val paths = linkedSetOf<String>()
        defaultSavePath().takeIf { it.isNotBlank() }?.let { paths += it }

        val categories = JSONObject(send(get("torrents/categories")))
        categories.keys().asSequence().forEach { key ->
            categories.optJSONObject(key)?.optString("savePath")
                ?.takeIf { it.isNotBlank() }?.let { paths += it }
        }

        val torrents = JSONArray(send(get("torrents/info")))
        for (i in 0 until torrents.length()) {
            torrents.getJSONObject(i).optString("save_path")
                .takeIf { it.isNotBlank() }?.let { paths += it }
        }
        return paths.toList()
    }

    /**
     * Torrent hozzáadása. A [savePath] a qBittorrent gépének útvonala; üresen hagyva
     * a szerver alapértelmezett (vagy a kategóriához tartozó) helyét használja.
     */
    fun addTorrent(source: AddSource, category: String, paused: Boolean, savePath: String = "") {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        when (source) {
            is AddSource.Url -> body.addFormDataPart("urls", source.url)
            is AddSource.File -> body.addFormDataPart(
                "torrents",
                source.name,
                source.bytes.toRequestBody("application/x-bittorrent".toMediaType()),
            )
        }
        if (savePath.isNotBlank()) body.addFormDataPart("savepath", savePath.trim())
        if (category.isNotBlank()) body.addFormDataPart("category", category.trim())
        // qBittorrent 5.x a "stopped", korábbi verziók a "paused" mezőt várják – mindkettőt elküldjük.
        body.addFormDataPart("paused", paused.toString())
        body.addFormDataPart("stopped", paused.toString())

        val text = send(Request.Builder().url(url("torrents/add")).post(body.build()))
        if (text.trim() == "Fails.") throw QbException("A torrent hozzáadása sikertelen")
    }
}
