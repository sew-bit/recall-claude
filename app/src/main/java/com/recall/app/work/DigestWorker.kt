package com.recall.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.recall.app.MainActivity
import com.recall.app.R
import com.recall.app.data.AppDatabase
import com.recall.app.data.DataTransfer
import com.recall.app.data.DigestCounts
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** After this many empty days in a row, the "nothing due" digest goes quiet. */
private const val MAX_EMPTY_DIGESTS = 3

/** Null means post nothing. */
fun digestText(counts: DigestCounts, emptyStreak: Int): String? {
    val (due, overdue) = counts
    return when {
        due > 0 -> {
            val head = "$due ${if (due == 1) "topic" else "topics"} due today"
            if (overdue > 0) "$head · $overdue overdue" else head
        }
        overdue > 0 -> "$overdue overdue · nothing due today"
        emptyStreak <= MAX_EMPTY_DIGESTS -> "Nothing due — read something new"
        else -> null
    }
}

/** Posts a silent, low-importance notification. Does nothing if notifications are off. */
internal fun postSilentNotification(
    context: Context,
    channelId: String,
    channelName: String,
    notificationId: Int,
    text: String,
    openExport: Boolean
) {
    val channel = NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_LOW)
    channel.setSound(null, null)
    channel.enableVibration(false)
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

    val granted = ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
    if (!granted || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return

    val intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (openExport) intent.putExtra(MainActivity.EXTRA_OPEN_EXPORT, true)
    // The notification id doubles as request code so the two PendingIntents stay distinct.
    val contentIntent = PendingIntent.getActivity(
        context, notificationId, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val notification = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.ic_stat_recall)
        .setContentTitle("Recall")
        .setContentText(text)
        .setContentIntent(contentIntent)
        .setAutoCancel(true)
        .setSilent(true)
        .build()
    context.getSystemService(NotificationManager::class.java).notify(notificationId, notification)
}

/**
 * Queues one run of [W] at [next]. KEEP (app start) leaves a pending run alone, so opening
 * the app never cancels a delayed one. APPEND_OR_REPLACE chains from inside the worker.
 */
internal inline fun <reified W : CoroutineWorker> enqueueAt(
    context: Context,
    uniqueName: String,
    next: ZonedDateTime,
    policy: ExistingWorkPolicy
) {
    val delay = Duration.between(ZonedDateTime.now(), next).toMillis().coerceAtLeast(0)
    val request = OneTimeWorkRequestBuilder<W>()
        .setInitialDelay(delay, TimeUnit.MILLISECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(uniqueName, policy, request)
}

/** Daily digest at about 06:00 local time. WorkManager timing is inexact by design. */
class DigestWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        try {
            val data = DataTransfer(AppDatabase.getInstance(applicationContext))
            val today = LocalDate.now()
            val counts = data.digestCounts(today)
            val streak = data.recordDigestDay(
                today, nothingDue = counts.dueToday == 0 && counts.overdue == 0
            )
            digestText(counts, streak)?.let {
                postSilentNotification(
                    applicationContext, CHANNEL_ID, "Daily digest", NOTIFICATION_ID, it,
                    openExport = false
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Skip today rather than fail: a failed link would break the daily chain.
            Log.w(TAG, "Digest skipped", e)
        }
        schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val TAG = "DigestWorker"
        private const val WORK_NAME = "daily_digest"
        private const val CHANNEL_ID = "digest"
        private const val NOTIFICATION_ID = 1
        private val DIGEST_TIME: LocalTime = LocalTime.of(6, 0)

        fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
            val now = ZonedDateTime.now()
            var next = now.with(DIGEST_TIME)
            if (!next.isAfter(now)) next = next.plusDays(1)
            enqueueAt<DigestWorker>(context, WORK_NAME, next, policy)
        }
    }
}
