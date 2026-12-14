package com.jarvis.mobile.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.util.Log
import com.jarvis.mobile.engine.ProactiveEventEngine

class BatteryReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BatteryReceiver"
        private var lastTriggeredThreshold: Int = -1
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.d(TAG, "onReceive action: $action")

        when (action) {
            Intent.ACTION_POWER_CONNECTED -> {
                Log.d(TAG, "Power connected")
                ProactiveEventEngine.getInstance(context).onEventOccurred("POWER_CONNECTED", "connected")
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                Log.d(TAG, "Power disconnected")
                ProactiveEventEngine.getInstance(context).onEventOccurred("POWER_DISCONNECTED", "disconnected")
            }
            Intent.ACTION_BATTERY_CHANGED, Intent.ACTION_BATTERY_LOW -> {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale.toFloat()).toInt() else -1
                if (batteryPct >= 0) {
                    val currentThreshold = when {
                        batteryPct <= 5 -> 5
                        batteryPct <= 10 -> 10
                        batteryPct <= 20 -> 20
                        else -> -1
                    }
                    if (currentThreshold != -1 && currentThreshold != lastTriggeredThreshold) {
                        lastTriggeredThreshold = currentThreshold
                        ProactiveEventEngine.getInstance(context).onEventOccurred("BATTERY_LOW", batteryPct.toString())
                    } else if (batteryPct > 20) {
                        lastTriggeredThreshold = -1
                    }
                }
            }
        }
    }
}
