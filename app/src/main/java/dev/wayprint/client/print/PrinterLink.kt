package dev.wayprint.client.print

/** Common interface for Bluetooth Classic SPP and BLE links. */
interface PrinterLink {
    val isOpen: Boolean
    fun write(data: ByteArray)
    fun query(vararg commands: ByteArray): String?
    fun close()
}
