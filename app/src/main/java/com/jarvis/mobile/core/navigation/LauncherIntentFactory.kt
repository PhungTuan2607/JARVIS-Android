package com.jarvis.mobile.core.navigation

import android.content.Context
import android.content.Intent

object LauncherIntentFactory {
    fun createOpenAppIntent(context: Context): Intent {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        return (launchIntent ?: Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(context.packageName)
        }).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
    }
}
