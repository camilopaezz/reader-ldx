package co.camilo.readerldx.update

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.ui.common.AfterDelay
import co.camilo.readerldx.ui.common.LargeFontScale
import co.camilo.readerldx.ui.common.SegmentedGroupGap
import co.camilo.readerldx.ui.common.SegmentedRow
import co.camilo.readerldx.ui.common.SegmentedSectionLabel
import co.camilo.readerldx.ui.common.conceal
import co.camilo.readerldx.ui.common.crossfadeTransition
import co.camilo.readerldx.ui.common.reveal
import co.camilo.readerldx.ui.common.segmentedRowShape
import kotlin.math.roundToInt

private val UpdateState.release: Release? get() = when (this) {
    is UpdateState.Available -> release
    is UpdateState.Downloading -> release
    is UpdateState.Ready -> release
    else -> null
}

/** Above the shelf's books, and only once there is a new version to offer. */
@Composable
fun UpdateNotice(updates: Updates) {
    AnimatedVisibility(updates.state.release != null, enter = reveal(), exit = conceal()) {
        Column(Modifier.padding(bottom = SegmentedGroupGap)) { UpdateRow(updates, 0, 1) }
    }
}

/** The Updates group in Settings; nothing in builds a release can't update. */
@Composable
fun UpdateSettings(updates: Updates) {
    if (!updates.supported) return
    val release = updates.state.release
    val count = if (release == null) 2 else 3
    SegmentedSectionLabel(stringResource(R.string.updates))
    UpdateRow(updates, 0, count)
    AnimatedVisibility(release != null, enter = reveal(), exit = conceal()) {
        if (release == null) return@AnimatedVisibility
        val context = LocalContext.current
        SegmentedRow(
            1, count, stringResource(R.string.update_notes, release.version.name),
            rowModifier = Modifier.clickable(role = Role.Button) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl))) } },
            icon = Icons.AutoMirrored.Outlined.OpenInNew,
        )
    }
    SegmentedRow(
        count - 1, count, stringResource(R.string.update_automatic), supporting = stringResource(R.string.update_automatic_body),
        rowModifier = Modifier.toggleable(updates.automatic, role = Role.Switch, onValueChange = updates::updateAutomatic),
        trailing = { Switch(updates.automatic, onCheckedChange = null) },
    )
}

/** Where the update stands and the one thing to do about it: check, download, cancel or open Downloads. */
@Composable
private fun UpdateRow(updates: Updates, index: Int, count: Int) {
    // The segment itself stays put, so only what it says crossfades and its height follows.
    Surface(shape = segmentedRowShape(index, count), color = MaterialTheme.colorScheme.surfaceContainer) {
        AnimatedContent(updates.state, transitionSpec = crossfadeTransition(), contentKey = { it::class }, label = "update") { state ->
            UpdateStateRow(updates, state, index, count)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdateStateRow(updates: Updates, state: UpdateState, index: Int, count: Int) {
    val context = LocalContext.current
    val stack = LocalDensity.current.fontScale >= LargeFontScale
    val icon = Icons.Outlined.SystemUpdate
    when (state) {
        is UpdateState.Unknown, UpdateState.UpToDate -> SegmentedRow(
            index, count, stringResource(R.string.update_check), icon = icon,
            supporting = if (state is UpdateState.Unknown) state.error?.let { stringResource(R.string.update_check_failed, it) } else stringResource(R.string.update_none),
            rowModifier = Modifier.clickable(role = Role.Button) { updates.check() },
        )
        UpdateState.Checking -> SegmentedRow(
            index, count, stringResource(R.string.update_checking), icon = icon,
            trailing = { AfterDelay { LoadingIndicator(Modifier.padding(end = 8.dp).size(24.dp)) } },
        )
        is UpdateState.Available -> SegmentedRow(
            index, count, stringResource(R.string.update_available, state.release.version.name), icon = icon, stackTrailing = stack,
            supporting = state.error?.let { stringResource(R.string.update_failed, it) } ?: Formatter.formatShortFileSize(context, state.release.size),
            trailing = { RowButton(stringResource(R.string.update_get), updates::update) },
        )
        is UpdateState.Downloading -> Column {
            // Glides between the steps the download arrives in; the percentage reads off the same value.
            val progress by animateFloatAsState(state.progress ?: 0f, MaterialTheme.motionScheme.slowEffectsSpec(), label = "download")
            SegmentedRow(
                index, count, stringResource(R.string.update_downloading, state.release.version.name), icon = icon,
                supporting = "${(progress * 100).roundToInt()}%",
                trailing = {
                    IconButton(updates::cancelDownload, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel_download)) }
                },
            )
            // Lines up with the text beside the icon.
            LinearWavyProgressIndicator(
                progress = { progress }, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 16.dp),
            )
        }
        is UpdateState.Ready -> SegmentedRow(
            index, count, stringResource(R.string.update_ready, state.release.version.name), icon = icon, stackTrailing = stack,
            supporting = stringResource(R.string.update_ready_body),
            trailing = { RowButton(stringResource(R.string.update_open), updates::update) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowButton(text: String, onClick: () -> Unit) {
    Button(onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(end = 8.dp).heightIn(min = 48.dp)) { Text(text) }
}
