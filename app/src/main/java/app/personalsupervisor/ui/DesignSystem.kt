package app.personalsupervisor.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) {
    System("System"),
    Light("Light"),
    Dark("Dark"),
}

enum class AdaptiveLayout { Compact, Medium, Expanded }

enum class DashboardDensity(val label: String) { Compact("Compact"), Comfortable("Comfortable") }
enum class ClockPresentation(val label: String) { TwelveHour("12-hour"), TwentyFourHour("24-hour") }

data class DashboardPreferences(
    val dedicatedEnabled: Boolean = false,
    val keepAwake: Boolean = false,
    val simplifyPrivacy: Boolean = false,
    val showMetrics: Boolean = true,
    val density: DashboardDensity = DashboardDensity.Comfortable,
    val clock: ClockPresentation = ClockPresentation.TwelveHour,
)

fun readDashboardPreferences(context: Context): DashboardPreferences {
    val preferences = context.getSharedPreferences("personal_command_center", Context.MODE_PRIVATE)
    val density = DashboardDensity.entries.firstOrNull {
        it.name == preferences.getString("dashboard_density", DashboardDensity.Comfortable.name)
    } ?: DashboardDensity.Comfortable
    val clock = ClockPresentation.entries.firstOrNull {
        it.name == preferences.getString("dashboard_clock", ClockPresentation.TwelveHour.name)
    } ?: ClockPresentation.TwelveHour
    return DashboardPreferences(
        dedicatedEnabled = preferences.getBoolean("dashboard_enabled", false),
        keepAwake = preferences.getBoolean("dashboard_keep_awake", false),
        simplifyPrivacy = preferences.getBoolean("dashboard_privacy", false),
        showMetrics = preferences.getBoolean("dashboard_metrics", true),
        density = density,
        clock = clock,
    )
}

fun saveDashboardPreference(context: Context, key: String, value: Boolean) {
    context.getSharedPreferences("personal_command_center", Context.MODE_PRIVATE)
        .edit().putBoolean(key, value).apply()
}

fun saveDashboardPreference(context: Context, key: String, value: String) {
    context.getSharedPreferences("personal_command_center", Context.MODE_PRIVATE)
        .edit().putString(key, value).apply()
}

enum class StatusKind(val label: String, val symbol: String) {
    Active("Active", "●"),
    Pending("Pending", "○"),
    Completed("Completed", "✓"),
    Overdue("Overdue", "!"),
    Conflict("Conflict", "!"),
    Protected("Protected", "■"),
    Uncertain("Uncertain", "?"),
    Proposed("Proposed", "→"),
    Accepted("Accepted", "✓"),
    Stale("Stale", "↻"),
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF176352),
    secondary = Color(0xFF52655F),
    tertiary = Color(0xFF4D6077),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA0D7BF),
    secondary = Color(0xFFB6CCC5),
    tertiary = Color(0xFFB2C8E8),
)

@Composable
fun rememberThemeMode(): MutableState<ThemeMode> {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("personal_command_center", Context.MODE_PRIVATE)
    }
    return remember(preferences) {
        val saved = preferences.getString("theme_mode", ThemeMode.System.name)
        mutableStateOf(ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.System)
    }.also { state ->
        state.value.let { mode ->
            preferences.edit().putString("theme_mode", mode.name).apply()
        }
    }
}

@Composable
fun SupervisorTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = themeMode == ThemeMode.Dark || (themeMode == ThemeMode.System && systemDark)
    androidx.compose.material3.MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = androidx.compose.material3.Typography(),
        content = content,
    )
}

fun adaptiveLayout(maxWidthDp: Float): AdaptiveLayout = when {
    maxWidthDp < 600f -> AdaptiveLayout.Compact
    maxWidthDp < 840f -> AdaptiveLayout.Medium
    else -> AdaptiveLayout.Expanded
}

@Composable
fun SectionHeading(title: String, description: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
fun StatusIndicator(kind: StatusKind, modifier: Modifier = Modifier) {
    val description = "${kind.label} status"
    Surface(
        modifier.semantics { contentDescription = description },
        shape = RoundedCornerShape(999.dp),
        color = when (kind) {
            StatusKind.Active, StatusKind.Accepted, StatusKind.Completed -> MaterialTheme.colorScheme.primaryContainer
            StatusKind.Overdue, StatusKind.Conflict -> MaterialTheme.colorScheme.errorContainer
            StatusKind.Uncertain, StatusKind.Stale -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            "${kind.symbol} ${kind.label}",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
fun MetricDisplay(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun EmptyState(title: String, detail: String, modifier: Modifier = Modifier) {
    OutlinedCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun WarningNotice(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("!", style = MaterialTheme.typography.titleMedium)
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun privateLabel(privateMode: Boolean, value: String, substitute: String): String =
    if (privateMode) substitute else value

@Composable
internal fun PrivateEditorNotice() {
    Text("To edit private details, turn off Privacy Mode explicitly in Settings.")
}
