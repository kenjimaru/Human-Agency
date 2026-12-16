package app.personalsupervisor.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.personalsupervisor.R
import app.personalsupervisor.domain.CheckpointPurpose
import app.personalsupervisor.domain.ReminderChannel
import java.time.Clock
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class WorkReminderQueue(private val context: Context, private val clock: Clock = Clock.systemUTC()) : ReminderQueue {
    private val work get() = WorkManager.getInstance(context)

    override fun schedule(id: String, due: Instant) = enqueue(id, due, ExistingWorkPolicy.KEEP)

    override fun reschedule(id: String, due: Instant) = enqueue(id, due, ExistingWorkPolicy.REPLACE)

    private fun enqueue(id: String, due: Instant, policy: ExistingWorkPolicy) {
        val delay = (due.toEpochMilli() - clock.millis()).coerceAtLeast(0)
        work.enqueueUniqueWork("accountability-$id", policy,
            OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInputData(workDataOf("id" to id))
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build())
    }

    override fun cancel(id: String) {
        work.cancelUniqueWork("accountability-$id")
    }

    fun reconcile(clockChanged: Boolean = false) {
        val name = if (clockChanged) "accountability-clock" else "accountability-reconcile"
        work.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(workDataOf("clockChanged" to clockChanged)).build())
    }
}

class ReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val coordinator = (applicationContext as SupervisorApplication).reminders
        val id = inputData.getString("id")
        return try {
            if (id != null && coordinator.deliver(id)) return Result.retry()
            coordinator.reconcile(inputData.getBoolean("clockChanged", false))
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (runAttemptCount < 2) return Result.retry()
            if (id != null) coordinator.fail(id)
            Result.failure()
        }
    }
}

internal val ReminderChannel.label get() = when (this) {
    ReminderChannel.Assignments -> "Assignment reminders"
    ReminderChannel.Checkpoints -> "Progress checkpoints"
    ReminderChannel.Reviews -> "Completion and duration reviews"
}

internal fun reminderText(purpose: CheckpointPurpose) = when (purpose) {
    CheckpointPurpose.StartConfirmation -> "Review your accepted work session when ready."
    CheckpointPurpose.IntermediateProgress -> "A scheduled progress report is due."
    CheckpointPurpose.PlannedStoppingPoint -> "A planned stopping point is due. Review whether to continue."
    CheckpointPurpose.ExpectedCompletionReview -> "The planned work period has ended. Review completion or your remaining estimate."
    CheckpointPurpose.OverrunReview -> "Your current activity has exceeded its planned duration. Review whether to continue or reschedule."
}

internal class AndroidReminderDelivery(private val context: Context, private val clock: Clock = Clock.systemUTC()) :
    ReminderDelivery {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private fun ReminderChannel.id() = "accountability-${name.lowercase(java.util.Locale.ROOT)}"

    fun createChannels() {
        manager.createNotificationChannels(ReminderChannel.entries.map {
            NotificationChannel(it.id(), it.label, NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        })
    }

    fun appRestriction(): String? = when {
        Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED -> "Android notification permission unavailable"
        !manager.areNotificationsEnabled() -> "Android notifications blocked for this app"
        else -> null
    }

    override fun restriction(channel: ReminderChannel): String? = appRestriction() ?: when {
        manager.getNotificationChannel(channel.id())?.importance == NotificationManager.IMPORTANCE_NONE ->
            "Android channel disabled"
        else -> null
    }

    override fun isActive(id: String) = manager.activeNotifications.any { it.tag == id && it.id == NOTIFICATION_ID }
    override fun cancel(id: String) = manager.cancel(id, NOTIFICATION_ID)

    override fun post(id: String, purpose: CheckpointPurpose, expires: Instant) {
        val channel = when (purpose) {
            CheckpointPurpose.StartConfirmation -> ReminderChannel.Assignments
            CheckpointPurpose.IntermediateProgress -> ReminderChannel.Checkpoints
            else -> ReminderChannel.Reviews
        }
        check(restriction(channel) == null)
        val open = openAction(id, "open")
        val dismiss = PendingIntent.getBroadcast(context, 0,
            Intent(context, ReminderDismissReceiver::class.java).setData(actionUri("dismiss", id)),
            PendingIntent.FLAG_IMMUTABLE)
        val message = notification(channel, reminderText(purpose))
            .setContentIntent(open)
            .setDeleteIntent(dismiss)
            .setTimeoutAfter((expires.toEpochMilli() - clock.millis()).coerceAtLeast(1))
            .addAction(0, "Review", open)
            .addAction(0, "Report progress", openAction(id, "report"))
            .build()
        manager.notify(id, NOTIFICATION_ID, message)
    }

    fun test(): Boolean {
        val channel = ReminderChannel.entries.firstOrNull { restriction(it) == null } ?: return false
        manager.notify("accountability-test", NOTIFICATION_ID,
            notification(channel, "This is a test notification you requested.").setTimeoutAfter(60_000).build())
        return true
    }

    private fun notification(channel: ReminderChannel, text: String): NotificationCompat.Builder {
        val public = NotificationCompat.Builder(context, channel.id())
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText("An accountability reminder is available.")
            .build()
        return NotificationCompat.Builder(context, channel.id())
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(channel.label)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
    }

    private fun openAction(id: String, action: String) = PendingIntent.getActivity(context, 0,
        Intent(context, ReminderOpenActivity::class.java).setData(actionUri(action, id)),
        PendingIntent.FLAG_IMMUTABLE)

    private companion object {
        const val NOTIFICATION_ID = 700
    }
}

private fun actionUri(action: String, id: String) = Uri.Builder().scheme("supervisor-reminder")
    .authority(action).appendPath(id).build()

private fun Intent.reminderId() = data?.lastPathSegment?.takeIf {
    data?.scheme == "supervisor-reminder" && it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' }
}

class ReminderOpenActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.reminderId()
        val app = application as SupervisorApplication
        lifecycleScope.launch {
            try {
                if (id != null) app.notificationTarget.value = app.reminders.open(id, intent.data?.authority == "report")
                startActivity(Intent(this@ReminderOpenActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } finally {
                finish()
            }
        }
    }
}

class ReminderDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.reminderId() ?: return
        val token = goAsync()
        val app = context.applicationContext as SupervisorApplication
        app.reminderScope.launch {
            try {
                app.reminders.dismiss(id)
                app.reminders.reconcile()
            } finally {
                token.finish()
            }
        }
    }
}

class ReminderClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED ||
            intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val app = context.applicationContext as SupervisorApplication
            app.reminderQueue.reconcile(clockChanged = true)
            app.supervisionQueue.evaluate(clockChanged = true)
        }
    }
}
