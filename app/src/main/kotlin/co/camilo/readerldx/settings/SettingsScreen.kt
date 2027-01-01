package co.camilo.readerldx.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.BuildConfig
import co.camilo.readerldx.R
import co.camilo.readerldx.book.AppTheme
import co.camilo.readerldx.book.Settings
import co.camilo.readerldx.reader.AiIcon
import co.camilo.readerldx.reader.rememberAiApps
import co.camilo.readerldx.ui.common.FloatingHeader
import co.camilo.readerldx.ui.common.GlassScaffold
import co.camilo.readerldx.ui.common.GlassTokens
import co.camilo.readerldx.ui.common.ScrollEdgeBand
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import co.camilo.readerldx.ui.theme.LumbreFont
import co.camilo.readerldx.update.UpdateSettings
import co.camilo.readerldx.update.Updates

private data class Toggle(val title: String, val supporting: String?, val value: Boolean, val onChange: (Boolean) -> Unit)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(settings: Settings, updates: Updates, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val list = rememberLazyListState()
    val canScrollBack by remember { derivedStateOf { list.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { list.canScrollForward } }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val top = bars.calculateTopPadding() + GlassTokens.HeaderTop + GlassTokens.HeaderHeight + GlassTokens.HeaderBottom
    GlassScaffold(controls = {
        ScrollEdgeBand(top = true, visible = canScrollBack, height = top + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.TopCenter))
        ScrollEdgeBand(top = false, visible = canScrollForward, height = bars.calculateBottomPadding() + GlassTokens.EdgeBandExtra, modifier = Modifier.align(Alignment.BottomCenter))
        FloatingHeader(stringResource(R.string.settings), Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), onBack, Modifier.align(Alignment.TopCenter))
    }) {
        LazyColumn(state = list, contentPadding = PaddingValues(start = GlassTokens.Gutter, end = GlassTokens.Gutter, top = top, bottom = bars.calculateBottomPadding() + 24.dp)) {
            item {
                SegmentedSectionLabel(stringResource(R.string.app_theme))
                AppTheme.entries.forEachIndexed { i, theme ->
                    val selected = settings.appTheme == theme
                    SegmentedRow(
                        i, AppTheme.entries.size,
                        stringResource(when (theme) { AppTheme.System -> R.string.theme_system; AppTheme.Light -> R.string.theme_light; AppTheme.Dark -> R.string.theme_dark }),
                        rowModifier = Modifier.selectable(selected, role = Role.RadioButton) { settings.updateAppTheme(theme) },
                        trailing = { RadioButton(selected, onClick = null) },
                    )
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item {
                    SegmentedSectionLabel(stringResource(R.string.colors))
                    ToggleGroup(listOf(
                        Toggle(stringResource(R.string.material_you_colors), stringResource(R.string.material_you_body), settings.dynamicColor, settings::updateDynamicColor),
                        Toggle(stringResource(R.string.glass_blur), stringResource(R.string.glass_blur_body), settings.glassBlur, settings::updateGlassBlur),
                    ))
                }
            }
            item {
                SegmentedSectionLabel(stringResource(R.string.reading))
                ToggleGroup(listOf(
                    Toggle(stringResource(R.string.volume_keys), stringResource(R.string.volume_keys_body), settings.volumeKeys, settings::updateVolumeKeys),
                    Toggle(stringResource(R.string.animate_page_turns), null, settings.animatePageTurns, settings::updateAnimatePageTurns),
                    Toggle(stringResource(R.string.keep_screen_on), null, settings.keepScreenOn, settings::updateKeepScreenOn),
                ))
            }
            item {
                SegmentedSectionLabel(stringResource(R.string.look_up))
                DictionarySettings(settings.dictionaries)
                ToggleGroup(listOf(Toggle(stringResource(R.string.wikipedia), stringResource(R.string.wikipedia_body), settings.wikipedia, settings::updateWikipedia)))
            }
            item { Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) { AskAiGroup(settings) } }
            item { Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) { UpdateSettings(updates) } }
            item {
                SegmentedSectionLabel(stringResource(R.string.about))
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Image(
                                painterResource(R.drawable.lumbre), contentDescription = null,
                                modifier = Modifier.size(48.dp).background(colorResource(R.color.lumbre_ink), CircleShape),
                            )
                            Column {
                                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontFamily = LumbreFont)
                                Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.licenses_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleGroup(toggles: List<Toggle>) {
    toggles.forEachIndexed { i, t ->
        SegmentedRow(
            i, toggles.size, t.title, supporting = t.supporting,
            rowModifier = Modifier.toggleable(t.value, role = Role.Switch, onValueChange = t.onChange),
            trailing = { Switch(t.value, onCheckedChange = null) },
        )
    }
}

/** The AI app Look up asks, as a radio group: each installed assistant, or a menu every time. */
@Composable
private fun AskAiGroup(settings: Settings) {
    val apps = rememberAiApps() ?: return
    SegmentedSectionLabel(stringResource(R.string.ask_ai))
    if (apps.isEmpty()) {
        SegmentedRow(0, 1, stringResource(R.string.ask_ai_none), supporting = stringResource(R.string.ask_ai_none_body), icon = Icons.Outlined.AutoAwesome)
        return
    }
    Text(
        stringResource(R.string.ask_ai_body), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Nothing checked until the reader picks: the first pick in Look up becomes the default.
    val current = settings.askAi
    val count = apps.size + 1
    apps.forEachIndexed { i, app ->
        val selected = current == app.packageName
        SegmentedRow(
            i, count, app.label,
            rowModifier = Modifier.selectable(selected, role = Role.RadioButton) { settings.updateAskAi(app.packageName) },
            leading = { AiIcon(app) }, trailing = { RadioButton(selected, onClick = null) },
        )
    }
    val each = current == Settings.AskEachTime
    SegmentedRow(
        count - 1, count, stringResource(R.string.ask_ai_each_time), icon = Icons.Outlined.Apps,
        rowModifier = Modifier.selectable(each, role = Role.RadioButton) { settings.updateAskAi(Settings.AskEachTime) },
        trailing = { RadioButton(each, onClick = null) },
    )
}
