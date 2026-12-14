package co.camilo.readerldx.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** One menu item: label, leading icon (optionally tinted, e.g. a color swatch), action. */
data class MenuAction(val label: String, val icon: ImageVector, val tint: Color? = null, val destructive: Boolean = false, val onClick: () -> Unit)

/** A quiet "more" button for secondary or destructive row actions, so they don't outweigh the content. */
@Composable
fun OverflowMenu(
    description: String, actions: List<MenuAction>,
    /** Optional content above the items (e.g. a row of color swatches); it gets a callback that closes the menu. */
    top: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.MoreVert, description, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        // Flat, no drop shadow: the control layer never casts shadows on content.
        DropdownMenu(
            open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 0.dp, shadowElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f)),
        ) {
            top?.let {
                it { open = false }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            }
            actions.forEach { a ->
                val error = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(a.label, color = if (a.destructive) error else Color.Unspecified) },
                    leadingIcon = { Icon(a.icon, null, tint = a.tint ?: if (a.destructive) error else LocalContentColor.current) },
                    onClick = { open = false; a.onClick() },
                )
            }
        }
    }
}
