package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.MessageItem
import com.example.data.PhotoItem
import com.example.data.ReactionItem
import java.io.File

object VaultNotificationHelper {

    const val CHANNEL_REACTIONS = "vault_reactions_channel"
    const val CHANNEL_MESSAGES = "vault_messages_channel"
    const val CHANNEL_PHOTOS = "vault_photos_channel"
    const val EXTRA_TARGET_TAB = "extra_target_tab"
    const val TAB_HOME = "home"
    const val TAB_REACTIONS = "reactions"
    const val TAB_MESSAGES = "messages"
    const val TAB_PHOTOS = "photos"

    private val HEARTBEAT_PATTERN = longArrayOf(0L, 130L, 90L, 170L)

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val reactionsChannel = NotificationChannel(
            CHANNEL_REACTIONS,
            context.getString(R.string.notifications_channel_reactions_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notifications_channel_reactions_desc)
            enableVibration(true)
            vibrationPattern = HEARTBEAT_PATTERN
        }

        val messagesChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            context.getString(R.string.notifications_channel_messages_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notifications_channel_messages_desc)
            enableVibration(true)
            vibrationPattern = HEARTBEAT_PATTERN
        }

        val photosChannel = NotificationChannel(
            CHANNEL_PHOTOS,
            context.getString(R.string.notifications_channel_photos_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notifications_channel_photos_desc)
            enableVibration(true)
            vibrationPattern = HEARTBEAT_PATTERN
        }

        manager.createNotificationChannels(listOf(reactionsChannel, messagesChannel, photosChannel))
    }

    fun cancelAll(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancelAll()
        } catch (_: Exception) {
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun notifyReaction(context: Context, reaction: ReactionItem) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val title = "${reaction.emoji} ${reaction.author} te envió un cariño"
        val body = if (reaction.note.isNotBlank()) {
            "«${reaction.note}»"
        } else {
            "Toca para abrir nuestro rincón y verlo"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_REACTIONS)
            .setSmallIcon(R.drawable.ic_notification_rose)
            .setColor(0xFFC76B84.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setVibrate(HEARTBEAT_PATTERN)
            .setContentIntent(createOpenTabIntent(context, TAB_REACTIONS, reaction.id.hashCode()))
            .build()

        notifySafely(context, 1000 + (reaction.id.hashCode() and 0x0FFF), notification)
    }

    fun notifyMessage(context: Context, message: MessageItem) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val moodPrefix = if (message.mood.isNotBlank()) "${message.mood} • " else ""
        val title = "💌 Nuevo mensajito de ${message.author}"
        val body = "$moodPrefix${message.text}"

        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_rose)
            .setColor(0xFFC76B84.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setVibrate(HEARTBEAT_PATTERN)
            .setContentIntent(createOpenTabIntent(context, TAB_MESSAGES, message.id.hashCode()))
            .build()

        notifySafely(context, 2000 + (message.id.hashCode() and 0x0FFF), notification)
    }

    fun notifyPhoto(context: Context, photo: PhotoItem, photoFile: File?) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val title = "📸 ${photo.author} compartió una fotico"
        val body = if (photo.caption.isNotBlank()) {
            "“${photo.caption}”"
        } else {
            "Hay un recuerdo nuevo esperando en nuestro álbum"
        }

        val bitmap: Bitmap? = photoFile?.takeIf { it.exists() }?.let {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(it.absolutePath, opts)
            } catch (_: Exception) {
                null
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_PHOTOS)
            .setSmallIcon(R.drawable.ic_notification_rose)
            .setColor(0xFFC76B84.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setVibrate(HEARTBEAT_PATTERN)
            .setContentIntent(createOpenTabIntent(context, TAB_PHOTOS, photo.id.hashCode()))

        if (bitmap != null) {
            builder.setLargeIcon(bitmap)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(bitmap)
                    .bigLargeIcon(null as Bitmap?)
                    .setSummaryText(body)
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        notifySafely(context, 3000 + (photo.id.hashCode() and 0x0FFF), builder.build())
    }

    fun notifyItemReply(
        context: Context,
        kind: String,
        author: String,
        text: String,
        replyId: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val targetTab = if (kind == "photo") TAB_PHOTOS else TAB_MESSAGES
        val itemLabel = if (kind == "photo") "una fotico" else "un mensajito"
        val title = "💬 $author respondió a $itemLabel"
        val body = text.trim().ifEmpty { "Toca para leer la respuesta" }

        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notification_rose)
            .setColor(0xFFC76B84.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setVibrate(HEARTBEAT_PATTERN)
            .setContentIntent(createOpenTabIntent(context, targetTab, replyId.hashCode()))
            .build()

        notifySafely(context, 4000 + (replyId.hashCode() and 0x0FFF), notification)
    }

    fun notifyItemReaction(
        context: Context,
        kind: String,
        emoji: String,
        author: String,
        key: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val targetTab = if (kind == "photo") TAB_PHOTOS else TAB_MESSAGES
        val itemLabel = if (kind == "photo") "una fotico" else "un mensajito"
        val title = "$emoji $author reaccionó a $itemLabel"
        val body = "Toca para abrir nuestro rincón y verlo"

        val notification = NotificationCompat.Builder(context, CHANNEL_REACTIONS)
            .setSmallIcon(R.drawable.ic_notification_rose)
            .setColor(0xFFC76B84.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setAutoCancel(true)
            .setVibrate(HEARTBEAT_PATTERN)
            .setContentIntent(createOpenTabIntent(context, targetTab, key.hashCode()))
            .build()

        notifySafely(context, 5000 + (key.hashCode() and 0x0FFF), notification)
    }

    fun notifyTest(context: Context) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_REACTIONS)
            .setSmallIcon(R.drawable.ic_notification_rose)
            .setColor(0xFFC76B84.toInt())
            .setContentTitle("🌹 Notificaciones activas")
            .setContentText("Te avisaremos aquí cuando recibas cariños, mensajitos o foticos.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVibrate(HEARTBEAT_PATTERN)
            .setContentIntent(createOpenTabIntent(context, TAB_HOME, 999))
            .build()

        notifySafely(context, 999, notification)
    }

    private fun createOpenTabIntent(context: Context, tab: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_TAB, tab)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }

    private fun notifySafely(
        context: Context,
        notificationId: Int,
        notification: android.app.Notification
    ) {
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }
}
