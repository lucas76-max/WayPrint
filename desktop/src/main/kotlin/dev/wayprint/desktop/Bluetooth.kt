package dev.wayprint.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import java.io.Closeable
import java.io.File
import java.util.concurrent.TimeUnit

data class BtDevice(val name: String, val mac: String)

object Bluetooth {

    fun hasBluetoothctl(): Boolean = commandExists("bluetoothctl")

    fun scan(seconds: Int = 12): List<BtDevice> {
        val out = runProcess(listOf("bluetoothctl", "--timeout", seconds.toString(), "scan", "on"), seconds + 10L)
        val devices = linkedMapOf<String, BtDevice>()
        Regex("Device ([0-9A-F:]{17})\\s+(.+)").findAll(out).forEach { match ->
            val mac = match.groupValues[1]
            val name = match.groupValues[2].trim()
            if (name.isNotEmpty() && name != "(null)") devices[mac] = BtDevice(name, mac)
        }
        val known = runProcess(listOf("bluetoothctl", "devices"), 10)
        Regex("Device ([0-9A-F:]{17})\\s+(.+)").findAll(known).forEach { match ->
            devices.putIfAbsent(match.groupValues[1], BtDevice(match.groupValues[2].trim(), match.groupValues[1]))
        }
        return devices.values.sortedWith(
            compareBy({ !looksLikePrinter(it.name) }, { it.name.lowercase() })
        )
    }

    fun pair(mac: String, log: (String) -> Unit): Boolean {
        val script = "agent on\ndefault-agent\npower on\npair $mac\ntrust $mac\nquit\n"
        val output = runProcess(listOf("bluetoothctl"), 60, script)
        log(output.takeLast(400))
        val lower = output.lowercase()
        return "pairing successful" in lower || "alreadyexists" in lower || "already exists" in lower
    }

    private fun looksLikePrinter(name: String): Boolean =
        Regex("(?i)print|walk|yhk|pos|thermal|mp[a-z]?-").containsMatchIn(name)

    private fun commandExists(name: String): Boolean =
        runCatching {
            ProcessBuilder("sh", "-c", "command -v $name").start().waitFor(5L, TimeUnit.SECONDS)
        }.getOrDefault(false)

    private fun runProcess(command: List<String>, timeoutSeconds: Long, input: String? = null): String {
        return runCatching {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            if (input != null) process.outputStream.bufferedWriter().use { it.write(input) }
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            output
        }.getOrDefault("")
    }
}

/** RFCOMM (SPP) socket through libc, so no root and no rfcomm device is needed. */
class RfcommPrinter(private val mac: String, private val channel: Int) : Closeable {

    private var fd = -1
    private var output: java.io.OutputStream? = null

    fun connect() {
        val socket = LibC.INSTANCE.socket(AF_BLUETOOTH, SOCK_STREAM, BTPROTO_RFCOMM)
        if (socket < 0) throw IllegalStateException("socket() a échoué (errno ${Native.getLastError()})")
        fd = socket

        val address = Memory(10)
        address.clear()
        address.setShort(0L, AF_BLUETOOTH.toShort())
        val parts = mac.split(":").map { it.toInt(16) }
        for (i in 0 until 6) address.setByte((2 + i).toLong(), parts[5 - i].toByte())
        address.setByte(8L, channel.toByte())

        val result = LibC.INSTANCE.connect(fd, address, 10)
        if (result != 0) {
            val errno = Native.getLastError()
            runCatching { LibC.INSTANCE.close(fd) }
            fd = -1
            throw IllegalStateException("connexion RFCOMM refusée (canal $channel, errno $errno)")
        }
        output = object : java.io.OutputStream() {
            override fun write(b: Int) {
                val buf = byteArrayOf(b.toByte())
                write(buf, 0, 1)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                var offset = off
                var remaining = len
                while (remaining > 0) {
                    val written = LibC.INSTANCE.write(fd, b.copyOfRange(offset, offset + remaining), remaining)
                    if (written <= 0) throw java.io.IOException("écriture Bluetooth impossible")
                    offset += written
                    remaining -= written
                }
            }
        }
    }

    fun write(data: ByteArray) {
        val stream = output ?: throw IllegalStateException("Liaison non connectée")
        var offset = 0
        while (offset < data.size) {
            val count = minOf(500, data.size - offset)
            stream.write(data, offset, count)
            offset += count
        }
        stream.flush()
    }

    fun query(vararg commands: ByteArray): String? {
        if (fd < 0) return null
        val answers = StringBuilder()
        for (command in commands) {
            runCatching { output?.write(command); output?.flush() }
            val deadline = System.currentTimeMillis() + 900
            val buffer = ByteArray(128)
            while (System.currentTimeMillis() < deadline) {
                val read = LibC.INSTANCE.recv(fd, buffer, buffer.size, MSG_DONTWAIT)
                if (read > 0) {
                    if (answers.isNotEmpty()) answers.append(' ')
                    answers.append(String(buffer, 0, read, Charsets.ISO_8859_1).trim())
                    break
                }
                Thread.sleep(50)
            }
        }
        return answers.toString().ifBlank { null }
    }

    override fun close() {
        output = null
        if (fd >= 0) {
            runCatching { LibC.INSTANCE.close(fd) }
            fd = -1
        }
    }

    private interface LibC : Library {
        fun socket(domain: Int, type: Int, protocol: Int): Int
        fun connect(fd: Int, address: Memory, length: Int): Int
        fun write(fd: Int, buffer: ByteArray, count: Int): Int
        fun recv(fd: Int, buffer: ByteArray, length: Int, flags: Int): Int
        fun close(fd: Int): Int

        companion object {
            val INSTANCE: LibC = Native.load("c", LibC::class.java)
        }
    }

    private companion object {
        const val AF_BLUETOOTH = 31
        const val SOCK_STREAM = 1
        const val BTPROTO_RFCOMM = 3
        const val MSG_DONTWAIT = 0x40
    }
}

object BluetoothSetup {
    fun adapterPresent(): Boolean {
        val output = runCatching {
            val process = ProcessBuilder("bluetoothctl", "list").redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().readText()
            process.waitFor(5L, TimeUnit.SECONDS)
            text
        }.getOrDefault("")
        return "Controller " in output
    }

    fun bluetoothServiceHint(): String =
        "Vérifiez que le service Bluetooth est actif :\n" +
            "  sudo systemctl enable --now bluetooth\n" +
            "  rfkill list bluetooth   (puis sudo rfkill unblock bluetooth)"

    fun isPdf(file: File): Boolean = file.extension.equals("pdf", ignoreCase = true)
}
