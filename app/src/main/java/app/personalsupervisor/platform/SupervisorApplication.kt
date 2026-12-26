package app.personalsupervisor.platform

import android.app.Application
import android.os.SystemClock
import androidx.core.content.edit
import android.util.AtomicFile
import java.io.File
import android.provider.Settings
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.personalsupervisor.ai.AiAssistantRepository
import app.personalsupervisor.ai.SharedPrefsAiConfigStore
import app.personalsupervisor.sync.SharedPrefsSupabaseConfigStore
import app.personalsupervisor.sync.SupabaseClient
import app.personalsupervisor.sync.SupabaseSyncRepository
import app.personalsupervisor.data.PlanningRepository
import app.personalsupervisor.data.RoomActivityRepository
import app.personalsupervisor.data.RoomTaskRepository
import app.personalsupervisor.data.RecoveryHistoryRepository
import app.personalsupervisor.data.AccountabilityRepository
import app.personalsupervisor.data.AnalyticsRepository
import app.personalsupervisor.data.DataExportRepository
import app.personalsupervisor.data.InterventionRepository
import app.personalsupervisor.data.OperationalRepository
import app.personalsupervisor.data.StrategicMissionRepository
import app.personalsupervisor.data.HabitRepository
import app.personalsupervisor.data.SleepRepository
import app.personalsupervisor.data.SyncSnapshotRepository
import app.personalsupervisor.data.RoomSyncSnapshotStore
import app.personalsupervisor.data.TaskDatabase
import app.personalsupervisor.domain.ActivityClock
import app.personalsupervisor.domain.Reading
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.time.Clock
import app.personalsupervisor.domain.ReminderChannel
import app.personalsupervisor.domain.ReminderLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class SupervisorApplication : Application() {
    internal val reminderScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncInFlight = AtomicBoolean(false)
    private val lastAutoSyncMs = AtomicLong(0L)
    private val notificationPrefs by lazy { getSharedPreferences("notification-consent", MODE_PRIVATE) }
    internal val reminderOptions by lazy {
        MutableStateFlow(ReminderPreferences(
            notificationPrefs.getBoolean("enabled", false),
            ReminderChannel.entries.filter { notificationPrefs.getBoolean(it.name, true) }.toSet(),
            ReminderLimits(notificationPrefs.getInt("followUps", 1), notificationPrefs.getInt("gap", 15),
                notificationPrefs.getInt("hourly", 3)),
        ))
    }
    internal val notificationTarget = MutableStateFlow<ReminderTarget?>(null)
    internal val supervisionTarget = MutableStateFlow<String?>(null)
    internal val reminderQueue by lazy { WorkReminderQueue(this) }
    internal val notificationDelivery by lazy { AndroidReminderDelivery(this) }
    internal val reminders by lazy {
        ReminderCoordinator(clock, database, reminderOptions, reminderQueue, notificationDelivery)
    }
    internal val supervisionQueue by lazy { WorkSupervisionQueue(this) }
    internal val supervisionDelivery by lazy { AndroidSupervisionDelivery(this, notificationDelivery) }
    internal val supervision by lazy {
        SupervisionCoordinator(database, interventions, reminderOptions, supervisionQueue, supervisionDelivery)
    }

    override fun onCreate() {
        super.onCreate()
        notificationDelivery.createChannels()
        supervisionQueue.ensurePeriodic()
        reminderScope.launch {
            merge(
                accountability.commitments.map { Unit }, accountability.checkpoints.map { Unit },
                accountability.policy.map { Unit }, planning.settings.map { Unit },
                database.activities().observe().map { Unit }, reminderOptions.map { Unit },
            ).collect { reminderQueue.reconcile() }
        }
        reminderScope.launch {
            merge(
                tasks.observeTasks().map { Unit },
                planning.settings.map { Unit },
                planning.revisions.map { Unit },
                accountability.commitments.map { Unit },
                accountability.checkpoints.map { Unit },
                accountability.policy.map { Unit },
                database.activities().observe().map { Unit },
                reminderOptions.map { Unit },
            ).conflate().collectLatest {
                delay(500)
                supervisionQueue.evaluate()
            }
        }
    }

    internal fun saveReminderOptions(value: ReminderPreferences) {
        notificationPrefs.edit {
            putBoolean("enabled", value.enabled)
            ReminderChannel.entries.forEach { putBoolean(it.name, it in value.channels) }
            putInt("followUps", value.limits.followUps)
            putInt("gap", value.limits.gapMinutes)
            putInt("hourly", value.limits.hourly)
        }
        reminderOptions.value = value
    }

    internal val database by lazy { TaskDatabase.open(this) }
    internal val tasks by lazy { RoomTaskRepository(database) }
    private val bootCount by lazy {
        runCatching { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1).takeIf { it >= 0 }
    }
    internal val clock = ActivityClock {
        Reading(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount)
    }
    private val installationId by lazy {
        val idFile = AtomicFile(File(noBackupFilesDir, "activity-installation"))
        if (idFile.baseFile.exists()) {
            idFile.readFully().toString(Charsets.UTF_8)
        } else {
            val id = UUID.randomUUID().toString()
            val output = idFile.startWrite()
            try {
                output.write(id.toByteArray(Charsets.UTF_8))
                idFile.finishWrite(output)
            } catch (failure: Exception) {
                idFile.failWrite(output)
                throw failure
            }
            id
        }
    }
    internal val planning by lazy { PlanningRepository(database) }
    internal val activities by lazy { RoomActivityRepository(database, clock) { installationId } }
    internal val recoveryHistory by lazy { RecoveryHistoryRepository(database) }
    internal val interventions by lazy { InterventionRepository(database, activityClock = clock) }
    internal val accountability by lazy { AccountabilityRepository(database, Clock.systemUTC()) }
    internal val analytics by lazy { AnalyticsRepository(database, Clock.systemUTC(), clock) }
    internal val strategic by lazy { StrategicMissionRepository(database, Clock.systemUTC()) }
    internal val operational by lazy { OperationalRepository(database, Clock.systemUTC()) }
    internal val dataExport by lazy { DataExportRepository(this, database, Clock.systemUTC()) }
    internal val sleep by lazy { SleepRepository(database, Clock.systemUTC()) }
    internal val habits by lazy { HabitRepository(database, Clock.systemUTC()) }
    internal val syncSnapshot by lazy { SyncSnapshotRepository(RoomSyncSnapshotStore(database), Clock.systemUTC()) }
    internal val aiAssistant by lazy {
        AiAssistantRepository(
            configStore = SharedPrefsAiConfigStore(this),
            tasks = tasks,
            activities = activities,
            habits = habits,
            sleep = sleep,
            strategic = strategic,
            operational = operational,
            clock = Clock.systemUTC(),
        )
    }
    internal val supabaseSync by lazy {
        SupabaseSyncRepository(
            configStore = SharedPrefsSupabaseConfigStore(this),
            transport = SupabaseClient,
            snapshotRepository = syncSnapshot,
            aiConfigStore = SharedPrefsAiConfigStore(this),
        )
    }

    /**
     * Application-scoped auto-sync safe to call on open, on foreground interval, and on close.
     * Deduplicates concurrent calls so rapid lifecycle transitions never collide.
     */
    internal fun triggerAutoSync(force: Boolean = false) {
        val cfg = supabaseSync.readConfig()
        if (!cfg.autoSync || !cfg.isConfigured) return
        val nowMs = System.currentTimeMillis()
        if (!force && nowMs - lastAutoSyncMs.get() < 15_000L) return
        if (!syncInFlight.compareAndSet(false, true)) return
        syncScope.launch {
            try {
                supabaseSync.syncNow()
                lastAutoSyncMs.set(System.currentTimeMillis())
            } finally {
                syncInFlight.set(false)
            }
        }
    }

    /** Schedules a connected-network WorkManager sync so closing the app still completes uploads. */
    internal fun enqueueBackgroundSync() {
        val cfg = supabaseSync.readConfig()
        if (!cfg.autoSync || !cfg.isConfigured) return
        val request = OneTimeWorkRequestBuilder<SupabaseSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork(
            "ha_supabase_sync",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
