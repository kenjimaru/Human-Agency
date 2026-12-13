package app.personalsupervisor.domain

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal const val PLANNER_VERSION = 2

internal data class PriorityDomain(val id: String, val name: String, val importance: Int, val enabled: Boolean = true) {
    init { require(name.isNotBlank() && importance in 0..10) }
}

internal val defaultDomains = listOf(
    PriorityDomain("education", "Education and academic performance", 10),
    PriorityDomain("career", "Career and financial development", 10),
    PriorityDomain("projects", "Intellectual exploration and personal projects", 8),
    PriorityDomain("fitness", "Physical fitness and health", 10),
    PriorityDomain("family", "Relationship and family", 9),
    PriorityDomain("household", "Household organization", 10),
    PriorityDomain("recreation", "Entertainment and recreation", 6),
    PriorityDomain("recovery", "Sleep and mental recovery", 10),
    PriorityDomain("social", "Social life", 5),
    PriorityDomain("development", "Personal development", 10),
)

internal val defaultCategoryDomains = mapOf(
    "Education" to "education", "Career and professional development" to "career",
    "Intellectual exploration and personal projects" to "projects", "Physical fitness" to "fitness",
    "Household responsibilities" to "household", "Relationship and family" to "family",
    "Social activities" to "social", "Entertainment and recreation" to "recreation",
    "Sleep and recovery" to "recovery", "Personal care" to "development",
)

internal data class Weights(
    val importance: Int = 30, val deadline: Int = 35, val consequence: Int = 10,
    val neglect: Int = 5, val progress: Int = 5, val fit: Int = 10, val dependency: Int = 5,
) {
    fun values() = listOf(importance, deadline, consequence, neglect, progress, fit, dependency)
    init { require(values().all { it in 0..100 } && values().any { it > 0 }) }
}

internal enum class BlockKind { Work, Sleep, Commitment, Meal, Recovery, Break, Recreation, Buffer }
internal data class Window(val start: Instant, val end: Instant) {
    val minutes: Long get() = Duration.between(start, end).toMinutes().coerceAtLeast(0)
    fun intersect(other: Window): Window? {
        val from = maxOf(start, other.start)
        val to = minOf(end, other.end)
        return if (to > from) Window(from, to) else null
    }
}
internal data class Commitment(
    val id: String, val title: String, val start: LocalTime, val end: LocalTime, val kind: BlockKind,
    val date: LocalDate? = null,
) {
    init { require(title.isNotBlank() && start != end && kind in listOf(BlockKind.Commitment, BlockKind.Meal, BlockKind.Recovery)) }
}
internal data class PlanningSettings(
    val domains: List<PriorityDomain> = defaultDomains,
    val categoryDomains: Map<String, String> = defaultCategoryDomains,
    val workStart: LocalTime = LocalTime.of(9, 0), val workEnd: LocalTime = LocalTime.of(18, 0),
    val wake: LocalTime = LocalTime.of(7, 0), val bedtime: LocalTime = LocalTime.of(23, 0),
    val commitments: List<Commitment> = emptyList(),
    val recreationMinutes: Int = 45, val maxSession: Int = 50, val breakMinutes: Int = 10,
    val buffer: Int = 10, val energy: Int? = null, val paused: Boolean = false,
    val weights: Weights = Weights(),
) {
    init {
        require(workStart < workEnd && wake < bedtime) { "Work and awake windows must end after they start." }
        require(recreationMinutes in 0..1440 && maxSession in 1..720 && breakMinutes in 1..180 && buffer in 0..360)
        require(energy == null || energy in 0..10)
    }
}
internal data class TaskPlanning(
    val remaining: Int? = null, val consequence: Int? = null, val progress: Int? = null,
    val lastProgress: Instant? = null, val postponements: Int = 0, val recurrenceDays: Int? = null,
    val effort: Int? = null, val domain: String? = null, val prerequisites: Set<String> = emptySet(),
) {
    init {
        require(remaining == null || remaining in 0..525600)
        require(consequence == null || consequence in 0..10)
        require(progress == null || progress in 0..100)
        require(postponements in 0..10000 && (recurrenceDays == null || recurrenceDays in 1..3650))
        require(effort == null || effort in 0..10)
    }
}
internal data class PlanBlock(val title: String, val window: Window, val kind: BlockKind, val taskId: String? = null,
    val reason: String = "")
