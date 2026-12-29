package com.defang.launcher.ui.theme

import androidx.compose.foundation.border
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * [AlertDialog] in Defang's own colours. Material's default dialog background
 * is a lighter grey than any surface in the palette, and the subtle text
 * colour it uses for the body is too faint on it (3.6:1, WCAG AA needs 4.5:1).
 *
 * The outline separates the dialog from the equally dark page behind it.
 */
@Composable
fun DefangAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = Modifier.border(
            width = 1.dp,
            color = colors.onSurface.copy(alpha = 0.2f),
            shape = AlertDialogDefaults.shape,
        ),
        dismissButton = dismissButton,
        title = title,
        text = text,
        containerColor = colors.surface,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurface,
        tonalElevation = 0.dp,
    )
}
