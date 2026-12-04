package com.example.homepanel.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Как показывать сохранённое: порядок и прятать ли просмотренное
enum class SavedSort { NEWEST, NAME, YEAR }

data class SavedPrefs(
    val sort: SavedSort = SavedSort.NEWEST,
    val hideWatched: Boolean = false,
)

// Фоновая проверка сервера: включена ли и как часто (WorkManager не даёт чаще 15 минут)
data class CheckSettings(
    val enabled: Boolean = false,
    val intervalMinutes: Int = 15,
)

// Настройки пользователя (DataStore — замена SharedPreferences на корутинах и Flow)
interface PreferencesRepository {
    val savedPrefs: Flow<SavedPrefs>
    suspend fun setSavedSort(sort: SavedSort)
    suspend fun setHideWatched(hide: Boolean)

    val checkSettings: Flow<CheckSettings>
    suspend fun setCheckEnabled(enabled: Boolean)
    suspend fun setCheckInterval(minutes: Int)
}

// Один файл settings.preferences_pb на всё приложение (его же использует CheckStore)
internal val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStorePreferencesRepository(context: Context) : PreferencesRepository {

    private val store = context.applicationContext.dataStore

    override val savedPrefs: Flow<SavedPrefs> = store.data.map { prefs ->
        SavedPrefs(
            // Неизвестное значение (например, после переименования) — порядок по умолчанию
            sort = prefs[SORT]?.let { name -> SavedSort.entries.firstOrNull { it.name == name } } ?: SavedSort.NEWEST,
            hideWatched = prefs[HIDE_WATCHED] ?: false,
        )
    }

    override suspend fun setSavedSort(sort: SavedSort) {
        store.edit { it[SORT] = sort.name }
    }

    override suspend fun setHideWatched(hide: Boolean) {
        store.edit { it[HIDE_WATCHED] = hide }
    }

    override val checkSettings: Flow<CheckSettings> = store.data.map { prefs ->
        CheckSettings(
            enabled = prefs[CHECK_ENABLED] ?: false,
            intervalMinutes = (prefs[CHECK_INTERVAL] ?: 15).coerceAtLeast(15),
        )
    }

    override suspend fun setCheckEnabled(enabled: Boolean) {
        store.edit { it[CHECK_ENABLED] = enabled }
    }

    override suspend fun setCheckInterval(minutes: Int) {
        store.edit { it[CHECK_INTERVAL] = minutes }
    }

    private companion object {
        val CHECK_ENABLED = booleanPreferencesKey("check_enabled")
        val CHECK_INTERVAL = intPreferencesKey("check_interval_minutes")
        val SORT = stringPreferencesKey("saved_sort")
        val HIDE_WATCHED = booleanPreferencesKey("saved_hide_watched")
    }
}
