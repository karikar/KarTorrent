package hu.kartorrent.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ServerConfig(
    val url: String = "",
    /** Csak akkor van használatban, ha [requiresLogin] igaz. */
    val username: String = "",
    val password: String = "",
    /** false: a szerver belépés nélkül is elérhető (pl. hitelesítés kikapcsolva). */
    val requiresLogin: Boolean = true,
) {
    val isSet get() = url.isNotBlank()

    /** Ugyanaz a szerver, a belépési adatok nélkül (a lista kulcsához). */
    val key get() = url.trim().trimEnd('/')
}

internal fun ServerConfig.toJson(): JSONObject = JSONObject()
    .put("url", url)
    .put("username", username)
    .put("password", password)
    .put("requiresLogin", requiresLogin)

internal fun serverFromJson(o: JSONObject): ServerConfig = ServerConfig(
    url = o.optString("url"),
    username = o.optString("username"),
    password = o.optString("password"),
    requiresLogin = o.optBoolean("requiresLogin", true),
)

/** Mentett szerverek (legutóbb használt elöl). A jelszó sima SharedPreferences-ben van. */
class ServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)

    /** A mentett szerverek, legutóbb használt elöl. */
    fun servers(): List<ServerConfig> {
        val raw = prefs.getString("servers", null)
        if (raw != null) {
            val arr = JSONArray(raw)
            return List(arr.length()) { serverFromJson(arr.getJSONObject(it)) }
        }
        // Régi (egyszerverés) beállítás átvétele
        val legacyUrl = prefs.getString("url", "").orEmpty()
        if (legacyUrl.isBlank()) return emptyList()
        return listOf(
            ServerConfig(
                url = legacyUrl,
                username = prefs.getString("username", "").orEmpty(),
                password = prefs.getString("password", "").orEmpty(),
            )
        )
    }

    /** Az utoljára használt szerver (automatikus csatlakozáshoz). */
    fun last(): ServerConfig? = servers().firstOrNull()

    /** Elmenti a szervert a lista elejére; ugyanazt a címet frissíti. */
    fun remember(config: ServerConfig) {
        val list = (listOf(config) + servers().filter { it.key != config.key }).take(MAX_SERVERS)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("servers", arr.toString()).remove("url").remove("username").remove("password").apply()
    }

    /** A sötét mód beállítása; null, ha a rendszer beállítását követjük. */
    fun darkTheme(): Boolean? =
        if (prefs.contains("dark")) prefs.getBoolean("dark", false) else null

    fun setDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean("dark", dark).apply()
    }

    companion object {
        const val MAX_SERVERS = 10
    }
}
