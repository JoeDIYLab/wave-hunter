package com.joesdiylab.wavehunter

/** Comma-separated results, ready to open in a spreadsheet or Wireshark's notes. */

private fun csvField(value: String): String =
    // Quote anything with a comma, quote, or line break (RFC 4180). A name from
    // the air can hold any of these, so every text field goes through here.
    if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
        "\"" + value.replace("\"", "\"\"") + "\""
    } else {
        value
    }

private fun row(vararg fields: String) = fields.joinToString(",") { csvField(it) }

fun wifiCsv(networks: List<WifiNetwork>): String = buildString {
    append(row("SSID", "BSSID", "Band (GHz)", "Channel", "RSSI (dBm)", "Security"))
    append("\r\n")
    for (n in networks) {
        append(row(n.ssid, n.bssid, n.band, n.channel.toString(), n.rssi.toString(), n.security))
        append("\r\n")
    }
}

fun bleCsv(devices: List<BleDevice>): String = buildString {
    append(row("Name", "Address", "Address type", "RSSI (dBm)", "iBeacon UUID", "Major", "Minor"))
    append("\r\n")
    for (d in devices) {
        val b = d.beacon
        append(
            row(
                d.name,
                d.address,
                if (d.randomAddress) "random" else "public",
                d.rssi.toString(),
                b?.uuid.orEmpty(),
                b?.major?.toString().orEmpty(),
                b?.minor?.toString().orEmpty(),
            )
        )
        append("\r\n")
    }
}

/** A file name like wave-hunter-wifi-20261230-1123.csv. [stamp] is yyyyMMdd-HHmm. */
fun csvFileName(kind: ScanKind, stamp: String): String {
    val what = if (kind == ScanKind.WIFI) "wifi" else "bluetooth"
    return "wave-hunter-$what-$stamp.csv"
}
