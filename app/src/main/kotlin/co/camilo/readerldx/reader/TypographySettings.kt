package co.camilo.readerldx.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.camilo.readerldx.R
import co.camilo.readerldx.book.Orientation
import co.camilo.readerldx.book.ProgressMode
import co.camilo.readerldx.book.ReaderThemeChoice
import co.camilo.readerldx.render.LineSpacing
import co.camilo.readerldx.render.PageMargins
import co.camilo.readerldx.render.ReaderFont
import co.camilo.readerldx.render.ReaderFonts
import co.camilo.readerldx.render.ReaderStyle
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.LargeFontScale
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import co.camilo.readerldx.ui.common.bleed
import co.camilo.readerldx.ui.common.conceal
import co.camilo.readerldx.ui.common.reveal

/** The Aa panel. Options are segmented groups inside the frosted sheet. */
@Composable
fun ColumnScope.TypographySettings(controller: ReaderController) {
    val settings = controller.settings
    val style = controller.style
    fun update(next: ReaderStyle) = controller.updateStyle(next)

    // The sheet's top bar carries the title.
    ThemePicker(settings.readerTheme, settings::updateReaderTheme)

    // Size.
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val sizes = ReaderStyle.FontSizes
        val i = sizes.indexOfFirst { it >= style.fontSize }.takeIf { it >= 0 } ?: sizes.lastIndex
        OutlinedIconButton(onClick = { update(style.copy(fontSize = sizes[(i - 1).coerceAtLeast(0)])) }, shapes = IconButtonDefaults.shapes(), enabled = i > 0, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Remove, stringResource(R.string.smaller_text))
        }
        Text(
            stringResource(R.string.text_size_value, style.fontSize.toInt()), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
        )
        OutlinedIconButton(onClick = { update(style.copy(fontSize = sizes[(i + 1).coerceAtMost(sizes.lastIndex)])) }, shapes = IconButtonDefaults.shapes(), enabled = i < sizes.lastIndex, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Add, stringResource(R.string.larger_text))
        }
    }

    // Fonts as a row of cards, each set in its own face; it scrolls edge to edge.
    SegmentedSectionLabel(stringResource(R.string.font))
    Row(
        Modifier.bleed(GlassTokens.Gutter).horizontalScroll(rememberScrollState()).padding(horizontal = GlassTokens.Gutter).height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderFont.entries.forEach { font ->
            val selected = style.font == font
            val family = ReaderFonts.family(font)
            Surface(
                // Wider at large font scales so names wrap between words, never inside one.
                Modifier.width(104.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f)).fillMaxHeight().selectable(selected, role = Role.RadioButton) { update(style.copy(font = font)) },
                shape = MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
            ) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // Fixed slots: each family has its own line metrics, so samples and names would sit at different heights.
                    Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) {
                        Text("Aa", style = TextStyle(fontFamily = family, fontSize = 28.sp, lineHeight = 36.sp), modifier = Modifier.clearAndSetSemantics {})
                    }
                    Text(
                        // One word a line, never wrapped inside a word: a long word shrinks the label instead.
                        font.label.replace(' ', '\n'), style = TextStyle(fontFamily = family, fontSize = 13.sp, lineHeight = 16.sp), maxLines = 2, minLines = 2, softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 13.sp),
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    SegmentedSectionLabel(stringResource(R.string.layout))
    Choice(stringResource(R.string.line_spacing), LineSpacing.entries, style.lineSpacing, { stringResource(spacingLabel(it)) }) { update(style.copy(lineSpacing = it)) }
    Choice(stringResource(R.string.margins), PageMargins.entries, style.margins, { stringResource(marginLabel(it)) }) { update(style.copy(margins = it)) }
    Choice(stringResource(R.string.alignment), listOf(false, true), style.justify, { stringResource(if (it) R.string.justified else R.string.left_aligned) }) { update(style.copy(justify = it)) }
    // Said, not silent: at large sizes justified text would open wide gaps, so it is set ragged.
    if (controller.layout?.justifyFallsBack == true) Text(
        stringResource(R.string.justify_falls_back), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
    )
    Choice(stringResource(R.string.orientation), Orientation.entries, settings.orientation, { stringResource(orientationLabel(it)) }) { settings.updateOrientation(it) }

    SegmentedSectionLabel(stringResource(R.string.more))
    val toggles = listOf(
        Triple(stringResource(R.string.hyphenation), style.hyphenate) { v: Boolean -> update(style.copy(hyphenate = v)) },
        Triple(stringResource(R.string.progress_line), settings.progressMode != ProgressMode.Off) { v: Boolean ->
            settings.updateProgressMode(if (v) ProgressMode.ChapterTime else ProgressMode.Off)
        },
        Triple(stringResource(R.string.this_book_only), controller.styleForBookOnly, controller::setBookOnly),
    )
    toggles.forEachIndexed { index, (title, value, onChange) ->
        SegmentedRow(
            index, toggles.size, title,
            rowModifier = Modifier.toggleable(value, role = Role.Switch, onValueChange = onChange),
            trailing = { Switch(value, onCheckedChange = null) },
        )
    }
    // Reset offers its own undo until the sheet closes.
    var beforeReset by remember { mutableStateOf<ReaderStyle?>(null) }
    val undo = beforeReset
    if (undo != null) TextButton(onClick = { update(undo); beforeReset = null }, shapes = ButtonDefaults.shapes(), Modifier.padding(start = 4.dp, top = 12.dp).heightIn(min = 48.dp)) {
        Text(stringResource(R.string.undo_reset))
    } else if (style != ReaderStyle()) TextButton(onClick = { beforeReset = style; update(ReaderStyle()) }, shapes = ButtonDefaults.shapes(), Modifier.padding(start = 4.dp, top = 12.dp).heightIn(min = 48.dp)) {
        Text(stringResource(R.string.reset_text_settings))
    }
}

