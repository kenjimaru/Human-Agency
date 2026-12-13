package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class Confidence { Measured, Estimated, Uncertain }
internal enum class Intention { Planned, Unplanned, Unspecified }
internal enum class Recording { Timer, Manual }

internal data class Reading(val wall: Long, val elapsed: Long, val boot: Int?)
internal fun interface ActivityClock { fun read(): Reading }

internal data class ActivityDetails(
    val title: String,
    val category: String,
    val taskId: String?,
    val plannedMinutes: Int?,
    val description: String?,
    val intention: Intention,
    val evaluation: Int?,
    val notes: String?,
) {
    init {
        require(title.isNotBlank()) { "Enter an activity title." }
        require(category.isNotBlank()) { "Choose or enter a category." }
        require(plannedMinutes == null || plannedMinutes >= 0) { "Planned minutes must be nonnegative." }
        require(evaluation == null || evaluation in -2..2) { "Choose a rating from −2 to +2." }
    }
}

internal data class ActivityRecord(
    val id: String,
    val details: ActivityDetails,
    val start: Long,
    val end: Long?,
    val actual: Long?,
    val method: Recording,
    val confidence: Confidence,
    val active: Boolean,
    val deviceId: String,
    val created: Long,
    val updated: Long,
    val elapsedAtStart: Long? = null,
    val boot: Int? = null,
) {
    fun timing(now: Reading): Pair<Long, Confidence> {
        val anchor = elapsedAtStart
        if (boot != null && boot == now.boot && anchor != null && now.elapsed >= anchor) {
            return (now.elapsed - anchor) to Confidence.Measured
        }
        return (now.wall - start).coerceAtLeast(0) to Confidence.Uncertain
    }
}

internal val defaultCategories = listOf(
    "Education", "Career and professional development", "Intellectual exploration and personal projects",
    "Physical fitness", "Household responsibilities", "Relationship and family", "Social activities",
    "Entertainment and recreation", "Sleep and recovery", "Personal care", "Transportation", "Unclassified",
)

internal fun ActivityRecord.accountedEnd(): Long? = actual?.let { start + it }

internal fun List<ActivityRecord>.allocation(
    date: LocalDate,
    zone: ZoneId,
    until: Long = Long.MAX_VALUE,
): Map<String, Long> {
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = minOf(until, date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    return allocationBetween(start, end)
}

internal fun List<ActivityRecord>.allocationBetween(start: Long, end: Long): Map<String, Long> {
    val totals = linkedMapOf<String, Long>()
    var usedUntil = start
    for (record in sortedWith(compareBy<ActivityRecord> { it.start }.thenBy { it.id })) {
        val from = maxOf(record.start, usedUntil)
        val to = minOf(record.accountedEnd() ?: continue, end)
        if (to > from) {
            val category = record.details.category
            totals[category] = totals.getOrDefault(category, 0) + to - from
            usedUntil = to
        }
    }
    return totals
}

internal interface ActivityRepository {
    fun observe(): kotlinx.coroutines.flow.Flow<List<ActivityRecord>>
    fun observeRange(from: Long, to: Long): kotlinx.coroutines.flow.Flow<List<ActivityRecord>>
    suspend fun start(details: ActivityDetails, requestedId: String)
    suspend fun stop(id: String, acceptOverlap: Boolean)
    suspend fun cancel(id: String)
    suspend fun save(record: ActivityRecord?, details: ActivityDetails, start: Long, end: Long,
        duration: Long, acceptOverlap: Boolean, requestedId: String)
    suspend fun delete(id: String)
    suspend fun renameCategory(from: String, to: String)
    fun categories(): kotlinx.coroutines.flow.Flow<List<ActivityCategory>>
}

internal data class ActivityCategory(val original: String, val label: String)
internal class ActivityOverlap : IllegalStateException("This activity overlaps an existing record.")
