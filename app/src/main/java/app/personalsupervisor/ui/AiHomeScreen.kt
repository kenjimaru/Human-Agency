package app.personalsupervisor.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.ai.AiAssistantRepository
import app.personalsupervisor.ai.AVAILABLE_GEMINI_MODELS
import app.personalsupervisor.ai.AVAILABLE_VERTEX_LOCATIONS
import app.personalsupervisor.ai.AiActionRecord
import app.personalsupervisor.ai.AiBudgetSnapshot
import app.personalsupervisor.ai.AiChatCodec
import app.personalsupervisor.ai.AiChatMessage
import app.personalsupervisor.ai.AiChatStore
import app.personalsupervisor.ai.AiPendingConfirmation
import app.personalsupervisor.ai.AiProviderRoute
import app.personalsupervisor.ai.AiTurnResult
import app.personalsupervisor.ai.ChatBackupSummary
import app.personalsupervisor.ai.ConfigImportResult
import app.personalsupervisor.ai.ConfigTransfer
import app.personalsupervisor.ai.VertexAiAuth
import app.personalsupervisor.ai.VoiceRecorder
import app.personalsupervisor.ai.resolveProviderRoute
import app.personalsupervisor.sync.SupabaseConfig
import app.personalsupervisor.sync.SupabaseSyncOutcome
import app.personalsupervisor.sync.SupabaseSyncRepository
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.computeDailyPulse
import app.personalsupervisor.domain.computeHabitProgress
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class AiHomeViewModel(
    private val ai: AiAssistantRepository,
    private val supabaseSync: SupabaseSyncRepository? = null,
    private val chatStore: AiChatStore? = null,
) : ViewModel() {
    private val _messages = MutableStateFlow<List<AiChatMessage>>(chatStore?.loadMessages().orEmpty())
    val messages: StateFlow<List<AiChatMessage>> = _messages

    private val _pendingConfirmation = MutableStateFlow<AiPendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<AiPendingConfirmation?> = _pendingConfirmation

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending

    private val _budget = MutableStateFlow(ai.readBudget())
    val budget: StateFlow<AiBudgetSnapshot> = _budget

    private val _syncBusy = MutableStateFlow(false)
    val syncBusy: StateFlow<Boolean> = _syncBusy

    private val _syncStatus = MutableStateFlow(supabaseSync?.readLastStatus() ?: "Not configured")
    val syncStatus: StateFlow<String> = _syncStatus

    private fun appendMessage(message: AiChatMessage) {
        val next = _messages.value + message
        _messages.value = next
        chatStore?.saveMessages(next)
    }

    fun send(text: String, zone: ZoneId) {
        val clean = text.trim()
        if (clean.isEmpty() || _sending.value) return
        // Sending a new prompt dismisses any unconfirmed pending batch without applying writes.
        val stalePending = _pendingConfirmation.value
        if (stalePending != null) {
            _pendingConfirmation.value = null
            appendMessage(
                AiChatMessage(
                    isUser = false,
                    text = "Cancelled pending changes.",
                    actions = stalePending.actions.map { AiActionRecord(label = "Cancelled: ${it.label}", succeeded = false) },
                ),
            )
        }
        val prior = _messages.value
        val userMsg = AiChatMessage(isUser = true, text = clean)
        appendMessage(userMsg)
        _sending.value = true
        viewModelScope.launch {
            try {
                handleTurnResult(ai.sendMessage(prior, clean, zone))
                _budget.value = ai.readBudget()
            } finally {
                _sending.value = false
            }
        }
    }

    fun sendVoice(audioBytes: ByteArray, zone: ZoneId, mimeType: String = "audio/mp4") {
        if (audioBytes.isEmpty() || _sending.value) return
        val stalePending = _pendingConfirmation.value
        if (stalePending != null) {
            _pendingConfirmation.value = null
            appendMessage(
                AiChatMessage(
                    isUser = false,
                    text = "Cancelled pending changes.",
                    actions = stalePending.actions.map { AiActionRecord(label = "Cancelled: ${it.label}", succeeded = false) },
                ),
            )
        }
        val prior = _messages.value
        appendMessage(AiChatMessage(isUser = true, text = "Voice message"))
        _sending.value = true
        viewModelScope.launch {
            try {
                handleTurnResult(ai.sendVoiceMessage(prior, audioBytes, mimeType, zone))
                _budget.value = ai.readBudget()
            } finally {
                _sending.value = false
            }
        }
    }

    fun confirmPending() {
        val pending = _pendingConfirmation.value ?: return
        if (_sending.value) return
        _pendingConfirmation.value = null
        _sending.value = true
        viewModelScope.launch {
            try {
                handleTurnResult(ai.confirmPendingActions(pending))
                _budget.value = ai.readBudget()
            } finally {
                _sending.value = false
            }
        }
    }

    fun cancelPending() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        appendMessage(
            AiChatMessage(
                isUser = false,
                text = "Cancelled. No local changes were made.",
                actions = pending.actions.map { AiActionRecord(label = "Cancelled: ${it.label}", succeeded = false) },
            ),
        )
    }

    private fun handleTurnResult(result: AiTurnResult) {
        when (result) {
            is AiTurnResult.Completed -> appendMessage(result.message)
            is AiTurnResult.NeedsConfirmation -> {
                result.message?.let(::appendMessage)
                _pendingConfirmation.value = result.pending
            }
        }
    }

    fun clearChat() {
        _pendingConfirmation.value = null
        _messages.value = emptyList()
        chatStore?.clear()
    }

    fun readChatBackupSummary(): ChatBackupSummary = chatStore?.backupSummary() ?: ChatBackupSummary()

    fun restoreLatestChatBackup(): Int? {
        val restored = chatStore?.restoreLatestBackup() ?: return null
        _messages.value = restored
        return restored.size
    }

    fun exportChatLogJson(): String = chatStore?.exportLatestJson() ?: AiChatCodec.encode(_messages.value)

    fun refreshBudget() {
        _budget.value = ai.readBudget()
    }

    fun resetBudget() {
        _budget.value = ai.resetBudget()
    }

    fun getApiKey(): String = ai.getApiKey()
    fun setApiKey(key: String) = ai.setApiKey(key)
    fun getModel(): String = ai.getModel()
    fun setModel(model: String) = ai.setModel(model)
    fun getVertexServiceAccountJson(): String = ai.getVertexServiceAccountJson()
    fun setVertexServiceAccountJson(json: String) = ai.setVertexServiceAccountJson(json)
    fun getVertexLocation(): String = ai.getVertexLocation()
    fun setVertexLocation(location: String) = ai.setVertexLocation(location)

    fun readSupabaseConfig(): SupabaseConfig = supabaseSync?.readConfig() ?: SupabaseConfig()
    fun saveSupabaseConfig(config: SupabaseConfig) {
        supabaseSync?.saveConfig(config)
        _syncStatus.value = if (config.isConfigured) "Saved. Ready to sync." else "Incomplete Supabase settings."
    }

    fun runSync(mode: String) {
        val repo = supabaseSync ?: return
        if (_syncBusy.value) return
        _syncBusy.value = true
        _syncStatus.value = when (mode) {
            "push" -> "Pushing snapshot…"
            "pull" -> "Pulling snapshot…"
            else -> "Syncing…"
        }
        viewModelScope.launch {
            try {
                val outcome = when (mode) {
                    "push" -> repo.pushNow()
                    "pull" -> repo.pullNow()
                    else -> repo.syncNow()
                }
                _syncStatus.value = when (outcome) {
                    is SupabaseSyncOutcome.Success -> outcome.message
                    is SupabaseSyncOutcome.Error -> outcome.message
                }
                _budget.value = ai.readBudget()
            } finally {
                _syncBusy.value = false
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiHomeScreen(
    modifier: Modifier,
    aiVm: AiHomeViewModel,
    habitsVm: HabitsViewModel,
    sleepVm: SleepViewModel,
    activityVm: ActivityViewModel,
    strategicVm: StrategicMissionViewModel?,
    records: List<ActivityRecord>,
    today: LocalDate,
    zone: ZoneId,
    simplifyPrivacy: Boolean,
    onOpenHabits: () -> Unit,
    onOpenMaintenance: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenToday: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val messages by aiVm.messages.collectAsStateWithLifecycle()
    val pendingConfirmation by aiVm.pendingConfirmation.collectAsStateWithLifecycle()
    val sending by aiVm.sending.collectAsStateWithLifecycle()
    val budget by aiVm.budget.collectAsStateWithLifecycle()
    val habits by habitsVm.habits.collectAsStateWithLifecycle()
    val checkIns by habitsVm.checkIns.collectAsStateWithLifecycle()
    val sleepLogs by sleepVm.logs.collectAsStateWithLifecycle()
    val missions = strategicVm?.missions?.collectAsStateWithLifecycle()?.value.orEmpty()
    val reading by activityVm.reading.collectAsStateWithLifecycle()
    val activityBusy by activityVm.busy.collectAsStateWithLifecycle()

    val activeTimer = remember(records) { records.firstOrNull { it.active } }
    val todayMission = remember(missions, today) { missions.firstOrNull { it.localDate == today } }
    val activeHabits = remember(habits) { habits.filter { !it.archived } }
    val dayStart = remember(today, zone) { today.atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayEnd = remember(today, zone) { today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val focusMillisToday = remember(records, dayStart, dayEnd, reading) {
        val finished = records
            .filter { !it.active && it.start < dayEnd && ((it.end ?: it.start) > dayStart || it.start >= dayStart) }
            .sumOf { it.actual ?: 0L }
        val activeMs = activeTimer?.timing(reading)?.first ?: 0L
        finished + activeMs
    }
    val habitsDoneToday = remember(activeHabits, checkIns, today) {
        activeHabits.count { computeHabitProgress(it, checkIns, today).completedToday }
    }
    val latestSleepMin = remember(sleepLogs) {
        sleepLogs.firstOrNull()?.let { (it.wakeEpochMillis - it.sleepEpochMillis) / 60_000L }
    }
    val dailyPulse = remember(focusMillisToday, habitsDoneToday, activeHabits.size, latestSleepMin) {
        computeDailyPulse(focusMillisToday, habitsDoneToday, activeHabits.size, latestSleepMin)
    }

    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    val recorder = remember(context) { VoiceRecorder(context.applicationContext) }
    val listState = rememberLazyListState()

    DisposableEffect(recorder) {
        onDispose { recorder.stopAndDiscard() }
    }

    val startRecording = {
        voiceError = null
        val res = recorder.start()
        if (res.isSuccess) {
            isRecording = true
        } else {
            isRecording = false
            voiceError = "Could not start microphone."
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startRecording() else voiceError = "Microphone permission denied."
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val syncBusy by aiVm.syncBusy.collectAsStateWithLifecycle()
    val syncStatus by aiVm.syncStatus.collectAsStateWithLifecycle()

    Column(
        modifier = modifier.fillMaxSize().imePadding().padding(top = 8.dp, bottom = 8.dp).testTag("command-center"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Clean Minimal Top Header (navigation now lives in bottom bar / rail)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Human Agency", style = MaterialTheme.typography.titleLarge)
                Text(
                    "$today · ${if (syncBusy) "Syncing…" else syncStatus}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = !syncBusy,
                    onClick = { aiVm.runSync("sync") },
                ) {
                    Icon(
                        AppIcons.Sync,
                        contentDescription = "Sync now",
                        tint = if (syncBusy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        AppIcons.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 3.0 Cockpit Hero Card: Animated Daily Pulse Ring + Live Timer + AI Briefings + Quick Chips
        CockpitHeroCard(Modifier.fillMaxWidth()) {
            // Row 1: Daily Pulse Ring + Timer Status + Start/Stop Pill
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DailyPulseRing(
                    percent = dailyPulse.overallPercent,
                    onClick = onOpenToday,
                )
                if (activeTimer != null) {
                    val (elapsed, _) = activeTimer.timing(reading)
                    val pulse = rememberInfiniteTransition(label = "AiTimerPulse")
                    val dotAlpha by pulse.animateFloat(
                        initialValue = 0.4f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(1000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                        label = "AiTimerDot",
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier.size(7.dp).alpha(dotAlpha).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Text(
                                privateLabel(simplifyPrivacy, activeTimer.details.title, "Active timer"),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                            )
                        }
                        Text(
                            "${durationText(elapsed)} · ${dailyPulse.headline}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        enabled = !activityBusy,
                        onClick = { activityVm.stop(activeTimer) },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text("Stop", maxLines = 1, softWrap = false)
                    }
                } else {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "No specified task",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            todayMission?.let { "Focus · ${privateLabel(simplifyPrivacy, it.intention, "Private")}" }
                                ?: "${dailyPulse.headline} · ${durationText(focusMillisToday)} today",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Button(
                        enabled = !activityBusy,
                        onClick = { activityVm.start() },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(AppIcons.Play, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Start", maxLines = 1, softWrap = false)
                    }
                }
            }

            // Focus line when timer is active
            if (activeTimer != null && todayMission != null) {
                Text(
                    "Focus · ${privateLabel(simplifyPrivacy, todayMission.intention, "Private focus")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            // Row 2: AI Briefing / Recap + Quick Chips + 1-Tap Habits
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = false,
                        enabled = !sending,
                        onClick = {
                            aiVm.send(
                                "Give me a concise Morning Briefing based on my sleep, open tasks, due maintenance, and habits. Suggest my #1 focus for today.",
                                zone,
                            )
                        },
                        label = { Text("☀ Morning briefing", maxLines = 1) },
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        enabled = !sending,
                        onClick = {
                            aiVm.send(
                                "Give me an Evening Recap of today's focus time, finished tasks, and habit progress, plus 1 clear priority for tomorrow.",
                                zone,
                            )
                        },
                        label = { Text("☾ Evening recap", maxLines = 1) },
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = onOpenSleep,
                        label = { Text("Sleep", maxLines = 1) },
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = onOpenMaintenance,
                        label = { Text("Maintenance", maxLines = 1) },
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = onOpenHistory,
                        label = { Text("History", maxLines = 1) },
                    )
                }
                items(activeHabits, key = { it.id }) { habit ->
                    val p = computeHabitProgress(habit, checkIns, today)
                    FilterChip(
                        selected = p.completedToday,
                        onClick = { habitsVm.toggleCheckIn(habit.id, today) },
                        label = {
                            Text(
                                (if (p.completedToday) "✓ " else "") + privateLabel(simplifyPrivacy, habit.title, "Habit"),
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }

        if (budget.isSoftWarningReached && !budget.isHardCapReached) {
            WarningNotice(
                String.format(
                    Locale.US,
                    "AI budget notice: $%.2f of $%.2f monthly cap used.",
                    budget.estimatedCostUsd,
                    budget.hardCapUsd,
                ),
            )
        }

        // AI Conversation Thread
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "How can I help today?",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            "Talk or type naturally to start a timer, log sleep, check off habits, or decide what to do next.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "What should I focus on next?",
                                "Start a focus timer",
                                "Log my sleep",
                            ).forEach { prompt ->
                                FilterChip(
                                    selected = false,
                                    onClick = { aiVm.send(prompt, zone) },
                                    label = { Text(prompt) },
                                )
                            }
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    ChatBubble(msg)
                }
                if (sending) {
                    item {
                        Text(
                            "Thinking…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }

        // Pending Confirm / Cancel Card for AI Tool Calls
        pendingConfirmation?.let { pending ->
            val hasDestructive = pending.actions.any { it.isDestructive }
            SurfaceCard(Modifier.fillMaxWidth()) {
                Text(
                    if (pending.actions.size == 1) "Confirm change?" else "Confirm ${pending.actions.size} changes?",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (hasDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                pending.actions.forEach { act ->
                    Surface(
                        color = if (act.isDestructive) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (act.isDestructive) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            (if (act.isDestructive) "⚠ " else "• ") + act.label,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    OutlinedButton(enabled = !sending, onClick = { aiVm.cancelPending() }) {
                        Text("Cancel")
                    }
                    Button(
                        enabled = !sending,
                        onClick = { aiVm.confirmPending() },
                        colors = if (hasDestructive) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) {
                        Text("Confirm")
                    }
                }
            }
        }

        voiceError?.let { err ->
            Text(
                err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // Sleek Rounded Pill Chat Composer (Text + Mic + Send Icon Buttons)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = {
                    Text(
                        if (isRecording) "Recording… tap Stop" else "Message Human Agency…",
                        maxLines = 1,
                    )
                },
                singleLine = true,
                enabled = !isRecording,
                shape = RoundedCornerShape(26.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (input.isNotBlank() && !sending && !isRecording) {
                            val toSend = input
                            input = ""
                            aiVm.send(toSend, zone)
                        }
                    },
                ),
                modifier = Modifier.weight(1f),
            )
            if (isRecording) {
                Button(
                    enabled = !sending,
                    onClick = {
                        isRecording = false
                        val bytes = recorder.stopAndReadBytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            voiceError = null
                            aiVm.sendVoice(bytes, zone)
                        } else {
                            voiceError = "No audio captured. Try again."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text("Stop", maxLines = 1, softWrap = false)
                }
            } else {
                IconButton(
                    enabled = !sending,
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) startRecording()
                        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                ) {
                    Icon(
                        AppIcons.Mic,
                        contentDescription = "Voice",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    enabled = !sending && input.isNotBlank(),
                    onClick = {
                        val toSend = input
                        input = ""
                        aiVm.send(toSend, zone)
                    },
                ) {
                    Icon(
                        AppIcons.Send,
                        contentDescription = "Send",
                        tint = if (!sending && input.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyPulseRing(
    percent: Int,
    onClick: () -> Unit,
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (percent.coerceIn(0, 100) / 100f) * 360f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "DailyPulseSweep",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val arcColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke,
            )
            if (animatedSweep > 0f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = animatedSweep,
                    useCenter = false,
                    style = stroke,
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "$percent%",
                style = MaterialTheme.typography.labelLarge.tabular(),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ChatBubble(message: AiChatMessage) {
    val alignment = if (message.isUser) Alignment.End else Alignment.Start
    val containerColor = if (message.isUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (message.isUser) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(message.text, style = MaterialTheme.typography.bodyMedium)
                if (message.actions.isNotEmpty()) {
                    message.actions.forEach { act ->
                        Surface(
                            color = if (act.succeeded) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                (if (act.succeeded) "✓ " else "✕ ") + act.label,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun V2SettingsScreen(
    modifier: Modifier,
    aiVm: AiHomeViewModel,
    themeMode: MutableState<ThemeMode>,
    themePack: MutableState<ThemePack>,
    onPrivacyChange: (Boolean) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = readDashboardPreferences(context)
    var privacy by rememberSaveable { mutableStateOf(prefs.simplifyPrivacy) }
    var apiKeyDraft by rememberSaveable { mutableStateOf(aiVm.getApiKey()) }
    var selectedModel by rememberSaveable { mutableStateOf(aiVm.getModel()) }
    var vertexSaJson by rememberSaveable { mutableStateOf(aiVm.getVertexServiceAccountJson()) }
    var vertexLocation by rememberSaveable { mutableStateOf(aiVm.getVertexLocation()) }
    val vertexProject = remember(vertexSaJson) { VertexAiAuth.parseServiceAccount(vertexSaJson)?.projectId }
    var keySavedNotice by rememberSaveable { mutableStateOf<String?>(null) }
    val budget by aiVm.budget.collectAsStateWithLifecycle()

    val initialCfg = remember { aiVm.readSupabaseConfig() }
    var sbUrl by rememberSaveable { mutableStateOf(initialCfg.url) }
    var sbKey by rememberSaveable { mutableStateOf(initialCfg.anonKey) }
    var sbEmail by rememberSaveable { mutableStateOf(initialCfg.email) }
    var sbPass by rememberSaveable { mutableStateOf(initialCfg.password) }
    var sbAuto by rememberSaveable { mutableStateOf(initialCfg.autoSync) }
    var showApiKeyEditor by rememberSaveable { mutableStateOf(apiKeyDraft.isBlank()) }
    var showSupabaseCreds by rememberSaveable { mutableStateOf(!initialCfg.isConfigured) }
    var configFileStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var chatBackupStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var backupRefresh by remember { mutableStateOf(0) }
    val chatBackupSummary = remember(backupRefresh) { aiVm.readChatBackupSummary() }

    val exportChatLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            chatBackupStatus = "Chat export cancelled."
        } else {
            val json = aiVm.exportChatLogJson()
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }.isSuccess
            chatBackupStatus = if (ok) "Exported chat log JSON locally." else "Failed to export chat log."
        }
    }

    val importConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            configFileStatus = "Import cancelled."
        } else {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (raw == null) {
                configFileStatus = "Could not read selected file."
            } else {
                when (val parsed = ConfigTransfer.parseConfigJson(raw)) {
                    is ConfigImportResult.Invalid -> configFileStatus = "Invalid config: ${parsed.reason}"
                    is ConfigImportResult.Valid -> {
                        val c = parsed.config
                        val applied = mutableListOf<String>()
                        c.geminiApiKey?.let {
                            apiKeyDraft = it
                            aiVm.setApiKey(it)
                            applied.add("Gemini key")
                        }
                        c.vertexServiceAccountJson?.let {
                            vertexSaJson = it
                            aiVm.setVertexServiceAccountJson(it)
                            applied.add("Vertex AI")
                        }
                        c.vertexLocation?.let {
                            vertexLocation = it
                            aiVm.setVertexLocation(it)
                            if ("Vertex AI" !in applied) applied.add("Vertex location")
                        }
                        if (c.supabaseUrl != null || c.supabaseAnonKey != null || c.supabaseEmail != null || c.supabasePassword != null || c.autoSync != null) {
                            sbUrl = c.supabaseUrl ?: sbUrl
                            sbKey = c.supabaseAnonKey ?: sbKey
                            sbEmail = c.supabaseEmail ?: sbEmail
                            sbPass = c.supabasePassword ?: sbPass
                            sbAuto = c.autoSync ?: sbAuto
                            aiVm.saveSupabaseConfig(SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, sbAuto))
                            applied.add("Supabase")
                        }
                        configFileStatus = if (applied.isEmpty()) "No config fields found in file."
                        else "Imported: ${applied.joinToString(", ")}. Ready to use."
                    }
                }
            }
        }
    }

    val exportConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            configFileStatus = "Export cancelled."
        } else {
            val json = ConfigTransfer.encodeConfigJson(
                geminiApiKey = apiKeyDraft,
                supabase = SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, sbAuto),
                vertexServiceAccountJson = vertexSaJson,
                vertexLocation = vertexLocation,
            )
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }.isSuccess
            configFileStatus = if (ok) "Exported config JSON. Delete the file after copying to other devices."
            else "Failed to export config JSON."
        }
    }

    LaunchedEffect(Unit) { aiVm.refreshBudget() }

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTopBar(onBack = close)
        Heading("Settings")

        SettingsGroupCard("Quick Setup (Config File)") {
            Text(
                "Load Gemini & Supabase settings from a local JSON file instead of typing them on each device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { importConfigLauncher.launch(arrayOf("application/json", "*/*")) }) {
                    Text("Import config JSON")
                }
                OutlinedButton(onClick = { exportConfigLauncher.launch("human-agency-config.json") }) {
                    Text("Export config JSON")
                }
            }
            configFileStatus?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SettingsGroupCard("Local Chat Backup (Not Synced)") {
            Text(
                if (chatBackupSummary.backupCount > 0) {
                    "Auto-backup active · ${chatBackupSummary.backupCount} daily snapshot(s) · latest has ${chatBackupSummary.latestMessageCount} message(s). Never synced to Supabase."
                } else {
                    "Automatic local backups start after your first chat message (keeps up to 7 daily snapshots). Never synced to Supabase."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = chatBackupSummary.latestMessageCount > 0,
                    onClick = {
                        val count = aiVm.restoreLatestChatBackup()
                        chatBackupStatus = if (count != null) "Restored $count message(s) from local backup."
                        else "No local backup available."
                        backupRefresh++
                    },
                ) { Text("Restore latest") }
                OutlinedButton(
                    onClick = { exportChatLauncher.launch("human-agency-chat-backup.json") },
                ) { Text("Export chat JSON") }
            }
            chatBackupStatus?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        SettingsGroupCard("AI Assistant (Gemini)") {
            Text("Model (this device)", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AVAILABLE_GEMINI_MODELS.forEach { option ->
                    FilterChip(
                        selected = selectedModel == option.id,
                        onClick = {
                            selectedModel = option.id
                            aiVm.setModel(option.id)
                        },
                        label = { Text(option.label) },
                    )
                }
            }
            AVAILABLE_GEMINI_MODELS.firstOrNull { it.id == selectedModel }?.let { active ->
                val activeRoute = resolveProviderRoute(
                    model = active.id,
                    hasApiKey = apiKeyDraft.isNotBlank(),
                    hasVertex = vertexProject != null,
                )
                val routeBadge = when (activeRoute) {
                    AiProviderRoute.AI_STUDIO_FREE -> "Route: AI Studio (Free Tier)"
                    AiProviderRoute.VERTEX_PAID -> "Route: Vertex AI (GCP credits)"
                    null -> "Route: Not configured"
                }
                Text(
                    "${active.id} · ${active.hint}\n$routeBadge",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (vertexProject != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Vertex AI active · $vertexProject ($vertexLocation)",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            "Using OAuth2 service account (Google Cloud postpay credits).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AVAILABLE_VERTEX_LOCATIONS.forEach { loc ->
                                FilterChip(
                                    selected = vertexLocation == loc,
                                    onClick = {
                                        vertexLocation = loc
                                        aiVm.setVertexLocation(loc)
                                    },
                                    label = { Text(loc) },
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                vertexSaJson = ""
                                aiVm.setVertexServiceAccountJson("")
                                keySavedNotice = "Cleared Vertex AI service account."
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        ) { Text("Clear Vertex AI key") }
                    }
                }
            }
            if (apiKeyDraft.isNotBlank() && !showApiKeyEditor) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "AI Studio Free Tier key saved",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { showApiKeyEditor = true }) { Text("Edit key") }
                        TextButton(onClick = { aiVm.clearChat() }) { Text("Clear chat") }
                    }
                }
            } else {
                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it; keySavedNotice = null },
                    label = { Text("Google AI Studio API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        aiVm.setApiKey(apiKeyDraft)
                        if (apiKeyDraft.isNotBlank()) showApiKeyEditor = false
                        keySavedNotice = if (apiKeyDraft.isBlank()) "API key cleared." else "API key saved locally."
                    }) { Text("Save key") }
                    if (apiKeyDraft.isNotBlank()) {
                        TextButton(onClick = { showApiKeyEditor = false }) { Text("Hide") }
                    }
                    TextButton(onClick = { aiVm.clearChat() }) { Text("Clear chat") }
                }
            }
            keySavedNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                String.format(
                    Locale.US,
                    "Monthly usage (%s): $%.3f / $%.2f cap · %d in / %d out tokens",
                    budget.monthKey,
                    budget.estimatedCostUsd,
                    budget.hardCapUsd,
                    budget.inputTokens,
                    budget.outputTokens,
                ),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { aiVm.resetBudget() }) { Text("Reset monthly counter") }
        }

        SettingsGroupCard("Cloud Sync (Supabase)") {
            val syncBusy by aiVm.syncBusy.collectAsStateWithLifecycle()
            val syncStatus by aiVm.syncStatus.collectAsStateWithLifecycle()
            val supabaseReady = sbUrl.isNotBlank() && sbKey.isNotBlank() && sbEmail.isNotBlank() && sbPass.isNotBlank()

            if (supabaseReady && !showSupabaseCreds) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Connected · $sbEmail",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showSupabaseCreds = true }) { Text("Edit") }
                }
            } else {
                OutlinedTextField(
                    value = sbUrl,
                    onValueChange = { sbUrl = it },
                    label = { Text("Project URL (https://xxx.supabase.co)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sbKey,
                    onValueChange = { sbKey = it },
                    label = { Text("Anon / Public Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sbEmail,
                    onValueChange = { sbEmail = it },
                    label = { Text("Account Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sbPass,
                    onValueChange = { sbPass = it },
                    label = { Text("Account Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(
                    checked = sbAuto,
                    onCheckedChange = {
                        sbAuto = it
                        aiVm.saveSupabaseConfig(SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, it))
                    },
                )
                Text("Auto-sync (on open, every 5 min, on close)")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showSupabaseCreds || !supabaseReady) {
                    Button(
                        enabled = !syncBusy,
                        onClick = {
                            val cfg = SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, sbAuto)
                            aiVm.saveSupabaseConfig(cfg)
                            if (cfg.isConfigured) showSupabaseCreds = false
                        },
                    ) { Text("Save") }
                }
                OutlinedButton(
                    enabled = !syncBusy,
                    onClick = {
                        aiVm.saveSupabaseConfig(SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, sbAuto))
                        aiVm.runSync("sync")
                    },
                ) { Text("Sync") }
                TextButton(
                    enabled = !syncBusy,
                    onClick = {
                        aiVm.saveSupabaseConfig(SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, sbAuto))
                        aiVm.runSync("push")
                    },
                ) { Text("Push") }
                TextButton(
                    enabled = !syncBusy,
                    onClick = {
                        aiVm.saveSupabaseConfig(SupabaseConfig(sbUrl, sbKey, sbEmail, sbPass, sbAuto))
                        aiVm.runSync("pull")
                    },
                ) { Text("Pull") }
            }
            Text(
                syncStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsGroupCard("Appearance & Privacy") {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(
                    checked = privacy,
                    onCheckedChange = {
                        privacy = it
                        onPrivacyChange(it)
                        saveDashboardPreference(context, "dashboard_privacy", it)
                    },
                )
                Text("Privacy Mode (hide titles)")
            }
            Text("Theme Pack", style = MaterialTheme.typography.titleSmall)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemePack.entries.forEach { pack ->
                    val selected = themePack.value == pack
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier.fillMaxWidth().clickable {
                            themePack.value = pack
                            if (pack == ThemePack.DaylightPaper) {
                                themeMode.value = ThemeMode.Light
                            } else if (themeMode.value == ThemeMode.Light) {
                                themeMode.value = ThemeMode.Dark
                            }
                        },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(pack.previewBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(pack.previewAccent))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(pack.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    pack.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected) {
                                Text("Active", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode.value == mode,
                        onClick = { themeMode.value = mode },
                        label = { Text(mode.label) },
                    )
                }
            }
        }
    }
}
