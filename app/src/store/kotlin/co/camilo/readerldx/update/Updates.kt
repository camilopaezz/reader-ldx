package co.camilo.readerldx.update

import android.content.Context
import androidx.compose.runtime.Composable

/** Store builds (F-Droid, Google Play) are updated by their store, so nothing here does or shows anything. */
@Suppress("UNUSED_PARAMETER")
class Updates(context: Context, userAgent: String) {
    fun checkIfDue() = Unit
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun UpdateNotice(updates: Updates) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
fun UpdateSettings(updates: Updates) = Unit
