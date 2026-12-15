package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.withTransaction
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

@Entity(tableName = "planning_settings")
internal data class PlanningSettingsRow(@PrimaryKey val id: Int = 1, val payload: String)

@Entity(tableName = "task_planning")
internal data class TaskPlanningRow(@PrimaryKey val taskId: String, val payload: String)

@Entity(tableName = "plan_revisions", indices = [Index("date")])
internal data class PlanRevision(
    @PrimaryKey val id: String,
    val date: String,
    val evaluated: Long,
    val version: Int,
    val state: String,
    val payload: String,
)

@Dao
internal interface PlanningDao {
    @Query("SELECT * FROM planning_settings WHERE id = 1")
    fun observeSettings(): Flow<PlanningSettingsRow?>

    @Query("SELECT * FROM planning_settings WHERE id = 1")
    suspend fun settings(): PlanningSettingsRow?

    @Upsert
    suspend fun settings(row: PlanningSettingsRow)

    @Query("SELECT * FROM task_planning")
    suspend fun metadata(): List<TaskPlanningRow>

    @Query("SELECT * FROM task_planning")
    fun observeMetadata(): Flow<List<TaskPlanningRow>>

    @Upsert
    suspend fun metadata(row: TaskPlanningRow)

    @Query("SELECT * FROM plan_revisions ORDER BY evaluated DESC, id")
    fun revisions(): Flow<List<PlanRevision>>

    @Query("SELECT * FROM plan_revisions WHERE date = :date AND state = 'Accepted' ORDER BY evaluated DESC, id LIMIT 1")
    suspend fun acceptedOn(date: String): PlanRevision?

    @Query("SELECT * FROM plan_revisions WHERE id = :id")
    suspend fun revision(id: String): PlanRevision?

    @Query("UPDATE plan_revisions SET state = :state WHERE id = :id")
    suspend fun state(id: String, state: String)

    @Query("UPDATE plan_revisions SET state = 'Superseded' WHERE date = :date AND state = :state")
    suspend fun supersede(date: String, state: String)

    @Insert
    suspend fun insert(revision: PlanRevision)

    @Query("SELECT * FROM plan_revisions WHERE date >= :fromDate AND date <= :toDate ORDER BY date, evaluated, id")
    suspend fun revisionsInDateRange(fromDate: String, toDate: String): List<PlanRevision>
}

