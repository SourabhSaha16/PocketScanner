package com.example.pocketscanner

import android.content.Context
import androidx.room.Room
import com.example.pocketscanner.data.PageStore
import com.example.pocketscanner.data.ScanRepository
import com.example.pocketscanner.data.db.ScanDatabase
import com.example.pocketscanner.export.ShareHelper
import com.example.pocketscanner.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency container (no DI framework, to keep the build light). */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database: ScanDatabase by lazy {
        Room.databaseBuilder(appContext, ScanDatabase::class.java, "scanner.db").build()
    }
    val settings = SettingsStore(appContext)
    val store = PageStore(appContext)
    val repository: ScanRepository by lazy { ScanRepository(database.dao(), store, settings, appScope) }
    val share = ShareHelper(appContext, store)
    val session = ScanSession()
}
