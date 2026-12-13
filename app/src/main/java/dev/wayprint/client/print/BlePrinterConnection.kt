package dev.wayprint.client.print

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID

/**
 * BLE fallback. The official app ships these identifiers but normally uses SPP.
 * Characteristic writes are sent without response in MTU-sized blocks.
 */
@SuppressLint("MissingPermission")
class BlePrinterConnection(
    private val context: Context,
    private val device: BluetoothDevice,
) : PrinterLink {

    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var chunk = 20

    override var isOpen: Boolean = false
        private set

    suspend fun connect() {
        val ready = CompletableDeferred<Unit>()
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    isOpen = false
                    if (!ready.isCompleted) {
                        ready.completeExceptionally(IOException("BLE disconnected"))
                    }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (!ready.isCompleted) {
                        ready.completeExceptionally(IOException("BLE service discovery failed"))
                    }
                    return
                }
                characteristic = g.getService(SERVICE)?.getCharacteristic(CHARACTERISTIC)
                if (characteristic == null) {
                    if (!ready.isCompleted) {
                        ready.completeExceptionally(IOException("Printer BLE service not found"))
                    }
                    return
                }
                g.requestMtu(247)
                isOpen = true
                if (!ready.isCompleted) ready.complete(Unit)
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                chunk = (mtu - 3).coerceAtLeast(20)
            }

            override fun onCharacteristicWrite(
                g: BluetoothGatt,
                ch: BluetoothGattCharacteristic,
                status: Int,
            ) = Unit

            override fun onDescriptorWrite(
                g: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) = Unit
        }

        gatt = withContext(Dispatchers.Default) {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        }
        if (gatt == null) throw IOException("Cannot open the BLE link")
        withTimeout(15_000) { ready.await() }
    }

    override fun write(data: ByteArray) {
        val g = gatt ?: throw IOException("BLE is not connected")
        val ch = characteristic ?: throw IOException("BLE characteristic missing")
        var offset = 0
        while (offset < data.size) {
            val count = minOf(chunk, data.size - offset)
            val block = data.copyOfRange(offset, offset + count)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, block, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            } else {
                @Suppress("DEPRECATION")
                ch.value = block
                @Suppress("DEPRECATION")
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
            offset += count
            Thread.sleep(12)
        }
    }

    override fun query(vararg commands: ByteArray): String? = null

    override fun close() {
        isOpen = false
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }

    private companion object {
        val SERVICE: UUID = UUID.fromString("e7810a71-73ae-499d-8c15-faa9aef0c3f2")
        val CHARACTERISTIC: UUID = UUID.fromString("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f")
    }
}
