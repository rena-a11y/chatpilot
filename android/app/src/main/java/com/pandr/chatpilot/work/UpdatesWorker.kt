package com.pandr.chatpilot.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.pandr.chatpilot.ChatPilotApp
import com.pandr.chatpilot.MainActivity
import com.pandr.chatpilot.R
import com.pandr.chatpilot.data.Conversation
import com.pandr.chatpilot.data.NotConfiguredException

/** Polls the server and notifies about new customer messages and chats that need a human. */
class UpdatesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as ChatPilotApp).repository
        return try {
            val since = repo.lastNotifiedAt()
            val fresh = repo.api().conversations()
                .filter { (it.lastInboundAt ?: 0) > since && (it.unread > 0 || it.needsHuman) }
            fresh.take(5).forEach { notify(applicationContext, it) }
            val newest = fresh.maxOfOrNull { it.lastInboundAt ?: 0 }
            if (newest != null) repo.setLastNotifiedAt(newest)
            else if (since == 0L) repo.setLastNotifiedAt(System.currentTimeMillis())
            Result.success()
        } catch (_: NotConfiguredException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun notify(context: Context, convo: Conversation) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return

            val intent = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_CONVERSATION_ID, convo.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(
                context, convo.id.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val title = if (convo.needsHuman) "${convo.displayName} needs you" else convo.displayName
            val notification = NotificationCompat.Builder(context, ChatPilotApp.CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(convo.lastMessageText.orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(convo.lastMessageText.orEmpty()))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(convo.id.hashCode(), notification)
        }
    }
}