/** The page colors most people settle on; the rest wait behind More. */
private val QuickThemes = listOf(ReaderThemeChoice.Auto, ReaderThemeChoice.App, ReaderThemeChoice.Sepia, ReaderThemeChoice.Black)
private val MoreThemes = ReaderThemeChoice.entries - QuickThemes.toSet()

/** Swatches in five columns, More being the fifth; at large font scales, radio rows (nothing hides off-screen). */
@Composable
private fun ColumnScope.ThemePicker(current: ReaderThemeChoice, onSelect: (ReaderThemeChoice) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    // While folded, More stands in for a chosen color it hides, so the current one always shows.
    val hidden = current.takeIf { !expanded && it in MoreThemes }
    val toggleLabel = stringResource(if (expanded) R.string.less_themes else R.string.more_themes)
    val arrow = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore
    val asList = LocalDensity.current.fontScale >= LargeFontScale
    if (asList) {
        val count = QuickThemes.size + 1
        QuickThemes.forEachIndexed { index, choice -> ThemeRow(index, count, choice, choice == current) { onSelect(choice) } }
        SegmentedRow(
            count - 1, count, toggleLabel, supporting = hidden?.let { stringResource(themeLabel(it)) },
            rowModifier = Modifier.clickable(role = Role.Button) { expanded = !expanded },
            leading = hidden?.let { { ThemeSwatch(it, 28.dp) } },
            trailing = { Icon(arrow, null) },
        )
    } else Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        QuickThemes.forEach { choice -> ThemeOption(choice, choice == current) { onSelect(choice) } }
        SwatchColumn(
            stringResource(hidden?.let(::themeLabel) ?: if (expanded) R.string.less else R.string.more),
            Modifier.clickable(onClickLabel = toggleLabel, role = Role.Button) { expanded = !expanded }.semantics { if (hidden != null) selected = true },
        ) {
            if (hidden != null) ThemeSwatch(hidden, 44.dp, selected = true) { Icon(arrow, null, tint = it) }
            else Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
                Icon(arrow, null)
            }
        }
    }
    AnimatedVisibility(expanded, enter = reveal(), exit = conceal()) {
        if (asList) Column(Modifier.padding(top = 8.dp)) {
            MoreThemes.forEachIndexed { index, choice -> ThemeRow(index, MoreThemes.size, choice, choice == current) { onSelect(choice) } }
        } else Row(Modifier.fillMaxWidth()) {
            // Centered on the same five columns as the row above.
            val side = (QuickThemes.size + 1 - MoreThemes.size) / 2f
            Spacer(Modifier.weight(side))
            MoreThemes.forEach { choice -> ThemeOption(choice, choice == current) { onSelect(choice) } }
            Spacer(Modifier.weight(side))
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ThemeRow(index: Int, count: Int, choice: ReaderThemeChoice, selected: Boolean, onSelect: () -> Unit) = SegmentedRow(
    index, count, stringResource(themeLabel(choice)),
    rowModifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect),
    leading = { ThemeSwatch(choice, 28.dp) },
    trailing = { RadioButton(selected, onClick = null) },
)

@Composable
private fun RowScope.ThemeOption(choice: ReaderThemeChoice, selected: Boolean, onSelect: () -> Unit) =
    SwatchColumn(stringResource(themeLabel(choice)), Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect)) {
        ThemeSwatch(choice, 44.dp, selected) { ink ->
            // A visual sample only; the label below names the theme.
            val aa = if (choice != ReaderThemeChoice.Auto) AnnotatedString("Aa") else buildAnnotatedString {
                withStyle(SpanStyle(color = ReaderTheme.White.text)) { append("A") }
                withStyle(SpanStyle(color = ReaderTheme.Black.text)) { append("a") }
            }
            Text(aa, color = ink, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clearAndSetSemantics {})
        }
    }

