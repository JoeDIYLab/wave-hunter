package com.joesdiylab.wavehunter

sealed interface Connection {
    data object NoBoard : Connection
    data object WaitingForPermission : Connection
    data object PermissionDenied : Connection
    data object Connecting : Connection
    data object NoReply : Connection
    data class Failed(val reason: String) : Connection
    data class Ready(val board: Board) : Connection
}

// 0 means every channel. 1-13 are 2.4 GHz; the rest are the common 5 GHz ones,
// which only a dual-band board (the ESP32-C5) can actually scan.
val WIFI_CHANNELS = listOf(0) + (1..13) + listOf(36, 40, 44, 48, 149, 153, 157, 161)

/** The channels to offer: 5 GHz ones only when a dual-band board is connected. */
fun channelOptions(show5GHz: Boolean): List<Int> = WIFI_CHANNELS.filter { it <= 13 || show5GHz }

/** A result, and the last scan pass that saw it. */
data class Seen<T>(val item: T, val round: Int)

/** How a row compares with the saved scan. Null when nothing is saved. */
enum class Change { NEW, PRESENT, MISSING }

/** One line of a list, ready to draw. */
data class Row(
    val key: String,
    val title: String,
    val titleKnown: Boolean,   // a real name, not a "Hidden network" stand-in
    val line: String,
    val rssi: Int?,            // null for a device that is in the saved scan but gone now
    val stale: Boolean,
    val change: Change?,
    val copycat: Boolean = false,   // a Wi-Fi name also seen from another address
)

/** What the saved scan remembers about one device, so a missing one still reads well. */
data class Saved(val title: String, val titleKnown: Boolean, val line: String)

data class ScannerState(
    val connection: Connection = Connection.NoBoard,
    val tab: ScanKind = ScanKind.WIFI,
    val scanning: ScanKind? = null,
    val wifi: Map<String, Seen<WifiNetwork>> = emptyMap(),
    val ble: Map<String, Seen<BleDevice>> = emptyMap(),
    val wifiRound: Int = 0,
    val bleRound: Int = 0,
    val wifiBaseline: Map<String, Saved>? = null,
    val bleBaseline: Map<String, Saved>? = null,
    val changesOnly: Boolean = false,
    val copycatsOnly: Boolean = false,   // Wi-Fi list shows only the copycat rows
    val channel: Int = 0,          // which Wi-Fi channel to scan; 0 = all channels
    val filter: String = "",
    val notice: String? = null,
) {
    val board: Board? get() = (connection as? Connection.Ready)?.board

    fun canScan(kind: ScanKind) = board?.can?.contains(kind.command) == true

    /** True when a dual-band board (the ESP32-C5) is connected. */
    fun supports5GHz() = board?.wifiBands?.contains("5") == true

    private fun baseline(kind: ScanKind) = if (kind == ScanKind.WIFI) wifiBaseline else bleBaseline

    fun hasResults(kind: ScanKind) = if (kind == ScanKind.WIFI) wifi.isNotEmpty() else ble.isNotEmpty()

    fun hasBaseline(kind: ScanKind) = baseline(kind) != null

    /**
     * Wi-Fi names seen from more than one address. Usually a mesh or a range
     * extender, but it can also be a lookalike network set up to fool people.
     */
    fun copycatSsids(): Set<String> =
        wifi.values.map { it.item }
            .filter { it.ssid.isNotBlank() }
            .groupBy { it.ssid }
            .filterValues { group -> group.map { it.bssid }.distinct().size >= 2 }
            .keys

    fun copycatCount() = copycatSsids().size

    /** The rows to show on a tab: what's here now, strongest first, then what's gone. */
    fun rows(kind: ScanKind): List<Row> {
        val copycats = if (kind == ScanKind.WIFI) copycatSsids() else emptySet()
        val present = when (kind) {
            ScanKind.WIFI -> wifi.values
                .filter { it.item.ssid.contains(filter, true) || it.item.bssid.contains(filter, true) }
                .filter { !copycatsOnly || copycats.isEmpty() || it.item.ssid in copycats }
                .sortedWith(compareByDescending<Seen<WifiNetwork>> { it.item.rssi }.thenBy { it.item.bssid })
                .map { it.item.row(wifiRound - it.round >= STALE_ROUNDS, it.item.ssid in copycats) }
            ScanKind.BLE -> ble.values
                .filter { it.item.name.contains(filter, true) || it.item.address.contains(filter, true) }
                .sortedWith(compareByDescending<Seen<BleDevice>> { it.item.rssi }.thenBy { it.item.address })
                .map { it.item.row(bleRound - it.round >= STALE_ROUNDS) }
        }
        val saved = baseline(kind) ?: return present
        val hereNow = present.mapTo(HashSet()) { it.key }
        val marked = present.map { it.copy(change = if (it.key in saved) Change.PRESENT else Change.NEW) }
        val gone = saved
            .filterKeys { it !in hereNow }
            .filter { (key, s) -> s.title.contains(filter, true) || key.contains(filter, true) }
            .map { (key, s) -> Row(key, s.title, s.titleKnown, s.line, null, stale = true, change = Change.MISSING) }
            .sortedBy { it.title.lowercase() }
        return marked + gone
    }

    /** New count and missing count for a tab, or null when no scan is saved. */
    fun changeCounts(kind: ScanKind): Pair<Int, Int>? {
        if (baseline(kind) == null) return null
        val rows = rowsUnfiltered(kind)
        return rows.count { it.change == Change.NEW } to rows.count { it.change == Change.MISSING }
    }

    private fun rowsUnfiltered(kind: ScanKind) = copy(filter = "").rows(kind)

    /** The New rows and the Gone rows for the diff view, both filtered. */
    fun diff(kind: ScanKind): Pair<List<Row>, List<Row>> {
        val rows = rows(kind)
        return rows.filter { it.change == Change.NEW } to rows.filter { it.change == Change.MISSING }
    }

    /** Remember the current scan, so the next one can be compared with it. */
    fun saveBaseline(kind: ScanKind): ScannerState = when (kind) {
        ScanKind.WIFI -> copy(wifiBaseline = wifi.mapValues { it.value.item.saved() })
        ScanKind.BLE -> copy(bleBaseline = ble.mapValues { it.value.item.saved() })
    }

    fun clearBaseline(kind: ScanKind): ScannerState = when (kind) {
        ScanKind.WIFI -> copy(wifiBaseline = null)
        ScanKind.BLE -> copy(bleBaseline = null)
    }

    /** All of the current results for a tab as CSV, newest-signal first. */
    fun exportCsv(kind: ScanKind): String = when (kind) {
        ScanKind.WIFI -> wifiCsv(
            wifi.values.map { it.item }.sortedWith(
                compareByDescending<WifiNetwork> { it.rssi }.thenBy { it.bssid }
            )
        )
        ScanKind.BLE -> bleCsv(
            ble.values.map { it.item }.sortedWith(
                compareByDescending<BleDevice> { it.rssi }.thenBy { it.address }
            )
        )
    }
}

