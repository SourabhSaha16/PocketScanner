package com.example.pocketscanner

import android.app.Application
import android.util.Log
import kotlinx.coroutines.launch
import org.opencv.android.OpenCVLoader

class PocketScannerApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (!OpenCVLoader.initLocal()) Log.e("PocketScanner", "OpenCV failed to load")
        container = AppContainer(this)
        // Clears temporary share copies and finishes pages left unrendered by an earlier run.
        container.appScope.launch { container.repository.resumeUnrendered() }
    }
}
