package com.gyj99.socket5android

import android.app.Application
import com.gyj99.socket5android.utils.Logger

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Logger.setDebug(BuildConfig.DEBUG)
        Logger.i("Socket5Android started")
    }
}
