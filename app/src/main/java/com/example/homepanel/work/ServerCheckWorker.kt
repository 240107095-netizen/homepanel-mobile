package com.example.homepanel.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.homepanel.HomepanelApplication
import com.example.homepanel.R
import com.example.homepanel.data.local.CheckResult
import com.example.homepanel.data.local.CheckStore
import com.example.homepanel.data.model.JobStatus
import com.example.homepanel.data.model.OnlineJob
import com.example.homepanel.data.model.TorrentState
import com.example.homepanel.ui.navigation.Routes
import kotlinx.coroutines.CancellationException

// Фоновая проверка сервера. Запускает её WorkManager (раз в 15+ минут или по кнопке),
// даже когда приложение закрыто. CoroutineWorker: doWork — обычная suspend-функция,
// внутри те же репозитории, что и у экранов.
class ServerCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private val container get() = (applicationContext as HomepanelApplication).container

    override suspend fun doWork(): Result {
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val store = container.checkStore
        val downloads = try {
            checkDownloads(store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null   // сервер не ответил (мы не дома, он выключен) — попробуем в следующий раз
        }
        val result = CheckResult(
            time = System.currentTimeMillis(),
            reachable = downloads != null,
            downloading = downloads?.active ?: 0,
            behind = 0,
            events = downloads?.events ?: 0,
        )
        store.setLastResult(result)
        if (manual) notifySummary(result)
        // Недоступный сервер — не ошибка задачи: retry() только зря будил бы телефон
        return Result.success()
    }

    private class DownloadsCheck(val active: Int, val events: Int)

    // Сравниваем с прошлым запуском: что тогда качалось, а теперь готово или упало — о том и пишем
    private suspend fun checkDownloads(store: CheckStore): DownloadsCheck {
        val repository = container.repository
        val torrents = repository.getTorrents()
        // MediaDL может лежать отдельно от qBittorrent — тогда его задачи просто не трогаем
        val jobs = try {
            repository.getOnlineJobs()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val previous = store.activeDownloads()

        val activeTorrents = torrents
            .filter { it.state == TorrentState.DOWNLOADING || it.state == TorrentState.PAUSED }
            .map { "t:${it.hash}" }
        val activeJobs = jobs
            ?.filter { it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING }
            ?.map { "j:${it.id}" }
            ?: previous.orEmpty().filter { it.startsWith("j:") }

        var events = 0
        // previous == null — первый запуск: только запоминаем, иначе пришли бы уведомления обо всём старом
        if (previous != null) {
            for (t in torrents) {
                if ("t:${t.hash}" !in previous) continue
                when (t.state) {
                    TorrentState.DONE -> notifyDownload(t.hash, R.string.notif_download_done, t.name)
                    TorrentState.ERROR -> notifyDownload(t.hash, R.string.notif_download_failed, t.name)
                    else -> continue
                }
                events++
            }
            for (job in jobs.orEmpty()) {
                if ("j:${job.id}" !in previous) continue
                when (job.status) {
                    JobStatus.DONE -> notifyDownload(job.id, R.string.notif_download_done, job.label())
                    JobStatus.FAILED -> notifyDownload(job.id, R.string.notif_download_failed, job.label())
                    else -> continue
                }
                events++
            }
        }
        store.setActiveDownloads((activeTorrents + activeJobs).toSet())
        return DownloadsCheck(active = activeTorrents.size + activeJobs.size, events = events)
    }

    // «Менталист · S1 · 13 серий» или просто название фильма
    private fun OnlineJob.label(): String =
        if (isFilm) title else applicationContext.getString(R.string.notif_job, title, season, totalEpisodes)

    private fun notifyDownload(key: String, titleRes: Int, text: String) {
        Notifications.show(
            applicationContext, Notifications.CHANNEL_DOWNLOADS, key.hashCode(),
            applicationContext.getString(titleRes), text, Routes.DOWNLOADS,
        )
    }

    // По кнопке «Проверить сейчас» отвечаем всегда — даже если ничего не изменилось
    private fun notifySummary(result: CheckResult) {
        val text = if (result.reachable) {
            applicationContext.getString(R.string.notif_check_ok, result.downloading, result.behind)
        } else {
            applicationContext.getString(R.string.notif_check_unreachable)
        }
        Notifications.show(
            applicationContext, Notifications.CHANNEL_CHECK, SUMMARY_ID,
            applicationContext.getString(R.string.channel_check), text, Routes.SERVER,
        )
    }

    companion object {
        const val KEY_MANUAL = "manual"
        private const val SUMMARY_ID = 1
    }
}
