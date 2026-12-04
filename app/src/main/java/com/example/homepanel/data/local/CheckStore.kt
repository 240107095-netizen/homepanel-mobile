package com.example.homepanel.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// Итог последней фоновой проверки — показываем на экране сервера
data class CheckResult(
    val time: Long,              // когда, мс
    val reachable: Boolean,      // false — сервер не ответил
    val downloading: Int,        // сколько загрузок ещё идёт
    val behind: Int,             // сколько сериалов отстают от TVmaze
    val events: Int,             // сколько уведомлений отправили
)

// Память фоновой проверки между запусками: что качалось в прошлый раз и сколько серий
// было вышедших. Без неё нельзя понять, что именно «только что» закончилось.
// Лежит в том же DataStore, что и настройки.
class CheckStore(context: Context) {

    private val store = context.applicationContext.dataStore

    // null — ещё ни разу не проверяли: в первый раз только запоминаем, не уведомляем
    suspend fun activeDownloads(): Set<String>? = store.data.first()[ACTIVE]

    suspend fun setActiveDownloads(ids: Set<String>) {
        store.edit { it[ACTIVE] = ids }
    }

    // titleId → сколько серий уже вышло (в сезонах, что есть на сервере, и новых)
    suspend fun airedCounts(): Map<String, Int>? = store.data.first()[AIRED]?.associate {
        it.substringBeforeLast('=') to (it.substringAfterLast('=').toIntOrNull() ?: 0)
    }

    suspend fun setAiredCounts(counts: Map<String, Int>) {
        store.edit { prefs -> prefs[AIRED] = counts.map { (id, n) -> "$id=$n" }.toSet() }
    }

    val lastResult: Flow<CheckResult?> = store.data.map { prefs ->
        val time = prefs[LAST_TIME] ?: return@map null
        CheckResult(
            time = time,
            reachable = prefs[LAST_OK] ?: false,
            downloading = prefs[LAST_DOWNLOADING] ?: 0,
            behind = prefs[LAST_BEHIND] ?: 0,
            events = prefs[LAST_EVENTS] ?: 0,
        )
    }

    suspend fun setLastResult(result: CheckResult) {
        store.edit {
            it[LAST_TIME] = result.time
            it[LAST_OK] = result.reachable
            it[LAST_DOWNLOADING] = result.downloading
            it[LAST_BEHIND] = result.behind
            it[LAST_EVENTS] = result.events
        }
    }

    private companion object {
        val ACTIVE = stringSetPreferencesKey("check_active_downloads")
        val AIRED = stringSetPreferencesKey("check_aired_counts")
        val LAST_TIME = longPreferencesKey("check_last_time")
        val LAST_OK = booleanPreferencesKey("check_last_ok")
        val LAST_DOWNLOADING = intPreferencesKey("check_last_downloading")
        val LAST_BEHIND = intPreferencesKey("check_last_behind")
        val LAST_EVENTS = intPreferencesKey("check_last_events")
    }
}