internal data class PlanIssue(val task: String, val reason: String)
internal data class Candidate(val task: Task, val minutes: Int, val score: Double, val reason: String)
internal data class PlanResult(
    val date: LocalDate, val evaluated: Instant, val zone: ZoneId, val blocks: List<PlanBlock>,
    val issues: List<PlanIssue>, val alternatives: List<Candidate>, val next: PlanBlock,
    val checkpoint: Instant?, val uncertainty: List<String>, val availableMinutes: Long,
    val recordedMinutes: Long, val unrecordedMinutes: Long, val recreationUsed: Long,
    val categoryMinutes: Map<String, Long> = emptyMap(),
    val observedActivities: List<String> = emptyList(),
)
internal fun validatePrerequisites(graph: Map<String, TaskPlanning>) {
    val visiting = mutableSetOf<String>()
    val visited = mutableSetOf<String>()
    fun visit(id: String) {
        if (id in visited) return
        require(visiting.add(id)) { "This prerequisite creates a dependency cycle." }
        graph[id]?.prerequisites?.forEach(::visit)
        visiting.remove(id)
        visited.add(id)
    }
    graph.keys.forEach(::visit)
}

/** Generates a proposal from an immutable input snapshot. Commitments and sleep are hard boundaries. */
internal class DailyPlanner(private val clock: Clock) {
    fun generate(zone: ZoneId, settings: PlanningSettings, tasks: List<Task>, metadata: Map<String, TaskPlanning>,
        records: List<ActivityRecord>, active: ActivityRecord?, preferredTask: String? = null,
        earliest: Instant? = null, day: LocalDate? = null, recent: List<ActivityRecord> = emptyList()): PlanResult {
        val now = clock.instant()
        val date = day ?: now.atZone(zone).toLocalDate()
        val dayStart = date.atStartOfDay(zone).toInstant()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
        val cutoff = maxOf(now, dayStart, earliest ?: now)
        val protected = protected(date, zone, settings).toMutableList()
        requiredBreak(date, zone, settings, recent)?.let(protected::add)
        val free = opportunities(date, zone, settings, cutoff, protected)
        val available = free.sumOf { it.minutes }
        val issues = mutableListOf<PlanIssue>()
        val ranked = rank(tasks, metadata, settings, date, zone, now, free, issues, records)
        val total = records.allocation(date, zone, now.toEpochMilli())
        val recorded = total.values.sum() / 60_000
        val recreationCategories = settings.categoryDomains.filterValues { it == "recreation" }.keys
        // Allocation already removes overlap across all categories, including work and recreation.
        val recreationUsed = total.entries.filter { it.key in recreationCategories }.sumOf { it.value } / 60_000
        val uncertainty = buildList {
            if (settings.energy == null) add("Energy is unknown. No energy level was inferred.")
            if (records.any { it.confidence != Confidence.Measured }) {
                add("Today's totals include estimated or uncertain intervals. Estimated placement follows activity accounting.")
            }
            if (active != null) add("The active timer is excluded from saved time totals. Recalculate after it stops.")
            if (recent.any { it.details.plannedMinutes != null && it.confidence != Confidence.Measured })
                add("Recent planned versus actual comparisons include estimates.")
        }
        val blocks = protected.toMutableList()
        val remaining = free.toMutableList()
        val restBudget = (settings.recreationMinutes - recreationUsed).coerceAtLeast(0)
        if (!settings.paused && active == null) {
            // Reserve intentional recreation at the end of the available day before allocating work.
            var recreation = restBudget
            for (index in remaining.indices.reversed()) {
                if (recreation == 0L) break
                val slot = remaining[index]
                val minutes = minOf(recreation, slot.minutes)
                if (minutes == 0L) continue
                val from = slot.end.minusSeconds(minutes * 60)
                blocks += PlanBlock("Intentional recreation", Window(from, slot.end), BlockKind.Recreation,
                    reason = "Remaining recreation budget")
                remaining[index] = Window(slot.start, from)
                recreation -= minutes
            }
            if (recreation > 0) issues += PlanIssue("Recreation", "$recreation min of the budget has no available slot.")
            if (settings.buffer > 0) {
                val last = remaining.indexOfLast { it.minutes > 0 }
                if (last >= 0) {
                    val slot = remaining[last]
                    val from = slot.end.minusSeconds(min(settings.buffer.toLong(), slot.minutes) * 60)
                    blocks += PlanBlock("Scheduling buffer", Window(from, slot.end), BlockKind.Buffer)
                    remaining[last] = Window(slot.start, from)
                }
            }
            val ordered = ranked.sortedByDescending { it.task.id == preferredTask }.map { candidate ->
                if (candidate.task.id == preferredTask) candidate.copy(reason = "Your selected alternative · ${candidate.reason}")
                else candidate
            }
            schedule(ordered, settings, now, remaining, blocks, issues)
        }
        val orderedBlocks = blocks.sortedWith(compareBy<PlanBlock> { it.window.start }.thenBy { it.kind.name })
        val currentProtected = protected.firstOrNull { now >= it.window.start && now < it.window.end }
        val recommendationHorizon = if (date > now.atZone(zone).toLocalDate())
            date.atTime(settings.wake).atZone(zone).toInstant() else now
        val next = when {
            settings.paused -> message("Planning paused", now, "Resume planning when you want suggestions.")
            currentProtected != null -> currentProtected.copy(reason = "This period is protected.")
            active != null -> message("Continue or stop ${active.details.title}", now,
                "An activity is already running. Review its duration and stop before starting another.", active.details.taskId)
            else -> orderedBlocks.firstOrNull { it.window.end > recommendationHorizon && it.kind != BlockKind.Buffer }
                ?: message(if (issues.isEmpty()) "Keep time open" else "Review planning conflicts", now,
                    if (issues.isEmpty()) "There is no scheduled work in the remaining time."
                    else issues.first().reason)
        }
        val elapsed = Duration.between(dayStart, now.coerceIn(dayStart, dayEnd)).toMinutes()
        return PlanResult(date, now, zone, orderedBlocks, issues, ranked, next,
            next.window.end.takeIf { next.kind == BlockKind.Work && it > next.window.start },
            uncertainty, available, recorded, (elapsed - recorded).coerceAtLeast(0), recreationUsed,
            total.mapValues { it.value / 60_000 }, recent.map {
                val planned = it.details.plannedMinutes?.let { amount -> "$amount min planned" } ?: "No plan"
                "${it.details.title} · $planned · ${(it.actual ?: 0) / 60_000} min recorded (${it.confidence.name.lowercase()})"
            })
    }

