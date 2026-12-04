package com.example.homepanel.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.homepanel.R
import com.example.homepanel.data.model.Title
import com.example.homepanel.ui.UiState
import com.example.homepanel.ui.search.savedKey
import com.example.homepanel.ui.components.EmptyState
import com.example.homepanel.ui.components.ErrorState
import com.example.homepanel.ui.components.LoadingState
import com.example.homepanel.ui.components.TitleRow
import com.example.homepanel.ui.components.TopStatusBar
import com.example.homepanel.ui.components.TuiSearchField
import com.example.homepanel.ui.components.TuiTabs
import com.example.homepanel.ui.theme.HomepanelTheme
import com.example.homepanel.ui.theme.tui
import com.example.homepanel.ui.PreviewData

// Обёртка с ViewModel: подписывается на state и передаёт его в «чистый» экран
@Composable
fun LibraryScreen(
    onTitleClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenUpcoming: () -> Unit = {},
    viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbar.showSnackbar(context.getString(msg.text, msg.arg))
            viewModel.onMessageShown()
        }
    }
    val removedText = state.removed?.let { stringResource(R.string.msg_unsaved, it.name) }
    val undoLabel = stringResource(R.string.action_undo)
    LaunchedEffect(state.removed) {
        val row = state.removed ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(removedText.orEmpty(), actionLabel = undoLabel, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoRemove(row)
        viewModel.onRemovedShown()
    }

    Box(modifier.fillMaxSize()) {
        LibraryContent(
            state = state,
            onQueryChange = viewModel::onQueryChange,
            onFilterChange = viewModel::onFilterChange,
            onRetry = viewModel::load,
            onRefresh = viewModel::refresh,
            onTitleClick = onTitleClick,
            onOpenUpcoming = onOpenUpcoming,
            onToggleSaved = viewModel::toggleSaved,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

// Только отображение: получает данные и лямбды, ничего не знает о сети
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryContent(
    state: LibraryUiState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (LibraryFilter) -> Unit,
    onRetry: () -> Unit,
    onTitleClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit = {},
    onOpenUpcoming: () -> Unit = {},
    onToggleSaved: (Title) -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        TopStatusBar(title = stringResource(R.string.library_title)) {
            if (state.total > 0) {
                Text(
                    pluralStringResource(R.plurals.library_count, state.total, state.total),
                    color = MaterialTheme.tui.muted,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        TuiSearchField(
            value = state.query,
            onValueChange = onQueryChange,
            placeholder = stringResource(R.string.library_search_hint),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TuiTabs(
                labels = listOf(
                    stringResource(R.string.filter_all),
                    stringResource(R.string.filter_movies),
                    stringResource(R.string.filter_series),
                ),
                selected = state.filter.ordinal,
                onSelect = { onFilterChange(LibraryFilter.entries[it]) },
                modifier = Modifier.padding(vertical = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            // Вход на экран новых серий (TVmaze)
            Text(
                stringResource(R.string.upcoming_open),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(onClick = onOpenUpcoming)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        when (val titles = state.titles) {
            UiState.Loading -> LoadingState()
            is UiState.Error -> ErrorState(stringResource(titles.message), onRetry)
            is UiState.Success -> when {
                titles.data.isNotEmpty() -> PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(titles.data, key = { it.id }) { title ->
                            TitleRow(
                                title,
                                onClick = { onTitleClick(title.id) },
                                saved = title.tmdbId?.let { savedKey(title.type, it) in state.saved },
                                onToggleSaved = { onToggleSaved(title) },
                            )
                        }
                    }
                }
                state.total == 0 -> EmptyState(
                    stringResource(R.string.library_empty),
                    hint = stringResource(R.string.library_empty_hint),
                )
                else -> EmptyState(stringResource(R.string.library_not_found, state.query))
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun LibraryLoadingPreview() {
    HomepanelTheme {
        LibraryContent(LibraryUiState(), onQueryChange = {}, onFilterChange = {}, onRetry = {}, onTitleClick = {})
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun LibraryPreview() {
    HomepanelTheme {
        LibraryContent(
            LibraryUiState(total = 3, titles = UiState.Success(PreviewData.titles)),
            onQueryChange = {}, onFilterChange = {}, onRetry = {}, onTitleClick = {},
        )
    }
}
