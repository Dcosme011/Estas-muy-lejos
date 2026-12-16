package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.DevicePreferencesStore
import com.example.data.SharedVaultState
import com.example.data.VaultRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object AppForegroundState {
    val isForeground = AtomicBoolean(false)
}

class VaultSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repository = VaultRepository(applicationContext)
        val prefs = repository.prefsStore.getSnapshot()

        if (prefs.rememberedPin.isBlank() || !prefs.notificationsEnabled) {
            return Result.success()
        }

        if (prefs.fastNotificationsEnabled) {
            VaultSyncScheduler.scheduleNextFastAlarm(applicationContext)
        }

        if (AppForegroundState.isForeground.get()) {
            repository.prefsStore.setLastBackgroundSyncMs(System.currentTimeMillis())
            return Result.success()
        }

        return try {
            val session = repository.unlockWithPin(prefs.rememberedPin)
            val cachedState = repository.loadCachedLocalState(session.keyPair) ?: SharedVaultState()
            val diff = repository.fetchAndDiffRemoteStateIfModified(
                session = session,
                localState = cachedState
            )
            repository.prefsStore.setLastBackgroundSyncMs(System.currentTimeMillis())

            if (diff == null || AppForegroundState.isForeground.get()) {
                return Result.success()
            }

            if (prefs.notifyReactions) {
                diff.newReactionsFromPartner.take(3).forEach { reaction ->
                    VaultNotificationHelper.notifyReaction(applicationContext, reaction)
                }
                diff.newItemReactionsFromPartner.take(3).forEach { ev ->
                    VaultNotificationHelper.notifyItemReaction(
                        context = applicationContext,
                        kind = ev.kind,
                        emoji = ev.emoji,
                        author = ev.author,
                        key = ev.key
                    )
                }
            }
            if (prefs.notifyMessages) {
                diff.newMessagesFromPartner.take(3).forEach { message ->
                    VaultNotificationHelper.notifyMessage(applicationContext, message)
                }
                diff.newItemRepliesFromPartner.take(3).forEach { ev ->
                    VaultNotificationHelper.notifyItemReply(
                        context = applicationContext,
                        kind = ev.kind,
                        author = ev.reply.author,
                        text = ev.reply.text,
                        replyId = ev.reply.id
                    )
                }
            }
            if (prefs.notifyPhotos) {
                diff.newPhotosFromPartner.take(2).forEach { photo ->
                    val photoFile = try {
                        repository.loadOrFetchPhotoFile(session, photo)
                    } catch (_: Exception) {
                        null
                    }
                    VaultNotificationHelper.notifyPhoto(applicationContext, photo, photoFile)
                }
            }

            Result.success()
        } catch (_: SecurityException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class VaultAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val isBootOrUpdate = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        val isFastTick = action == VaultSyncScheduler.ACTION_FAST_SYNC
        if (!isBootOrUpdate && !isFastTick) return

        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = DevicePreferencesStore(appContext).getSnapshot()
                if (prefs.rememberedPin.isNotBlank() && prefs.notificationsEnabled) {
                    VaultSyncScheduler.scheduleAll(appContext, fastMode = prefs.fastNotificationsEnabled)
                    if (isFastTick && !AppForegroundState.isForeground.get()) {
                        VaultSyncScheduler.runImmediateSyncCheck(appContext)
                    }
                } else {
                    VaultSyncScheduler.cancelAll(appContext)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

object VaultSyncScheduler {
    private const val PERIODIC_WORK_NAME = "estas_muy_lejos_periodic_sync"
    const val FAST_WORK_NAME = "estas_muy_lejos_fast_sync"
    const val ACTION_FAST_SYNC = "com.aistudio.estasmulejos.rmkpxq.ACTION_FAST_SYNC"
    private const val FAST_ALARM_REQUEST_CODE = 4201

    fun scheduleAll(context: Context, fastMode: Boolean) {
        schedulePeriodicSync(context)
        if (fastMode) {
            scheduleNextFastAlarm(context)
        } else {
            cancelFastAlarm(context)
        }
    }

    fun schedulePeriodicSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<VaultSyncWorker>(
            15, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleNextFastAlarm(context: Context) {
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val delayMs = if (VaultNotificationHelper.isIgnoringBatteryOptimizations(context)) {
                2L * 60_000L
            } else {
                3L * 60_000L
            }
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            val pi = createFastAlarmPendingIntent(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        } catch (_: Exception) {
        }
    }

    fun cancelFastAlarm(context: Context) {
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(createFastAlarmPendingIntent(context))
        } catch (_: Exception) {
        }
    }

    fun runImmediateSyncCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val builder = OneTimeWorkRequestBuilder<VaultSyncWorker>()
            .setConstraints(constraints)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }

        WorkManager.getInstance(context).enqueueUniqueWork(
            FAST_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            builder.build()
        )
    }

    fun cancelPeriodicSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        WorkManager.getInstance(context).cancelUniqueWork(FAST_WORK_NAME)
        cancelFastAlarm(context)
    }

    private fun createFastAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, VaultAlarmReceiver::class.java).apply {
            action = ACTION_FAST_SYNC
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, FAST_ALARM_REQUEST_CODE, intent, flags)
    }
}
