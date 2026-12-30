package com.joesdiylab.wavehunter

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ACTION_PERMISSION = "com.joesdiylab.wavehunter.USB_PERMISSION"
private const val HELLO_TRIES = 6
private const val HELLO_GAP_MS = 1000L
private const val PING_GAP_MS = 10_000L

class ScannerViewModel(app: Application) : AndroidViewModel(app) {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val _state = MutableStateFlow(ScannerState())
    val state = _state.asStateFlow()

    // One thread for the cable, so commands go out in the order they were given.
    private val cable = Dispatchers.IO.limitedParallelism(1)
    private var link: BoardLink? = null
    private var connecting: Job? = null

    private val usbEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(
                intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java
            )
            when (intent.action) {
                ACTION_PERMISSION ->
                    if (device != null && usb.hasPermission(device)) connect()
                    else _state.update { it.copy(connection = Connection.PermissionDenied) }

                UsbManager.ACTION_USB_DEVICE_DETACHED ->
                    if (device != null && device.deviceName == link?.device?.deviceName) {
                        disconnect(Connection.NoBoard)
                    } else if (link == null && BoardLink.findBoards(usb).isEmpty()) {
                        _state.update { it.copy(connection = Connection.NoBoard) }
                    }
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            app, usbEvents,
            IntentFilter(ACTION_PERMISSION).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        viewModelScope.launch {
            // Lets the board know we're still here. It stops by itself otherwise.
            while (isActive) {
                delay(PING_GAP_MS)
                if (_state.value.scanning != null) send("ping")
            }
        }
    }

    /** Safe to call at any time. Does nothing if a board is already connected. */
    fun connect() {
        if (link != null || connecting?.isActive == true) return
        val driver = BoardLink.findBoards(usb).firstOrNull()
        if (driver == null) {
            _state.update { it.copy(connection = Connection.NoBoard) }
            return
        }
        if (!usb.hasPermission(driver.device)) {
            _state.update { it.copy(connection = Connection.WaitingForPermission) }
            val intent = Intent(ACTION_PERMISSION).setPackage(getApplication<Application>().packageName)
            // Android adds the answer to this intent, so it must be changeable.
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            usb.requestPermission(
                driver.device, PendingIntent.getBroadcast(getApplication(), 0, intent, flags)
            )
            return
        }

        _state.update { it.copy(connection = Connection.Connecting, notice = null) }
        connecting = viewModelScope.launch {
            var opened: BoardLink? = null
            try {
                opened = withContext(cable) {
                    BoardLink.open(
                        usb, driver,
                        onLine = { line -> parseMessage(line)?.let { m -> _state.update { it.after(m) } } },
                        onLost = { viewModelScope.launch { disconnect(Connection.NoBoard) } },
                    )
                }
                link = opened
                // The board may still be starting up, so ask more than once.
                repeat(HELLO_TRIES) {
                    send("hello")
                    delay(HELLO_GAP_MS)
                    if (_state.value.connection != Connection.Connecting) return@launch
                }
                disconnect(Connection.NoReply)
            } catch (e: IOException) {
                disconnect(Connection.Failed(e.message ?: "The USB connection failed."))
            }
        }
    }

    fun start(kind: ScanKind) {
        val s = _state.value
        if (!s.canScan(kind)) return
        // Ask the board for one Wi-Fi channel, or every channel (0).
        val extra = if (kind == ScanKind.WIFI && s.channel != 0) "\"channel\":${s.channel}" else ""
        send(kind.command, extra)
    }

    fun stop() = send("stop")

    /** Leaving the app stops the scan. */
    fun onAppHidden() {
        if (_state.value.scanning != null) stop()
    }

    fun selectTab(kind: ScanKind) = _state.update { it.copy(tab = kind) }
    fun setFilter(text: String) = _state.update { it.copy(filter = text) }
    fun dismissNotice() = _state.update { it.copy(notice = null) }
    fun saveBaseline(kind: ScanKind) = _state.update { it.saveBaseline(kind) }
    fun clearBaseline(kind: ScanKind) = _state.update { it.clearBaseline(kind).copy(changesOnly = false) }
    fun setChangesOnly(on: Boolean) = _state.update { it.copy(changesOnly = on) }
    fun setCopycatsOnly(on: Boolean) = _state.update { it.copy(copycatsOnly = on) }
    fun setChannel(channel: Int) = _state.update { it.copy(channel = channel) }

    private fun send(command: String, extra: String = "") {
        val target = link ?: return
        viewModelScope.launch(cable) {
            try {
                target.send(command, extra)
            } catch (_: IOException) {
                withContext(Dispatchers.Main) {
                    if (link === target) disconnect(Connection.Failed("The board stopped answering. Unplug it and plug it back in."))
                }
            }
        }
    }

    private fun disconnect(reason: Connection) {
        link?.close()
        link = null
        // Results stay on the screen, so nothing is lost if the cable slips.
        _state.update { it.copy(connection = reason, scanning = null) }
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(usbEvents)
        link?.close()
    }
}
