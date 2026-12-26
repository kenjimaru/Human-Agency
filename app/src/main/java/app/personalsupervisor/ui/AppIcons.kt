package app.personalsupervisor.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal object AppIcons {
    val Mic: ImageVector by lazy {
        strokeIcon("Mic") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                curveTo(10.34f, 3f, 9f, 4.34f, 9f, 6f)
                verticalLineTo(11f)
                curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
                curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
                verticalLineTo(6f)
                curveTo(15f, 4.34f, 13.66f, 3f, 12f, 3f)
                close()
                moveTo(6f, 11f)
                curveTo(6f, 14.31f, 8.69f, 17f, 12f, 17f)
                curveTo(15.31f, 17f, 18f, 14.31f, 18f, 11f)
                moveTo(12f, 17f)
                verticalLineTo(21f)
                moveTo(9f, 21f)
                horizontalLineTo(15f)
            }
        }
    }

    val Send: ImageVector by lazy {
        strokeIcon("Send") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 12f)
                lineTo(20f, 4f)
                lineTo(15f, 20f)
                lineTo(11f, 13f)
                close()
                moveTo(11f, 13f)
                lineTo(20f, 4f)
            }
        }
    }

    val Sync: ImageVector by lazy {
        strokeIcon("Sync") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20f, 11f)
                arcTo(8f, 8f, 0f, false, false, 5.5f, 6.5f)
                moveTo(4f, 13f)
                arcTo(8f, 8f, 0f, false, false, 18.5f, 17.5f)
                moveTo(5f, 3f)
                verticalLineTo(7f)
                horizontalLineTo(9f)
                moveTo(19f, 21f)
                verticalLineTo(17f)
                horizontalLineTo(15f)
            }
        }
    }

    val Timeline: ImageVector by lazy {
        strokeIcon("Timeline") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, true, false, 12f, 21f)
                arcTo(9f, 9f, 0f, true, false, 12f, 3f)
                moveTo(12f, 7f)
                verticalLineTo(12f)
                lineTo(15.5f, 14f)
            }
        }
    }

    val CommandCenter: ImageVector by lazy {
        strokeIcon("CommandCenter") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                lineTo(20f, 12f)
                lineTo(12f, 21f)
                lineTo(4f, 12f)
                close()
                moveTo(12f, 9f)
                lineTo(15f, 12f)
                lineTo(12f, 15f)
                lineTo(9f, 12f)
                close()
            }
        }
    }

    val DailyPlan: ImageVector by lazy {
        strokeIcon("DailyPlan") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 6f)
                horizontalLineTo(20f)
                verticalLineTo(20f)
                horizontalLineTo(4f)
                close()
                moveTo(8f, 3f)
                verticalLineTo(7f)
                moveTo(16f, 3f)
                verticalLineTo(7f)
                moveTo(4f, 10f)
                horizontalLineTo(20f)
                moveTo(8f, 14f)
                horizontalLineTo(12f)
                moveTo(8f, 17f)
                horizontalLineTo(15f)
            }
        }
    }

    val Tasks: ImageVector by lazy {
        strokeIcon("Tasks") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 7f)
                lineTo(6.5f, 9.5f)
                lineTo(10f, 5f)
                moveTo(13f, 7f)
                horizontalLineTo(20f)
                moveTo(4f, 13f)
                lineTo(6.5f, 15.5f)
                lineTo(10f, 11f)
                moveTo(13f, 13f)
                horizontalLineTo(20f)
                moveTo(13f, 19f)
                horizontalLineTo(20f)
            }
        }
    }

    val ActivityHistory: ImageVector by lazy {
        strokeIcon("ActivityHistory") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 4f)
                arcTo(8f, 8f, 0f, true, true, 4f, 12f)
                moveTo(4f, 7f)
                verticalLineTo(12f)
                horizontalLineTo(8.5f)
                moveTo(12f, 8f)
                verticalLineTo(12.5f)
                lineTo(15f, 14.5f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(4f, 12f)
                horizontalLineTo(20f)
                moveTo(4f, 17f)
                horizontalLineTo(20f)
                moveTo(9f, 5f)
                verticalLineTo(9f)
                moveTo(15f, 10f)
                verticalLineTo(14f)
                moveTo(10f, 15f)
                verticalLineTo(19f)
            }
        }
    }

    val Play: ImageVector by lazy {
        strokeIcon("Play") {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.NonZero,
            ) {
                moveTo(7f, 5f)
                lineTo(19f, 12f)
                lineTo(7f, 19f)
                close()
            }
        }
    }

    val Stop: ImageVector by lazy {
        strokeIcon("Stop") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 6f)
                horizontalLineTo(18f)
                verticalLineTo(18f)
                horizontalLineTo(6f)
                close()
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        strokeIcon("ArrowBack") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(19f, 12f)
                horizontalLineTo(5f)
                moveTo(11f, 6f)
                lineTo(5f, 12f)
                lineTo(11f, 18f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(12f)
                curveTo(19f, 16.5f, 16f, 19.8f, 12f, 21f)
                curveTo(8f, 19.8f, 5f, 16.5f, 5f, 12f)
                verticalLineTo(6f)
                close()
            }
        }
    }

    val Target: ImageVector by lazy {
        strokeIcon("Target") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 4f)
                arcTo(8f, 8f, 0f, true, true, 11.9f, 4f)
                moveTo(12f, 8.5f)
                arcTo(3.5f, 3.5f, 0f, true, true, 11.9f, 8.5f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(19f, 12f)
                arcTo(7f, 7f, 0f, true, true, 17f, 7f)
                moveTo(17f, 3.5f)
                verticalLineTo(7f)
                horizontalLineTo(13.5f)
            }
        }
    }

    val Export: ImageVector by lazy {
        strokeIcon("Export") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 15f)
                verticalLineTo(4f)
                moveTo(8f, 8f)
                lineTo(12f, 4f)
                lineTo(16f, 8f)
                moveTo(5f, 15f)
                verticalLineTo(19f)
                horizontalLineTo(19f)
                verticalLineTo(15f)
            }
        }
    }

    val Habits: ImageVector by lazy {
        strokeIcon("Habits") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20f, 12f)
                arcTo(8f, 8f, 0f, true, true, 4f, 12f)
                arcTo(8f, 8f, 0f, true, true, 20f, 12f)
                moveTo(8.5f, 12.2f)
                lineTo(10.8f, 14.5f)
                lineTo(15.5f, 9.8f)
            }
        }
    }

    val Maintenance: ImageVector by lazy {
        strokeIcon("Maintenance") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(14.7f, 6.3f)
                arcTo(3.5f, 3.5f, 0f, false, false, 10f, 10.7f)
                lineTo(4.5f, 16.2f)
                arcTo(1.5f, 1.5f, 0f, false, false, 6.6f, 18.3f)
                lineTo(12.1f, 12.8f)
                arcTo(3.5f, 3.5f, 0f, false, false, 16.5f, 8.1f)
                lineTo(14.2f, 10.4f)
                lineTo(12.4f, 8.6f)
                close()
            }
        }
    }

    val Warning: ImageVector by lazy {
        strokeIcon("Warning") {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 4f)
                lineTo(20f, 19f)
                horizontalLineTo(4f)
                close()
                moveTo(12f, 10f)
                verticalLineTo(13.5f)
                moveTo(12f, 16.5f)
                verticalLineTo(16.7f)
            }
        }
    }

    private inline fun strokeIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()
}
