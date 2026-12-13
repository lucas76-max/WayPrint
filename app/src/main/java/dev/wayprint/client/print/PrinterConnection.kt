package dev.wayprint.client.print

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException

/** Bluetooth Classic SPP connection to a WalkPrint printer. */
class PrinterConnection(private val device: BluetoothDevice) : PrinterLink {

    private var socket: BluetoothSocket? = null

    override val isOpen: Boolean
        get() = socket?.isConnected == true

    fun connect() {
        val created = try {
            device.createRfcommSocketToServiceRecord(PrinterProtocol.SPP_UUID)
        } catch (_: Exception) {
            device.createInsecureRfcommSocketToServiceRecord(PrinterProtocol.SPP_UUID)
        }
        created.connect()
        socket = created
    }

    /** The printer accepts blocks of 500 bytes, like the official app. */
    override fun write(data: ByteArray) {
        val output = socket?.outputStream ?: throw IOException("Printer is not connected")
        var offset = 0
        while (offset < data.size) {
            val count = minOf(500, data.size - offset)
            output.write(data, offset, count)
            offset += count
        }
        output.flush()
    }

    /**
     * Sends each command and returns the printer answers, or null.
     * BluetoothSocket has no read timeout, so wait for buffered bytes.
     */
    override fun query(vararg commands: ByteArray): String? {
        val active = socket ?: return null
        val answers = StringBuilder()
        for (command in commands) {
            try {
                active.outputStream.write(command)
                active.outputStream.flush()
                val deadline = System.currentTimeMillis() + 1200
                while (System.currentTimeMillis() < deadline && active.inputStream.available() == 0) {
                    Thread.sleep(50)
                }
                val available = active.inputStream.available()
                if (available > 0) {
                    val buffer = ByteArray(minOf(available, 128))
                    val read = active.inputStream.read(buffer)
                    if (read > 0) {
                        if (answers.isNotEmpty()) answers.append(' ')
                        answers.append(String(buffer, 0, read, Charsets.ISO_8859_1).trim())
                    }
                }
            } catch (_: IOException) {
                // Some printers do not answer every command.
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return answers.toString().ifBlank { null }
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }
}
