package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.notifications.NotificationHelper
import com.example.ui.PingReadyApp
import com.example.ui.theme.PingReadyTheme
import com.example.util.configureAppCheck
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val pendingNotificationReminderId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        NotificationHelper.ensureChannels(this)
        pendingNotificationReminderId.value = intent?.getStringExtra(NotificationHelper.EXTRA_REMINDER_ID)

        setContent {
            val notificationReminderId by pendingNotificationReminderId.collectAsStateWithLifecycle()
            PingReadyTheme {
                PingReadyApp(
                    notificationReminderId = notificationReminderId,
                    onConsumeNotificationReminderId = {
                        pendingNotificationReminderId.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val reminderId = intent.getStringExtra(NotificationHelper.EXTRA_REMINDER_ID)
        if (!reminderId.isNullOrBlank()) {
            pendingNotificationReminderId.value = reminderId
        }
    }
}
