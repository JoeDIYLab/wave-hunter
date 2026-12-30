package com.joesdiylab.wavehunter

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Checks the screens, and saves pictures of them in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h1000dp-xhdpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun show(name: String, state: ScannerState, onStop: () -> Unit = {}) {
        rule.setContent { ScannerTheme { ScannerScreen(state, onStop = onStop) } }
        save(name)
    }

    private fun save(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val wifi = ScannerState().read(
        HELLO,
        """{"type":"started","scan":"wifi"}""",
        """{"type":"wifi","ssid":"Old network","bssid":"02:00:00:00:00:04","band":"2.4","ch":11,"rssi":-71,"sec":"WPA2"}""",
        """{"type":"round","scan":"wifi"}""",
        """{"type":"round","scan":"wifi"}""",
        """{"type":"round","scan":"wifi"}""",
        LAB_AP,
        """{"type":"wifi","ssid":"A network with a very long name!!","bssid":"02:00:00:00:00:02","band":"5","ch":149,"rssi":-63,"sec":"WPA2/WPA3"}""",
        """{"type":"wifi","ssid":"","bssid":"02:00:00:00:00:03","band":"2.4","ch":1,"rssi":-86,"sec":"Open"}""",
    )

    @Test fun noBoard() {
        show("1-no-board", ScannerState())
        rule.onNodeWithText("Start Wi-Fi scan").assertIsNotEnabled()
    }

    @Test fun wifiScanCanBeStopped() {
        var stops = 0
        show("2-wifi", wifi) { stops++ }
        rule.onNodeWithText("Hidden network").assertIsDisplayed()
        rule.onNodeWithText("Stop Wi-Fi scan").performClick()
        assertEquals(1, stops)
    }

    @Test fun stopStaysVisibleOnTheOtherTab() {
        show("3-bluetooth-tab", wifi.copy(tab = ScanKind.BLE))
        rule.onNodeWithText("Stop Wi-Fi scan").assertIsDisplayed()
    }

    @Test fun bluetoothDetails() {
        show("4-bluetooth", ScannerState(tab = ScanKind.BLE).read(HELLO, """{"type":"started","scan":"ble"}""", LAB_BEACON))
        rule.onNodeWithText("LabBeacon").performClick()
        rule.onNodeWithText("B1E5B1E5-1AB0-4000-8000-00000000BEAC").assertIsDisplayed()
    }

    @Test fun whatChangedMarksNewAndGone() {
        // Save the lab's networks, then a later scan drops one and adds one.
        val changed = wifi.saveBaseline(ScanKind.WIFI).read(
            """{"type":"started","scan":"wifi"}""",
            LAB_AP,
            """{"type":"wifi","ssid":"Intruder AP","bssid":"02:00:00:00:00:07","band":"2.4","ch":6,"rssi":-55,"sec":"Open"}""",
        )
        show("5-what-changed", changed)
        rule.onAllNodesWithText("New").onFirst().assertIsDisplayed()
        rule.onAllNodesWithText("Gone").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Intruder AP").assertIsDisplayed()
        rule.onNodeWithText("Old network").assertIsDisplayed()   // in the saved scan, not seen now
    }

    @Test fun changesOnlyGroupsNewAndGone() {
        val changed = wifi.saveBaseline(ScanKind.WIFI).read(
            """{"type":"started","scan":"wifi"}""",
            LAB_AP,
            """{"type":"wifi","ssid":"Intruder AP","bssid":"02:00:00:00:00:07","band":"2.4","ch":6,"rssi":-55,"sec":"Open"}""",
        ).copy(changesOnly = true)
        show("6-changes-only", changed)
        rule.onNodeWithText("New since the saved scan (1)").assertIsDisplayed()
        rule.onNodeWithText("Gone since the saved scan (3)").assertIsDisplayed()
        rule.onNodeWithText("Intruder AP").assertIsDisplayed()
        rule.onNodeWithText("Old network").assertIsDisplayed()
        // LabAP is unchanged, so it is hidden in the changes-only view.
        rule.onAllNodesWithText("LabAP").assertCountEquals(0)
    }

    @Test fun channelPickerDefaultsToAll() {
        show("8-all-channels", wifi)
        rule.onNodeWithText("All channels").assertIsDisplayed()
    }

    @Test fun channelPickerShowsTheChosenChannel() {
        show("8b-one-channel", wifi.copy(channel = 6))
        rule.onNodeWithText("Channel 6  ·  2.4 GHz").assertIsDisplayed()
    }


    private val copycat = ScannerState().read(
        HELLO,
        """{"type":"started","scan":"wifi"}""",
        LAB_AP,
        """{"type":"wifi","ssid":"LabAP","bssid":"02:00:00:00:00:08","band":"2.4","ch":11,"rssi":-67,"sec":"Open"}""",
        """{"type":"wifi","ssid":"Home","bssid":"11:22:33:44:55:66","band":"2.4","ch":1,"rssi":-72,"sec":"WPA2"}""",
    )

    @Test fun copycatNameIsFlagged() {
        show("7-copycat", copycat)
        rule.onAllNodesWithText("Copycat").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Home").assertIsDisplayed()
        // The banner starts collapsed as a small pill, leaving room for the list.
        rule.onNodeWithText("1 copycat", substring = true).assertIsDisplayed()
    }

    @Test fun copycatsOnlyHidesTheRest() {
        show("7b-copycats-only", copycat.copy(copycatsOnly = true))
        rule.onAllNodesWithText("Copycat").onFirst().assertIsDisplayed()
        rule.onAllNodesWithText("Home").assertCountEquals(0)
    }
}
