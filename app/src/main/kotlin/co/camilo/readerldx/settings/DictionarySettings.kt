package co.camilo.readerldx.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import co.camilo.readerldx.R
import co.camilo.readerldx.dictionary.DictionaryFailure
import co.camilo.readerldx.dictionary.DictionaryStore
import co.camilo.readerldx.dictionary.StarDict
import co.camilo.readerldx.ui.common.SegmentedRow

@Composable
internal fun DictionarySettings(store: DictionaryStore) {
    val dictionaries by store.installed.collectAsState()
    val busy by store.busy.collectAsState()
    val failure by store.failure.collectAsState()
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let(store::add) }
    var removing by remember { mutableStateOf<StarDict?>(null) }
    val context = LocalContext.current
    Column {
        if (dictionaries.size > 1) {
            Text(stringResource(R.string.dictionary_priority), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        dictionaries.forEachIndexed { i, item ->
            val dict = item.dictionary
            var menu by remember(item.id) { mutableStateOf(false) }
            SegmentedRow(i, dictionaries.size + 1, dict.name, supporting = stringResource(R.string.headwords, dict.count),
                trailing = {
                    Switch(item.enabled, { store.setEnabled(item, it) }, enabled = !busy,
                        modifier = Modifier.semantics { contentDescription = dict.name })
                    Box {
                        IconButton(onClick = { menu = true }, shapes = IconButtonDefaults.shapes(), enabled = !busy) {
                            Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_for, dict.name))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (i > 0) DropdownMenuItem(
                                text = { Text(stringResource(R.string.dictionary_up)) },
                                leadingIcon = { Icon(Icons.Outlined.ArrowUpward, null) },
                                onClick = { menu = false; store.move(item, -1) },
                            )
                            if (i < dictionaries.lastIndex) DropdownMenuItem(
                                text = { Text(stringResource(R.string.dictionary_down)) },
                                leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null) },
                                onClick = { menu = false; store.move(item, 1) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.remove)) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                onClick = { menu = false; removing = dict },
                            )
                        }
                    }
                })
        }
        SegmentedRow(dictionaries.size, dictionaries.size + 1,
            stringResource(if (busy) R.string.dictionary_busy else R.string.add_dictionary),
            supporting = stringResource(R.string.dictionary_formats), icon = Icons.Outlined.Add,
            rowModifier = Modifier.clickable(enabled = !busy) { picker.launch(arrayOf("*/*")) })
        failure?.let { reason ->
            val message = when (reason) {
                DictionaryFailure.TooLarge -> R.string.dictionary_too_large
                DictionaryFailure.AlreadyAdded -> R.string.dictionary_already_added
                DictionaryFailure.NoStorage -> R.string.dictionary_no_storage
                DictionaryFailure.Unreadable -> R.string.dictionary_unreadable
                DictionaryFailure.Other -> R.string.dictionary_failed
            }
            Text(stringResource(message), Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onClick = {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://freedict.org/downloads/"))) }
        }, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.find_dictionaries)) }
    }
    removing?.let { dict ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_dictionary, dict.name)) },
            text = { Text(stringResource(R.string.remove_dictionary_body)) },
            confirmButton = {
                TextButton(onClick = { removing = null; store.remove(dict) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } })
    }
}
