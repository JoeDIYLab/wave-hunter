package com.joesdiylab.wavehunter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

const val HELLO =
    """{"type":"hello","name":"Wave Hunter","fw":"0.1.0","protocol":1,"chip":"ESP32-S3","wifi_bands":["2.4"],"can":["wifi_scan","ble_scan"]}"""
const val LAB_AP =
    """{"type":"wifi","ssid":"LabAP","bssid":"AA:BB:CC:DD:EE:FF","band":"2.4","ch":6,"rssi":-48,"sec":"WPA2"}"""
const val LAB_BEACON =
    """{"type":"ble","name":"LabBeacon","addr":"AA:BB:CC:00:11:22","addr_type":"public","rssi":-60,"ibeacon":{"uuid":"B1E5B1E5-1AB0-4000-8000-00000000BEAC","major":1,"minor":1}}"""

fun ScannerState.read(vararg lines: String) = lines.fold(this) { s, l -> s.after(parseMessage(l)!!) }

@RunWith(RobolectricTestRunner::class)
class MessagesTest {
    @Test fun readsEachMessage() {
        val board = (parseMessage(HELLO) as Message.Hello).board
        assertEquals("ESP32-S3", board.chip)
        assertEquals(setOf("wifi_scan", "ble_scan"), board.can)
        assertEquals(
            WifiNetwork("LabAP", "AA:BB:CC:DD:EE:FF", "2.4", 6, -48, "WPA2"),
            (parseMessage(LAB_AP) as Message.Wifi).network,
        )
        val device = (parseMessage(LAB_BEACON) as Message.Ble).device
        assertEquals(IBeacon("B1E5B1E5-1AB0-4000-8000-00000000BEAC", 1, 1), device.beacon)
    }

    @Test fun ignoresWhatItDoesNotKnow() {
        assertNull(parseMessage("ESP-ROM:esp32s3-20210327"))
        assertNull(parseMessage(LAB_AP.dropLast(20)))
        assertNull(parseMessage("""{"type":"something_new"}"""))
        assertNull(parseMessage("""{"type":"pong"}"""))
        assertNull(parseMessage("""{"type":"wifi","ssid":"x"}"""))
        assertNull(parseMessage("""{"type":"round","scan":"zigbee"}"""))
        assertNull(parseMessage(""))
    }

    @Test fun joinsPiecesIntoLines() {
        val s = LineSplitter(maxLength = 10)
        assertEquals(emptyList<String>(), s.add("ab".toByteArray()))
        assertEquals(listOf("abc", "d"), s.add("c\r\nd\ne".toByteArray()))
        assertEquals(emptyList<String>(), s.add("x".repeat(50).toByteArray()))
        assertEquals(listOf("ok"), s.add("\nok\n".toByteArray()))
        val accent = "é\n".toByteArray()
        s.add(accent.copyOfRange(0, 1))
        assertEquals(listOf("é"), s.add(accent.copyOfRange(1, accent.size)))
    }

    @Test fun scanFillsTheListAndStopKeepsIt() {
        val s = ScannerState().read(HELLO, """{"type":"started","scan":"wifi"}""", LAB_AP)
        assertEquals(ScanKind.WIFI, s.scanning)
        assertEquals(1, s.rows(ScanKind.WIFI).size)
        val stopped = s.read("""{"type":"stopped","reason":"command"}""")
        assertNull(stopped.scanning)
        assertNull(stopped.notice)
        assertEquals(1, stopped.rows(ScanKind.WIFI).size)
    }

    @Test fun keepsTheNameWhenALaterPassHasNone() {
        val s = ScannerState().read(
            LAB_BEACON,
            """{"type":"ble","name":"","addr":"AA:BB:CC:00:11:22","addr_type":"public","rssi":-70}""",
        )
        val d = s.ble.getValue("AA:BB:CC:00:11:22").item
        assertEquals("LabBeacon", d.name)
        assertEquals(1, d.beacon?.major)
        assertEquals(-70, d.rssi)
    }

