package com.example.homepanel.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.homepanel.HomepanelApplication
import com.example.homepanel.R
import com.example.homepanel.data.MediaRepository
import com.example.homepanel.data.SavedRepository
import com.example.homepanel.data.local.SavedTitle
import com.example.homepanel.data.model.Title
import com.example.homepanel.data.model.TitleType
import com.example.homepanel.ui.UiState
import com.example.homepanel.ui.UserMessage
import com.example.homepanel.ui.search.savedKey
import com.example.homepanel.ui.toErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Фильтр по типу: вкладки «Все · Фильмы · Сериалы»
enum class LibraryFilter { ALL, MOVIES, SERIES }

// Всё, что рисует экран библиотеки
data class LibraryUiState(
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val total: Int = 0,                                  // сколько тайтлов всего, до фильтра
    val titles: UiState<List<Title>> = UiState.Loading,  // уже отфильтрованные
    val isRefreshing: Boolean = false,                   // свайп вниз: данные остаются на экране
    val saved: Set<String> = emptySet(),                 // ключи savedKey() того, что уже в «Сохранённом»
    val removed: SavedTitle? = null,                     // только что сняли ★ — snackbar с «Отменить»
    val message: UserMessage? = null,
)

// Логика экрана библиотеки. Экран только читает state и вызывает функции.
class LibraryViewModel(
    private val repository: MediaRepository,
    private val savedRepository: SavedRepository,
) : ViewModel() {

    private val library = MutableStateFlow<UiState<List<Title>>>(UiState.Loading)
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(LibraryFilter.ALL)
    private val refreshing = MutableStateFlow(false)
    private val removed = MutableStateFlow<SavedTitle?>(null)
    private val message = MutableStateFlow<UserMessage?>(null)

    // Звёздочки следят за базой Room, как в поиске
    private val savedKeys = savedRepository.observeSaved().map { list -> list.map { savedKey(it.type, it.tmdbId) }.toSet() }
    private val extras = combine(savedKeys, removed, message) { keys, rem, msg -> Triple(keys, rem, msg) }

    // Любое изменение (данные, текст поиска, вкладка) пересчитывает state
    val state: StateFlow<LibraryUiState> = combine(library, query, filter, refreshing, extras) { lib, q, f, r, (keys, rem, msg) ->
        LibraryUiState(
            saved = keys,
            removed = rem,
            message = msg,
            query = q,
            filter = f,
            total = (lib as? UiState.Success)?.data?.size ?: 0,
            titles = when (lib) {
                is UiState.Success -> UiState.Success(lib.data.filter { it.matches(q, f) })
                else -> lib
            },
            isRefreshing = r,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            library.value = UiState.Loading
            library.value = try {
                UiState.Success(repository.getLibrary().sortedBy { it.name })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.toErrorMessage(R.string.error_load_library))
            }
        }
    }

    // Свайп вниз: обновляем, не стирая список; при ошибке старые данные остаются
    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            try {
                library.value = UiState.Success(repository.getLibrary().sortedBy { it.name })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (library.value !is UiState.Success) library.value = UiState.Error(e.toErrorMessage(R.string.error_load_library))
            } finally {
                refreshing.value = false
            }
        }
    }

    // ☆ — в «Сохранённое», ★ — убрать (с возможностью отменить)
    fun toggleSaved(title: Title) {
        val tmdbId = title.tmdbId ?: return
        val isSaved = savedKey(title.type, tmdbId) in state.value.saved
        viewModelScope.launch {
            if (isSaved) {
                removed.value = savedRepository.unsave(tmdbId, title.type)
            } else {
                savedRepository.save(title)
                message.value = UserMessage(R.string.msg_saved, title.name)
            }
        }
    }

    fun undoRemove(row: SavedTitle) {
        viewModelScope.launch { savedRepository.restore(row) }
    }

    fun onRemovedShown() {
        removed.value = null
    }

    fun onMessageShown() {
        message.value = null
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onFilterChange(value: LibraryFilter) {
        filter.value = value
    }

    // Ищем и по русскому, и по оригинальному названию
    private fun Title.matches(q: String, f: LibraryFilter): Boolean {
        val typeOk = when (f) {
            LibraryFilter.ALL -> true
            LibraryFilter.MOVIES -> type == TitleType.MOVIE
            LibraryFilter.SERIES -> type == TitleType.SERIES
        }
        val text = q.trim()
        return typeOk && (text.isEmpty() || name.contains(text, true) || originalName.contains(text, true))
    }

    companion object {
        // Фабрика берёт репозиторий из контейнера приложения
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as HomepanelApplication
                LibraryViewModel(app.container.repository, app.container.savedRepository)
            }
        }
    }
}
