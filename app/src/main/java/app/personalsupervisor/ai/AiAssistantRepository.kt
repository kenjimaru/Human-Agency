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
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.first

internal data class AiActionRecord(
    val label: String,
    val succeeded: Boolean = true,
)

internal enum class AiProviderRoute {
    AI_STUDIO_FREE,
    VERTEX_PAID,
}

internal fun resolveProviderRoute(
    model: String,
    hasApiKey: Boolean,
    hasVertex: Boolean,
): AiProviderRoute? {
    val preferVertex = model == "gemini-4-hydrogen"
    return when {
        preferVertex && hasVertex -> AiProviderRoute.VERTEX_PAID
        !preferVertex && hasApiKey -> AiProviderRoute.AI_STUDIO_FREE
        hasVertex -> AiProviderRoute.VERTEX_PAID
        hasApiKey -> AiProviderRoute.AI_STUDIO_FREE
        else -> null
    }
}

internal data class AiPendingAction(
    val id: String = UUID.randomUUID().toString(),
    val call: GeminiToolCall,
    val label: String,
    val isDestructive: Boolean = false,
)

internal data class AiPendingConfirmation(
    val id: String = UUID.randomUUID().toString(),
    val actions: List<AiPendingAction>,
    val contentsSoFar: List<Map<String, Any?>>,
    val systemPrompt: String,
    val today: LocalDate,
    val zone: ZoneId,
    val executedSoFar: List<AiActionRecord> = emptyList(),
    val round: Int = 0,
)

internal sealed interface AiTurnResult {
    data class Completed(val message: AiChatMessage) : AiTurnResult
    data class NeedsConfirmation(
        val message: AiChatMessage?,
        val pending: AiPendingConfirmation,
    ) : AiTurnResult
}

internal fun isDestructiveTool(toolName: String): Boolean =
    toolName.startsWith("delete_") || toolName == "clear_focus"

