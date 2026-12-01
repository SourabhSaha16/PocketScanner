package com.example.pocketscanner.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.pocketscanner.scan.PageFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class Settings(
    val defaultFilter: PageFilter = PageFilter.MAGIC,
    val autoCapture: Boolean = true,
)

/** Jetpack DataStore: last-used filter and the auto-capture switch. */
class SettingsStore(private val context: Context) {
    private val filterKey = stringPreferencesKey("default_filter")
    private val autoKey = booleanPreferencesKey("auto_capture")

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            defaultFilter = PageFilter.parse(p[filterKey]),
            autoCapture = p[autoKey] ?: true,
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setDefaultFilter(f: PageFilter) {
        context.dataStore.edit { it[filterKey] = f.name }
    }

    suspend fun setAutoCapture(on: Boolean) {
        context.dataStore.edit { it[autoKey] = on }
    }
}
