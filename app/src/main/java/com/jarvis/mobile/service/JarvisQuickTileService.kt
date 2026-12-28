package com.jarvis.mobile.service

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.jarvis.mobile.voice.service.JarvisService

/**
 * Quick Settings Tile to summon J.A.R.V.I.S directly from the Android notification shade
 * without needing to say the wake word or leave the current app.
 */
class JarvisQuickTileService : TileService() {

    companion object {
        private const val TAG = "JarvisQuickTile"
    }

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (JarvisService.activeInstance != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "J.A.R.V.I.S"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = if (JarvisService.activeInstance != null) "Chạm để hỏi" else "Chạm để bật"
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val active = JarvisService.activeInstance
        if (active != null) {
            Log.i(TAG, "Quick Tile clicked -> starting manual voice interaction")
            active.startManualVoiceInteraction()
        } else {
            Log.i(TAG, "Quick Tile clicked -> starting JarvisService")
            val intent = Intent(this, JarvisService::class.java).apply {
                action = JarvisService.ACTION_START
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start JarvisService from Quick Tile: ${e.message}")
            }
        }
    }
}
