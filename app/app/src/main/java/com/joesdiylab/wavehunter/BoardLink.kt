package com.joesdiylab.wavehunter

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException

/** An open USB serial connection to one board. */
class BoardLink private constructor(
    val device: UsbDevice,
    private val port: UsbSerialPort,
    onLine: (String) -> Unit,
    onLost: () -> Unit,
) {
    @Volatile private var closed = false
    private val splitter = LineSplitter()
    private val reader = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
        override fun onNewData(data: ByteArray) = splitter.add(data).forEach(onLine)
        override fun onRunError(e: Exception) {
            if (!closed) onLost()
        }
    })

    /**
     * Waits until the cable has taken the data, so don't call it on the main
     * thread. [extra] is extra JSON fields, e.g. "\"channel\":6", or blank.
     */
    @Throws(IOException::class)
    fun send(command: String, extra: String = "") {
        val fields = if (extra.isEmpty()) "" else ",$extra"
        port.write("{\"cmd\":\"$command\"$fields}\n".toByteArray(), WRITE_TIMEOUT_MS)
    }

    fun close() {
        if (closed) return
        closed = true
        reader.stop()
        try {
            port.close()
        } catch (_: IOException) {
            // The cable is already out.
        }
    }

    companion object {
        private const val WRITE_TIMEOUT_MS = 1000

        fun findBoards(usb: UsbManager): List<UsbSerialDriver> =
            UsbSerialProber.getDefaultProber().findAllDrivers(usb)

        @Throws(IOException::class)
        fun open(
            usb: UsbManager,
            driver: UsbSerialDriver,
            onLine: (String) -> Unit,
            onLost: () -> Unit,
        ): BoardLink {
            val connection = usb.openDevice(driver.device)
                ?: throw IOException("Android could not open the USB device")
            val port = driver.ports.first()
            try {
                port.open(connection)
                port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                // Both on, in this order: ESP32 boards use these two signals to
                // reset themselves, and this combination leaves them running.
                port.dtr = true
                port.rts = true
            } catch (e: Exception) {
                try { port.close() } catch (_: IOException) { }
                throw if (e is IOException) e else IOException(e.message, e)
            }
            return BoardLink(driver.device, port, onLine, onLost).also { it.reader.start() }
        }
    }
}
