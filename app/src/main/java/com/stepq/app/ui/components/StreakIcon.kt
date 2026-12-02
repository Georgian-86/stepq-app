package com.stepq.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * StepQ's streak mark: a runner mid-stride with speed lines behind them. Used wherever a streak
 * is shown, in place of a flame. Tinted like any other icon.
 */
val StreakRunner: ImageVector by lazy {
    ImageVector.Builder("StreakRunner", 24.dp, 24.dp, 24f, 24f).apply {
        val ink = SolidColor(Color.Black)
        // Head.
        path(fill = ink) {
            moveTo(18.8f, 4.2f)
            arcToRelative(2.3f, 2.3f, 0f, true, true, -4.6f, 0f)
            arcToRelative(2.3f, 2.3f, 0f, true, true, 4.6f, 0f)
            close()
        }
        // Body, arms and legs.
        path(stroke = ink, strokeLineWidth = 2.5f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(14.4f, 7.7f); lineTo(11.8f, 12.8f)
            moveTo(14.1f, 8.4f); lineTo(16.9f, 10.6f); lineTo(19.8f, 9.6f)
            moveTo(13.9f, 8.5f); lineTo(10.9f, 9f); lineTo(9.7f, 11.6f)
            moveTo(11.8f, 12.8f); lineTo(15.6f, 14.9f); lineTo(15.1f, 20.2f); lineTo(17f, 20.4f)
            moveTo(11.8f, 12.8f); lineTo(9.7f, 16.6f); lineTo(5.4f, 17.4f)
        }
        // Speed lines.
        path(stroke = ink, strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round) {
            moveTo(4.2f, 7f); lineTo(9.4f, 7f)
            moveTo(1.8f, 10.2f); lineTo(7.2f, 10.2f)
            moveTo(3f, 13.4f); lineTo(8.2f, 13.4f)
        }
    }.build()
}

/** The runner followed by [text]: "🏃 12", "🏃 12 · shared today". */
@Composable
fun StreakText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, iconSize: Dp = 16.dp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(StreakRunner, contentDescription = null, tint = color, modifier = Modifier.size(iconSize))
        Spacer(Modifier.width(3.dp))
        Text(text, style = style, color = color, modifier = Modifier.weight(1f, fill = false))
    }
}
