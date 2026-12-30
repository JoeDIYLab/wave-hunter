package com.joesdiylab.wavehunter

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The newest message format this app understands. */
const val PROTOCOL = 1

enum class ScanKind(val command: String, val label: String) {
    WIFI("wifi_scan", "Wi-Fi"),
    BLE("ble_scan", "Bluetooth"),
}

data class Board(
    val name: String,
    val firmware: String,
    val protocol: Int,
    val chip: String,
    val wifiBands: List<String>,
    val can: Set<String>,
)

data class WifiNetwork(
    val ssid: String,
    val bssid: String,
    val band: String,
    val channel: Int,
    val rssi: Int,
    val security: String,
)

data class IBeacon(val uuid: String, val major: Int, val minor: Int)

data class BleDevice(
    val name: String,
    val address: String,
    val randomAddress: Boolean,
    val rssi: Int,
    val beacon: IBeacon?,
)

/** One line from the board. */
sealed interface Message {
    data class Hello(val board: Board) : Message
    data class Started(val kind: ScanKind) : Message
    data class Wifi(val network: WifiNetwork) : Message
    data class Ble(val device: BleDevice) : Message
    data class Round(val kind: ScanKind) : Message
    data class Stopped(val reason: String) : Message
    data class Error(val text: String) : Message
}

/**
 * Reads one line. Returns null for anything that isn't a complete message we
 * know, such as the board's own startup text or a line cut short by the cable.
 */
fun parseMessage(line: String): Message? {
    if (!line.startsWith("{")) return null
    return try {
        val o = JSONObject(line)
        when (o.getString("type")) {
            "hello" -> Message.Hello(
                Board(
                    name = o.getString("name"),
                    firmware = o.getString("fw"),
                    protocol = o.getInt("protocol"),
                    chip = o.optString("chip"),
                    wifiBands = o.optJSONArray("wifi_bands").strings(),
                    can = o.getJSONArray("can").strings().toSet(),
                )
            )
            "started" -> scanKind(o.getString("scan"))?.let { Message.Started(it) }
            "wifi" -> Message.Wifi(
                WifiNetwork(
                    ssid = o.getString("ssid"),
                    bssid = o.getString("bssid"),
                    band = o.optString("band"),
                    channel = o.getInt("ch"),
                    rssi = o.getInt("rssi"),
                    security = o.optString("sec"),
                )
            )
            "ble" -> Message.Ble(
                BleDevice(
                    name = o.getString("name"),
                    address = o.getString("addr"),
                    randomAddress = o.optString("addr_type") == "random",
                    rssi = o.getInt("rssi"),
                    beacon = o.optJSONObject("ibeacon")?.let {
                        IBeacon(it.getString("uuid"), it.getInt("major"), it.getInt("minor"))
                    },
                )
            )
            "round" -> scanKind(o.getString("scan"))?.let { Message.Round(it) }
            "stopped" -> Message.Stopped(o.optString("reason"))
            "error" -> Message.Error(o.optString("msg"))
            else -> null
        }
    } catch (_: JSONException) {
        null
    }
}

private fun scanKind(word: String) = when (word) {
    "wifi" -> ScanKind.WIFI
    "ble" -> ScanKind.BLE
    else -> null
}

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else List(length()) { getString(it) }

/** Turns the pieces of data that USB delivers into whole lines. */
class LineSplitter(private val maxLength: Int = 4096) {
    private val buffer = java.io.ByteArrayOutputStream()
    private var tooLong = false

    fun add(data: ByteArray): List<String> {
        val lines = mutableListOf<String>()
        for (b in data) {
            if (b == '\n'.code.toByte()) {
                if (!tooLong) lines += buffer.toByteArray().toString(Charsets.UTF_8).trim()
                buffer.reset()
                tooLong = false
            } else if (buffer.size() >= maxLength) {
                tooLong = true
            } else {
                buffer.write(b.toInt())
            }
        }
        return lines
    }
}
