package app.personalsupervisor.ai

import app.personalsupervisor.data.HabitRepository
import app.personalsupervisor.data.OperationalRepository
import app.personalsupervisor.data.RoomActivityRepository
import app.personalsupervisor.data.RoomTaskRepository
import app.personalsupervisor.data.SleepRepository
import app.personalsupervisor.data.StrategicMissionRepository
import app.personalsupervisor.domain.ActivityDetails
import app.personalsupervisor.domain.HabitCadenceType
import app.personalsupervisor.domain.Intention
import app.personalsupervisor.domain.OccurrenceStatus
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.TaskStatus
import app.personalsupervisor.domain.computeHabitProgress
import app.personalsupervisor.domain.computeSleepAnalysis
import app.personalsupervisor.domain.formatSleepDuration
import app.personalsupervisor.domain.resolveOvernightSleepWindow
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first

internal data class AiActionRecord(
    val label: String,
    val succeeded: Boolean = true,
)

internal data class AiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val actions: List<AiActionRecord> = emptyList(),
)

internal class AiAssistantRepository(
    private val configStore: AiConfigStore,
    private val tasks: RoomTaskRepository,
    private val activities: RoomActivityRepository,
    private val habits: HabitRepository,
    private val sleep: SleepRepository,
    private val strategic: StrategicMissionRepository,
    private val operational: OperationalRepository,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun readBudget(): AiBudgetSnapshot = configStore.readBudget(YearMonth.now())
    fun getApiKey(): String = configStore.getApiKey()
    fun setApiKey(key: String) = configStore.setApiKey(key)
    fun getModel(): String = configStore.getModel()
    fun setModel(model: String) = configStore.setModel(model)
    fun resetBudget(): AiBudgetSnapshot = configStore.resetBudget(YearMonth.now())

    suspend fun sendMessage(
        history: List<AiChatMessage>,
        userText: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AiChatMessage {
        val budget = configStore.readBudget(YearMonth.now())
        if (budget.isHardCapReached) {
            return AiChatMessage(
                isUser = false,
                text = "Monthly AI budget cap ($${String.format("%.2f", budget.hardCapUsd)}) reached for ${budget.monthKey}. " +
                    "You can still use 1-tap timers, habits, sleep, and maintenance offline, or reset the counter in Settings.",
            )
        }
        val apiKey = configStore.getApiKey()
        if (apiKey.isBlank()) {
            return AiChatMessage(
                isUser = false,
                text = "Add your Google AI Studio Gemini API key in Settings to start chatting.",
            )
        }

        val today = clock.instant().atZone(zone).toLocalDate()
        val systemPrompt = buildSystemPrompt(today, zone)
        val contents = mutableListOf<Map<String, Any?>>()
        history.takeLast(8).forEach { msg ->
            contents.add(
                mapOf(
                    "role" to if (msg.isUser) "user" else "model",
                    "parts" to listOf(mapOf("text" to msg.text)),
                ),
            )
        }
        contents.add(
            mapOf(
                "role" to "user",
                "parts" to listOf(mapOf("text" to userText)),
            ),
        )

        val executedActions = mutableListOf<AiActionRecord>()
        val model = configStore.getModel()

        // Allow up to 2 tool-call rounds so the model can execute tools and give a concise final reply.
        for (round in 0 until 3) {
            val reqJson = GeminiClient.buildRequestJson(systemPrompt, contents, toolDeclarations())
            when (val res = GeminiClient.generateContent(apiKey, model, reqJson)) {
                is GeminiCallResult.Error -> {
                    return AiChatMessage(
                        isUser = false,
                        text = res.message,
                        actions = executedActions,
                    )
                }
                is GeminiCallResult.Success -> {
                    val r = res.response
                    configStore.recordUsage(r.promptTokens, r.candidateTokens, YearMonth.now())
                    if (r.toolCalls.isEmpty()) {
                        val reply = r.text ?: if (executedActions.isNotEmpty()) "Done." else "I didn't get a response."
                        return AiChatMessage(isUser = false, text = reply, actions = executedActions)
                    }
                    // Record model's tool call turn
                    val modelParts = mutableListOf<Map<String, Any?>>()
                    r.text?.let { modelParts.add(mapOf("text" to it)) }
                    r.toolCalls.forEach { call ->
                        modelParts.add(mapOf("functionCall" to mapOf("name" to call.name, "args" to call.args)))
                    }
                    contents.add(mapOf("role" to "model", "parts" to modelParts))

                    // Execute each tool call and append functionResponse turn
                    val responseParts = mutableListOf<Map<String, Any?>>()
                    for (call in r.toolCalls) {
                        val (ok, summary) = executeTool(call, today, zone)
                        executedActions.add(AiActionRecord(label = summary, succeeded = ok))
                        responseParts.add(
                            mapOf(
                                "functionResponse" to mapOf(
                                    "name" to call.name,
                                    "response" to mapOf("ok" to ok, "summary" to summary),
                                ),
                            ),
                        )
                    }
                    contents.add(mapOf("role" to "user", "parts" to responseParts))
                }
            }
        }
        return AiChatMessage(
            isUser = false,
            text = if (executedActions.isNotEmpty()) "Updated." else "Done.",
            actions = executedActions,
        )
    }

    private suspend fun buildSystemPrompt(today: LocalDate, zone: ZoneId): String {
        val activeTasks = tasks.observeTasks().first().filter { it.isActive }.take(8)
        val allActivities = activities.observe().first()
        val activeTimer = allActivities.firstOrNull { it.active }
        val activeHabits = habits.habits.first().filter { !it.archived }
        val checkIns = habits.checkIns.first()
        val todayMission = strategic.missions.first().firstOrNull { it.localDate == today }
        val sleepLogs = sleep.logs.first()
        val sleep7d = computeSleepAnalysis(sleepLogs, today, zone, 7)
        val dueMaintenance = operational.occurrences.first()
            .filter { it.status == OccurrenceStatus.Open && !it.scheduledLocalDate.isAfter(today) }
        val rulesById = operational.rules.first().associateBy { it.id }

        val sb = StringBuilder()
        sb.appendLine("You are Human Agency, a calm, concise personal AI assistant.")
        sb.appendLine("Today is $today (${zone.id}). Keep replies short, natural, and practical.")
        sb.appendLine("Use the provided tools whenever the user asks to start/stop a timer, toggle/add a habit, log sleep, set today's focus, or manage tasks/maintenance.")
        sb.appendLine()
        sb.appendLine("CURRENT STATE:")
        sb.appendLine("- Focus: ${todayMission?.intention ?: "None set"}")
        sb.appendLine("- Active timer: ${activeTimer?.details?.title ?: "None"}")
        sb.appendLine(
            "- Habits today: " + if (activeHabits.isEmpty()) "None" else activeHabits.joinToString("; ") { h ->
                val p = computeHabitProgress(h, checkIns, today)
                "${h.title} [${if (p.completedToday) "DONE" else "todo"}, ${p.completedThisWeek}/${h.targetPerWeek} wk]"
            },
        )
        sb.appendLine(
            "- Open tasks: " + if (activeTasks.isEmpty()) "None" else activeTasks.joinToString("; ") { it.details.title },
        )
        sb.appendLine(
            "- Due maintenance: " + if (dueMaintenance.isEmpty()) "None" else dueMaintenance.joinToString("; ") { occ ->
                rulesById[occ.ruleId]?.label ?: "Chore"
            },
        )
        sb.appendLine(
            "- Sleep (7d): ${sleep7d.loggedNights}/7 nights, avg ${sleep7d.averageDurationMinutes?.let(::formatSleepDuration) ?: "n/a"}",
        )
        return sb.toString()
    }

    private suspend fun executeTool(
        call: GeminiToolCall,
        today: LocalDate,
        zone: ZoneId,
    ): Pair<Boolean, String> {
        return try {
            when (call.name) {
                "start_timer" -> {
                    val title = (call.args["title"] as? String)?.trim().orEmpty().ifBlank { "Focus session" }
                    val category = (call.args["category"] as? String)?.trim().orEmpty().ifBlank { "Work" }
                    val current = activities.observe().first().firstOrNull { it.active }
                    if (current != null) {
                        activities.stop(current.id, acceptOverlap = true)
                    }
                    activities.start(
                        ActivityDetails(
                            title = title,
                            category = category,
                            taskId = null,
                            plannedMinutes = null,
                            description = null,
                            intention = Intention.Planned,
                            evaluation = null,
                            notes = null,
                        ),
                        requestedId = UUID.randomUUID().toString(),
                    )
                    true to "Started timer: $title"
                }
                "stop_timer" -> {
                    val current = activities.observe().first().firstOrNull { it.active }
                        ?: return false to "No active timer to stop"
                    activities.stop(current.id, acceptOverlap = true)
                    true to "Stopped timer: ${current.details.title}"
                }
                "set_focus" -> {
                    val intention = (call.args["intention"] as? String)?.trim().orEmpty()
                    if (intention.isBlank()) return false to "Focus text was empty"
                    strategic.saveDailyMission(
                        localDate = today,
                        zone = zone,
                        intention = intention,
                        completionCriterion = null,
                        objectiveId = null,
                        taskId = null,
                    )
                    true to "Set focus: $intention"
                }
                "toggle_habit" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    val all = habits.habits.first().filter { !it.archived }
                    val match = all.firstOrNull { it.title.equals(query, ignoreCase = true) }
                        ?: all.firstOrNull { it.title.contains(query, ignoreCase = true) }
                        ?: return false to "Habit not found: $query"
                    val done = habits.toggleCheckIn(match.id, today)
                    true to (if (done) "Checked off habit: ${match.title}" else "Unchecked habit: ${match.title}")
                }
                "add_habit" -> {
                    val title = (call.args["title"] as? String)?.trim().orEmpty()
                    val target = ((call.args["target_per_week"] as? Number)?.toInt() ?: 7).coerceIn(1, 7)
                    val cadence = if (target == 7) HabitCadenceType.DAILY else HabitCadenceType.WEEKLY_TARGET
                    habits.saveHabit(title = title, cadenceType = cadence, targetPerWeek = target)
                    true to "Added habit: $title"
                }
                "log_sleep" -> {
                    val dateStr = (call.args["wake_date"] as? String)?.trim()
                    val wakeDate = dateStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
                    val bed = LocalTime.parse((call.args["bedtime_hhmm"] as? String)?.trim().orEmpty())
                    val fellAsleep = LocalTime.parse((call.args["sleep_hhmm"] as? String)?.trim().orEmpty())
                    val wake = LocalTime.parse((call.args["wake_hhmm"] as? String)?.trim().orEmpty())
                    val note = (call.args["note"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    val (bMs, sMs, wMs) = resolveOvernightSleepWindow(wakeDate, bed, fellAsleep, wake, zone)
                    sleep.saveLog(
                        localDate = wakeDate,
                        bedtimeEpochMillis = bMs,
                        sleepEpochMillis = sMs,
                        wakeEpochMillis = wMs,
                        note = note,
                    )
                    val durMin = (wMs - sMs) / 60_000L
                    true to "Logged sleep ($wakeDate): ${formatSleepDuration(durMin)}"
                }
                "add_task" -> {
                    val title = (call.args["title"] as? String)?.trim().orEmpty()
                    val importance = ((call.args["importance"] as? Number)?.toInt() ?: 5).coerceIn(1, 10)
                    tasks.create(TaskDetails(title = title, importance = importance))
                    true to "Added task: $title"
                }
                "complete_task" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    val active = tasks.observeTasks().first().filter { it.isActive }
                    val match = active.firstOrNull { it.details.title.equals(query, ignoreCase = true) }
                        ?: active.firstOrNull { it.details.title.contains(query, ignoreCase = true) }
                        ?: return false to "Task not found: $query"
                    tasks.setStatus(match.id, TaskStatus.Completed)
                    true to "Completed task: ${match.details.title}"
                }
                "add_maintenance" -> {
                    val title = (call.args["title"] as? String)?.trim().orEmpty()
                    val cadenceDays = ((call.args["cadence_days"] as? Number)?.toInt() ?: 7).coerceAtLeast(1)
                    operational.createRecurrenceRule(title, cadenceDays, today, zone, null)
                    operational.ensureCurrentOccurrences(zone)
                    true to "Added maintenance: $title (every ${cadenceDays}d)"
                }
                "complete_maintenance" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    val rulesById = operational.rules.first().associateBy { it.id }
                    val open = operational.occurrences.first().filter { it.status == OccurrenceStatus.Open }
                    val match = open.firstOrNull { occ ->
                        val label = rulesById[occ.ruleId]?.label.orEmpty()
                        label.equals(query, ignoreCase = true) || label.contains(query, ignoreCase = true)
                    } ?: return false to "Due maintenance item not found: $query"
                    operational.setOccurrenceStatus(match.id, match.revision, OccurrenceStatus.Completed, null)
                    val label = rulesById[match.ruleId]?.label ?: "Maintenance item"
                    true to "Marked done: $label"
                }
                else -> false to "Unknown tool: ${call.name}"
            }
        } catch (failure: Exception) {
            false to "Action failed (${call.name}): ${failure.message ?: "error"}"
        }
    }

    private fun toolDeclarations(): List<Map<String, Any?>> = listOf(
        fnDecl(
            "start_timer",
            "Start a live activity timer (stops any currently running timer first).",
            mapOf("title" to strProp("Activity title"), "category" to strProp("Optional category")),
            listOf("title"),
        ),
        fnDecl("stop_timer", "Stop and save the currently running activity timer.", emptyMap(), emptyList()),
        fnDecl(
            "set_focus",
            "Set today's single main focus/mission.",
            mapOf("intention" to strProp("Short focus intention for today")),
            listOf("intention"),
        ),
        fnDecl(
            "toggle_habit",
            "Toggle today's completion for an existing habit by title.",
            mapOf("title" to strProp("Habit title")),
            listOf("title"),
        ),
        fnDecl(
            "add_habit",
            "Create a new daily (7) or weekly (1..6) habit.",
            mapOf(
                "title" to strProp("Habit title"),
                "target_per_week" to intProp("Target days per week (1-7, default 7 for daily)"),
            ),
            listOf("title"),
        ),
        fnDecl(
            "log_sleep",
            "Log a night of sleep with 24h HH:mm times.",
            mapOf(
                "wake_date" to strProp("Wake date YYYY-MM-DD (defaults to today)"),
                "bedtime_hhmm" to strProp("Got into bed time HH:mm, e.g. 23:30"),
                "sleep_hhmm" to strProp("Fell asleep time HH:mm, e.g. 00:05"),
                "wake_hhmm" to strProp("Woke up time HH:mm, e.g. 07:15"),
                "note" to strProp("Optional short note"),
            ),
            listOf("bedtime_hhmm", "sleep_hhmm", "wake_hhmm"),
        ),
        fnDecl(
            "add_task",
            "Add a new task.",
            mapOf(
                "title" to strProp("Task title"),
                "importance" to intProp("Importance 1-10, default 5"),
            ),
            listOf("title"),
        ),
        fnDecl(
            "complete_task",
            "Mark an active task as completed by title.",
            mapOf("title" to strProp("Task title")),
            listOf("title"),
        ),
        fnDecl(
            "add_maintenance",
            "Add a recurring chore/maintenance item.",
            mapOf(
                "title" to strProp("Chore title"),
                "cadence_days" to intProp("Repeat interval in days (1=daily, 7=weekly, 14=biweekly, 30=monthly)"),
            ),
            listOf("title"),
        ),
        fnDecl(
            "complete_maintenance",
            "Mark a due recurring maintenance item done by title.",
            mapOf("title" to strProp("Maintenance item title")),
            listOf("title"),
        ),
    )

    private fun fnDecl(
        name: String,
        description: String,
        properties: Map<String, Any?>,
        required: List<String>,
    ): Map<String, Any?> = linkedMapOf(
        "name" to name,
        "description" to description,
        "parameters" to linkedMapOf(
            "type" to "OBJECT",
            "properties" to properties,
            "required" to required,
        ),
    )

    private fun strProp(desc: String) = mapOf("type" to "STRING", "description" to desc)
    private fun intProp(desc: String) = mapOf("type" to "INTEGER", "description" to desc)
}
