package com.stepq.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType

/**
 * The app's text field: a short label above a rounded input box with a placeholder. The box's
 * border turns deep green and thicker while you type in it.
 *
 * (Named for the underline it used to have; every form uses it, so the name stays.)
 */
@Composable
fun UnderlineField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation? = null,
    placeholder: String? = null,
    /** Fixed text before the value that you can't delete, e.g. "@" for usernames. */
    prefix: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val hint = placeholder ?: defaultPlaceholder(label, password)
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.fillMaxWidth()) {
        Text(label, style = StepqType.SmallStrong, color = StepqColors.Ink)
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = StepqType.Body.copy(color = StepqColors.Ink),
            cursorBrush = SolidColor(StepqColors.Deep),
            visualTransformation = visualTransformation
                ?: if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(shape)
                        .background(StepqColors.White)
                        .border(if (focused) 2.dp else 1.dp, if (focused) StepqColors.Deep else StepqColors.Line, shape)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (prefix != null) Text(prefix, style = StepqType.Body, color = StepqColors.Muted)
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && hint != null) {
                            Text(hint, style = StepqType.Body, color = StepqColors.Muted.copy(alpha = 0.7f), maxLines = 1)
                        }
                        inner()
                    }
                    if (password) {
                        // Show / hide the password (eye icon).
                        Icon(
                            if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (shown) "Hide password" else "Show password",
                            tint = StepqColors.Muted,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { shown = !shown },
                        )
                    }
                }
            },
        )
    }
}

/** A placeholder for the common fields when the screen doesn't give one. */
internal fun defaultPlaceholder(label: String, password: Boolean): String? {
    val l = label.lowercase()
    return when {
        password && l.startsWith("confirm") -> "Type it again"
        password && (l.startsWith("create") || l.startsWith("new")) -> "Choose a password"
        password -> "Enter your password"
        "email" in l -> "name@example.com"
        l == "name" || l == "full name" -> "Your name"
        l == "username" -> "yourname"
        else -> null
    }
}