    private fun message(title: String, now: Instant, reason: String, taskId: String? = null) =
        PlanBlock(title, Window(now, now), BlockKind.Recovery, taskId, reason)

    internal fun requiredBreak(date: LocalDate, zone: ZoneId, settings: PlanningSettings,
        recent: List<ActivityRecord>): PlanBlock? {
        val now = clock.instant()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
        val latestWork = recent.filter {
            it.details.taskId != null && it.confidence == Confidence.Measured && it.end != null &&
                it.end <= now.toEpochMilli() && (it.actual ?: 0) >= settings.maxSession * 60_000L
        }.maxByOrNull { it.end ?: Long.MIN_VALUE }
        latestWork?.end?.let { lastEnd ->
            val rest = Instant.ofEpochMilli(lastEnd).plusSeconds(settings.breakMinutes * 60L)
            if (rest > now && date == now.atZone(zone).toLocalDate()) {
                return PlanBlock("Take a break", Window(now, minOf(rest, dayEnd)), BlockKind.Break)
            }
        }
        return null
    }

    internal fun protected(date: LocalDate, zone: ZoneId, options: PlanningSettings): List<PlanBlock> {
        fun time(day: LocalDate, local: LocalTime) = day.atTime(local).atZone(zone).toInstant()
        val midnight = date.atStartOfDay(zone).toInstant()
        val tomorrow = date.plusDays(1).atStartOfDay(zone).toInstant()
        val day = Window(midnight, tomorrow)
        val sleep = listOf(
            PlanBlock("Protected sleep", Window(midnight, time(date, options.wake)), BlockKind.Sleep),
            PlanBlock("Prepare for sleep", Window(time(date, options.bedtime), tomorrow), BlockKind.Sleep),
        ).filter { it.window.minutes > 0 }
        return sleep + options.commitments.flatMap { commitment ->
            listOf(date.minusDays(1), date).filter { commitment.date == null || commitment.date == it }.mapNotNull { startDay ->
                val endDay = if (commitment.end <= commitment.start) startDay.plusDays(1) else startDay
                Window(time(startDay, commitment.start), time(endDay, commitment.end)).intersect(day)?.let {
                    PlanBlock(commitment.title, it, commitment.kind)
                }
            }
        }
    }

