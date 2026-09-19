package com.sealbook.app

import android.app.Application

class SealbookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            System.loadLibrary("sealbook_android")
        } catch (_: UnsatisfiedLinkError) {
            // UniFFI can load the native library through its fallback loader.
        }
    }
}
