package com.jarvis.mobile.receiver

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.jarvis.mobile.engine.ProactiveEventEngine
import java.util.concurrent.ConcurrentHashMap

class BluetoothReceiver @JvmOverloads constructor(
    private val onBluetoothConnected: (() -> Unit)? = null,
    private val onBluetoothDisconnected: (() -> Unit)? = null
) : BroadcastReceiver() {

    companion object {
        private const val TAG = "BluetoothReceiver"
        private const val DEBOUNCE_MS = 5000L
        private val lastEventTimeByDevice = ConcurrentHashMap<String, Long>()
    }

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.d(TAG, "onReceive action: $action")

        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

        val deviceName = try {
            device?.name?.trim().orEmpty().ifBlank { "bluetooth" }
        } catch (_: SecurityException) {
            "bluetooth"
        }

        val now = System.currentTimeMillis()
        val eventKey = "$action:$deviceName"
        val lastTime = lastEventTimeByDevice[eventKey] ?: 0L
        if (now - lastTime < DEBOUNCE_MS) {
            Log.d(TAG, "Skipping debounced Bluetooth event: $eventKey (${now - lastTime}ms < 5000ms)")
            return
        }
        lastEventTimeByDevice[eventKey] = now

        when (action) {
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_OFF) {
                    Log.w(TAG, "Bluetooth adapter turned OFF; triggering disconnect handler")
                    onBluetoothDisconnected?.invoke()
                }
            }
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                Log.d(TAG, "Bluetooth ACL Connected: $deviceName")
                ProactiveEventEngine.getInstance(context).onEventOccurred("BLUETOOTH_CONNECTED", deviceName)
                onBluetoothConnected?.invoke()
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                Log.d(TAG, "Bluetooth ACL Disconnected: $deviceName")
                ProactiveEventEngine.getInstance(context).onEventOccurred("BLUETOOTH_DISCONNECTED", deviceName)
                onBluetoothDisconnected?.invoke()
            }
            Intent.ACTION_HEADSET_PLUG -> {
                val state = intent.getIntExtra("state", -1)
                Log.d(TAG, "Headset plug state changed: $state")
                if (state == 1) {
                    onBluetoothConnected?.invoke()
                } else if (state == 0) {
                    onBluetoothDisconnected?.invoke()
                }
            }
        }
    }
}
