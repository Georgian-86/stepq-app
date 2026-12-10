package com.stepq.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.stepq.app.ui.theme.StepqColors

/**
 * The back arrow at the top of a page, drawn so the arrow itself lines up with the page's
 * text below it rather than sitting inside the button's padding. The 48dp tap area stays.
 */
@Composable
fun BackArrow(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = StepqColors.Ink,
    chevron: Boolean = false,
) {
    val icon: ImageVector = if (chevron) Icons.AutoMirrored.Filled.ArrowBackIos else Icons.AutoMirrored.Outlined.ArrowBack
    // The 48dp button puts the 24dp icon 12dp in, and the glyph has its own margin inside the icon.
    val inset: Dp = if (chevron) 12.dp else 15.dp
    IconButton(onClick = onBack, modifier = modifier.pullStart(inset)) {
        Icon(icon, contentDescription = "Back", tint = tint)
    }
}

/**
 * Pulls a padded control (icon or text button) [by] towards the start edge, so what it draws
 * lines up with the text around it. Its touch area is unchanged.
 */
@Composable
fun Modifier.pullStart(by: Dp): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val shift = by.roundToPx()
        layout((placeable.width - shift).coerceAtLeast(0), placeable.height) {
            placeable.place(if (rtl) 0 else -shift, 0)
        }
    }
}

/** Like [pullStart], towards the end edge: for a text button set against the right margin. */
@Composable
fun Modifier.pullEnd(by: Dp): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val shift = by.roundToPx()
        layout((placeable.width - shift).coerceAtLeast(0), placeable.height) {
            placeable.place(if (rtl) -shift else 0, 0)
        }
    }
}

/**
 * The top of a full-screen page: the back arrow with the page's title right beside it, on the
 * same line. Without [onBack] the title sits alone on that line, at the same height.
 */
@Composable
fun PageHeader(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    chevron: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            BackArrow(onBack, chevron = chevron)
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(4.dp))
        }
        androidx.compose.material3.Text(
            title,
            style = com.stepq.app.ui.theme.StepqType.Title,
            color = StepqColors.Ink,
            modifier = androidx.compose.ui.Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** The close (✕) button at the top right of a page, its glyph lined up with the right margin. */
@Composable
fun CloseButton(onClose: () -> Unit, modifier: Modifier = Modifier, tint: Color = StepqColors.Ink) {
    IconButton(onClick = onClose, modifier = modifier.pullEnd(12.dp)) {
        Icon(androidx.compose.material.icons.Icons.Outlined.Close, contentDescription = "Close", tint = tint)
    }
}
