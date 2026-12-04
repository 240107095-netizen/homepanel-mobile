package com.example.homepanel

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.homepanel.ui.navigation.HomepanelApp
import com.example.homepanel.ui.theme.HomepanelTheme
import com.example.homepanel.work.Notifications

// AppCompatActivity нужна для смены языка на лету (AppCompatDelegate.setApplicationLocales)
class MainActivity : AppCompatActivity() {

    // Куда перейти после нажатия на уведомление (вкладка загрузок, новые серии, сервер)
    private var openRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // После поворота экрана intent тот же — второй раз не переходим
        if (savedInstanceState == null) openRoute = intent.getStringExtra(Notifications.EXTRA_OPEN)
        setContent {
            HomepanelTheme {
                HomepanelApp(openRoute = openRoute, onOpened = { openRoute = null })
            }
        }
    }

    // Приложение уже открыто — уведомление приходит сюда, а не в onCreate
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRoute = intent.getStringExtra(Notifications.EXTRA_OPEN)
    }
}
