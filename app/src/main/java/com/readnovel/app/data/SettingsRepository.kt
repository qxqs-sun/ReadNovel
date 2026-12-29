package com.readnovel.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.readnovel.app.core.model.ReadingSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val key = stringPreferencesKey("reading_settings")

    val settings: Flow<ReadingSettings> = context.dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            prefs[key]?.let { raw ->
                try {
                    json.decodeFromString<ReadingSettings>(raw)
                } catch (_: Exception) {
                    ReadingSettings()
                }
            } ?: ReadingSettings()
        }

    suspend fun current(): ReadingSettings = settings.first()

    suspend fun update(transform: (ReadingSettings) -> ReadingSettings) {
        context.dataStore.edit { prefs ->
            val current = prefs[key]?.let {
                try {
                    json.decodeFromString<ReadingSettings>(it)
                } catch (_: Exception) {
                    ReadingSettings()
                }
            } ?: ReadingSettings()
            prefs[key] = json.encodeToString(transform(current))
        }
    }

    suspend fun replace(settings: ReadingSettings) {
        context.dataStore.edit { prefs -> prefs[key] = json.encodeToString(settings) }
    }
}