/** One of the picker's columns: a swatch over its name. [control] makes the whole column one control. */
@Composable
private fun RowScope.SwatchColumn(label: String, control: Modifier, swatch: @Composable () -> Unit) {
    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).then(control).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        swatch()
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
    }
}

/** A circle of the page's own color; [content] gets its ink. */
@Composable
private fun ThemeSwatch(choice: ReaderThemeChoice, size: Dp, selected: Boolean = false, content: @Composable (ink: Color) -> Unit = {}) {
    val page = ReaderTheme.resolve(choice, LocalAppPage.current)
    // Auto is White by day and Black by night: half of each.
    val fill = if (choice == ReaderThemeChoice.Auto) AutoSwatch else SolidColor(page.background)
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).background(fill, CircleShape).border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) { content(page.text) }
}

private val AutoSwatch = Brush.horizontalGradient(
    0f to ReaderTheme.White.background, .5f to ReaderTheme.White.background, .5f to ReaderTheme.Black.background, 1f to ReaderTheme.Black.background,
)

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        // Quieter than the section headings above it: these name one control each.
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        // Segmented buttons clip their labels at large font scales; radio rows don't.
        if (LocalDensity.current.fontScale >= LargeFontScale) {
            options.forEachIndexed { i, option ->
                SegmentedRow(
                    i, options.size, label(option),
                    rowModifier = Modifier.selectable(option == selected, role = Role.RadioButton) { onSelect(option) },
                    trailing = { RadioButton(option == selected, onClick = null) },
                )
            }
            return@Column
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    option == selected, { onSelect(option) }, SegmentedButtonDefaults.itemShape(i, options.size),
                    // The accent container reads as "chosen" on dark chrome too; the default secondary fill looked disabled.
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer, activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) { Text(label(option), maxLines = 1) }
            }
        }
    }
}

fun themeLabel(choice: ReaderThemeChoice) = when (choice) {
    ReaderThemeChoice.Auto -> R.string.theme_auto
    ReaderThemeChoice.App -> R.string.theme_app
    ReaderThemeChoice.White -> R.string.theme_white
    ReaderThemeChoice.Sepia -> R.string.theme_sepia
    ReaderThemeChoice.Green -> R.string.theme_green
    ReaderThemeChoice.Gray -> R.string.theme_gray
    ReaderThemeChoice.Black -> R.string.theme_black
}

private fun spacingLabel(v: LineSpacing) = when (v) {
    LineSpacing.Compact -> R.string.compact
    LineSpacing.Normal -> R.string.normal
    LineSpacing.Loose -> R.string.loose
}

private fun marginLabel(v: PageMargins) = when (v) {
    PageMargins.Narrow -> R.string.narrow
    PageMargins.Normal -> R.string.normal
    PageMargins.Wide -> R.string.wide
}

private fun orientationLabel(v: Orientation) = when (v) {
    Orientation.Auto -> R.string.orientation_auto
    Orientation.Portrait -> R.string.portrait
    Orientation.Landscape -> R.string.landscape
}
