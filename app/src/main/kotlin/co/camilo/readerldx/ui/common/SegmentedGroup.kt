package co.camilo.readerldx.ui.common

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Font scale at which rows stack their controls beneath the text and swatch rows become lists. */
const val LargeFontScale = 1.5f

/** Space between rows of one segmented group. */
val SegmentedRowGap = 2.dp

/** Space between consecutive segmented groups. */
val SegmentedGroupGap = 24.dp

private val SegmentedInnerCorner = CornerSize(4.dp)

/** Outer corners follow the theme's large shape; inner corners stay tight so rows read as one group. */
@Composable
fun segmentedRowShape(index: Int, count: Int): Shape {
    val outer = MaterialTheme.shapes.large
    return RoundedCornerShape(
        topStart = if (index == 0) outer.topStart else SegmentedInnerCorner,
        topEnd = if (index == 0) outer.topEnd else SegmentedInnerCorner,
        bottomEnd = if (index == count - 1) outer.bottomEnd else SegmentedInnerCorner,
        bottomStart = if (index == count - 1) outer.bottomStart else SegmentedInnerCorner,
    )
}

/** Section label above a segmented group. */
@Composable
fun SegmentedSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = SegmentedGroupGap, bottom = 8.dp))
}

/**
 * One opaque content-layer segment. Pass the row's accessible action (selectable, toggleable,
 * clickable) as [rowModifier] so the whole row is a single control and its ripple follows the shape.
 */
@Composable
fun SegmentedRow(
    index: Int,
    count: Int,
    title: String,
    modifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
    icon: ImageVector? = null,
    supporting: String? = null,
    stackTrailing: Boolean = false,
    titleStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    /** Overrides the row's minimum height (56 dp, 72 dp with a supporting line), for dense lists in sheets. */
    minHeight: Dp? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else SegmentedRowGap),
        shape = segmentedRowShape(index, count),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            rowModifier.fillMaxWidth().heightIn(min = minHeight ?: if (supporting == null) 56.dp else 72.dp)
                .padding(start = 16.dp, end = if (trailing == null) 16.dp else 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            leading?.invoke()
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(title, style = titleStyle)
                if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Large text keeps the full row width for the title; the controls move beneath it.
                if (stackTrailing && trailing != null) Row(Modifier.align(Alignment.End), content = trailing)
            }
            if (!stackTrailing) trailing?.invoke(this)
        }
    }
}

/**
 * A text field as one segment of a group, the way a grouped form lists it: the label at the start, what is
 * typed after it, no outline or underline. The fill is `surfaceContainerLowest` (white in light, deepest in
 * dark) so the row reads as a field on a glass sheet in both themes; focus turns it `surfaceContainerHighest`.
 * At large text the label goes above the value so neither is squeezed.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fill by animateColorAsState(
        if (focused) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLowest,
        MaterialTheme.motionScheme.fastEffectsSpec(), label = "field fill",
    )
    val stacked = LocalDensity.current.fontScale >= LargeFontScale
    // The field keeps its own cursor so that, on leaving it, the cursor goes back to the start and a long
    // value (an address) shows its beginning instead of staying scrolled to its end.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = field.copy(text = value, selection = TextRange(value.length))
    LaunchedEffect(focused) { if (!focused) field = field.copy(selection = TextRange.Zero) }
    val text = @Composable { m: Modifier ->
        BasicTextField(
            field, { field = it; if (it.text != value) onValueChange(it.text) }, m.focusRequester(focusRequester).semantics { contentDescription = label },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            singleLine = true, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            interactionSource = interaction, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder != null) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
    }
    Surface(
        modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else SegmentedRowGap),
        shape = segmentedRowShape(index, count), color = fill,
    ) {
        // A tap anywhere on the row, the label included, puts the cursor in the field.
        val row = Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, indication = null) { focusRequester.requestFocus() }
            .heightIn(min = 56.dp).padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp)
        if (stacked) Column(row.padding(vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) { text(Modifier.weight(1f)); trailing?.invoke() }
        } else Row(row, verticalAlignment = Alignment.CenterVertically) {
            // In sp, so the column widens with the text size and the labels stay on one line.
            Text(label, Modifier.width(with(LocalDensity.current) { FieldLabelWidth.toDp() }), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            text(Modifier.weight(1f))
            trailing?.invoke()
        }
    }
}

/** Width of a field row's label column: fits "Username" and "Password" in the body style. */
private val FieldLabelWidth = 96.sp
