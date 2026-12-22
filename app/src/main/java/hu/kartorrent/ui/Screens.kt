package hu.kartorrent.ui

import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.kartorrent.data.Peer
import hu.kartorrent.data.ReleaseInfo
import hu.kartorrent.data.ServerConfig
import hu.kartorrent.data.Tracker
import hu.kartorrent.data.Torrent
import hu.kartorrent.data.TorrentFile
import hu.kartorrent.data.TorrentProps
import hu.kartorrent.data.TransferInfo
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

// ---------- Kapcsolat képernyő ----------

/** Frissítés-ajánlat: a kiadási megjegyzésekkel és a letöltés-gombbal. */
@Composable
fun UpdateDialog(
    info: ReleaseInfo,
    installed: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Új verzió: ${info.version}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Jelenlegi verzió: $installed")
                Spacer(Modifier.height(8.dp))
                Text(info.notes.ifBlank { "Nincsenek kiadási megjegyzések." }.take(1500))
            }
        },
        confirmButton = {
            Button(onClick = onInstall, enabled = !busy) {
                Text(if (busy) "Letöltés..." else "Letöltés és telepítés")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Később") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(vm: QbViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf(s.config.url.ifEmpty { "http://192.168.1.10:8080" }) }
    var user by remember { mutableStateOf(s.config.username) }
    var pass by remember { mutableStateOf(s.config.password) }
    var keepLogin by remember { mutableStateOf(true) }
    var serverMenuOpen by remember { mutableStateOf(false) }
    val hasSaved = s.savedServers.isNotEmpty()

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "KarTorrent",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f),
            )
            Text("Sötét mód", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = s.darkTheme ?: isSystemInDarkTheme(),
                onCheckedChange = { vm.setDarkTheme(it) },
            )
        }
        Text(
            "Csatlakozás a qBittorrent webes felületéhez. Engedélyezd a qBittorrentben: " +
                "Beállítások → Webes felület.",
            style = MaterialTheme.typography.bodyMedium,
        )

        // Szerver címe: szabadon írható, a korábban használt szerverek közül is választható.
        ExposedDropdownMenuBox(
            expanded = serverMenuOpen,
            onExpandedChange = { serverMenuOpen = it && hasSaved },
        ) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Szerver címe") },
                supportingText = { Text("Pl. http://192.168.1.10:8080") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    if (hasSaved) ExposedDropdownMenuDefaults.TrailingIcon(expanded = serverMenuOpen)
                },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryEditable)
                    .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = serverMenuOpen && hasSaved,
                onDismissRequest = { serverMenuOpen = false },
            ) {
                s.savedServers.forEach { saved ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(saved.url, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (saved.username.isNotBlank()) "Felhasználó: ${saved.username}"
                                    else "Jelszó nélkül",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        },
                        onClick = {
                            url = saved.url
                            user = saved.username
                            pass = saved.password
                            serverMenuOpen = false
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text("Felhasználónév") },
            supportingText = { Text("Üresen hagyva belépés nélkül csatlakozik") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text("Jelszó") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { keepLogin = !keepLogin },
        ) {
            Checkbox(checked = keepLogin, onCheckedChange = { keepLogin = it })
            Text("Belépési adatok megjegyzése")
        }

        Button(
            onClick = {
                vm.connect(
                    ServerConfig(url = url.trim(), username = user.trim(), password = pass),
                    remember = keepLogin,
                )
            },
            enabled = url.isNotBlank() && !s.connecting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (s.connecting) {
                CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (s.connecting) "Csatlakozás..." else "Csatlakozás")
        }
        TextButton(
            onClick = { vm.checkForUpdate(manual = true) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Frissítések keresése (${s.installedVersion})") }
    }
}

// ---------- Fő lista ----------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(vm: QbViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("qBittorrent") },
                actions = {
                    TextButton(onClick = { vm.toggleAltSpeed() }) {
                        Text(
                            if (s.transfer?.altSpeed == true) "Alt. sebesség: BE" else "Alt. sebesség: KI",
                            color = if (s.transfer?.altSpeed == true) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text("Sötét", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = s.darkTheme ?: isSystemInDarkTheme(),
                        onCheckedChange = { vm.setDarkTheme(it) },
                    )
                    TextButton(onClick = { vm.disconnect() }) { Text("Kilépés") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Default.Add, contentDescription = "Torrent hozzáadása")
            }
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TransferCard(s.transfer)

            OutlinedTextField(
                value = s.query,
                onValueChange = vm::setQuery,
                label = { Text("Keresés") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // Tördelt sor: a chipek nem vágódnak le a széleknél, ahogy vízszintesen görgetett sorban tennék.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Filter.entries.forEach { f ->
                    FilterChip(
                        selected = s.filter == f,
                        onClick = { vm.setFilter(f) },
                        label = { Text(f.label) },
                    )
                }
            }

            if (s.categories.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = s.category == null,
                        onClick = { vm.setCategory(null) },
                        label = { Text("Minden kategória") },
                    )
                    s.categories.forEach { c ->
                        FilterChip(
                            selected = s.category == c,
                            onClick = { vm.setCategory(c) },
                            label = { Text(c) },
                        )
                    }
                }
            }

            val list = s.visible
            if (list.isEmpty()) {
                Text(
                    "Nincs megjeleníthető torrent",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(list, key = { it.hash }) { t ->
                    TorrentCard(
                        t = t,
                        onClick = { vm.select(t.hash) },
                        onToggle = { vm.setPaused(listOf(t.hash), !t.isPaused) },
                    )
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showAdd) AddDialog(vm) { showAdd = false }
}

@Composable
private fun TransferCard(info: TransferInfo?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            if (info == null) {
                Text("Adatok betöltése...", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    "↓ ${formatSpeed(info.dlSpeed)}   ↑ ${formatSpeed(info.upSpeed)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Letöltve: ${formatSize(info.dlTotal)} · Feltöltve: ${formatSize(info.upTotal)} · " +
                        "Kapcsolat: ${connectionLabel(info.connection)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun TorrentCard(t: Torrent, onClick: () -> Unit, onToggle: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(
                t.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { t.progress.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${(t.progress * 100).roundToInt()}% · ${formatSize(t.size)} · ${stateLabel(t)}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onToggle) { Text(if (t.isPaused) "Folytatás" else "Szünet") }
            }
            Text(
                "↓ ${formatSpeed(t.dlSpeed)}  ↑ ${formatSpeed(t.upSpeed)}  ·  Hátralévő idő: ${formatEta(t.eta)}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddDialog(vm: QbViewModel, onDone: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    // A szerveren használt mentési helyek listából választhatók; alapból az első (alapértelmezett).
    var savePath by remember(s.savePathOptions) { mutableStateOf(s.savePathOptions.firstOrNull().orEmpty()) }
    var pathMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.reloadSavePaths() }
    var paused by remember { mutableStateOf(false) }

    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.addFile(uri, category, paused, savePath)
            onDone()
        }
    }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Torrent hozzáadása") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Magnet link vagy URL") },
                    modifier = Modifier.fillMaxWidth(),
                )
                ExposedDropdownMenuBox(
                    expanded = pathMenuOpen,
                    onExpandedChange = { pathMenuOpen = it },
                ) {
                    OutlinedTextField(
                        value = savePath,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Letöltési hely a szerveren") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = pathMenuOpen) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )
                    ExposedDropdownMenu(
                        expanded = pathMenuOpen,
                        onDismissRequest = { pathMenuOpen = false },
                    ) {
                        s.savePathOptions.forEach { path ->
                            DropdownMenuItem(
                                text = { Text(path) },
                                onClick = {
                                    savePath = path
                                    pathMenuOpen = false
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Kategória (opcionális)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = paused, onCheckedChange = { paused = it })
                    Text("Szüneteltetve indítás")
                }
                TextButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text(".torrent fájl kiválasztása")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank(),
                onClick = {
                    vm.addUrl(url, category, paused, savePath)
                    onDone()
                },
            ) { Text("Hozzáadás") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Mégse") } },
    )
}

// ---------- Részletek ----------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(vm: QbViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteFiles by remember { mutableStateOf(false) }

    BackHandler { vm.select(null) }

    val t = s.selectedTorrent ?: return
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabTitles = listOf(
        "Általános",
        "Trackerek (${s.trackers.size})",
        "Peerek (${s.peers.size})",
        "Tartalom (${s.files.size})",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { vm.select(null) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Vissza")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            Text(
                "${stateLabel(t)} · ${(t.progress * 100).roundToInt()}%",
                style = MaterialTheme.typography.titleMedium,
            )
            LinearProgressIndicator(
                progress = { t.progress.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.setPaused(listOf(t.hash), !t.isPaused) }) {
                    Text(if (t.isPaused) "Folytatás" else "Szünet")
                }
                OutlinedButton(onClick = { vm.recheck(listOf(t.hash)) }) { Text("Újraellenőrzés") }
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Törlés") }
            }

            TabRow(selectedTabIndex = tab) {
                tabTitles.forEachIndexed { i, title ->
                    Tab(
                        selected = tab == i,
                        onClick = { tab = i },
                        text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> GeneralTab(t, s.props)
                    1 -> TrackersTab(s.trackers)
                    2 -> PeersTab(s.peers)
                    else -> ContentTab(s.files) { f, prio -> vm.setFilePriority(f.index, prio) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Torrent törlése?") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
                    Text("A letöltött fájlokat is törlöm")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(listOf(t.hash), deleteFiles)
                    confirmDelete = false
                    vm.select(null)
                }) {
                    Text("Törlés", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Mégse") } },
        )
    }
}

@Composable
private fun GeneralTab(t: Torrent, p: TorrentProps?) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { InfoRow("Név", t.name) }
        item { InfoRow("Hash", t.hash) }
        item { InfoRow("Méret", formatSize(t.size)) }
        item { InfoRow("Mentés helye", t.savePath) }
        item { InfoRow("Kategória", t.category.ifEmpty { "-" }) }
        item { InfoRow("Letöltési sebesség", formatSpeed(t.dlSpeed)) }
        item { InfoRow("Feltöltési sebesség", formatSpeed(t.upSpeed)) }
        item { InfoRow("Hátralévő idő", formatEta(t.eta)) }
        item { InfoRow("Arány", "%.2f".format(t.ratio)) }
        item { InfoRow("Kapcsolatok", "${t.seeds} seed · ${t.peers} peer") }
        if (p != null) {
            item { InfoRow("Letöltve összesen", formatSize(p.totalDownloaded)) }
            item { InfoRow("Feltöltve összesen", formatSize(p.totalUploaded)) }
            item { InfoRow("Hash-hibás adat", formatSize(p.totalWasted)) }
            item { InfoRow("Darabok", "${p.pieceCount} × ${formatSize(p.pieceSize)}") }
            item { InfoRow("Eltelt idő", formatEta(p.timeElapsed)) }
            item { InfoRow("Létrehozva", formatDate(p.creationDate)) }
            item { InfoRow("Hozzáadva", formatDate(p.additionDate)) }
            item { InfoRow("Befejezve", formatDate(p.completionDate)) }
            item { InfoRow("Készítette", p.createdBy.ifEmpty { "-" }) }
            if (p.comment.isNotBlank()) item { InfoRow("Megjegyzés", p.comment) }
        }
    }
}

@Composable
private fun TrackersTab(list: List<Tracker>) {
    if (list.isEmpty()) {
        EmptyHint("Nincs tracker adat.")
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(list, key = { it.url + it.tier }) { tr ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(tr.url, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${trackerStatus(tr.status)} · tier ${tr.tier}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Seed: ${tr.seeds} · Leecher: ${tr.leeches} · Peer: ${tr.peers}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (tr.message.isNotBlank()) {
                        Text(tr.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PeersTab(list: List<Peer>) {
    if (list.isEmpty()) {
        EmptyHint("Nincs csatlakozott peer.")
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(list, key = { it.address }) { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(p.address, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${p.client.ifEmpty { "ismeretlen kliens" }}${if (p.country.isNotBlank()) " · ${p.country}" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "${(p.progress * 100).roundToInt()}% · ↓ ${formatSpeed(p.dlSpeed)} · ↑ ${formatSpeed(p.upSpeed)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Kapcsolat: ${p.connection.ifEmpty { "-" }} · Jelzők: ${p.flags.ifEmpty { "-" }}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContentTab(files: List<TorrentFile>, onPriority: (TorrentFile, Int) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text(
                "A pipával jelölt fájlok töltődnek le.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (files.isEmpty()) item { EmptyHint("Nincs fájl adat.") }
        items(files, key = { it.index }) { f -> FileRow(f) { prio -> onPriority(f, prio) } }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp))
}

fun trackerStatus(status: Int): String = when (status) {
    0 -> "Letiltva"
    1 -> "Még nem kapcsolódott"
    2 -> "Működik"
    3 -> "Frissítés folyamatban"
    4 -> "Nem működik"
    else -> "Ismeretlen állapot"
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")

fun formatDate(epochSeconds: Long): String =
    if (epochSeconds <= 0) "-"
    else dateFormat.format(LocalDateTime.ofInstant(Instant.ofEpochSecond(epochSeconds), ZoneId.systemDefault()))

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.4f))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(0.6f),
        )
    }
}

@Composable
private fun FileRow(f: TorrentFile, onPriority: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = f.priority != 0, onCheckedChange = { onPriority(if (it) 1 else 0) })
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${formatSize(f.size)} · ${(f.progress * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------- Segédfüggvények ----------

fun formatSize(bytes: Long): String {
    val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return if (i == 0) "${bytes} B" else "%.1f %s".format(v, units[i])
}

fun formatSpeed(bytesPerSec: Long) = "${formatSize(bytesPerSec)}/s"

fun formatEta(seconds: Long): String {
    if (seconds < 0 || seconds >= 8_640_000) return "∞"
    val d = seconds / 86400
    val h = (seconds % 86400) / 3600
    val m = (seconds % 3600) / 60
    val sec = seconds % 60
    return when {
        d > 0 -> "${d}n ${h}ó"
        h > 0 -> "${h}ó ${m}p"
        m > 0 -> "${m}p ${sec}mp"
        else -> "${sec}mp"
    }
}

fun stateLabel(t: Torrent): String = when (t.state) {
    "downloading", "forcedDL" -> "Letöltés"
    "metaDL" -> "Metaadatok"
    "uploading", "forcedUP" -> "Feltöltés"
    "stalledDL", "stalledUP" -> "Nincs forgalom"
    "queuedDL", "queuedUP" -> "Sorban áll"
    "checkingDL", "checkingUP", "checkingResumeData" -> "Ellenőrzés"
    "pausedDL", "pausedUP", "stoppedDL", "stoppedUP" -> "Szüneteltetve"
    "error" -> "Hiba"
    "missingFiles" -> "Hiányzó fájlok"
    "moving" -> "Áthelyezés"
    "allocating" -> "Helyfoglalás"
    else -> t.state
}

fun connectionLabel(status: String): String = when (status) {
    "connected" -> "csatlakozva"
    "firewalled" -> "tűzfal mögött"
    "disconnected" -> "nincs kapcsolat"
    else -> status
}