internal class PlanningRepository(
    private val db: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = db.planning()
    val settings = dao.observeSettings().map { it?.payload?.let(::decodeSettings) ?: PlanningSettings() }
    val revisions = dao.revisions()
    val decisionMetadata = dao.observeMetadata().map { rows ->
        rows.associate { it.taskId to decodeMetadata(it.payload) }
    }

    suspend fun currentSettings() = dao.settings()?.payload?.let(::decodeSettings) ?: PlanningSettings()

    suspend fun save(settings: PlanningSettings) {
        dao.settings(PlanningSettingsRow(payload = encodeSettings(settings)))
    }

    suspend fun metadata() = dao.metadata().associate { it.taskId to decodeMetadata(it.payload) }

    suspend fun save(taskId: String, metadata: TaskPlanning) = db.withTransaction {
        validatePrerequisites(metadata() + (taskId to metadata))
        dao.metadata(TaskPlanningRow(taskId, encodeMetadata(metadata)))
    }

    suspend fun propose(zone: ZoneId, tasks: List<Task>, preferred: String? = null,
        earliest: Instant? = null, day: LocalDate? = null): PlanRevision = db.withTransaction {
        val result = evaluate(zone, tasks, preferred, earliest, day)
        val fingerprint = snapshot(zone, tasks, result.date)
        val revision = PlanRevision(UUID.randomUUID().toString(), result.date.toString(), result.evaluated.toEpochMilli(),
            PLANNER_VERSION, "Proposed", encodePlan(result, fingerprint))
        dao.supersede(revision.date, "Proposed")
        dao.insert(revision)
        revision
    }

    suspend fun validateStart(zone: ZoneId, tasks: List<Task>, id: String, window: Window): Int = db.withTransaction {
        val result = evaluate(zone, tasks, id, null, null)
        val next = result.next
        val now = result.evaluated
        check(next.kind == BlockKind.Work && next.taskId == id && now >= next.window.start &&
            now >= window.start && now < window.end) { "This work period is no longer available. Recalculate or reschedule." }
        val minutes = Window(now, minOf(window.end, next.window.end)).minutes.toInt()
        check(minutes > 0) { "This work period is ending. Recalculate before starting." }
        minutes
    }

    internal suspend fun evaluate(zone: ZoneId, tasks: List<Task>, preferred: String?,
        earliest: Instant?, day: LocalDate?): PlanResult {
        val now = clock.instant()
        val date = day ?: now.atZone(zone).toLocalDate()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val activity = db.activities()
        val settings = currentSettings()
        val aliases = activity.categorySnapshot()
        val mapped = settings.categoryDomains.toMutableMap()
        aliases.forEach { alias -> mapped[alias.original]?.let { mapped.putIfAbsent(alias.label, it) } }
        return DailyPlanner(Clock.fixed(now, zone)).generate(zone, settings.copy(categoryDomains = mapped),
            tasks, metadata(), activity.forPlanningDay(from, to).map(ActivityRow::record),
            activity.active()?.record(), preferred, earliest, day, activity.recentForPlanning().map(ActivityRow::record))

    }

    suspend fun accept(id: String) = db.withTransaction {
        val current = checkNotNull(dao.revision(id))
        check(current.state == "Proposed") { "Select a current proposal to accept." }
        dao.supersede(current.date, "Accepted")
        dao.state(id, "Accepted")
    }

    suspend fun complete(id: String) = db.withTransaction {
        check(dao.revision(id)?.state == "Accepted") { "Accept this plan before marking it complete." }
        dao.state(id, "Completed")
    }

    suspend fun staleIds(zone: ZoneId, tasks: List<Task>): Set<String> = db.withTransaction {
        val now = clock.instant()
        dao.revisions().first().mapNotNull { revision ->
            val date = runCatching { LocalDate.parse(revision.date) }.getOrNull() ?: return@mapNotNull null
            if (revision.state != "Accepted") return@mapNotNull null
            val payloadFingerprint = runCatching {
                JSONObject(revision.payload).stringOrNull("fingerprint")
            }.getOrNull()
            val staleByAge = date != now.atZone(zone).toLocalDate() ||
                revision.evaluated < date.atStartOfDay(zone).toInstant().toEpochMilli()
            val currentFingerprint = snapshot(zone, tasks, date)
            if (staleByAge || payloadFingerprint == null || payloadFingerprint != currentFingerprint) {
                revision.id
            } else null
        }.toSet()
    }

    private suspend fun snapshot(zone: ZoneId, tasks: List<Task>, date: LocalDate): String {
        val settings = currentSettings()
        val metadata = metadata()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val activity = db.activities()
        val records = activity.forPlanningDay(from, to).map(ActivityRow::record)
        val active = activity.active()?.record()
        val snapshot = JSONObject().apply {
            put("zone", zone.id)
            put("date", date.toString())
            put("settings", encodeSettings(settings))
            put("tasks", JSONArray(tasks.sortedBy { it.id }.map {
                JSONObject().put("id", it.id).put("status", it.status.name)
                    .put("title", it.details.title).put("category", it.details.category)
                    .put("importance", it.details.importance)
                    .put("estimate", it.details.estimatedMinutes)
                    .put("deadline", it.details.deadline?.toEpochMilli())
                    .put("updated", it.updatedAt.toEpochMilli())
                    .put("completed", it.completedAt?.toEpochMilli())
            }))
            put("metadata", JSONArray(metadata.toSortedMap().map { (id, value) ->
                JSONObject().put("id", id).put("remaining", value.remaining)
                    .put("consequence", value.consequence).put("progress", value.progress)
                    .put("effort", value.effort).put("domain", value.domain)
                    .put("postponements", value.postponements)
                    .put("prerequisites", JSONArray(value.prerequisites.sorted()))
            }))
            put("activities", JSONArray(records.sortedBy { it.id }.map {
                JSONObject().put("id", it.id).put("start", it.start).put("end", it.end)
                    .put("actual", it.actual).put("confidence", it.confidence.name)
                    .put("category", it.details.category).put("task", it.details.taskId)
                    .put("updated", it.updated)
            }))
            put("active", active?.let {
                JSONObject().put("id", it.id).put("start", it.start)
                    .put("title", it.details.title).put("task", it.details.taskId)
                    .put("planned", it.details.plannedMinutes).put("updated", it.updated)
                    .put("confidence", it.confidence.name)
            } ?: JSONObject.NULL)
        }.toString()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(snapshot.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun taskActual(taskId: String) =
        db.activities().forPlanningTask(taskId).map(ActivityRow::record)
            .allocationBetween(Long.MIN_VALUE, Long.MAX_VALUE).values.sum()
}

private fun JSONObject.intOrNull(key: String) = if (isNull(key)) null else getInt(key)
private fun JSONObject.stringOrNull(key: String) = if (isNull(key)) null else getString(key)
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONArray.strings() = (0 until length()).map { getString(it) }

private fun encodeSettings(value: PlanningSettings) = JSONObject().apply {
    put("domains", JSONArray(value.domains.map { item ->
        JSONObject().put("id", item.id).put("name", item.name).put("importance", item.importance).put("enabled", item.enabled)
    }))
    put("categories", JSONObject(value.categoryDomains))
    put("workStart", value.workStart.toString()); put("workEnd", value.workEnd.toString())
    put("wake", value.wake.toString()); put("bedtime", value.bedtime.toString())
    put("commitments", JSONArray(value.commitments.map {
        JSONObject().put("id", it.id).put("title", it.title).put("start", it.start.toString())
            .put("end", it.end.toString()).put("kind", it.kind.name).put("date", it.date?.toString())
    }))
    put("recreation", value.recreationMinutes); put("session", value.maxSession)
    put("break", value.breakMinutes); put("buffer", value.buffer)
    put("energy", value.energy ?: JSONObject.NULL); put("paused", value.paused)
    put("weights", JSONArray(value.weights.values()))
}.toString()

private fun decodeSettings(payload: String): PlanningSettings = JSONObject(payload).run {
    val weights = getJSONArray("weights")
    val categories = getJSONObject("categories")
    PlanningSettings(
        getJSONArray("domains").objects().map {
            PriorityDomain(it.getString("id"), it.getString("name"), it.getInt("importance"), it.getBoolean("enabled"))
        },
        categories.keys().asSequence().associateWith(categories::getString),
        LocalTime.parse(getString("workStart")), LocalTime.parse(getString("workEnd")),
        LocalTime.parse(getString("wake")), LocalTime.parse(getString("bedtime")),
        getJSONArray("commitments").objects().map {
            Commitment(it.getString("id"), it.getString("title"), LocalTime.parse(it.getString("start")),
                LocalTime.parse(it.getString("end")), BlockKind.valueOf(it.getString("kind")),
                it.stringOrNull("date")?.let(LocalDate::parse))
        },
        getInt("recreation"), getInt("session"), getInt("break"), getInt("buffer"), intOrNull("energy"),
        getBoolean("paused"),
        Weights(weights.getInt(0), weights.getInt(1), weights.getInt(2), weights.getInt(3),
            weights.getInt(4), weights.getInt(5), weights.getInt(6)),
    )
}

private fun encodeMetadata(value: TaskPlanning) = JSONObject()
    .put("remaining", value.remaining).put("consequence", value.consequence)
    .put("progress", value.progress).put("lastProgress", value.lastProgress?.toEpochMilli())
    .put("postponements", value.postponements).put("recurrenceDays", value.recurrenceDays)
    .put("effort", value.effort).put("domain", value.domain)
    .put("prerequisites", JSONArray(value.prerequisites.sorted())).toString()

private fun decodeMetadata(payload: String): TaskPlanning = JSONObject(payload).run {
    TaskPlanning(intOrNull("remaining"), intOrNull("consequence"), intOrNull("progress"),
        if (isNull("lastProgress")) null else Instant.ofEpochMilli(getLong("lastProgress")),
        getInt("postponements"), intOrNull("recurrenceDays"), intOrNull("effort"), stringOrNull("domain"),
        getJSONArray("prerequisites").strings().toSet())
}

internal data class StoredPlan(
    val blocks: List<PlanBlock>, val next: PlanBlock, val issues: List<PlanIssue>, val uncertainty: List<String>,
    val alternatives: List<Pair<String, String>>, val available: Long, val recorded: Long, val unrecorded: Long,
    val recreation: Long, val checkpoint: Instant?, val zone: ZoneId, val categoryMinutes: Map<String, Long>,
    val deadline: Instant?, val observedActivities: List<String>,
)

private fun encodeBlock(block: PlanBlock) = JSONObject()
    .put("title", block.title).put("start", block.window.start.toEpochMilli())
    .put("end", block.window.end.toEpochMilli()).put("kind", block.kind.name)
    .put("task", block.taskId).put("reason", block.reason)

private fun JSONObject.decodeBlock() = PlanBlock(getString("title"),
    Window(Instant.ofEpochMilli(getLong("start")), Instant.ofEpochMilli(getLong("end"))),
    BlockKind.valueOf(getString("kind")), stringOrNull("task"), getString("reason"))

private fun encodePlan(result: PlanResult, fingerprint: String? = null) = JSONObject().apply {
    put("blocks", JSONArray(result.blocks.map(::encodeBlock)))
    put("next", encodeBlock(result.next))
    put("issues", JSONArray(result.issues.map { JSONObject().put("task", it.task).put("reason", it.reason) }))
    put("uncertainty", JSONArray(result.uncertainty))
    put("alternatives", JSONArray(result.alternatives.map {
        JSONObject().put("id", it.task.id).put("title", it.task.details.title)
    }))
    put("available", result.availableMinutes); put("recorded", result.recordedMinutes)
    put("unrecorded", result.unrecordedMinutes); put("recreation", result.recreationUsed)
    put("checkpoint", result.checkpoint?.toEpochMilli())
    put("zone", result.zone.id)
    put("categories", JSONObject(result.categoryMinutes))
    put("observed", JSONArray(result.observedActivities))
    put("fingerprint", fingerprint ?: JSONObject.NULL)
    put("deadline", result.alternatives.find { it.task.id == result.next.taskId }?.task?.details?.deadline?.toEpochMilli())
}.toString()

internal fun PlanRevision.plan(): StoredPlan = JSONObject(payload).run {
    val categories = getJSONObject("categories")
    StoredPlan(getJSONArray("blocks").objects().map { it.decodeBlock() }, getJSONObject("next").decodeBlock(),
        getJSONArray("issues").objects().map { PlanIssue(it.getString("task"), it.getString("reason")) },
        getJSONArray("uncertainty").strings(),
        getJSONArray("alternatives").objects().map { it.getString("id") to it.getString("title") },
        getLong("available"), getLong("recorded"), getLong("unrecorded"), getLong("recreation"),
        if (isNull("checkpoint")) null else Instant.ofEpochMilli(getLong("checkpoint")),
        ZoneId.of(getString("zone")), categories.keys().asSequence().associateWith(categories::getLong),
        if (isNull("deadline")) null else Instant.ofEpochMilli(getLong("deadline")),
        getJSONArray("observed").strings())
}
