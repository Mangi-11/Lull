package io.github.mangi.lull.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** 与 X 界面一致的单色线性图标，避免引入庞大的图标库依赖。 */
object SettingsIcons {
    private val StrokeInk = SolidColor(Color.Black)

    private fun outlineIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = StrokeInk,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()

    val ArrowBack: ImageVector by lazy {
        outlineIcon("ArrowBack") {
            moveTo(19f, 12f)
            lineTo(5f, 12f)
            moveTo(11f, 6f)
            lineTo(5f, 12f)
            lineTo(11f, 18f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        outlineIcon("ChevronRight") {
            moveTo(9f, 6f)
            lineTo(15f, 12f)
            lineTo(9f, 18f)
        }
    }

    val ShieldFilter: ImageVector by lazy {
        outlineIcon("ShieldFilter") {
            moveTo(12f, 3f)
            lineTo(5f, 6f)
            verticalLineTo(11.5f)
            curveTo(5f, 16.2f, 8f, 19.7f, 12f, 21f)
            curveTo(16f, 19.7f, 19f, 16.2f, 19f, 11.5f)
            verticalLineTo(6f)
            close()
            moveTo(9.5f, 12f)
            lineTo(11.2f, 13.7f)
            lineTo(14.8f, 10.1f)
        }
    }

    val Sparkle: ImageVector by lazy {
        outlineIcon("Sparkle") {
            moveTo(12f, 3f)
            lineTo(14.1f, 9.4f)
            lineTo(20.5f, 11.5f)
            lineTo(14.1f, 13.6f)
            lineTo(12f, 20f)
            lineTo(9.9f, 13.6f)
            lineTo(3.5f, 11.5f)
            lineTo(9.9f, 9.4f)
            close()
        }
    }

    val VerifiedBadge: ImageVector by lazy {
        outlineIcon("VerifiedBadge") {
            moveTo(12f, 3f)
            lineTo(14.3f, 4.6f)
            lineTo(17.1f, 4.5f)
            lineTo(18.2f, 7.1f)
            lineTo(20.4f, 8.9f)
            lineTo(19.9f, 11.7f)
            lineTo(20.4f, 14.5f)
            lineTo(18.2f, 16.3f)
            lineTo(17.1f, 18.9f)
            lineTo(14.3f, 18.8f)
            lineTo(12f, 20.4f)
            lineTo(9.7f, 18.8f)
            lineTo(6.9f, 18.9f)
            lineTo(5.8f, 16.3f)
            lineTo(3.6f, 14.5f)
            lineTo(4.1f, 11.7f)
            lineTo(3.6f, 8.9f)
            lineTo(5.8f, 7.1f)
            lineTo(6.9f, 4.5f)
            lineTo(9.7f, 4.6f)
            close()
            moveTo(9.2f, 12f)
            lineTo(11f, 13.8f)
            lineTo(14.8f, 10f)
        }
    }

    val Translate: ImageVector by lazy {
        outlineIcon("Translate") {
            moveTo(4f, 6f)
            lineTo(12f, 6f)
            moveTo(8f, 4f)
            lineTo(8f, 6f)
            moveTo(10.5f, 6f)
            curveTo(10f, 9.8f, 7.5f, 12.6f, 4.5f, 14.2f)
            moveTo(6f, 9f)
            curveTo(7.2f, 11f, 9f, 12.8f, 11.2f, 14f)
            moveTo(13f, 19f)
            lineTo(16.5f, 10f)
            lineTo(20f, 19f)
            moveTo(14.2f, 16.2f)
            lineTo(18.8f, 16.2f)
        }
    }

    val Sidebar: ImageVector by lazy {
        outlineIcon("Sidebar") {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            verticalLineTo(19f)
            horizontalLineTo(4f)
            close()
            moveTo(9.5f, 5f)
            verticalLineTo(19f)
        }
    }

    val Sliders: ImageVector by lazy {
        outlineIcon("Sliders") {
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
            moveTo(11f, 15f)
            verticalLineTo(19f)
        }
    }

    val BottomBar: ImageVector by lazy {
        outlineIcon("BottomBar") {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            verticalLineTo(19f)
            horizontalLineTo(4f)
            close()
            moveTo(4f, 14.5f)
            horizontalLineTo(20f)
            moveTo(9.3f, 14.5f)
            verticalLineTo(19f)
            moveTo(14.7f, 14.5f)
            verticalLineTo(19f)
        }
    }

    val Person: ImageVector by lazy {
        outlineIcon("Person") {
            moveTo(12f, 11.5f)
            arcTo(3.5f, 3.5f, 0f, true, true, 12f, 4.5f)
            arcTo(3.5f, 3.5f, 0f, true, true, 12f, 11.5f)
            moveTo(5.5f, 19.5f)
            curveTo(5.5f, 16.2f, 8.4f, 14f, 12f, 14f)
            curveTo(15.6f, 14f, 18.5f, 16.2f, 18.5f, 19.5f)
        }
    }

    val Lock: ImageVector by lazy {
        outlineIcon("Lock") {
            moveTo(6f, 11f)
            horizontalLineTo(18f)
            verticalLineTo(19.5f)
            horizontalLineTo(6f)
            close()
            moveTo(8.5f, 11f)
            verticalLineTo(8f)
            curveTo(8.5f, 6.1f, 10.1f, 4.5f, 12f, 4.5f)
            curveTo(13.9f, 4.5f, 15.5f, 6.1f, 15.5f, 8f)
            verticalLineTo(11f)
        }
    }

    val Bell: ImageVector by lazy {
        outlineIcon("Bell") {
            moveTo(18f, 15.5f)
            lineTo(17f, 14f)
            verticalLineTo(10f)
            curveTo(17f, 7.2f, 14.8f, 5f, 12f, 5f)
            curveTo(9.2f, 5f, 7f, 7.2f, 7f, 10f)
            verticalLineTo(14f)
            lineTo(6f, 15.5f)
            horizontalLineTo(18f)
            close()
            moveTo(10f, 18f)
            curveTo(10.4f, 19f, 11.1f, 19.5f, 12f, 19.5f)
            curveTo(12.9f, 19.5f, 13.6f, 19f, 14f, 18f)
        }
    }

    val Money: ImageVector by lazy {
        outlineIcon("Money") {
            moveTo(12f, 3.5f)
            verticalLineTo(20.5f)
            moveTo(15.5f, 7.5f)
            curveTo(15.5f, 6f, 13.9f, 5f, 12f, 5f)
            curveTo(9.8f, 5f, 8.5f, 6.1f, 8.5f, 7.8f)
            curveTo(8.5f, 9.6f, 10f, 10.4f, 12.2f, 11.2f)
            curveTo(14.5f, 12f, 16f, 13f, 16f, 15f)
            curveTo(16f, 17f, 14.3f, 18.5f, 12f, 18.5f)
            curveTo(9.8f, 18.5f, 8.3f, 17.5f, 8f, 16f)
        }
    }

    val Phone: ImageVector by lazy {
        outlineIcon("Phone") {
            moveTo(6.5f, 4.5f)
            lineTo(9.5f, 4.5f)
            lineTo(10.8f, 8.2f)
            lineTo(8.8f, 9.6f)
            curveTo(9.8f, 11.8f, 12.2f, 14.2f, 14.4f, 15.2f)
            lineTo(15.8f, 13.2f)
            lineTo(19.5f, 14.5f)
            verticalLineTo(17.5f)
            curveTo(19.5f, 18.6f, 18.6f, 19.5f, 17.5f, 19.5f)
            curveTo(10.5f, 19.5f, 4.5f, 13.5f, 4.5f, 6.5f)
            curveTo(4.5f, 5.4f, 5.4f, 4.5f, 6.5f, 4.5f)
            close()
        }
    }

    val Group: ImageVector by lazy {
        outlineIcon("Group") {
            moveTo(9f, 11f)
            arcTo(3f, 3f, 0f, true, true, 9f, 5f)
            arcTo(3f, 3f, 0f, true, true, 9f, 11f)
            moveTo(3.5f, 18.5f)
            curveTo(3.5f, 15.8f, 6f, 14f, 9f, 14f)
            curveTo(12f, 14f, 14.5f, 15.8f, 14.5f, 18.5f)
            moveTo(15.5f, 6f)
            curveTo(17f, 6.2f, 18f, 7.4f, 18f, 8.8f)
            curveTo(18f, 10.2f, 17f, 11.3f, 15.5f, 11.5f)
            moveTo(16.5f, 14.3f)
            curveTo(18.8f, 14.8f, 20.5f, 16.4f, 20.5f, 18.5f)
        }
    }

    val Bookmark: ImageVector by lazy {
        outlineIcon("Bookmark") {
            moveTo(6.5f, 4.5f)
            horizontalLineTo(17.5f)
            verticalLineTo(19.5f)
            lineTo(12f, 15.8f)
            lineTo(6.5f, 19.5f)
            close()
        }
    }

    val ListDoc: ImageVector by lazy {
        outlineIcon("ListDoc") {
            moveTo(5.5f, 4.5f)
            horizontalLineTo(18.5f)
            verticalLineTo(19.5f)
            horizontalLineTo(5.5f)
            close()
            moveTo(9f, 9f)
            horizontalLineTo(15f)
            moveTo(9f, 12.5f)
            horizontalLineTo(15f)
            moveTo(9f, 16f)
            horizontalLineTo(12.5f)
        }
    }

    val MicSpaces: ImageVector by lazy {
        outlineIcon("MicSpaces") {
            moveTo(12f, 15f)
            curveTo(10.1f, 15f, 8.5f, 13.4f, 8.5f, 11.5f)
            verticalLineTo(7.5f)
            curveTo(8.5f, 5.6f, 10.1f, 4f, 12f, 4f)
            curveTo(13.9f, 4f, 15.5f, 5.6f, 15.5f, 7.5f)
            verticalLineTo(11.5f)
            curveTo(15.5f, 13.4f, 13.9f, 15f, 12f, 15f)
            close()
            moveTo(6f, 11.5f)
            curveTo(6f, 14.8f, 8.7f, 17.5f, 12f, 17.5f)
            curveTo(15.3f, 17.5f, 18f, 14.8f, 18f, 11.5f)
            moveTo(12f, 17.5f)
            verticalLineTo(20.5f)
        }
    }

    val Rocket: ImageVector by lazy {
        outlineIcon("Rocket") {
            moveTo(14.5f, 4.5f)
            curveTo(17.5f, 4.5f, 19.5f, 4.5f, 19.5f, 4.5f)
            curveTo(19.5f, 4.5f, 19.5f, 6.5f, 19.5f, 9.5f)
            curveTo(19.5f, 13f, 15.5f, 16f, 12f, 17.5f)
            lineTo(6.5f, 12f)
            curveTo(8f, 8.5f, 11f, 4.5f, 14.5f, 4.5f)
            close()
            moveTo(6.5f, 12f)
            lineTo(4.5f, 15.5f)
            lineTo(8.5f, 19.5f)
            lineTo(12f, 17.5f)
        }
    }

    val Search: ImageVector by lazy {
        outlineIcon("Search") {
            moveTo(11f, 17.5f)
            arcTo(6.5f, 6.5f, 0f, true, true, 11f, 4.5f)
            arcTo(6.5f, 6.5f, 0f, true, true, 11f, 17.5f)
            moveTo(15.8f, 15.8f)
            lineTo(20f, 20f)
        }
    }

    val Chat: ImageVector by lazy {
        outlineIcon("Chat") {
            moveTo(12f, 4.5f)
            curveTo(7.6f, 4.5f, 4f, 7.6f, 4f, 11.5f)
            curveTo(4f, 13.5f, 5f, 15.3f, 6.5f, 16.5f)
            lineTo(5.5f, 20f)
            lineTo(9.3f, 18.2f)
            curveTo(10.2f, 18.4f, 11.1f, 18.5f, 12f, 18.5f)
            curveTo(16.4f, 18.5f, 20f, 15.4f, 20f, 11.5f)
            curveTo(20f, 7.6f, 16.4f, 4.5f, 12f, 4.5f)
            close()
        }
    }

    val Grok: ImageVector by lazy {
        outlineIcon("Grok") {
            moveTo(12f, 19.5f)
            arcTo(7.5f, 7.5f, 0f, true, true, 12f, 4.5f)
            arcTo(7.5f, 7.5f, 0f, true, true, 12f, 19.5f)
            moveTo(6.5f, 17.5f)
            lineTo(17.5f, 6.5f)
        }
    }

    val HelpCircle: ImageVector by lazy {
        outlineIcon("HelpCircle") {
            moveTo(12f, 20f)
            arcTo(8f, 8f, 0f, true, true, 12f, 4f)
            arcTo(8f, 8f, 0f, true, true, 12f, 20f)
            moveTo(9.8f, 9.5f)
            curveTo(9.8f, 8.2f, 10.8f, 7.4f, 12f, 7.4f)
            curveTo(13.3f, 7.4f, 14.2f, 8.2f, 14.2f, 9.3f)
            curveTo(14.2f, 10.5f, 12.8f, 11f, 12f, 11.8f)
            verticalLineTo(13f)
            moveTo(12f, 16f)
            lineTo(12f, 16.2f)
        }
    }

    val Timeline: ImageVector by lazy {
        outlineIcon("Timeline") {
            moveTo(4.5f, 6f)
            horizontalLineTo(19.5f)
            verticalLineTo(18f)
            horizontalLineTo(4.5f)
            close()
            moveTo(4.5f, 10.5f)
            horizontalLineTo(19.5f)
            moveTo(8f, 14.2f)
            horizontalLineTo(14f)
        }
    }

    val Accessibility: ImageVector by lazy {
        outlineIcon("Accessibility") {
            moveTo(12f, 20f)
            arcTo(8f, 8f, 0f, true, true, 12f, 4f)
            arcTo(8f, 8f, 0f, true, true, 12f, 20f)
            moveTo(12f, 8.5f)
            lineTo(12f, 8.7f)
            moveTo(8.5f, 11.2f)
            horizontalLineTo(15.5f)
            moveTo(12f, 11.2f)
            verticalLineTo(14f)
            lineTo(10f, 16.8f)
            moveTo(12f, 14f)
            lineTo(14f, 16.8f)
        }
    }

    val Globe: ImageVector by lazy {
        outlineIcon("Globe") {
            moveTo(12f, 20f)
            arcTo(8f, 8f, 0f, true, true, 12f, 4f)
            arcTo(8f, 8f, 0f, true, true, 12f, 20f)
            moveTo(4.5f, 12f)
            horizontalLineTo(19.5f)
            moveTo(12f, 4f)
            curveTo(9.5f, 7f, 9.5f, 17f, 12f, 20f)
            curveTo(14.5f, 17f, 14.5f, 7f, 12f, 4f)
        }
    }

    val Appearance: ImageVector by lazy {
        outlineIcon("Appearance") {
            moveTo(12f, 16.5f)
            arcTo(4.5f, 4.5f, 0f, true, true, 12f, 7.5f)
            arcTo(4.5f, 4.5f, 0f, true, true, 12f, 16.5f)
            moveTo(12f, 3.5f)
            verticalLineTo(5f)
            moveTo(12f, 19f)
            verticalLineTo(20.5f)
            moveTo(3.5f, 12f)
            horizontalLineTo(5f)
            moveTo(19f, 12f)
            horizontalLineTo(20.5f)
            moveTo(6f, 6f)
            lineTo(7.1f, 7.1f)
            moveTo(16.9f, 16.9f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(16.9f, 7.1f)
            moveTo(7.1f, 16.9f)
            lineTo(6f, 18f)
        }
    }

    val Storage: ImageVector by lazy {
        outlineIcon("Storage") {
            moveTo(5f, 7f)
            horizontalLineTo(19f)
            verticalLineTo(11f)
            horizontalLineTo(5f)
            close()
            moveTo(5f, 13f)
            horizontalLineTo(19f)
            verticalLineTo(17f)
            horizontalLineTo(5f)
            close()
            moveTo(8f, 9f)
            horizontalLineTo(8.2f)
            moveTo(8f, 15f)
            horizontalLineTo(8.2f)
        }
    }

    val Bot: ImageVector by lazy {
        outlineIcon("Bot") {
            moveTo(12f, 20f)
            arcTo(8f, 8f, 0f, true, true, 12f, 4f)
            arcTo(8f, 8f, 0f, true, true, 12f, 20f)
            moveTo(9.5f, 10f)
            verticalLineTo(13.5f)
            moveTo(14.5f, 10f)
            verticalLineTo(13.5f)
        }
    }

    val MoreDots: ImageVector by lazy {
        outlineIcon("MoreDots") {
            moveTo(12f, 20f)
            arcTo(8f, 8f, 0f, true, true, 12f, 4f)
            arcTo(8f, 8f, 0f, true, true, 12f, 20f)
            moveTo(8.5f, 12f)
            horizontalLineTo(8.7f)
            moveTo(12f, 12f)
            horizontalLineTo(12.2f)
            moveTo(15.5f, 12f)
            horizontalLineTo(15.7f)
        }
    }

    val CodeRepo: ImageVector by lazy {
        outlineIcon("CodeRepo") {
            moveTo(8.5f, 8f)
            lineTo(4.5f, 12f)
            lineTo(8.5f, 16f)
            moveTo(15.5f, 8f)
            lineTo(19.5f, 12f)
            lineTo(15.5f, 16f)
            moveTo(13.5f, 5.5f)
            lineTo(10.5f, 18.5f)
        }
    }

    val ImageCard: ImageVector by lazy {
        outlineIcon("ImageCard") {
            moveTo(4.5f, 5.5f)
            horizontalLineTo(19.5f)
            verticalLineTo(18.5f)
            horizontalLineTo(4.5f)
            close()
            moveTo(9f, 10.5f)
            arcTo(1.2f, 1.2f, 0f, true, true, 9f, 8.1f)
            arcTo(1.2f, 1.2f, 0f, true, true, 9f, 10.5f)
            moveTo(5f, 16.5f)
            lineTo(10f, 12.2f)
            lineTo(13.2f, 15f)
            lineTo(15.8f, 12.6f)
            lineTo(19f, 16f)
        }
    }

    val Download: ImageVector by lazy {
        outlineIcon("Download") {
            moveTo(12f, 4.5f)
            verticalLineTo(15f)
            moveTo(7.5f, 10.8f)
            lineTo(12f, 15.3f)
            lineTo(16.5f, 10.8f)
            moveTo(5f, 18.5f)
            horizontalLineTo(19f)
        }
    }
}
