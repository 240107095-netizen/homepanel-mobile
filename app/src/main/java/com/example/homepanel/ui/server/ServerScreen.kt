package com.example.homepanel.ui.server

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.homepanel.R
import com.example.homepanel.data.local.CheckResult
import com.example.homepanel.data.model.ServerStatus
import com.example.homepanel.data.model.ServiceStatus
import com.example.homepanel.ui.UiState
import com.example.homepanel.ui.components.ErrorState
import com.example.homepanel.ui.components.LanguageSwitcher
import com.example.homepanel.ui.components.LoadingState
import com.example.homepanel.ui.components.StatusBadge
import com.example.homepanel.ui.components.StatusKind
import com.example.homepanel.ui.components.TopStatusBar
import com.example.homepanel.ui.components.TuiButton
import com.example.homepanel.ui.components.TuiTabs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.homepanel.ui.components.TuiProgress
import com.example.homepanel.ui.components.color
import com.example.homepanel.ui.formatBytes
import com.example.homepanel.ui.theme.tui
import androidx.compose.ui.tooling.preview.Preview
import com.example.homepanel.ui.theme.HomepanelTheme
import com.example.homepanel.ui.PreviewData

@Composable
fun ServerScreen(
    modifier: Modifier = Modifier,
    viewModel: ServerViewModel = viewModel(factory = ServerViewModel.Factory),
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

    // Android 13+: разрешение на уведомления спрашиваем в момент, когда оно нужно.
    // Отказали — проверка всё равно работает, итог виден на этом экране.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) viewModel.onNotificationsDenied()
        afterPermission?.invoke()
        afterPermission = null
    }
    val withPermission: (() -> Unit) -> Unit = { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            afterPermission = action
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    Box(modifier.fillMaxSize()) {
        ServerContent(
            state,
            onRefresh = viewModel::load,
            onRescan = viewModel::rescanLibrary,
            onCheckEnabledChange = { enabled ->
                if (enabled) withPermission { viewModel.onCheckEnabledChange(true) } else viewModel.onCheckEnabledChange(false)
            },
            onIntervalChange = viewModel::onIntervalChange,
            onCheckNow = { withPermission(viewModel::checkNow) },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun ServerContent(
    state: ServerUiState,
    onRefresh: () -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
    onCheckEnabledChange: (Boolean) -> Unit = {},
    onIntervalChange: (Int) -> Unit = {},
    onCheckNow: () -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        TopStatusBar(title = stringResource(R.string.server_title)) {
            val status = state.status
            if (status is UiState.Success) {
                val ok = status.data.services.all { it.online }
                StatusBadge("●", status.data.serverName, if (ok) StatusKind.OK else StatusKind.WAIT)
            }
        }
        Box(Modifier.weight(1f)) {
            when (val status = state.status) {
                UiState.Loading -> LoadingState()
                is UiState.Error -> ErrorState(stringResource(status.message), onRefresh)
                is UiState.Success -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                ) {
                    DiskSection(status.data)
                    Spacer(Modifier.height(20.dp))
                    SectionTitle(stringResource(R.string.server_services))
                    status.data.services.forEach { ServiceRow(it) }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        TuiButton(stringResource(R.string.action_refresh), onClick = onRefresh)
                        TuiButton(stringResource(R.string.action_rescan), onClick = onRescan, enabled = !state.rescanning)
                    }
                }
            }
        }
        // Фоновая проверка и язык доступны всегда — даже когда сервер не отвечает
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            BackgroundCheckSection(state, onCheckEnabledChange, onIntervalChange, onCheckNow)
            SectionTitle(stringResource(R.string.server_language))
            LanguageSwitcher()
        }
    }
}

// [✓] уведомлять · раз в [15 мин] 30 мин 1 ч · последняя: 21:40 · [ Проверить сейчас ]
@Composable
private fun BackgroundCheckSection(
    state: ServerUiState,
    onEnabledChange: (Boolean) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onCheckNow: () -> Unit,
) {
    SectionTitle(stringResource(R.string.server_check))
    val enabled = state.check.enabled
    Text(
        (if (enabled) "[✓] " else "[ ] ") + stringResource(R.string.check_enabled),
        color = if (enabled) MaterialTheme.tui.success else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = enabled, role = Role.Checkbox, onValueChange = onEnabledChange)
            .padding(vertical = 6.dp),
    )
    if (enabled) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.check_every), color = MaterialTheme.tui.muted)
            TuiTabs(
                labels = CHECK_INTERVALS.map {
                    if (it == 60) stringResource(R.string.check_hour) else stringResource(R.string.check_minutes, it)
                },
                selected = CHECK_INTERVALS.indexOf(state.check.intervalMinutes).coerceAtLeast(0),
                onSelect = { onIntervalChange(CHECK_INTERVALS[it]) },
            )
        }
    }
    Text(lastCheckText(state.lastCheck), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.tui.muted)
    TuiButton(
        stringResource(if (state.checking) R.string.check_running else R.string.check_now),
        onClick = onCheckNow,
        enabled = !state.checking,
    )
}

private val CHECK_INTERVALS = listOf(15, 30, 60)

@Composable
private fun lastCheckText(last: CheckResult?): String {
    if (last == null) return stringResource(R.string.check_never)
    val today = DateUtils.isToday(last.time)
    val time = SimpleDateFormat(if (today) "HH:mm" else "dd.MM HH:mm", Locale.getDefault()).format(Date(last.time))
    return if (last.reachable) {
        stringResource(R.string.check_last_ok, time, last.downloading, last.behind)
    } else {
        stringResource(R.string.check_last_unreachable, time)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 6.dp))
}

// Диск: полоска + «136 GB of 289 GB · free 155 GB». Больше 90% — красным.
@Composable
private fun DiskSection(status: ServerStatus) {
    SectionTitle(stringResource(R.string.server_disk))
    val fraction = if (status.diskTotalBytes > 0) status.diskUsedBytes.toFloat() / status.diskTotalBytes else 0f
    val kind = if (fraction > 0.9f) StatusKind.ERROR else StatusKind.ACTIVE
    TuiProgress(fraction, width = 220.dp, cells = 28, color = kind.color())
    Text(
        stringResource(
            R.string.server_disk_usage,
            formatBytes(status.diskUsedBytes),
            formatBytes(status.diskTotalBytes),
            formatBytes(status.diskTotalBytes - status.diskUsedBytes),
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.tui.muted,
    )
}

// «● Jellyfin   12.3.0        ✓ online»
@Composable
private fun ServiceRow(service: ServiceStatus) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val kind = if (service.online) StatusKind.OK else StatusKind.ERROR
        Text("●", color = kind.color())
        Spacer(Modifier.width(8.dp))
        Text(service.name, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.width(8.dp))
        Text(
            service.version.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.tui.muted,
            modifier = Modifier.weight(1f),
        )
        if (service.online) {
            StatusBadge("✓", stringResource(R.string.service_online), StatusKind.OK)
        } else {
            StatusBadge("✗", stringResource(R.string.service_offline), StatusKind.ERROR)
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ServerPreview() {
    HomepanelTheme {
        ServerContent(ServerUiState(UiState.Success(PreviewData.server)), onRefresh = {}, onRescan = {})
    }
}
