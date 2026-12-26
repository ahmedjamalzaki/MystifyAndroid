package com.mystify.android

import android.app.Application
import com.mystify.android.core.rust.MystifyRustBridge
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MystifyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MystifyRustBridge.initAndroidContext(this)
    }
}
