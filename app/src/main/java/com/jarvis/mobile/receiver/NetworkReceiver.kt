package com.jarvis.mobile.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import com.jarvis.mobile.engine.ProactiveEventEngine

class NetworkReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == ConnectivityManager.CONNECTIVITY_ACTION || action == "android.net.conn.CONNECTIVITY_CHANGE") {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNetwork = cm?.activeNetworkInfo
            val isConnected = activeNetwork != null && activeNetwork.isConnectedOrConnecting
            if (!isConnected) {
                ProactiveEventEngine.getInstance(context).onEventOccurred("NETWORK_LOST", "disconnected")
            }
        }
    }
}
