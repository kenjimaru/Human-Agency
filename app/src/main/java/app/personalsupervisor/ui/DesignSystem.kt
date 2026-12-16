package app.personalsupervisor.ui

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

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
    primary = Color(0xFF0F5C4D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD2F2E7),
    onPrimaryContainer = Color(0xFF07332A),
    secondary = Color(0xFF47635C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8E7E2),
    onSecondaryContainer = Color(0xFF162E28),
    tertiary = Color(0xFF3A5A78),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD6E7F7),
    onTertiaryContainer = Color(0xFF102940),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF141D1B),
    surface = Color(0xFFF4F7F6),
    onSurface = Color(0xFF141D1B),
    surfaceVariant = Color(0xFFE5ECEA),
    onSurfaceVariant = Color(0xFF4E5E5A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEDF2F1),
    surfaceContainer = Color(0xFFE5ECEA),
    surfaceContainerHigh = Color(0xFFDCE5E3),
    surfaceContainerHighest = Color(0xFFD2DDDA),
    outline = Color(0xFF7A8B87),
    outlineVariant = Color(0xFFCDD8D5),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6EE7C8),
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF0E3B33),
    onPrimaryContainer = Color(0xFFC6F7E9),
    secondary = Color(0xFF9FB8B1),
    onSecondary = Color(0xFF162C27),
    secondaryContainer = Color(0xFF223531),
    onSecondaryContainer = Color(0xFFD6EAE4),
    tertiary = Color(0xFF9CC3E6),
    onTertiary = Color(0xFF0F2D45),
    tertiaryContainer = Color(0xFF1C344A),
    onTertiaryContainer = Color(0xFFD2E7FA),
    background = Color(0xFF0D1214),
    onBackground = Color(0xFFE6EEEC),
    surface = Color(0xFF0D1214),
    onSurface = Color(0xFFE6EEEC),
    surfaceVariant = Color(0xFF182125),
    onSurfaceVariant = Color(0xFF9EAEA9),
    surfaceContainerLowest = Color(0xFF090D0F),
    surfaceContainerLow = Color(0xFF131A1D),
    surfaceContainer = Color(0xFF182125),
    surfaceContainerHigh = Color(0xFF202B30),
    surfaceContainerHighest = Color(0xFF28363C),
    outline = Color(0xFF46565B),
    outlineVariant = Color(0xFF273439),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF4C1B1A),
    onErrorContainer = Color(0xFFFCDAD7),
)

private val BaseTypography = Typography()
private val AppTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, fontFeatureSettings = "tnum"),
    displaySmall = BaseTypography.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp, fontFeatureSettings = "tnum"),
    headlineMedium = BaseTypography.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    headlineSmall = BaseTypography.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.15).sp, fontFeatureSettings = "tnum"),
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = BaseTypography.labelLarge.copy(fontWeight = FontWeight.Medium),
    labelMedium = BaseTypography.labelMedium.copy(fontWeight = FontWeight.Medium),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

internal fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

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
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    androidx.compose.material3.MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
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
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        description?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun HeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenTopBar(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) {
            Icon(AppIcons.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Back")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
internal fun SettingsGroupCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SurfaceCard(modifier = modifier) {
        SectionHeading(title)
        content()
    }
}

@Composable
internal fun SettingsActionRow(
    label: String,
    onClick: () -> Unit,
    showDivider: Boolean = true,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Icon(
                AppIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        if (showDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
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
    Card(
        modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall.tabular())
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun EmptyState(title: String, detail: String, modifier: Modifier = Modifier) {
    OutlinedCard(modifier, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun WarningNotice(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(AppIcons.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun FlushActionLink(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
    ) {
        Text(label)
        Spacer(Modifier.width(4.dp))
        Icon(
            AppIcons.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
    }
}

internal fun Modifier.readingWidth(): Modifier = fillMaxWidth().widthIn(max = 760.dp)

internal fun privateLabel(privateMode: Boolean, value: String, substitute: String): String =
    if (privateMode) substitute else value

@Composable
internal fun PrivateEditorNotice() {
    Text("To edit private details, turn off Privacy Mode explicitly in Settings.")
}
