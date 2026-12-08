package com.jarvis.mobile

import android.app.Application
import com.jarvis.mobile.core.di.AppContainer

class JarvisApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