    internal fun opportunities(date: LocalDate, zone: ZoneId, options: PlanningSettings,
        cutoff: Instant, blocks: List<PlanBlock>): List<Window> {
        val end = date.atTime(options.workEnd).atZone(zone).toInstant()
        val start = maxOf(cutoff, date.atTime(options.workStart).atZone(zone).toInstant())
        if (start >= end) return emptyList()
        val work = Window(start, end)
        var cursor = start
        return buildList {
            for (block in blocks.mapNotNull { it.window.intersect(work) }.sortedBy { it.start }) {
                if (block.start > cursor) add(Window(cursor, block.start))
                cursor = maxOf(cursor, block.end)
            }
            if (cursor < end) add(Window(cursor, end))
        }
    }

    private fun rank(tasks: List<Task>, metadata: Map<String, TaskPlanning>, settings: PlanningSettings,
        date: LocalDate, zone: ZoneId, now: Instant, free: List<Window>,
        issues: MutableList<PlanIssue>, records: List<ActivityRecord>): List<Candidate> {
        val byId = tasks.associateBy { it.id }
        val activityByTask = records.filter { it.details.taskId != null }.groupBy { it.details.taskId }
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val recordedUntil = minOf(now.toEpochMilli(), date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        return tasks.filter { it.isActive }.mapNotNull { task ->
            val info = metadata[task.id] ?: TaskPlanning()
            val title = task.details.title
            val blocked = unresolvedPrerequisites(info, byId)
            val minutes = info.remaining ?: task.details.estimatedMinutes
            val deadline = task.details.deadline
            if (deadline != null && deadline < now) issues += PlanIssue(title, "Overdue")
            val problem = when {
                task.status == TaskStatus.Deferred -> "Deferred by you"
                blocked.isNotEmpty() -> "Unresolved prerequisites: " +
                    blocked.joinToString { byId[it]?.details?.title ?: "Deleted task" }
                minutes == null -> "Add a remaining duration estimate"
                minutes == 0 -> "Zero remaining minutes. Review the task status."
                settings.energy != null && info.effort != null && info.effort > settings.energy ->
                    "Effort exceeds your reported energy"
                else -> null
            }
            if (problem != null || minutes == null) {
                issues += PlanIssue(title, problem ?: "Add a remaining duration estimate")
                return@mapNotNull null
            }
            val capacity = free.sumOf { it.minutes }
            val opportunities = deadline?.let { due ->
                var cursor = date
                val last = minOf(due.atZone(zone).toLocalDate(), date.plusDays(366))
                var beforeDue = 0L
                while (cursor <= last && beforeDue <= minutes * 4L) {
                    val slots = if (cursor == date) free else opportunities(cursor, zone, settings,
                        cursor.atStartOfDay(zone).toInstant(), protected(cursor, zone, settings))
                    beforeDue += slots.sumOf { slot ->
                        Window(slot.start, minOf(slot.end, due)).minutes
                    }
                    cursor = cursor.plusDays(1)
                }
                beforeDue
            }
            val slack = opportunities?.minus(minutes)
            if (slack != null && slack < 0 && deadline >= now)
                issues += PlanIssue(title, "Insufficient working time before deadline (${-slack} min short).")
            val domainId = info.domain ?: settings.categoryDomains[task.details.category]
            val domain = settings.domains.find { it.id == domainId && it.enabled }
            val importance = (0.7 * task.details.importance + 0.3 * (domain?.importance ?: 5)) / 10
            val urgency = when {
                deadline == null -> 0.0
                deadline <= now -> 1.0
                else -> (1.0 - (slack ?: 0).coerceAtLeast(0).toDouble() / (minutes * 3.0)).coerceIn(0.0, 1.0)
            }
            val age = Duration.between(info.lastProgress ?: task.createdAt, now).toDays().coerceAtLeast(0)
            val neglect = (age.toDouble() / (info.recurrenceDays ?: 30) * 0.7 +
                info.postponements / 10.0 * 0.3).coerceIn(0.0, 1.0)
            val unlocking = metadata.count { (id, value) ->
                byId[id]?.isActive == true && task.id in value.prerequisites &&
                    value.prerequisites.all { it == task.id || byId[it]?.status == TaskStatus.Completed }
            }.coerceAtMost(3) / 3.0
            val factors = listOf(importance, urgency, (info.consequence ?: 0) / 10.0,
                neglect, (info.progress ?: 0) / 100.0,
                (capacity.toDouble() / minutes).coerceIn(0.0, 1.0), unlocking)
            val weights = settings.weights.values()
            val score = factors.zip(weights).sumOf { (factor, weight) -> factor * weight } / weights.sum()
            val reason = buildList {
                add("Task importance ${task.details.importance}/10")
                domain?.let { add("${it.name} priority ${it.importance}/10") }
                if (slack != null) add("$slack min deadline slack in working windows")
                info.consequence?.let { add("owner-set consequence $it/10") }
                info.progress?.let { add("reported progress $it%") }
                if (info.postponements > 0) add("${info.postponements} reported postponements")
                if (unlocking > 0) add("unblocks dependent work")
                val effortRecords = activityByTask[task.id].orEmpty()
                if (effortRecords.isNotEmpty()) {
                    val time = effortRecords.allocationBetween(dayStart, recordedUntil).values.sum() / 60_000
                    val approximate = effortRecords.any { it.confidence != Confidence.Measured }
                    add("$time min recorded for this task today" + if (approximate) " including estimates" else "")
                }
                add("$capacity min available today")
                add("rank ${(score * 100).roundToInt()}/100")
            }.joinToString(" · ")
            Candidate(task, minutes, score, reason)
        }.sortedWith(compareByDescending<Candidate> { it.score }
            .thenBy(nullsLast(naturalOrder<Instant>())) { it.task.details.deadline }
            .thenBy { it.task.createdAt }.thenBy { it.task.id })
    }

    private fun schedule(ranked: List<Candidate>, settings: PlanningSettings, now: Instant,
        slots: List<Window>, blocks: MutableList<PlanBlock>, issues: MutableList<PlanIssue>) {
        val remaining = ranked.associate { it.task.id to it.minutes.toLong() }.toMutableMap()
        var breakDueUntil = Instant.MIN
        for (slot in slots) {
            var cursor = slot.start
            if (cursor < breakDueUntil) {
                val end = minOf(breakDueUntil, slot.end)
                if (end > cursor) blocks += PlanBlock("Break", Window(cursor, end), BlockKind.Break)
                cursor = end
            }
            while (cursor < slot.end) {
                val candidate = ranked.firstOrNull {
                    val due = it.task.details.deadline
                    val limit = minOf(slot.end, due?.takeIf { it > now } ?: slot.end)
                    remaining.getValue(it.task.id) > 0 && Window(cursor, limit).minutes > 0
                } ?: break
                val id = candidate.task.id
                val due = candidate.task.details.deadline?.takeIf { it > now }
                val limit = minOf(slot.end, due ?: slot.end)
                val minutes = minOf(settings.maxSession.toLong(), remaining.getValue(id), Window(cursor, limit).minutes)
                val end = cursor.plusSeconds(minutes * 60)
                blocks += PlanBlock(candidate.task.details.title, Window(cursor, end), BlockKind.Work, id, candidate.reason)
                remaining[id] = remaining.getValue(id) - minutes
                breakDueUntil = end.plusSeconds(settings.breakMinutes * 60L)
                val restEnd = minOf(slot.end, breakDueUntil)
                if (restEnd > end) blocks += PlanBlock("Break", Window(end, restEnd), BlockKind.Break)
                cursor = restEnd
            }
        }
        ranked.forEach {
            val left = remaining.getValue(it.task.id)
            if (left > 0) issues += PlanIssue(it.task.details.title, "$left min unscheduled within today's constraints.")
        }
    }
}

internal fun unresolvedPrerequisites(info: TaskPlanning, tasks: Map<String, Task>): List<String> =
    info.prerequisites.filter { tasks[it]?.status != TaskStatus.Completed }.sorted()