    @Test fun sortsBySignalAndFilters() {
        val s = ScannerState().read(
            """{"type":"wifi","ssid":"Far","bssid":"00:00:00:00:00:01","band":"5","ch":36,"rssi":-80,"sec":"WPA3"}""",
            LAB_AP,
        )
        assertEquals(listOf("LabAP", "Far"), s.rows(ScanKind.WIFI).map { it.title })
        assertEquals(listOf("Far"), s.copy(filter = "fa").rows(ScanKind.WIFI).map { it.title })
    }

    @Test fun savedScanFlagsNewAndGone() {
        // Save a scan of the lab, then scan again with one gone and one new.
        val saved = ScannerState(tab = ScanKind.WIFI).read(HELLO, """{"type":"started","scan":"wifi"}""", LAB_AP)
            .saveBaseline(ScanKind.WIFI)
        assertEquals(0 to 0, saved.changeCounts(ScanKind.WIFI))

        val next = saved.read(
            """{"type":"started","scan":"wifi"}""",      // clears the live list, keeps the saved one
            """{"type":"wifi","ssid":"Intruder","bssid":"02:00:00:00:00:09","band":"2.4","ch":1,"rssi":-50,"sec":"Open"}""",
        )
        assertEquals(1 to 1, next.changeCounts(ScanKind.WIFI))

        val rows = next.rows(ScanKind.WIFI)
        assertEquals(Change.NEW, rows.first { it.title == "Intruder" }.change)
        val gone = rows.first { it.title == "LabAP" }
        assertEquals(Change.MISSING, gone.change)
        assertNull(gone.rssi)                             // shown, but not seen now

        assertNull(next.clearBaseline(ScanKind.WIFI).changeCounts(ScanKind.WIFI))
    }

    @Test fun savedScanIsPerTab() {
        val s = ScannerState().read(HELLO, LAB_AP, LAB_BEACON).saveBaseline(ScanKind.WIFI)
        assertEquals(0 to 0, s.changeCounts(ScanKind.WIFI))
        assertNull(s.changeCounts(ScanKind.BLE))
    }

    // A dense Bluetooth scene: a lab beacon that disappears must flag Gone even
    // when a crowd of new transient devices arrives in the same scan.
    @Test fun goneShowsUpAmongManyNewDevices() {
        fun ble(addr: String, name: String = "") =
            """{"type":"ble","name":"$name","addr":"$addr","addr_type":"random","rssi":-55}"""

        val saved = ScannerState(tab = ScanKind.BLE)
            .read(HELLO, """{"type":"started","scan":"ble"}""", LAB_BEACON)
            .saveBaseline(ScanKind.BLE)

        val transient = (1..40).map { ble("11:22:33:44:55:%02X".format(it)) }.toTypedArray()
        val next = saved.read("""{"type":"started","scan":"ble"}""", *transient)

        // LabBeacon is gone, 40 new. The header count must say so, not just "new".
        assertEquals(40 to 1, next.changeCounts(ScanKind.BLE))

        // The diff view separates them cleanly.
        val (fresh, gone) = next.diff(ScanKind.BLE)
        assertEquals(40, fresh.size)
        assertEquals(listOf("LabBeacon"), gone.map { it.title })
        assertEquals(Change.MISSING, gone.single().change)

        // If the beacon comes back, it is no longer Gone.
        val back = next.read(LAB_BEACON)
        assertEquals(0, back.diff(ScanKind.BLE).second.size)
    }

    @Test fun flagsACopycatNameOnMoreThanOneRadio() {
        fun ap(ssid: String, bssid: String) =
            """{"type":"wifi","ssid":"$ssid","bssid":"$bssid","band":"2.4","ch":6,"rssi":-50,"sec":"WPA2"}"""

        // One name, one radio: no copycat.
        val one = ScannerState().read(LAB_AP)
        assertEquals(0, one.copycatCount())
        assertTrue(one.rows(ScanKind.WIFI).none { it.copycat })

        // Same name, a second radio: both rows flagged, count is 1.
        val two = ScannerState().read(ap("LabAP", "AA:BB:CC:DD:EE:FF"), ap("LabAP", "AA:BB:CC:DD:EE:00"))
        assertEquals(setOf("LabAP"), two.copycatSsids())
        assertEquals(1, two.copycatCount())
        assertEquals(2, two.rows(ScanKind.WIFI).count { it.copycat })

        // A blank (hidden) name on two radios is not treated as a copycat.
        val hidden = ScannerState().read(ap("", "00:00:00:00:00:01"), ap("", "00:00:00:00:00:02"))
        assertEquals(0, hidden.copycatCount())
    }

