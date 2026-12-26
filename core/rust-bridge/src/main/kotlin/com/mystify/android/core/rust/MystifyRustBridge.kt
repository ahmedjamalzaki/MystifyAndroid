package com.mystify.android.core.rust

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import uniffi.mystify_android.MystifyEngine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads `libmystify_android.so` (compiled from original Mystify Rust crates via `cargo-ndk`)
 * and initializes `ndk-context` so `cpal` can open AAudio streams on Android.
 */
object MystifyRustBridge {
    @Volatile
    private var initialized = false

    init {
        System.loadLibrary("mystify_android")
    }

    @JvmStatic
    external fun nativeInitAndroidContext(context: Context)

    fun initAndroidContext(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                nativeInitAndroidContext(context.applicationContext)
                initialized = true
            }
        }
    }
}

@Singleton
class MystifyEngineHolder @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val engine: MystifyEngine by lazy {
        MystifyRustBridge.initAndroidContext(context)
        MystifyEngine(context.filesDir.absolutePath)
    }
}