internal fun describeToolCall(call: GeminiToolCall, today: LocalDate): String = when (call.name) {
    "start_timer" -> {
        val title = (call.args["title"] as? String)?.trim().orEmpty().ifBlank { "Focus session" }
        val category = (call.args["category"] as? String)?.trim().orEmpty()
        val startHhmm = (call.args["start_hhmm"] as? String)?.trim().orEmpty()
        val startDate = (call.args["start_date"] as? String)?.trim().orEmpty()
        val base = if (category.isNotBlank()) "Start timer: $title ($category)" else "Start timer: $title"
        when {
            startHhmm.isNotBlank() && startDate.isNotBlank() -> "$base from $startHhmm ($startDate)"
            startHhmm.isNotBlank() -> "$base from $startHhmm"
            else -> base
        }
    }
    "log_activity" -> {
        val title = (call.args["title"] as? String)?.trim().orEmpty().ifBlank { "Activity" }
        val startHhmm = (call.args["start_hhmm"] as? String)?.trim().orEmpty()
        val endHhmm = (call.args["end_hhmm"] as? String)?.trim().orEmpty()
        val dateStr = (call.args["date"] as? String)?.trim().orEmpty().ifBlank { today.toString() }
        "Log past activity: $title ($dateStr $startHhmm–$endHhmm)"
    }
    "stop_timer" -> {
        val endHhmm = (call.args["end_hhmm"] as? String)?.trim().orEmpty()
        val endDate = (call.args["end_date"] as? String)?.trim().orEmpty()
        when {
            endHhmm.isNotBlank() && endDate.isNotBlank() -> "Stop active timer at $endHhmm ($endDate)"
            endHhmm.isNotBlank() -> "Stop active timer at $endHhmm"
            else -> "Stop active timer"
        }
    }
    "set_focus" -> "Set today's focus: ${(call.args["intention"] as? String)?.trim().orEmpty()}"
    "clear_focus" -> "Clear today's focus"
    "toggle_habit" -> "Toggle habit today: ${(call.args["title"] as? String)?.trim().orEmpty()}"
    "add_habit" -> {
        val title = (call.args["title"] as? String)?.trim().orEmpty()
        val target = ((call.args["target_per_week"] as? Number)?.toInt() ?: 7).coerceIn(1, 7)
        if (target == 7) "Add daily habit: $title" else "Add habit: $title (${target}x/wk)"
    }
    "delete_habit" -> "Delete habit & check-ins: ${(call.args["title"] as? String)?.trim().orEmpty()}"
    "log_sleep" -> {
        val dateStr = (call.args["wake_date"] as? String)?.trim().orEmpty().ifBlank { today.toString() }
        val bed = (call.args["bedtime_hhmm"] as? String)?.trim().orEmpty()
        val sleep = (call.args["sleep_hhmm"] as? String)?.trim().orEmpty()
        val wake = (call.args["wake_hhmm"] as? String)?.trim().orEmpty()
        "Log sleep ($dateStr): bed $bed, asleep $sleep, wake $wake"
    }
    "delete_sleep" -> {
        val dateStr = (call.args["wake_date"] as? String)?.trim().orEmpty().ifBlank { today.toString() }
        "Delete sleep log(s) for $dateStr"
    }
    "add_task" -> {
        val title = (call.args["title"] as? String)?.trim().orEmpty()
        val imp = ((call.args["importance"] as? Number)?.toInt() ?: 5).coerceIn(1, 10)
        "Add task: $title (importance $imp)"
    }
    "complete_task" -> "Complete task: ${(call.args["title"] as? String)?.trim().orEmpty()}"
    "delete_task" -> "Delete task: ${(call.args["title"] as? String)?.trim().orEmpty()}"
    "add_maintenance" -> {
        val title = (call.args["title"] as? String)?.trim().orEmpty()
        val days = ((call.args["cadence_days"] as? Number)?.toInt() ?: 7).coerceAtLeast(1)
        "Add maintenance: $title (every ${days}d)"
    }
    "complete_maintenance" -> "Mark maintenance done: ${(call.args["title"] as? String)?.trim().orEmpty()}"
    "delete_maintenance" -> "Delete maintenance rule: ${(call.args["title"] as? String)?.trim().orEmpty()}"
    "delete_activity" -> {
        val title = (call.args["title"] as? String)?.trim().orEmpty()
        if (title.isBlank()) "Delete active/most recent activity" else "Delete activity: $title"
    }
    else -> "Run ${call.name}"
}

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
    fun getVertexServiceAccountJson(): String = configStore.getVertexServiceAccountJson()
    fun setVertexServiceAccountJson(json: String) = configStore.setVertexServiceAccountJson(json)
    fun getVertexLocation(): String = configStore.getVertexLocation()
    fun setVertexLocation(location: String) = configStore.setVertexLocation(location)
    fun resetBudget(): AiBudgetSnapshot = configStore.resetBudget(YearMonth.now())

    suspend fun sendMessage(
        history: List<AiChatMessage>,
        userText: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AiTurnResult {
        val apiKey = configStore.getApiKey()
        val vertexSaJson = configStore.getVertexServiceAccountJson()
        val model = configStore.getModel()
        val route = resolveProviderRoute(model, hasApiKey = apiKey.isNotBlank(), hasVertex = vertexSaJson.isNotBlank())
            ?: return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "Add a Gemini API key or import a Vertex AI service account in Settings to start chatting.",
                ),
            )
        val budget = configStore.readBudget(YearMonth.now())
        if (route == AiProviderRoute.VERTEX_PAID && budget.isHardCapReached) {
            return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "Monthly Vertex AI budget cap ($${String.format("%.2f", budget.hardCapUsd)}) reached for ${budget.monthKey}. " +
                        "Switch to Flash-Lite or 3.8 Flash (Free Tier) in Settings, or reset the counter.",
                ),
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

        return runModelStep(
            apiKey = apiKey,
            model = configStore.getModel(),
            systemPrompt = systemPrompt,
            contents = contents,
            today = today,
            zone = zone,
            executedSoFar = emptyList(),
            round = 0,
        )
    }

    suspend fun sendVoiceMessage(
        history: List<AiChatMessage>,
        audioBytes: ByteArray,
        mimeType: String = "audio/mp4",
        zone: ZoneId = ZoneId.systemDefault(),
    ): AiTurnResult {
        if (audioBytes.isEmpty()) {
            return AiTurnResult.Completed(
                AiChatMessage(isUser = false, text = "Voice recording was empty. Please try again."),
            )
        }
        val apiKey = configStore.getApiKey()
        val vertexSaJson = configStore.getVertexServiceAccountJson()
        val model = configStore.getModel()
        val route = resolveProviderRoute(model, hasApiKey = apiKey.isNotBlank(), hasVertex = vertexSaJson.isNotBlank())
            ?: return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "Add a Gemini API key or import a Vertex AI service account in Settings to use voice chat.",
                ),
            )
        val budget = configStore.readBudget(YearMonth.now())
        if (route == AiProviderRoute.VERTEX_PAID && budget.isHardCapReached) {
            return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "Monthly Vertex AI budget cap ($${String.format("%.2f", budget.hardCapUsd)}) reached for ${budget.monthKey}. " +
                        "Switch to Flash-Lite or 3.8 Flash (Free Tier) in Settings, or reset the counter.",
                ),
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
        val encodedAudio = Base64.getEncoder().encodeToString(audioBytes)
        contents.add(
            mapOf(
                "role" to "user",
                "parts" to listOf(
                    mapOf("text" to "Listen to this voice message from the user and respond concisely or call the matching tool(s)."),
                    mapOf("inlineData" to mapOf("mimeType" to mimeType, "data" to encodedAudio)),
                ),
            ),
        )

        return runModelStep(
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            contents = contents,
            today = today,
            zone = zone,
            executedSoFar = emptyList(),
            round = 0,
        )
    }

    suspend fun confirmPendingActions(pending: AiPendingConfirmation): AiTurnResult {
        val executed = pending.executedSoFar.toMutableList()
        val responseParts = mutableListOf<Map<String, Any?>>()
        for (act in pending.actions) {
            val (ok, summary) = executeTool(act.call, pending.today, pending.zone)
            executed.add(AiActionRecord(label = summary, succeeded = ok))
            responseParts.add(
                mapOf(
                    "functionResponse" to mapOf(
                        "name" to act.call.name,
                        "response" to mapOf("ok" to ok, "summary" to summary),
                    ),
                ),
            )
        }

        if (pending.round >= 2) {
            return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "Updated.",
                    actions = executed,
                ),
            )
        }

        val apiKey = configStore.getApiKey()
        val vertexSaJson = configStore.getVertexServiceAccountJson()
        if (apiKey.isBlank() && vertexSaJson.isBlank()) {
            return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "Applied changes.",
                    actions = executed,
                ),
            )
        }

        val nextContents = pending.contentsSoFar.toMutableList()
        nextContents.add(mapOf("role" to "user", "parts" to responseParts))
        return runModelStep(
            apiKey = apiKey,
            model = configStore.getModel(),
            systemPrompt = pending.systemPrompt,
            contents = nextContents,
            today = pending.today,
            zone = pending.zone,
            executedSoFar = executed,
            round = pending.round + 1,
        )
    }

    private suspend fun runModelStep(
        apiKey: String,
        model: String,
        systemPrompt: String,
        contents: List<Map<String, Any?>>,
        today: LocalDate,
        zone: ZoneId,
        executedSoFar: List<AiActionRecord>,
        round: Int,
    ): AiTurnResult {
        val reqJson = GeminiClient.buildRequestJson(systemPrompt, contents, toolDeclarations())
        val vertexSaJson = configStore.getVertexServiceAccountJson()
        val route = resolveProviderRoute(model, hasApiKey = apiKey.isNotBlank(), hasVertex = vertexSaJson.isNotBlank())
            ?: return AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = "No Gemini API key or Vertex AI service account configured.",
                    actions = executedSoFar,
                ),
            )
        val res = if (route == AiProviderRoute.VERTEX_PAID) {
            GeminiClient.generateContentVertex(
                serviceAccountJson = vertexSaJson,
                location = configStore.getVertexLocation(),
                model = model,
                requestJson = reqJson,
            )
        } else {
            GeminiClient.generateContent(apiKey, model, reqJson)
        }
        return when (res) {
            is GeminiCallResult.Error -> AiTurnResult.Completed(
                AiChatMessage(
                    isUser = false,
                    text = res.message,
                    actions = executedSoFar,
                ),
            )
            is GeminiCallResult.Success -> {
                val r = res.response
                if (route == AiProviderRoute.VERTEX_PAID) {
                    configStore.recordUsage(r.promptTokens, r.candidateTokens, YearMonth.now())
                }
                if (r.toolCalls.isEmpty()) {
                    val reply = r.text ?: if (executedSoFar.isNotEmpty()) "Done." else "I didn't get a response."
                    return AiTurnResult.Completed(
                        AiChatMessage(isUser = false, text = reply, actions = executedSoFar),
                    )
                }

                // Preserve the model's exact returned parts (including thoughtSignature) so tool follow-up succeeds.
                val modelParts = if (r.rawParts.isNotEmpty()) {
                    r.rawParts
                } else {
                    buildList {
                        r.text?.let { add(mapOf("text" to it)) }
                        r.toolCalls.forEach { call ->
                            add(mapOf("functionCall" to mapOf("name" to call.name, "args" to call.args)))
                        }
                    }
                }
                val updatedContents = contents + mapOf("role" to "model", "parts" to modelParts)

                val pendingActions = r.toolCalls.map { call ->
                    AiPendingAction(
                        call = call,
                        label = describeToolCall(call, today),
                        isDestructive = isDestructiveTool(call.name),
                    )
                }
                val previewMsg = r.text?.takeIf { it.isNotBlank() }?.let {
                    AiChatMessage(isUser = false, text = it, actions = executedSoFar)
                } ?: executedSoFar.takeIf { it.isNotEmpty() }?.let {
                    AiChatMessage(isUser = false, text = "Applied previous steps. Confirm the next action:", actions = it)
                }
                AiTurnResult.NeedsConfirmation(
                    message = previewMsg,
                    pending = AiPendingConfirmation(
                        actions = pendingActions,
                        contentsSoFar = updatedContents,
                        systemPrompt = systemPrompt,
                        today = today,
                        zone = zone,
                        executedSoFar = emptyList(),
                        round = round,
                    ),
                )
            }
        }
    }

    private suspend fun buildSystemPrompt(today: LocalDate, zone: ZoneId): String {
        val allTasks = tasks.observeTasks().first()
        val activeTasks = allTasks.filter { it.isActive }.take(8)
        val recentlyCompleted = allTasks
            .filter { it.status == TaskStatus.Completed && it.completedAt != null }
            .sortedByDescending { it.completedAt }
            .take(5)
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
        sb.appendLine("Use the provided tools whenever the user asks to start/stop a timer (including in the past via start_hhmm/end_hhmm or turning an existing open task into the current timer), log a finished past activity/task via log_activity, toggle/add/delete a habit, log/delete sleep, set/clear today's focus, manage/delete tasks or maintenance, or delete an activity. The app asks the user to Confirm or Cancel before any tool executes.")
        sb.appendLine()
        sb.appendLine("CURRENT STATE:")
        sb.appendLine("- Focus: ${todayMission?.intention ?: "None set"}")
        sb.appendLine("- Active timer: ${activeTimer?.details?.title ?: "None"}")
        sb.appendLine(
            "- Habits today: " + if (activeHabits.isEmpty()) "None" else activeHabits.joinToString("; ") { h ->
                val p = computeHabitProgress(h, checkIns, today)
                "${h.title} [${if (p.completedToday) "DONE" else "todo"}, ${p.completedThisWeek}/${h.targetPerWeek} wk, " +
                    "${p.strengthPercent}% ${p.stage.label}, ${p.consistency30dPercent}% 30d, streak ${p.currentStreakDays}d]"
            },
        )
        sb.appendLine(
            "- Open tasks: " + if (activeTasks.isEmpty()) "None" else activeTasks.joinToString("; ") { it.details.title },
        )
        if (recentlyCompleted.isNotEmpty()) {
            val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            sb.appendLine(
                "- Recently finished: " + recentlyCompleted.joinToString("; ") { t ->
                    val ts = t.completedAt!!.atZone(zone).format(fmt)
                    "${t.details.title} ($ts)"
                },
            )
        }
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
                    val requestedTitle = (call.args["title"] as? String)?.trim().orEmpty()
                    val activeTasks = tasks.observeTasks().first().filter { it.isActive }
                    val matchedTask = if (requestedTitle.isNotBlank()) {
                        activeTasks.firstOrNull { it.details.title.equals(requestedTitle, ignoreCase = true) }
                            ?: activeTasks.firstOrNull { it.details.title.contains(requestedTitle, ignoreCase = true) }
                    } else null
                    val title = matchedTask?.details?.title ?: requestedTitle.ifBlank { "Focus session" }
                    val category = (call.args["category"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: matchedTask?.details?.category?.takeIf { it.isNotBlank() }
                        ?: "Work"
                    val startHhmm = (call.args["start_hhmm"] as? String)?.trim().orEmpty()
                    val details = ActivityDetails(
                        title = title,
                        category = category,
                        taskId = matchedTask?.id,
                        plannedMinutes = matchedTask?.details?.estimatedMinutes,
                        description = null,
                        intention = Intention.Planned,
                        evaluation = null,
                        notes = null,
                    )
                    val current = activities.observe().first().firstOrNull { it.active }
                    if (current != null) {
                        activities.stop(current.id, acceptOverlap = true)
                    }
                    if (startHhmm.isBlank()) {
                        activities.start(details, requestedId = UUID.randomUUID().toString())
                        if (matchedTask != null) true to "Started timer for task: $title"
                        else true to "Started timer: $title"
                    } else {
                        val startTime = runCatching { LocalTime.parse(startHhmm) }.getOrNull()
                            ?: return false to "Invalid start time: $startHhmm (use HH:mm)"
                        val dateStr = (call.args["start_date"] as? String)?.trim().orEmpty()
                        val startDate = if (dateStr.isNotBlank()) {
                            runCatching { LocalDate.parse(dateStr) }.getOrNull()
                                ?: return false to "Invalid start date: $dateStr (use YYYY-MM-DD)"
                        } else {
                            val candidate = today.atTime(startTime).atZone(zone).toInstant()
                            if (candidate.isAfter(clock.instant())) today.minusDays(1) else today
                        }
                        val startMs = startDate.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
                        activities.startAt(details, startMs, requestedId = UUID.randomUUID().toString())
                        if (matchedTask != null) true to "Started timer for task: $title (from $startHhmm $startDate)"
                        else true to "Started timer: $title (from $startHhmm $startDate)"
                    }
                }
                "log_activity" -> {
                    val requestedTitle = (call.args["title"] as? String)?.trim().orEmpty()
                    if (requestedTitle.isBlank()) return false to "Activity title was empty"
                    val startHhmm = (call.args["start_hhmm"] as? String)?.trim().orEmpty()
                    val endHhmm = (call.args["end_hhmm"] as? String)?.trim().orEmpty()
                    val startTime = runCatching { LocalTime.parse(startHhmm) }.getOrNull()
                        ?: return false to "Invalid start time: $startHhmm (use HH:mm)"
                    val endTime = runCatching { LocalTime.parse(endHhmm) }.getOrNull()
                        ?: return false to "Invalid end time: $endHhmm (use HH:mm)"
                    val dateStr = (call.args["date"] as? String)?.trim().orEmpty()
                    val startDate = if (dateStr.isNotBlank()) {
                        runCatching { LocalDate.parse(dateStr) }.getOrNull()
                            ?: return false to "Invalid date: $dateStr (use YYYY-MM-DD)"
                    } else today
                    val endDate = if (endTime.isBefore(startTime)) startDate.plusDays(1) else startDate
                    val startMs = startDate.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
                    val endMs = endDate.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
                    if (endMs <= startMs) return false to "End time must be after start time"

                    val allTasks = tasks.observeTasks().first()
                    val matchedTask = allTasks.firstOrNull { it.details.title.equals(requestedTitle, ignoreCase = true) }
                        ?: allTasks.firstOrNull { it.details.title.contains(requestedTitle, ignoreCase = true) }
                    val title = matchedTask?.details?.title ?: requestedTitle
                    val category = (call.args["category"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: matchedTask?.details?.category?.takeIf { it.isNotBlank() }
                        ?: "Work"
                    val durationMs = endMs - startMs
                    activities.save(
                        record = null,
                        details = ActivityDetails(
                            title = title,
                            category = category,
                            taskId = matchedTask?.id,
                            plannedMinutes = matchedTask?.details?.estimatedMinutes,
                            description = null,
                            intention = Intention.Planned,
                            evaluation = null,
                            notes = null,
                        ),
                        start = startMs,
                        end = endMs,
                        duration = durationMs,
                        acceptOverlap = true,
                        requestedId = UUID.randomUUID().toString(),
                    )
                    val mins = durationMs / 60_000L
                    true to "Logged activity: $title ($startHhmm–$endHhmm, ${formatSleepDuration(mins)})"
                }
                "stop_timer" -> {
                    val current = activities.observe().first().firstOrNull { it.active }
                        ?: return false to "No active timer to stop"
                    val endHhmm = (call.args["end_hhmm"] as? String)?.trim().orEmpty()
                    if (endHhmm.isBlank()) {
                        activities.stop(current.id, acceptOverlap = true)
                        true to "Stopped timer: ${current.details.title}"
                    } else {
                        val endTime = runCatching { LocalTime.parse(endHhmm) }.getOrNull()
                            ?: return false to "Invalid stop time: $endHhmm (use HH:mm)"
                        val dateStr = (call.args["end_date"] as? String)?.trim().orEmpty()
                        val endDate = if (dateStr.isNotBlank()) {
                            runCatching { LocalDate.parse(dateStr) }.getOrNull()
                                ?: return false to "Invalid stop date: $dateStr (use YYYY-MM-DD)"
                        } else {
                            val candidate = today.atTime(endTime).atZone(zone).toInstant()
                            if (candidate.isAfter(clock.instant())) today.minusDays(1) else today
                        }
                        val endMs = endDate.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
                        if (endMs < current.start) {
                            return false to "Stop time ($endDate $endHhmm) is before timer started"
                        }
                        activities.stopAt(current.id, endMs, acceptOverlap = true)
                        true to "Stopped timer: ${current.details.title} at $endHhmm ($endDate)"
                    }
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
                    val hhmm = clock.instant().atZone(zone).toLocalTime()
                        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                    true to "Completed task: ${match.details.title} ($hhmm)"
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
                "clear_focus" -> {
                    val mission = strategic.missions.first().firstOrNull { it.localDate == today }
                        ?: return false to "No focus set for today"
                    val deleted = strategic.deleteMission(mission.id)
                    if (deleted) true to "Cleared today's focus" else false to "Failed to clear today's focus"
                }
                "delete_habit" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    if (query.isBlank()) return false to "Habit title was empty"
                    val all = habits.habits.first()
                    val match = all.firstOrNull { it.title.equals(query, ignoreCase = true) }
                        ?: all.firstOrNull { it.title.contains(query, ignoreCase = true) }
                        ?: return false to "Habit not found: $query"
                    val deleted = habits.deleteHabit(match.id)
                    if (deleted) true to "Deleted habit: ${match.title}" else false to "Failed to delete habit: ${match.title}"
                }
                "delete_sleep" -> {
                    val dateStr = (call.args["wake_date"] as? String)?.trim()
                    val wakeDate = dateStr?.takeIf { it.isNotEmpty() }
                        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return false to "Invalid date: $it" }
                        ?: today
                    val matches = sleep.logs.first().filter { it.localDate == wakeDate }
                    if (matches.isEmpty()) return false to "No sleep log found for $wakeDate"
                    var count = 0
                    for (entry in matches) {
                        if (sleep.deleteLog(entry.id)) count++
                    }
                    true to "Deleted $count sleep log(s) for $wakeDate"
                }
                "delete_task" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    if (query.isBlank()) return false to "Task title was empty"
                    val all = tasks.observeTasks().first()
                    val match = all.firstOrNull { it.details.title.equals(query, ignoreCase = true) }
                        ?: all.firstOrNull { it.details.title.contains(query, ignoreCase = true) }
                        ?: return false to "Task not found: $query"
                    tasks.delete(match.id)
                    true to "Deleted task: ${match.details.title}"
                }
                "delete_maintenance" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    if (query.isBlank()) return false to "Maintenance title was empty"
                    val allRules = operational.rules.first()
                    val match = allRules.firstOrNull { it.label.equals(query, ignoreCase = true) }
                        ?: allRules.firstOrNull { it.label.contains(query, ignoreCase = true) }
                        ?: return false to "Maintenance rule not found: $query"
                    val deleted = operational.deleteRecurrenceRule(match.id, deleteOccurrences = true)
                    if (deleted) true to "Deleted maintenance: ${match.label}" else false to "Failed to delete maintenance: ${match.label}"
                }
                "delete_activity" -> {
                    val query = (call.args["title"] as? String)?.trim().orEmpty()
                    val all = activities.observe().first()
                    val match = if (query.isBlank()) {
                        all.firstOrNull { it.active } ?: all.firstOrNull()
                    } else {
                        all.firstOrNull { it.details.title.equals(query, ignoreCase = true) }
                            ?: all.firstOrNull { it.details.title.contains(query, ignoreCase = true) }
                    } ?: return false to (if (query.isBlank()) "No activity found to delete" else "Activity not found: $query")
                    activities.delete(match.id)
                    true to "Deleted activity: ${match.details.title}"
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
            "Start a live activity timer (stops any currently running timer first). Links to matching open task. Optionally specify a past start_hhmm (24h HH:mm) and start_date (YYYY-MM-DD).",
            mapOf(
                "title" to strProp("Activity or open task title"),
                "category" to strProp("Optional category"),
                "start_hhmm" to strProp("Optional past start time HH:mm (24h), e.g. 09:15"),
                "start_date" to strProp("Optional start date YYYY-MM-DD (defaults to today, or yesterday if start_hhmm is in the future)"),
            ),
            listOf("title"),
        ),
        fnDecl(
            "log_activity",
            "Log a completed past activity or task with start and end times (handles overnight ranges automatically).",
            mapOf(
                "title" to strProp("Activity or task title"),
                "start_hhmm" to strProp("Start time HH:mm (24h)"),
                "end_hhmm" to strProp("End time HH:mm (24h)"),
                "date" to strProp("Start date YYYY-MM-DD (defaults to today)"),
                "category" to strProp("Optional category"),
            ),
            listOf("title", "start_hhmm", "end_hhmm"),
        ),
        fnDecl(
            "stop_timer",
            "Stop and save the currently running activity timer. Optionally specify a past end_hhmm (24h HH:mm) and end_date (YYYY-MM-DD) if the user stopped/woke up earlier.",
            mapOf(
                "end_hhmm" to strProp("Optional past stop time HH:mm (24h), e.g. 07:30 or 23:15"),
                "end_date" to strProp("Optional stop date YYYY-MM-DD (defaults to today, or yesterday if end_hhmm is in the future)"),
            ),
            emptyList(),
        ),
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
        fnDecl(
            "clear_focus",
            "Clear/delete today's main focus/mission.",
            emptyMap(),
            emptyList(),
        ),
        fnDecl(
            "delete_habit",
            "Permanently delete a habit and all of its check-ins by title.",
            mapOf("title" to strProp("Habit title")),
            listOf("title"),
        ),
        fnDecl(
            "delete_sleep",
            "Permanently delete sleep log entry(s) for a wake date.",
            mapOf("wake_date" to strProp("Wake date YYYY-MM-DD (defaults to today)")),
            emptyList(),
        ),
        fnDecl(
            "delete_task",
            "Permanently delete a task by title.",
            mapOf("title" to strProp("Task title")),
            listOf("title"),
        ),
        fnDecl(
            "delete_maintenance",
            "Permanently delete a recurring maintenance rule and its occurrences by title.",
            mapOf("title" to strProp("Maintenance item title")),
            listOf("title"),
        ),
        fnDecl(
            "delete_activity",
            "Permanently delete an activity/timer record by title (or the active/most recent one if omitted).",
            mapOf("title" to strProp("Optional activity title")),
            emptyList(),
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
