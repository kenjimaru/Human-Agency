package app.personalsupervisor.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.domain.DeliveryState
import app.personalsupervisor.domain.ReminderChannel
import app.personalsupervisor.platform.SupervisorApplication
import app.personalsupervisor.platform.label
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

@Composable
internal fun ReminderSettings(modifier: Modifier, close: () -> Unit, editPolicy: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as SupervisorApplication
    val options by app.reminderOptions.collectAsStateWithLifecycle()
    val policy by app.accountability.policy.collectAsStateWithLifecycle(initialValue = null)
    val rows by app.reminders.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(app.notificationDelivery.appRestriction()) }
    var channelStatus by remember { mutableStateOf(ReminderChannel.entries.associateWith(app.notificationDelivery::restriction)) }
    var feedback by remember { mutableStateOf<String?>(null) }
    fun refresh() {
        status = app.notificationDelivery.appRestriction()
        channelStatus = ReminderChannel.entries.associateWith(app.notificationDelivery::restriction)
        app.reminderQueue.reconcile()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    BackHandler(onBack = close)
    val pending = rows.filter { it.state == DeliveryState.Scheduled.name || it.state == DeliveryState.Eligible.name }
        .sortedBy { it.due }
    val latest = rows.firstOrNull { it !in pending }
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
    Column(modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenTopBar(onBack = close)
        Heading("Accountability notifications")
        Text(
            "Allow offline reminders for accepted commitments. Posting times are targets and Android may delay or prevent delivery.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = options.enabled, onCheckedChange = { app.saveReminderOptions(options.copy(enabled = it)) })
            Text("Enable accountability notifications")
        }
        Text(status ?: "Android allows app notifications")
        if (options.enabled && status != null && Build.VERSION.SDK_INT >= 33) {
            TextButton(onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Request Android permission")
            }
        }
        OutlinedButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("Android notification settings") }
        ReminderChannel.entries.forEach { channel ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(channel in options.channels, onCheckedChange = {
                    val channels = if (it) options.channels + channel else options.channels - channel
                    app.saveReminderOptions(options.copy(channels = channels))
                })
                Text("${channel.label} Â· ${channelStatus[channel] ?: "Android channel available"}")
            }
        }
        Options("Automatic follow-ups", (0..1).toList(), Int::toString, {
            app.saveReminderOptions(options.copy(limits = options.limits.copy(followUps = it)))
        })
        Text("Selected follow-ups: ${options.limits.followUps}")
        Options("Minimum same-checkpoint gap", listOf(15, 30, 60, 120), { "$it min" }, {
            app.saveReminderOptions(options.copy(limits = options.limits.copy(gapMinutes = it)))
        })
        Text("Selected gap: ${options.limits.gapMinutes} min. A stricter accountability interval takes precedence.")
        Options("Maximum reminders per hour", (1..3).toList(), Int::toString, {
            app.saveReminderOptions(options.copy(limits = options.limits.copy(hourly = it)))
        })
        Text("Selected hourly maximum: ${options.limits.hourly}")
        policy?.let {
            Text("Permitted hours ${it.permittedStartHour}:00â€“${it.permittedEndHour}:00")
            Text("Quiet hours ${it.quietStartHour}:00â€“${it.quietEndHour}:00")
            Text(when {
                !it.assistanceEnabled -> "Accountability assistance is disabled"
                it.temporarySuspensionUntil?.isAfter(Instant.now()) == true ->
                    "Suspended until " + format.format(it.temporarySuspensionUntil)
                else -> "No temporary suspension"
            })
        }
        TextButton(onClick = editPolicy) { Text("Edit accountability policy") }
        Text("Privacy: generic content on all screens. Android receives no titles, descriptions or progress notes.")
        Button(enabled = options.enabled && status == null, onClick = {
            feedback = if (app.notificationDelivery.test()) "Test notification posted to Android."
            else "Android notification channels are disabled."
        }) { Text("Send test notification") }
        feedback?.let { Text(it) }
        SectionHeading("Delivery status")
        Text("Pending reminders: ${pending.size}")
        val next = pending.firstOrNull()
        val checkpoint = pending.firstOrNull { it.checkpointId != null }
        Text("Next notification target: ${next?.let { format.format(Instant.ofEpochMilli(it.due)) } ?: "None"}")
        Text("Next checkpoint target: ${checkpoint?.let { format.format(Instant.ofEpochMilli(it.due)) } ?: "None"}")
        Text("Last outcome: ${latest?.state ?: "None"}")
        latest?.reason?.let { Text(it) }
        val restricted = rows.count { it.state == DeliveryState.Suppressed.name || it.state == DeliveryState.Expired.name }
        if (restricted > 0) Text("$restricted reminders suppressed or expired. Review open checkpoints in Accountability.")

        var confirmDeleteHistory by rememberSaveable { mutableStateOf(false) }
        TextButton(enabled = latest != null, onClick = { confirmDeleteHistory = true }) {
            Text("Delete notification delivery history")
        }
        if (confirmDeleteHistory) {
            AlertDialog(
                onDismissRequest = { confirmDeleteHistory = false },
                title = { Text("Delete notification delivery history?") },
                text = {
                    Text(
                        "This clears local reminder delivery logs. Active commitments, analytics coverage markers, " +
                            "and decline or cooldown restrictions remain intact.",
                    )
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteHistory = false }) { Text("Keep") }
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDeleteHistory = false
                        scope.launch { app.reminders.deleteHistory() }
                    }) { Text("Delete delivery history") }
                },
            )
        }
    }
}
