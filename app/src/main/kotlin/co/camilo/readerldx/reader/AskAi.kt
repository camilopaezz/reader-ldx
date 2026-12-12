package co.camilo.readerldx.reader

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Apps that take selected text through Android's process-text action: on most phones these are the
 * assistants ("Ask ChatGPT", "Ask Gemini", …). Known assistants sort first; the screen reader's "Read
 * aloud" is left out since the sheet's speaker button does that. Dictionaries get their own section later.
 */
private val KnownAssistants = listOf(
    "com.openai.chatgpt", "com.anthropic.claude", "com.google.android.apps.bard", "com.google.android.googlequicksearchbox",
    "ai.perplexity.app.android", "com.microsoft.copilot", "com.deepseek.chat", "ai.x.grok", "ai.mistral.chat",
)
private val Excluded = setOf("com.google.android.marvin.talkback")

/** [label] is the app's name for the action, usually "Ask X" already. */
class AiApp(val label: String, val icon: ImageBitmap?, val packageName: String, val activity: String)

/** Installed apps that take selected text, assistants first; null while loading. */
@Composable
fun rememberAiApps(): List<AiApp>? {
    val context = LocalContext.current
    val apps by produceState<List<AiApp>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val size = (24 * context.resources.displayMetrics.density).toInt()
            pm.queryIntentActivities(processText(""), 0)
                .filter { it.activityInfo.packageName != context.packageName && it.activityInfo.packageName !in Excluded }
                .distinctBy { it.activityInfo.packageName }
                .map { info ->
                    AiApp(
                        info.loadLabel(pm).toString(),
                        runCatching { info.loadIcon(pm).toBitmap(size, size).asImageBitmap() }.getOrNull(),
                        info.activityInfo.packageName, info.activityInfo.name,
                    )
                }
                .sortedWith(compareBy({ KnownAssistants.indexOf(it.packageName).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.label.lowercase() }))
        }
    }
    return apps
}

private fun processText(text: String) = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
    .putExtra(Intent.EXTRA_PROCESS_TEXT, text).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

private fun sendText(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

/** Opens [app] with [prompt] in its composer; null [app] lets the reader pick any app from the share sheet. */
fun askAi(context: Context, app: AiApp?, prompt: String) {
    val intent = if (app != null) processText(prompt).setClassName(app.packageName, app.activity)
    else Intent.createChooser(sendText(prompt), null)
    runCatching { context.startActivity(intent) }
}

/**
 * The part of [paragraph] worth sending with a question about [start, end): the whole paragraph when it is
 * short, otherwise the sentences around the selection within about [max] characters, cut marks included.
 */
internal fun passageAround(paragraph: String, start: Int, end: Int, max: Int = 600): String {
    if (paragraph.length <= max) return paragraph.trim()
    val s0 = start.coerceIn(0, paragraph.length)
    val e0 = end.coerceIn(s0, paragraph.length)
    val spare = (max - (e0 - s0)).coerceAtLeast(0)
    var s = (s0 - spare / 2).coerceAtLeast(0)
    var e = (e0 + spare - (s0 - s)).coerceAtMost(paragraph.length)
    s = (e - maxOf(max, e0 - s0)).coerceIn(0, s)
    // Snap to sentence edges inside the window, so the excerpt starts and ends on whole sentences.
    if (s > 0) {
        val cut = paragraph.substring(s, s0).indexOfFirst { it in ".!?\n" }
        if (cut >= 0) s += cut + 1
    }
    if (e < paragraph.length) {
        val cut = paragraph.substring(e0, e).indexOfLast { it in ".!?\n" }
        if (cut >= 0) e = e0 + cut + 1
    }
    val body = paragraph.substring(s, e).trim()
    return (if (s > 0) "… " else "") + body + (if (e < paragraph.length) " …" else "")
}

@Composable
fun AiIcon(app: AiApp) {
    app.icon?.let { Image(it, null, Modifier.size(24.dp)) } ?: Box(Modifier.size(24.dp))
}
