package com.example.homepanel.ui.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.homepanel.HomepanelApplication
import com.example.homepanel.R
import com.example.homepanel.data.MediaRepository
import com.example.homepanel.data.local.CheckResult
import com.example.homepanel.data.local.CheckSettings
import com.example.homepanel.data.local.PreferencesRepository
import com.example.homepanel.data.local.CheckStore
import com.example.homepanel.data.model.ServerStatus
import com.example.homepanel.ui.UiState
import com.example.homepanel.ui.UserMessage
import com.example.homepanel.ui.toErrorMessage
import com.example.homepanel.work.BackgroundCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerUiState(
    val status: UiState<ServerStatus> = UiState.Loading,
    val rescanning: Boolean = false,
    val message: UserMessage? = null,
    val check: CheckSettings = CheckSettings(),   // настройки фоновой проверки (DataStore)
    val lastCheck: CheckResult? = null,           // итог последней проверки воркера
    val checking: Boolean = false,                // идёт «Проверить сейчас»
)

class ServerViewModel(
    private val repository: MediaRepository,
    private val preferences: PreferencesRepository,
    checkStore: CheckStore,
    private val backgroundCheck: BackgroundCheck,
) : ViewModel() {

    private val _state = MutableStateFlow(ServerUiState())

    // Статус сервера + настройки из DataStore + итог воркера + идёт ли проверка в WorkManager
    val state: StateFlow<ServerUiState> = combine(
        _state, preferences.checkSettings, checkStore.lastResult, backgroundCheck.isRunningNow,
    ) { s, settings, last, running ->
        s.copy(check = settings, lastCheck = last, checking = running)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ServerUiState())

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(status = UiState.Loading) }
            val result = try {
                UiState.Success(repository.getServerStatus())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.toErrorMessage(R.string.error_load_server))
            }
            _state.update { it.copy(status = result) }
        }
    }

    // Обратимо и безопасно — запускаем сразу, кнопка неактивна, пока идёт запрос
    fun rescanLibrary() {
        if (_state.value.rescanning) return
        viewModelScope.launch {
            _state.update { it.copy(rescanning = true) }
            val message = try {
                repository.refreshLibrary()
                UserMessage(R.string.msg_rescan_started)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UserMessage(R.string.msg_action_failed)
            }
            _state.update { it.copy(rescanning = false, message = message) }
        }
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    // Включили — ставим периодическую задачу в WorkManager, выключили — снимаем.
    // Сама задача переживает закрытие приложения и перезагрузку телефона.
    fun onCheckEnabledChange(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setCheckEnabled(enabled)
            if (enabled) {
                backgroundCheck.schedule(preferences.checkSettings.first().intervalMinutes)
            } else {
                backgroundCheck.cancel()
            }
        }
    }

    fun onIntervalChange(minutes: Int) {
        viewModelScope.launch {
            preferences.setCheckInterval(minutes)
            if (preferences.checkSettings.first().enabled) backgroundCheck.schedule(minutes)
        }
    }

    // Разовая проверка — чтобы не ждать 15 минут
    fun checkNow() = backgroundCheck.runNow()

    fun onNotificationsDenied() = _state.update { it.copy(message = UserMessage(R.string.msg_notifications_denied)) }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as HomepanelApplication
                ServerViewModel(
                    app.container.repository,
                    app.container.preferencesRepository,
                    app.container.checkStore,
                    app.container.backgroundCheck,
                )
            }
        }
    }
}
