package com.example.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.SharedVaultState
import com.example.data.VaultRepository
import java.util.concurrent.TimeUnit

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

        return try {
            val session = repository.unlockWithPin(prefs.rememberedPin)
            val cachedState = repository.loadCachedLocalState(session.keyPair) ?: SharedVaultState()
            val diff = repository.fetchAndDiffRemoteState(
                session = session,
                localState = cachedState,
                isBackgroundCheck = true
            )
            repository.prefsStore.setLastBackgroundSyncMs(System.currentTimeMillis())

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

object VaultSyncScheduler {
    private const val PERIODIC_WORK_NAME = "estas_muy_lejos_periodic_sync"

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

    fun runImmediateSyncCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<VaultSyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueue(request)
    }

    fun cancelPeriodicSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }
}
