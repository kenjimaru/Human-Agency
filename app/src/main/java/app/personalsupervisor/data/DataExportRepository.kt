package app.personalsupervisor.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val DATA_EXPORT_FORMAT_VERSION = 1

internal sealed interface DataExportResult {
    data class Success(val bytesWritten: Long, val exportedAt: Instant) : DataExportResult
    data object Cancelled : DataExportResult
    data class Failed(val reason: String) : DataExportResult
}

/**
 * FR-10 local readable export.
 * Captures a consistent transactional snapshot across all schema-10 user domains, excludes
 * device IDs, transient delivery claims, and internal tokens, and writes UTF-8 JSON outside
 * the database transaction to an owner-selected document URI.
 */
internal class DataExportRepository(
    private val context: Context,
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun buildSnapshotJson(zone: ZoneId = ZoneId.systemDefault()): Pair<Instant, String> {
        val exportedAt = clock.instant()
        val root = withContext(Dispatchers.IO) {
            database.withTransaction {
                val tasks = database.tasks().observeAll().first()
                val activities = database.activities().observe().first()
                val categories = database.activities().categories().first()
                val settings = database.planning().settings()
                val taskPlanning = database.planning().metadata()
                val planRevisions = database.planning().revisions().first()
                val recoveryHistory = database.recoveryHistory().observe().first()
                val commitments = database.accountability().commitments().first()
                val checkpoints = commitments.flatMap { database.accountability().checkpoints(it.id).first() }
                val reports = commitments.flatMap { database.accountability().reports(it.id).first() }
                val policy = database.accountability().policy().first()
                val interventions = database.interventions().unresolved() + database.interventions().resolved()
                val supervisionDeletedAt = database.interventions().restrictionTime(SUPERVISION_HISTORY_DELETED_KEY)
                val accountabilityDeletedAt = database.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY)
                val objectives = database.strategic().observeObjectives().first()
                val missions = database.strategic().observeMissions().first()
                val specs = database.operational().allSpecs()
                val rules = database.operational().allRules()
                val occurrences = database.operational().allOccurrences()
                val activityContexts = database.operational().allActivityContexts()

                val notificationPrefs = context.getSharedPreferences("notification-consent", Context.MODE_PRIVATE)
                val dashboardPrefs = context.getSharedPreferences("personal_command_center", Context.MODE_PRIVATE)

                JSONObject().apply {
                    put("exportFormatVersion", DATA_EXPORT_FORMAT_VERSION)
                    put("schemaVersion", 10)
                    put("exportedAtUtc", exportedAt.toString())
                    put("timeZone", zone.id)
                    put(
                        "excludedFieldsNotice",
                        "Excludes device installation IDs, transient notification delivery claims/tokens, " +
                            "credentials, and OS diagnostics. Previously deleted history is not reconstructed.",
                    )
                    put(
                        "historyCoverage",
                        JSONObject().apply {
                            put("supervisionHistoryDeletedAtEpochMs", supervisionDeletedAt ?: JSONObject.NULL)
                            put("accountabilityHistoryDeletedAtEpochMs", accountabilityDeletedAt ?: JSONObject.NULL)
                            put(
                                "status",
                                if (supervisionDeletedAt != null || accountabilityDeletedAt != null) "PartialHistoryDeleted"
                                else "NoDeletionMarkerRecorded",
                            )
                        },
                    )
                    put(
                        "preferences",
                        JSONObject().apply {
                            put("notificationsEnabled", notificationPrefs.getBoolean("enabled", false))
                            put("notificationFollowUpsLimit", notificationPrefs.getInt("followUps", 1))
                            put("notificationGapMinutes", notificationPrefs.getInt("gap", 15))
                            put("notificationHourlyLimit", notificationPrefs.getInt("hourly", 3))
                            put("dashboardPrivacySimplified", dashboardPrefs.getBoolean("dashboard_privacy", false))
                            put("dashboardKeepAwake", dashboardPrefs.getBoolean("dashboard_keep_awake", false))
                            put("dashboardDensity", dashboardPrefs.getString("dashboard_density", "Standard"))
                            put("dashboardClock", dashboardPrefs.getString("dashboard_clock", "Standard"))
                            put("recoveryHistoryConsent", dashboardPrefs.getBoolean("recovery_history_consent", false))
                        },
                    )
                    put("tasks", JSONArray().apply {
                        tasks.forEach { t ->
                            put(JSONObject().apply {
                                put("id", t.id)
                                put("title", t.title)
                                put("description", t.description ?: JSONObject.NULL)
                                put("category", t.category ?: JSONObject.NULL)
                                put("goalId", t.goalId ?: JSONObject.NULL)
                                put("importance", t.importance)
                                put("estimatedMinutes", t.estimatedMinutes ?: JSONObject.NULL)
                                put("deadlineEpochMs", t.deadline ?: JSONObject.NULL)
                                put("status", t.status)
                                put("createdAtEpochMs", t.createdAt)
                                put("updatedAtEpochMs", t.updatedAt)
                                put("completedAtEpochMs", t.completedAt ?: JSONObject.NULL)
                            })
                        }
                    })
                    put("taskExecutionSpecs", JSONArray().apply {
                        specs.forEach { s ->
                            put(JSONObject().apply {
                                put("taskId", s.taskId)
                                put("nextAction", s.nextAction ?: JSONObject.NULL)
                                put("completionCriterion", s.completionCriterion ?: JSONObject.NULL)
                                put("revision", s.revision)
                                put("createdAtEpochMs", s.createdAt)
                                put("updatedAtEpochMs", s.updatedAt)
                            })
                        }
                    })
                    put("taskPlanningMetadata", JSONArray().apply {
                        taskPlanning.forEach { tp ->
                            put(JSONObject().apply {
                                put("taskId", tp.taskId)
                                put("payload", tp.payload)
                            })
                        }
                    })
                    put("planningSettingsPayload", settings?.payload ?: JSONObject.NULL)
                    put("planRevisions", JSONArray().apply {
                        planRevisions.forEach { rev ->
                            put(JSONObject().apply {
                                put("id", rev.id)
                                put("localDate", rev.date)
                                put("state", rev.state)
                                put("evaluatedEpochMs", rev.evaluated)
                                put("payload", rev.payload)
                            })
                        }
                    })
                    put("activities", JSONArray().apply {
                        activities.forEach { a ->
                            put(JSONObject().apply {
                                put("id", a.id)
                                put("title", a.title)
                                put("category", a.category)
                                put("taskId", a.taskId ?: JSONObject.NULL)
                                put("plannedMinutes", a.plannedMinutes ?: JSONObject.NULL)
                                put("description", a.description ?: JSONObject.NULL)
                                put("intention", a.intention)
                                put("evaluation", a.evaluation ?: JSONObject.NULL)
                                put("notes", a.notes ?: JSONObject.NULL)
                                put("startEpochMs", a.start)
                                put("endEpochMs", a.end ?: JSONObject.NULL)
                                put("actualMs", a.actual ?: JSONObject.NULL)
                                put("method", a.method)
                                put("confidence", a.confidence)
                                put("active", a.activeSlot != null)
                                put("createdAtEpochMs", a.created)
                                put("updatedAtEpochMs", a.updated)
                            })
                        }
                    })
                    put("activityFunctionalContexts", JSONArray().apply {
                        activityContexts.forEach { c ->
                            put(JSONObject().apply {
                                put("activityId", c.activityId)
                                put("functionalCategory", c.functionalCategory)
                                put("functionalIntent", c.functionalIntent)
                                put("revision", c.revision)
                                put("createdAtEpochMs", c.createdAt)
                                put("updatedAtEpochMs", c.updatedAt)
                            })
                        }
                    })
                    put("activityCategoryAliases", JSONArray().apply {
                        categories.forEach { c ->
                            put(JSONObject().apply {
                                put("original", c.original)
                                put("label", c.label)
                            })
                        }
                    })
                    put("commitments", JSONArray().apply {
                        commitments.forEach { c ->
                            put(JSONObject().apply {
                                put("id", c.id)
                                put("taskId", c.taskId ?: JSONObject.NULL)
                                put("objective", c.objective)
                                put("successCriteria", c.successCriteria ?: JSONObject.NULL)
                                put("status", c.status)
                                put("origin", c.origin)
                                put("createdAtEpochMs", c.created)
                                put("acceptedAtEpochMs", c.accepted ?: JSONObject.NULL)
                                put("completedAtEpochMs", c.completed ?: JSONObject.NULL)
                            })
                        }
                    })
                    put("progressCheckpoints", JSONArray().apply {
                        checkpoints.forEach { cp ->
                            put(JSONObject().apply {
                                put("id", cp.id)
                                put("commitmentId", cp.commitmentId)
                                put("scheduledEpochMs", cp.scheduled)
                                put("purpose", cp.purpose)
                                put("status", cp.status)
                                put("resolvedEpochMs", cp.resolved ?: JSONObject.NULL)
                            })
                        }
                    })
                    put("progressReports", JSONArray().apply {
                        reports.forEach { r ->
                            put(JSONObject().apply {
                                put("id", r.id)
                                put("commitmentId", r.commitmentId)
                                put("checkpointId", r.checkpointId ?: JSONObject.NULL)
                                put("timestampEpochMs", r.timestamp)
                                put("executionStatus", r.executionStatus)
                                put("progressPercent", r.progressPercent ?: JSONObject.NULL)
                                put("obstacle", r.obstacle ?: JSONObject.NULL)
                                put("note", r.note ?: JSONObject.NULL)
                            })
                        }
                    })
                    put("accountabilityPolicy", policy?.let {
                        JSONObject().apply {
                            put("level", it.level)
                            put("assistanceEnabled", it.assistanceEnabled)
                            put("preferredDirectness", it.preferredDirectness)
                        }
                    } ?: JSONObject.NULL)
                    put("recoveryHistory", JSONArray().apply {
                        recoveryHistory.forEach { rh ->
                            put(JSONObject().apply {
                                put("id", rh.id)
                                put("reason", rh.reason)
                                put("strategy", rh.strategy)
                                put("timestampEpochMs", rh.timestamp)
                            })
                        }
                    })
                    put("interventions", JSONArray().apply {
                        interventions.forEach { iv ->
                            put(JSONObject().apply {
                                put("id", iv.id)
                                put("type", iv.type)
                                put("trigger", iv.trigger ?: JSONObject.NULL)
                                put("status", iv.status)
                                put("createdAtEpochMs", iv.created)
                                put("resolvedAtEpochMs", iv.resolved ?: JSONObject.NULL)
                            })
                        }
                    })
                    put("strategicObjectives", JSONArray().apply {
                        objectives.forEach { o ->
                            put(JSONObject().apply {
                                put("id", o.id)
                                put("label", o.label)
                                put("rationale", o.rationale ?: JSONObject.NULL)
                                put("status", o.status)
                                put("revision", o.revision)
                                put("createdAtEpochMs", o.createdAt)
                                put("updatedAtEpochMs", o.updatedAt)
                            })
                        }
                    })
                    put("dailyMissions", JSONArray().apply {
                        missions.forEach { m ->
                            put(JSONObject().apply {
                                put("id", m.id)
                                put("localDate", m.localDate)
                                put("zoneId", m.zoneId)
                                put("intention", m.intention)
                                put("completionCriterion", m.completionCriterion ?: JSONObject.NULL)
                                put("objectiveId", m.objectiveId ?: JSONObject.NULL)
                                put("taskId", m.taskId ?: JSONObject.NULL)
                                put("status", m.status)
                                put("revision", m.revision)
                                put("createdAtEpochMs", m.createdAt)
                                put("updatedAtEpochMs", m.updatedAt)
                            })
                        }
                    })
                    put("recurrenceRules", JSONArray().apply {
                        rules.forEach { r ->
                            put(JSONObject().apply {
                                put("id", r.id)
                                put("taskId", r.taskId ?: JSONObject.NULL)
                                put("label", r.label)
                                put("cadenceDays", r.cadenceDays)
                                put("anchorDate", r.anchorDate)
                                put("zoneId", r.zoneId)
                                put("status", r.status)
                                put("revision", r.revision)
                                put("createdAtEpochMs", r.createdAt)
                                put("updatedAtEpochMs", r.updatedAt)
                            })
                        }
                    })
                    put("recurrenceOccurrences", JSONArray().apply {
                        occurrences.forEach { o ->
                            put(JSONObject().apply {
                                put("id", o.id)
                                put("ruleId", o.ruleId)
                                put("scheduledLocalDate", o.scheduledLocalDate)
                                put("zoneId", o.zoneId)
                                put("status", o.status)
                                put("outcomeNote", o.outcomeNote ?: JSONObject.NULL)
                                put("linkedTaskId", o.linkedTaskId ?: JSONObject.NULL)
                                put("linkedActivityId", o.linkedActivityId ?: JSONObject.NULL)
                                put("resolvedAtEpochMs", o.resolvedAt ?: JSONObject.NULL)
                                put("revision", o.revision)
                                put("createdAtEpochMs", o.createdAt)
                                put("updatedAtEpochMs", o.updatedAt)
                            })
                        }
                    })
                }
            }
        }
        return exportedAt to root.toString(2)
    }

    suspend fun writeToStream(stream: OutputStream, zone: ZoneId = ZoneId.systemDefault()): DataExportResult =
        withContext(Dispatchers.IO) {
            try {
                val (exportedAt, json) = buildSnapshotJson(zone)
                val bytes = json.toByteArray(Charsets.UTF_8)
                stream.write(bytes)
                stream.flush()
                DataExportResult.Success(bytes.size.toLong(), exportedAt)
            } catch (failure: Exception) {
                DataExportResult.Failed(failure.message ?: "Export write failed; destination file may be incomplete.")
            }
        }

    suspend fun exportToUri(uri: Uri, zone: ZoneId = ZoneId.systemDefault()): DataExportResult =
        withContext(Dispatchers.IO) {
            try {
                val (exportedAt, json) = buildSnapshotJson(zone)
                val bytes = json.toByteArray(Charsets.UTF_8)
                val output = context.contentResolver.openOutputStream(uri)
                    ?: return@withContext DataExportResult.Failed("Could not open selected destination file.")
                output.use { out ->
                    out.write(bytes)
                    out.flush()
                }
                DataExportResult.Success(bytes.size.toLong(), exportedAt)
            } catch (failure: Exception) {
                DataExportResult.Failed(failure.message ?: "Export failed; destination file may be partial.")
            }
        }
}
