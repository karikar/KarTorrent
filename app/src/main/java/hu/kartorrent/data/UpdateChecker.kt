package hu.kartorrent.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Egy GitHub-release, amelyben van letölthető APK. */
data class ReleaseInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val pageUrl: String,
)

/**
 * Frissítés-ellenőrzés a GitHub release-ek alapján.
 * A [apiUrl] a legutóbbi release végpontja; tesztben átírható.
 */
class UpdateChecker(
    private val client: OkHttpClient = OkHttpClient(),
    private val apiUrl: String = DEFAULT_API_URL,
) {

    /** A legutóbbi release, vagy null, ha nincs (pl. 404: nincs kiadás, vagy a tároló privát). */
    fun latest(): ReleaseInfo? {
        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "KarTorrent-Updater")
            .build()
        client.newCall(request).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("A frissítési szerver ${resp.code} választ adott.")
            return parseRelease(resp.body?.string().orEmpty())
        }
    }

    /** Letölti az APK-t a [dest] fájlba. */
    fun download(url: String, dest: File): File {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".part")
        val request = Request.Builder().url(url).header("User-Agent", "KarTorrent-Updater").build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("A letöltés ${resp.code} hibával állt meg.")
            val body = resp.body ?: throw IOException("Üres válasz a letöltésnél.")
            tmp.outputStream().use { out -> body.byteStream().use { it.copyTo(out) } }
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) throw IOException("Nem sikerült a letöltött fájl mentése.")
        return dest
    }

    companion object {
        const val DEFAULT_API_URL = "https://api.github.com/repos/karikar/KarTorrent/releases/latest"
    }
}

/** A release JSON-ból az első `.apk` mellékletet veszi; ha nincs ilyen, null. */
internal fun parseRelease(json: String): ReleaseInfo? {
    val o = JSONObject(json)
    val assets = o.optJSONArray("assets") ?: return null
    var apkUrl: String? = null
    for (i in 0 until assets.length()) {
        val a = assets.getJSONObject(i)
        if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
            apkUrl = a.optString("browser_download_url")
            break
        }
    }
    if (apkUrl.isNullOrBlank()) return null
    return ReleaseInfo(
        version = o.optString("tag_name").removePrefix("v"),
        notes = o.optString("body"),
        apkUrl = apkUrl,
        pageUrl = o.optString("html_url"),
    )
}

/** Igaz, ha a [candidate] verzió újabb az [installed]-nál (pl. "1.10" > "1.9"). */
internal fun isNewerVersion(candidate: String, installed: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate)
    val b = parts(installed)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
