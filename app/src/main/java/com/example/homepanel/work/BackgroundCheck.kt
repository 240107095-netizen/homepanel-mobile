package com.example.homepanel.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

// Расписание фоновой проверки. ViewModel знает только этот интерфейс, а не WorkManager.
interface BackgroundCheck {
    fun schedule(intervalMinutes: Int)
    fun cancel()
    fun runNow()
    val isRunningNow: Flow<Boolean>   // идёт проверка по кнопке
}

class WorkManagerBackgroundCheck(context: Context) : BackgroundCheck {

    private val workManager = WorkManager.getInstance(context.applicationContext)

    // Без сети запускать бессмысленно — WorkManager сам дождётся подключения
    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    // Уникальное имя: повторный schedule() не создаёт вторую задачу, а обновляет интервал (UPDATE)
    override fun schedule(intervalMinutes: Int) {
        val request = PeriodicWorkRequestBuilder<ServerCheckWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    override fun cancel() {
        workManager.cancelUniqueWork(PERIODIC)
    }

    override fun runNow() {
        val request = OneTimeWorkRequestBuilder<ServerCheckWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(ServerCheckWorker.KEY_MANUAL to true))
            .build()
        workManager.enqueueUniqueWork(MANUAL, ExistingWorkPolicy.REPLACE, request)
    }

    override val isRunningNow: Flow<Boolean> = workManager.getWorkInfosForUniqueWorkFlow(MANUAL)
        .map { list -> list.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING } }

    private companion object {
        const val PERIODIC = "server-check"
        const val MANUAL = "server-check-now"
    }
}
