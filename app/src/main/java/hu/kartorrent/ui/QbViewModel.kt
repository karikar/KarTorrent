package hu.kartorrent.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import hu.kartorrent.data.AddSource
import hu.kartorrent.data.Peer
import hu.kartorrent.data.QbApi
import hu.kartorrent.data.QbException
import hu.kartorrent.data.ReleaseInfo
import hu.kartorrent.data.ServerConfig
import hu.kartorrent.data.ServerStore
import hu.kartorrent.data.Torrent
import hu.kartorrent.data.TorrentFile
import hu.kartorrent.data.TorrentProps
import hu.kartorrent.data.TransferInfo
import hu.kartorrent.data.Tracker
import hu.kartorrent.data.UpdateChecker
import hu.kartorrent.data.isNewerVersion
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Filter(val label: String) {
    ALL("Mind"),
    DOWNLOADING("Letöltés"),
    SEEDING("Feltöltés"),
    PAUSED("Szüneteltetett"),
    ERRORED("Hibás"),
}

data class UiState(
    val config: ServerConfig = ServerConfig(),
    val connected: Boolean = false,
    val connecting: Boolean = false,
    /** A korábban használt szerverek (legutóbb használt elöl). */
    val savedServers: List<ServerConfig> = emptyList(),
    /** A szerveren használt mentési helyek; az első az alapértelmezett. */
    val savePathOptions: List<String> = emptyList(),
    /** Sötét mód; null, ha a rendszer beállítását követjük. */
    val darkTheme: Boolean? = null,
    /** Újabb verzió a GitHubon; a frissítés-dialógus ezt mutatja. */
    val update: ReleaseInfo? = null,
    val updateBusy: Boolean = false,
    val installedVersion: String = "",
    val transfer: TransferInfo? = null,
    val all: List<Torrent> = emptyList(),
    val categories: List<String> = emptyList(),
    val filter: Filter = Filter.ALL,
    val category: String? = null,
    val query: String = "",
    val selected: String? = null,
    val files: List<TorrentFile> = emptyList(),
    val props: TorrentProps? = null,
    val trackers: List<Tracker> = emptyList(),
    val peers: List<Peer> = emptyList(),
) {
    val visible: List<Torrent>
        get() = all.filter { t ->
            matchesFilter(t, filter) &&
                (category == null || t.category == category) &&
                (query.isBlank() || t.name.contains(query, ignoreCase = true))
        }

    val selectedTorrent: Torrent? get() = all.find { it.hash == selected }
}

private fun matchesFilter(t: Torrent, f: Filter) = when (f) {
    Filter.ALL -> true
    Filter.DOWNLOADING -> !t.isPaused && !t.isError && t.progress < 1.0
    Filter.SEEDING -> !t.isPaused && t.progress >= 1.0
    Filter.PAUSED -> t.isPaused
    Filter.ERRORED -> t.isError
}

class QbViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ServerStore(app)
    private val _state = MutableStateFlow(
        UiState(
            config = store.last() ?: ServerConfig(),
            savedServers = store.servers(),
            darkTheme = store.darkTheme(),
            installedVersion = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty(),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /**
     * Egyszeri üzenetek (snackbar). Szándékosan nem állapotban tároljuk:
     * egy állapot-üzenet törlése újraindítaná a megjelenítést, és az üzenet azonnal eltűnne.
     */
    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    /** A letöltött APK, amelyet a felületnek telepítenie kell (telepítő-ablak megnyitása). */
    private val _installRequests = Channel<File>(Channel.BUFFERED)
    val installRequests: Flow<File> = _installRequests.receiveAsFlow()

    private val updates = UpdateChecker()

    private var api: QbApi? = null
    private var pollJob: Job? = null
    private var refreshFailing = false

    private data class Snapshot(
        val transfer: TransferInfo,
        val torrents: List<Torrent>,
        val categories: List<String>,
        val props: TorrentProps?,
        val files: List<TorrentFile>?,
        val trackers: List<Tracker>?,
        val peers: List<Peer>?,
    )

    init {
        // Csak akkor csatlakozunk automatikusan, ha a mentett szerverhez nem kell jelszót újra megadni.
        val saved = _state.value.config
        if (saved.isSet && (saved.username.isNotBlank() || !saved.requiresLogin)) connect(saved, remember = true)
        checkForUpdate(manual = false)
    }

    private fun notify(text: String) {
        _events.trySend(text)
    }

    fun setDarkTheme(dark: Boolean) {
        store.setDarkTheme(dark)
        _state.update { it.copy(darkTheme = dark) }
    }

    // ---------- Frissítés ----------

    /**
     * Ellenőrzi, van-e újabb kiadás. Az automatikus (indítás utáni) ellenőrzés csendes:
     * hiba vagy nincs újabb verzió esetén nem zavar. A kézi ellenőrzés mindig ad visszajelzést.
     */
    fun checkForUpdate(manual: Boolean) {
        viewModelScope.launch {
            val installed = _state.value.installedVersion
            val latest = try {
                withContext(Dispatchers.IO) { updates.latest() }
            } catch (e: Exception) {
                if (manual) notify("Nem sikerült ellenőrizni a frissítést: ${e.message}")
                return@launch
            }
            if (latest != null && isNewerVersion(latest.version, installed)) {
                _state.update { it.copy(update = latest) }
            } else if (manual) {
                notify(if (latest == null) "Nincs elérhető kiadás." else "A program naprakész ($installed).")
            }
        }
    }

    /** A „Később” gomb: a dialógus eltűnik, a következő indításkor újra felajánljuk. */
    fun dismissUpdate() = _state.update { it.copy(update = null) }

    /** Letölti az aktuális frissítést, majd átadja a telepítőnek. */
    fun downloadUpdate() {
        val info = _state.value.update ?: return
        if (_state.value.updateBusy) return
        _state.update { it.copy(updateBusy = true) }
        viewModelScope.launch {
            try {
                val dir = File(getApplication<Application>().cacheDir, "updates")
                val file = withContext(Dispatchers.IO) {
                    updates.download(info.apkUrl, File(dir, "KarTorrent-${info.version}.apk"))
                }
                _state.update { it.copy(updateBusy = false, update = null) }
                _installRequests.send(file)
            } catch (e: Exception) {
                _state.update { it.copy(updateBusy = false) }
                notify("Letöltési hiba: ${e.message}")
            }
        }
    }

    // ---------- Kapcsolat ----------

    /**
     * Csatlakozás. A belépés akkor történik, ha van felhasználónév.
     * [remember] igaz esetben a belépési adatok is mentésre kerülnek; hamis esetben csak a cím.
     */
    fun connect(config: ServerConfig, remember: Boolean = true) {
        val toConnect = config.copy(requiresLogin = config.username.isNotBlank())
        _state.update { it.copy(connecting = true) }
        viewModelScope.launch {
            try {
                val client = QbApi(toConnect.url, toConnect.username, toConnect.password, toConnect.requiresLogin)
                val savePaths = withContext(Dispatchers.IO) {
                    client.login()
                    client.version()
                    client.savePathOptions()
                }
                store.remember(
                    if (remember) toConnect else toConnect.copy(username = "", password = "", requiresLogin = true),
                )
                _state.update { it.copy(savedServers = store.servers()) }
                api = client
                refreshFailing = false
                _state.update {
                    it.copy(config = toConnect, connected = true, connecting = false, savePathOptions = savePaths)
                }
                startPolling()
            } catch (e: Exception) {
                _state.update { it.copy(connected = false, connecting = false) }
                notify(e.message ?: "Kapcsolódási hiba")
            }
        }
    }

    fun disconnect() {
        pollJob?.cancel()
        api = null
        _state.update { it.copy(connected = false, all = emptyList(), selected = null, transfer = null) }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(3000)
            }
        }
    }

    private suspend fun refresh() {
        val client = api ?: return
        val selected = _state.value.selected
        try {
            val snap = withContext(Dispatchers.IO) {
                Snapshot(
                    transfer = client.transferInfo(),
                    torrents = client.torrents(),
                    categories = client.categories(),
                    props = selected?.let { client.properties(it) },
                    files = selected?.let { client.files(it) },
                    trackers = selected?.let { client.trackers(it) },
                    peers = selected?.let { client.peers(it) },
                )
            }
            refreshFailing = false
            _state.update {
                it.copy(
                    transfer = snap.transfer,
                    all = snap.torrents,
                    categories = snap.categories,
                    props = snap.props ?: it.props,
                    files = snap.files ?: it.files,
                    trackers = snap.trackers ?: it.trackers,
                    peers = snap.peers ?: it.peers,
                )
            }
        } catch (e: Exception) {
            // Ha a szerver tartósan elérhetetlen, ne jelenjen meg üzenet 3 másodpercenként.
            if (!refreshFailing) notify("Frissítés sikertelen: ${e.message}")
            refreshFailing = true
        }
    }

    /** Művelet futtatása a háttérszálon, utána azonnali frissítés. */
    private fun action(success: String? = null, block: suspend (QbApi) -> Unit) {
        val client = api
        if (client == null) {
            notify("Nincs kapcsolat a szerverrel")
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block(client) }
                if (success != null) notify(success)
                refresh()
            } catch (e: Exception) {
                notify("Hiba: ${e.message}")
            }
        }
    }

    // ---------- Szűrés, kiválasztás ----------

    fun setFilter(f: Filter) = _state.update { it.copy(filter = f) }
    fun setCategory(c: String?) = _state.update { it.copy(category = c) }
    fun setQuery(q: String) = _state.update { it.copy(query = q) }

    fun select(hash: String?) {
        _state.update {
            it.copy(selected = hash, files = emptyList(), props = null, trackers = emptyList(), peers = emptyList())
        }
        if (hash != null) viewModelScope.launch { refresh() }
    }

    // ---------- Műveletek ----------

    fun setPaused(hashes: List<String>, paused: Boolean) = action(
        success = if (paused) "Szüneteltetve" else "Folytatva",
    ) { it.setPaused(hashes, paused) }

    fun recheck(hashes: List<String>) = action("Újraellenőrzés elindítva") { it.recheck(hashes) }

    fun delete(hashes: List<String>, deleteFiles: Boolean) = action("Torrent törölve") {
        it.delete(hashes, deleteFiles)
    }

    fun toggleAltSpeed() = action { it.toggleAltSpeed() }

    fun setFilePriority(index: Int, priority: Int) {
        val hash = _state.value.selected ?: return
        action { it.setFilePriority(hash, index, priority) }
    }

    /** Frissíti a mentési helyek listáját (pl. az "új torrent" ablak megnyitásakor). */
    fun reloadSavePaths() {
        val client = api ?: return
        viewModelScope.launch {
            try {
                val paths = withContext(Dispatchers.IO) { client.savePathOptions() }
                _state.update { it.copy(savePathOptions = paths) }
            } catch (e: Exception) {
                notify("Mentési helyek betöltése sikertelen: ${e.message}")
            }
        }
    }

    fun addUrl(url: String, category: String, paused: Boolean, savePath: String) = action("Torrent hozzáadva") {
        it.addTorrent(AddSource.Url(url.trim()), category, paused, savePath)
    }

    fun addFile(uri: Uri, category: String, paused: Boolean, savePath: String) = action("Torrent hozzáadva") {
        val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { s -> s.readBytes() }
            ?: throw QbException("A fájl nem olvasható")
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "torrent.torrent"
        it.addTorrent(AddSource.File(name, bytes), category, paused, savePath)
    }

    /** Más appból (magnet vagy .torrent) érkező megnyitás: az alapértelmezett mentési helyre. */
    fun addExternal(uri: Uri) {
        if (uri.scheme == "magnet") addUrl(uri.toString(), category = "", paused = false, savePath = "")
        else addFile(uri, category = "", paused = false, savePath = "")
    }
}