/** Missed this many passes in a row: shown faded, because it may be gone. */
const val STALE_ROUNDS = 3

/** Many Bluetooth devices change address often, so old ones are dropped. */
const val MAX_RESULTS = 1000

private fun WifiNetwork.titlePair() =
    if (ssid.isBlank()) "Hidden network" to false else ssid to true

private fun WifiNetwork.lineText() = "$bssid\n$band GHz, channel $channel, $security"

private fun WifiNetwork.row(stale: Boolean, copycat: Boolean): Row {
    val (title, known) = titlePair()
    return Row(bssid, title, known, lineText(), rssi, stale, Change.PRESENT, copycat)
}

private fun WifiNetwork.saved(): Saved {
    val (title, known) = titlePair()
    return Saved(title, known, lineText())
}

private fun BleDevice.titlePair() =
    if (name.isBlank()) "No name" to false else name to true

private fun BleDevice.lineText() =
    address + (beacon?.let { "\niBeacon ${it.major}:${it.minor}" }.orEmpty())

private fun BleDevice.row(stale: Boolean): Row {
    val (title, known) = titlePair()
    return Row(address, title, known, lineText(), rssi, stale, Change.PRESENT)
}

private fun BleDevice.saved(): Saved {
    val (title, known) = titlePair()
    return Saved(title, known, lineText())
}

/** What the screen should show after a message from the board. */
fun ScannerState.after(message: Message): ScannerState = when (message) {
    is Message.Hello ->
        if (message.board.protocol > PROTOCOL) {
            copy(
                connection = Connection.Failed("This board's firmware is newer than the app. Update the app."),
                scanning = null,
            )
        } else {
            // A board says hello when it starts up, so it can't be scanning.
            copy(connection = Connection.Ready(message.board), scanning = null)
        }

    is Message.Started -> when (message.kind) {
        ScanKind.WIFI -> copy(scanning = message.kind, wifi = emptyMap(), wifiRound = 0, notice = null)
        ScanKind.BLE -> copy(scanning = message.kind, ble = emptyMap(), bleRound = 0, notice = null)
    }

    is Message.Wifi -> {
        val n = message.network
        copy(wifi = (wifi + (n.bssid to Seen(n, wifiRound))).trimmed())
    }

    is Message.Ble -> {
        // A device doesn't send its name every time. Keep what we know.
        val old = ble[message.device.address]?.item
        val d = message.device.copy(
            name = message.device.name.ifEmpty { old?.name.orEmpty() },
            beacon = message.device.beacon ?: old?.beacon,
        )
        copy(ble = (ble + (d.address to Seen(d, bleRound))).trimmed())
    }

    is Message.Round -> when (message.kind) {
        ScanKind.WIFI -> copy(wifiRound = wifiRound + 1)
        ScanKind.BLE -> copy(bleRound = bleRound + 1)
    }

    is Message.Stopped -> copy(
        scanning = null,
        notice = when (message.reason) {
            "command" -> null
            "idle" -> "The board stopped because it lost touch with the app."
            else -> notice ?: "The board stopped the scan."
        },
    )

    is Message.Error -> copy(notice = "Board: ${message.text}")
}

private fun <T> Map<String, Seen<T>>.trimmed(): Map<String, Seen<T>> {
    if (size <= MAX_RESULTS) return this
    val oldest = entries.minBy { it.value.round }.key
    return this - oldest
}
