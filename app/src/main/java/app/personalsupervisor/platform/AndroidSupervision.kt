package app.personalsupervisor.platform

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.personalsupervisor.R
import app.personalsupervisor.domain.InterventionType
import app.personalsupervisor.domain.ReminderChannel
import app.personalsupervisor.domain.SupervisionUrgency
import app.personalsupervisor.domain.interventionChannel
import java.time.Clock
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class WorkSupervisionQueue(
    private val context: Context,
    private val clock: Clock = Clock.systemUTC(),
) : SupervisionQueue {
    private val work get() = WorkManager.getInstance(context)

    override fun ensurePeriodic() {
        work.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SupervisionWorker>(15, TimeUnit.MINUTES).build(),
        )
    }

    override fun evaluate(clockChanged: Boolean) {
        if (clockChanged) ensurePeriodic()
        val name = if (clockChanged) CLOCK_WORK_NAME else EVENT_WORK_NAME
        work.enqueueUniqueWork(
            name,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SupervisionWorker>()
                .setInputData(workDataOf("clockChanged" to clockChanged))
                .build(),
        )
    }

    override fun scheduleNext(at: Instant, replace: Boolean) {
        val delay = (at.toEpochMilli() - clock.millis()).coerceAtLeast(1_000L)
        val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        work.enqueueUniqueWork(
            SCHEDULED_WORK_NAME,
            policy,
            OneTimeWorkRequestBuilder<SupervisionWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build(),
        )
    }

    override fun cancelScheduled() {
        work.cancelUniqueWork(SCHEDULED_WORK_NAME)
    }

    companion object {
        const val PERIODIC_WORK_NAME = "supervision-periodic"
        const val EVENT_WORK_NAME = "supervision-event"
        const val CLOCK_WORK_NAME = "supervision-clock"
        const val SCHEDULED_WORK_NAME = "supervision-scheduled"
    }
}

class SupervisionWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as SupervisorApplication
        return try {
            app.supervision.evaluateAndNotify(inputData.getBoolean("clockChanged", false))
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
}

internal fun supervisionNotificationContent(
    type: InterventionType,
    urgency: SupervisionUrgency,
): Pair<String, String> {
    val title = when (urgency) {
        SupervisionUrgency.TimeSensitive -> "Time-sensitive supervisory review"
        SupervisionUrgency.Routine -> "Supervisory review available"
    }
    val text = when (type) {
        InterventionType.InitialAssignment,
        InterventionType.NextAssignment -> "A proposed work assignment is ready for your review in the Command Center."
        InterventionType.StartConfirmation -> "An accepted commitment start review is ready."
        InterventionType.ProgressInquiry -> "A scheduled progress checkpoint is awaiting review."
        InterventionType.PriorityReview -> "An approaching deadline needs your priority review."
        InterventionType.DurationReview -> "An active session has exceeded its planned duration."
        InterventionType.TransitionRecommendation -> "A schedule transition review is ready."
        InterventionType.ActivationSession -> "A short activation option is ready for review."
        InterventionType.ObstacleResolution -> "Options for a reported obstacle are ready to review."
        InterventionType.ReplanningProposal -> "Your plan may need an update based on current availability."
        InterventionType.RecoveryRecommendation -> "A recovery option is ready for your review."
        InterventionType.CompletionConfirmation -> "A commitment completion review is ready."
        InterventionType.ClarificationRequest -> "A supervisory clarification is requested."
        InterventionType.NoIntervention -> "Supervisory attention requested."
    }
    return title to text
}

internal class AndroidSupervisionDelivery(
    private val context: Context,
    private val reminders: AndroidReminderDelivery,
    private val clock: Clock = Clock.systemUTC(),
) : SupervisionDelivery {
    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun ReminderChannel.id() = "accountability-${name.lowercase(Locale.ROOT)}"

    override fun restriction(channel: ReminderChannel): String? = reminders.restriction(channel)

    override fun isActive(tag: String): Boolean =
        manager.activeNotifications.any { it.tag == tag && it.id == NOTIFICATION_ID }

    override fun activeTags(): Set<String> =
        manager.activeNotifications
            .filter { it.id == NOTIFICATION_ID && it.tag?.startsWith("supervision-") == true }
            .mapNotNull { it.tag }
            .toSet()

    override fun post(
        tag: String,
        interventionId: String,
        type: InterventionType,
        urgency: SupervisionUrgency,
        expires: Instant,
    ) {
        val channel = interventionChannel(type)
        check(restriction(channel) == null)
        val (title, text) = supervisionNotificationContent(type, urgency)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, SupervisionOpenActivity::class.java).setData(supervisionActionUri("open", interventionId)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SupervisionDismissReceiver::class.java).setData(supervisionActionUri("dismiss", interventionId)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val publicNotification = NotificationCompat.Builder(context, channel.id())
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText("Supervisory attention requested.")
            .build()
        val notification = NotificationCompat.Builder(context, channel.id())
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setContentIntent(open)
            .setDeleteIntent(dismiss)
            .setTimeoutAfter((expires.toEpochMilli() - clock.millis()).coerceAtLeast(1L))
            .addAction(0, "Review", open)
            .build()
        manager.notify(tag, NOTIFICATION_ID, notification)
    }

    override fun cancel(tag: String) {
        manager.cancel(tag, NOTIFICATION_ID)
    }

    companion object {
        const val NOTIFICATION_ID = 701
    }
}

internal fun supervisionActionUri(action: String, interventionId: String): Uri =
    Uri.Builder()
        .scheme("supervisor-intervention")
        .authority(action)
        .appendPath(interventionId)
        .build()

internal fun Intent.supervisionInterventionId(): String? =
    data?.lastPathSegment?.takeIf {
        data?.scheme == "supervisor-intervention" &&
            it.isNotBlank() &&
            it.length <= 128 &&
            it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' || c == ':' }
    }

class SupervisionOpenActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.supervisionInterventionId()
        val app = application as SupervisorApplication
        lifecycleScope.launch {
            try {
                if (id != null) app.supervisionTarget.value = app.supervision.open(id)
                startActivity(
                    Intent(this@SupervisionOpenActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            } finally {
                finish()
            }
        }
    }
}

class SupervisionDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.supervisionInterventionId() ?: return
        val token = goAsync()
        val app = context.applicationContext as SupervisorApplication
        app.reminderScope.launch {
            try {
                app.supervision.dismiss(id)
            } finally {
                token.finish()
            }
        }
    }
}
