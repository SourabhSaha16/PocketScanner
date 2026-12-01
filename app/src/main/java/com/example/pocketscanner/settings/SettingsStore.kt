package com.example.pocketscanner.settings

import android.content.Context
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
)

/** Jetpack DataStore: remembers the last-used filter. */
class SettingsStore(private val context: Context) {
    private val filterKey = stringPreferencesKey("default_filter")

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            defaultFilter = PageFilter.parse(p[filterKey]),
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setDefaultFilter(f: PageFilter) {
        context.dataStore.edit { it[filterKey] = f.name }
    }
}
