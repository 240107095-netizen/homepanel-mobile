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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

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
        // Загрузки и новые серии — независимые запросы, идут параллельно
        val (downloads, episodes) = coroutineScope {
            val d = async { orNull { checkDownloads(store) } }
            val e = async { orNull { checkEpisodes(store) } }
            d.await() to e.await()
        }
        val result = CheckResult(
            time = System.currentTimeMillis(),
            reachable = downloads != null,
            downloading = downloads?.active ?: 0,
            behind = episodes?.behind ?: 0,
            events = (downloads?.events ?: 0) + (episodes?.events ?: 0),
        )
        store.setLastResult(result)
        if (manual) notifySummary(result)
        // Недоступный сервер — не ошибка задачи: retry() только зря будил бы телефон
        return Result.success()
    }

    // Сервер не ответил (мы не дома, он выключен) — null, попробуем в следующий раз
    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private class DownloadsCheck(val active: Int, val events: Int)
    private class EpisodesCheck(val behind: Int, val events: Int)

    // Тот же расчёт, что на экране «Новые серии»: вышло на TVmaze больше, чем в прошлый раз — уведомляем
    private suspend fun checkEpisodes(store: CheckStore): EpisodesCheck {
        val shows = container.scheduleRepository.getSchedules()
        val previous = store.airedCounts()
        val counts = shows.associate { it.titleId to it.totalAired }
        var events = 0
        if (previous != null) {
            for (show in shows) {
                // Сериала раньше не было (только что скачали) — это не новость
                val before = previous[show.titleId] ?: continue
                val added = show.totalAired - before
                val last = show.lastAired ?: continue
                if (added <= 0) continue
                val text = if (added == 1) {
                    applicationContext.getString(R.string.notif_new_episode, last.code)
                } else {
                    applicationContext.getString(R.string.notif_new_episodes, added, last.code)
                }
                Notifications.show(
                    applicationContext, Notifications.CHANNEL_EPISODES, "ep:${show.titleId}".hashCode(),
                    show.name, text, Routes.UPCOMING,
                )
                events++
            }
        }
        store.setAiredCounts(counts)
        return EpisodesCheck(behind = shows.count { it.isBehind }, events = events)
    }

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