    @Test fun copycatsOnlyHidesEverythingElse() {
        fun ap(ssid: String, bssid: String) =
            """{"type":"wifi","ssid":"$ssid","bssid":"$bssid","band":"2.4","ch":6,"rssi":-50,"sec":"WPA2"}"""
        val s = ScannerState().read(
            ap("LabAP", "AA:BB:CC:DD:EE:FF"),
            ap("LabAP", "AA:BB:CC:DD:EE:00"),
            ap("Home", "11:22:33:44:55:66"),
        )
        assertEquals(listOf("Home", "LabAP", "LabAP"), s.rows(ScanKind.WIFI).map { it.title })
        val only = s.copy(copycatsOnly = true)
        assertEquals(listOf("LabAP", "LabAP"), only.rows(ScanKind.WIFI).map { it.title })
        // With no copycats around, the filter does nothing instead of emptying the list.
        val none = ScannerState().read(ap("Home", "11:22:33:44:55:66")).copy(copycatsOnly = true)
        assertEquals(listOf("Home"), none.rows(ScanKind.WIFI).map { it.title })
    }

    @Test fun fiveGigChannelsOnlyOfferedOnADualBandBoard() {
        // A 2.4 GHz board (the S3) offers All + channels 1-13, no 5 GHz.
        assertEquals(listOf(0) + (1..13), channelOptions(show5GHz = false))
        // A dual-band board (the C5) also offers the common 5 GHz channels.
        assertTrue(149 in channelOptions(show5GHz = true))

        val s3 = ScannerState().read(HELLO)
        assertEquals(false, s3.supports5GHz())
        val c5 = ScannerState().read(HELLO.replace("""["2.4"]""", """["2.4","5"]"""))
        assertEquals(true, c5.supports5GHz())
    }

    @Test fun exportsResultsAsCsv() {
        val s = ScannerState().read(
            LAB_AP,
            """{"type":"wifi","ssid":"Guest, Wi-Fi","bssid":"00:00:00:00:00:02","band":"5","ch":36,"rssi":-70,"sec":"Open"}""",
            LAB_BEACON,
        )
        val wifi = s.exportCsv(ScanKind.WIFI).trim().lines()
        assertEquals("SSID,BSSID,Band (GHz),Channel,RSSI (dBm),Security", wifi.first())
        assertEquals("LabAP,AA:BB:CC:DD:EE:FF,2.4,6,-48,WPA2", wifi[1])            // strongest first
        assertTrue("A comma in a name is quoted", wifi[2].startsWith("\"Guest, Wi-Fi\","))

        val ble = s.exportCsv(ScanKind.BLE).trim().lines()
        assertEquals("Name,Address,Address type,RSSI (dBm),iBeacon UUID,Major,Minor", ble.first())
        assertEquals(
            "LabBeacon,AA:BB:CC:00:11:22,public,-60,B1E5B1E5-1AB0-4000-8000-00000000BEAC,1,1",
            ble[1],
        )
        assertEquals("wave-hunter-wifi-20261230-1123.csv", csvFileName(ScanKind.WIFI, "20261230-1123"))
    }

    @Test fun refusesNewerFirmwareAndRestartEndsTheScan() {
        val newer = ScannerState().read(HELLO.replace("\"protocol\":1", "\"protocol\":2"))
        assertTrue(newer.connection is Connection.Failed)
        val restarted = ScannerState().read(HELLO, """{"type":"started","scan":"ble"}""", HELLO)
        assertNull(restarted.scanning)
    }

    @Test fun listCannotGrowForever() {
        var s = ScannerState()
        for (i in 0..MAX_RESULTS + 50) {
            s = s.after(Message.Ble(BleDevice("", "$i", true, -50, null))).after(Message.Round(ScanKind.BLE))
        }
        assertEquals(MAX_RESULTS, s.ble.size)
        assertTrue("0" !in s.ble)
    }
}
