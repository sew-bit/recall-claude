package com.recall.app.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.recall.app.data.AppDatabase
import com.recall.app.data.DataTransfer
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlin.coroutines.cancellation.CancellationException

/** Sunday 18:00 backup reminder, only for weeks with at least one DONE. */
class ExportReminderWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        try {
            // Judge the week by the Sunday this run was meant for, even if it runs late.
            val now = ZonedDateTime.now()
            var slot = now.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
                .with(REMINDER_TIME)
            if (slot.isAfter(now)) slot = slot.minusWeeks(1)
            val data = DataTransfer(AppDatabase.getInstance(applicationContext))
            if (Duration.between(slot, now).toHours() < MAX_LATE_HOURS &&
                data.hasDoneThisWeek(slot.toLocalDate())
            ) {
                postSilentNotification(
                    applicationContext, CHANNEL_ID, "Backup reminder", NOTIFICATION_ID,
                    "Export a backup of this week's reviews", openExport = true
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Reminder skipped", e)
        }
        schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val TAG = "ExportReminderWorker"
        private const val WORK_NAME = "export_reminder"
        private const val CHANNEL_ID = "export_reminder"
        private const val NOTIFICATION_ID = 2
        private const val MAX_LATE_HOURS = 48L
        private val REMINDER_TIME: LocalTime = LocalTime.of(18, 0)

        fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
            val now = ZonedDateTime.now()
            var next = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).with(REMINDER_TIME)
            if (!next.isAfter(now)) next = next.plusWeeks(1)
            enqueueAt<ExportReminderWorker>(context, WORK_NAME, next, policy)
        }
    }
}
