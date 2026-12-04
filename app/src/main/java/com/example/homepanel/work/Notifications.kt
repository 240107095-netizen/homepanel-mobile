package com.example.homepanel.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.homepanel.MainActivity
import com.example.homepanel.R

// Уведомления фоновой проверки. Три канала, чтобы в настройках Android можно было
// выключить, например, только «Новые серии».
object Notifications {
    const val CHANNEL_DOWNLOADS = "downloads"
    const val CHANNEL_EPISODES = "episodes"
    const val CHANNEL_CHECK = "check"

    // Какую вкладку открыть по нажатию на уведомление
    const val EXTRA_OPEN = "open"

    // Каналы создаются один раз при старте приложения (повторный вызов ничего не меняет)
    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_DOWNLOADS, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_DEFAULT,
                ),
                NotificationChannel(
                    CHANNEL_EPISODES, context.getString(R.string.channel_episodes), NotificationManager.IMPORTANCE_DEFAULT,
                ),
                NotificationChannel(
                    CHANNEL_CHECK, context.getString(R.string.channel_check), NotificationManager.IMPORTANCE_LOW,
                ),
            ),
        )
    }

    // С Android 13 на уведомления нужно разрешение; пользователь мог их и просто выключить
    fun canPost(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // Разрешение проверено в canPost — отсюда и SuppressLint
    @SuppressLint("MissingPermission")
    fun show(context: Context, channel: String, id: Int, title: String, text: String, open: String) {
        if (!canPost(context)) return
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_OPEN, open)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}
