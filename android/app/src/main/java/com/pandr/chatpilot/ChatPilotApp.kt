package com.pandr.chatpilot

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.pandr.chatpilot.data.Repository
import com.pandr.chatpilot.work.UpdatesWorker
import java.util.concurrent.TimeUnit

class ChatPilotApp : Application() {
    lateinit var repository: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = Repository(this)

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_MESSAGES, "New messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Customer messages and chats the AI handed over to you"
            }
        )

        // Background check for new messages while the app is closed (Android allows every 15 minutes at most).
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "updates",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdatesWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    companion object {
        const val CHANNEL_MESSAGES = "messages"
    }
}
