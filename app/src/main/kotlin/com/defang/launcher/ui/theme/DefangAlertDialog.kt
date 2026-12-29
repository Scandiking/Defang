package com.defang.launcher.ui.theme

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider

/**
 * [AlertDialog] in Defang's own colours. Material's default dialog background
 * is a lighter grey than any surface in the palette, and the subtle text
 * colour it uses for the body is too faint on it (3.6:1, WCAG AA needs 4.5:1).
 *
 * The outline separates the dialog from the equally dark page behind it, and
 * the page is blurred and darkened so its text doesn't compete with the dialog.
 */
@Composable
fun DefangAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    BlurPage()
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            DimBackground()
            confirmButton()
        },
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

private const val DIM_AMOUNT = 0.8f
private val BLUR_RADIUS = 12.dp

/**
 * Blurs the page this is called from, until it leaves the composition. Done on
 * the page itself because many phones, Samsung included, don't support Android's
 * own blur behind windows. Needs Android 12; older versions only get the dimming.
 */
@Composable
private fun BlurPage() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val page = LocalView.current.rootView
    val radius = with(LocalDensity.current) { BLUR_RADIUS.toPx() }
    DisposableEffect(page, radius) {
        page.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        onDispose { page.setRenderEffect(null) }
    }
}

/** Darkens the page more than Android's default. Call from inside the dialog. */
@Composable
private fun DimBackground() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect { window.setDimAmount(DIM_AMOUNT) }
}
