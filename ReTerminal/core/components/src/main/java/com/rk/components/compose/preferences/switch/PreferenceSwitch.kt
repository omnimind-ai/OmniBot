package com.rk.components.compose.preferences.switch

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import com.rk.components.compose.glass.LocalOmniGlass
import com.rk.components.compose.glass.OmniRowIndication
import com.rk.components.compose.preferences.base.PreferenceTemplate

/** One switch action for the full row, with optional dragging on the thumb. */
@Composable
fun PreferenceSwitch(
    checked: Boolean,
    label: String,
    description: String,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val toggle: (Boolean) -> Unit = { value ->
        if (enabled && value != checked) {
            view.performHapticFeedback(
                if (value) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.CLOCK_TICK,
            )
            onCheckedChange(value)
        }
    }
    // Over glass a ripple would pool at the row's corners and distort it; the row still answers a
    // tap with the main app's faint splash and highlight.
    val indication = if (LocalOmniGlass.current.enabled) {
        OmniRowIndication(MaterialTheme.colorScheme.primary)
    } else ripple()
    PreferenceTemplate(
        modifier = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            indication = indication,
            interactionSource = interactionSource,
            onValueChange = toggle,
        ),
        title = { Text(label) },
        description = { Text(description) },
        endWidget = {
            OmniSwitch(
                checked = checked,
                onCheckedChange = toggle,
                enabled = enabled,
                interactionSource = interactionSource,
            )
        },
        enabled = enabled,
    )
}
