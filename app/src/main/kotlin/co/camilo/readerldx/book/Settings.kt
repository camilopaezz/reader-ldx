package co.camilo.readerldx.book

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import co.camilo.readerldx.dictionary.DictionaryStore
import co.camilo.readerldx.render.ReaderStyle
import org.json.JSONObject

enum class AppTheme { System, Light, Dark }

enum class ReaderThemeChoice { Auto, App, White, Sepia, Green, Gray, Black }

enum class Orientation { Auto, Portrait, Landscape }

/** What the reading progress line under the page shows; a tap cycles through these. */
enum class ProgressMode { ChapterTime, BookTime, Page, Percent, Off }

/** App-wide preferences, observable from Compose and persisted immediately. */
class Settings(context: Context) {
    internal val dictionaries = DictionaryStore(context.applicationContext)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var appTheme by mutableStateOf(enumOr(prefs.getString("appTheme", null), AppTheme.System))
        private set
    var dynamicColor by mutableStateOf(prefs.getBoolean("dynamicColor", false))
        private set
    var readerTheme by mutableStateOf(enumOr(prefs.getString("readerTheme", null), ReaderThemeChoice.Auto))
        private set
    var style by mutableStateOf(ReaderStyle.fromJson(prefs.getString("style", null)?.let { runCatching { JSONObject(it) }.getOrNull() }))
        private set
    var volumeKeys by mutableStateOf(prefs.getBoolean("volumeKeys", false))
        private set
    var keepScreenOn by mutableStateOf(prefs.getBoolean("keepScreenOn", false))
        private set
    var orientation by mutableStateOf(enumOr(prefs.getString("orientation", null), Orientation.Auto))
        private set
    var progressMode by mutableStateOf(enumOr(prefs.getString("progressMode", null), ProgressMode.ChapterTime))
        private set
    var wikipedia by mutableStateOf(prefs.getBoolean("wikipedia", false))
        private set
    var animatePageTurns by mutableStateOf(prefs.getBoolean("animatePageTurns", true))
        private set
    /** Whether glass controls blur what scrolls behind them (API 31+); off, they draw a solid fill. */
    var glassBlur by mutableStateOf(prefs.getBoolean("glassBlur", true))
        private set
    /** The color picked last, which the next highlight starts in. */
    var highlightColor by mutableStateOf(enumOr(prefs.getString("highlightColor", null), HighlightColor.Yellow))
        private set
    /** Package of the AI app Look up's "Ask" row sends to; null until the reader picks one, [AskEachTime] for a menu every time. */
    var askAi by mutableStateOf(prefs.getString("askAi", null))
        private set

    /** Learned reading speed in characters per second; 250 words per minute to start. */
    var charsPerSecond by mutableStateOf(prefs.getFloat("charsPerSecond", DefaultCharsPerSecond))
        private set


    fun updateAppTheme(v: AppTheme) { appTheme = v; prefs.edit().putString("appTheme", v.name).apply() }
    fun updateDynamicColor(v: Boolean) { dynamicColor = v; prefs.edit().putBoolean("dynamicColor", v).apply() }
    fun updateReaderTheme(v: ReaderThemeChoice) { readerTheme = v; prefs.edit().putString("readerTheme", v.name).apply() }
    fun updateStyle(v: ReaderStyle) { style = v; prefs.edit().putString("style", v.toJson().toString()).apply() }
    fun updateVolumeKeys(v: Boolean) { volumeKeys = v; prefs.edit().putBoolean("volumeKeys", v).apply() }
    fun updateKeepScreenOn(v: Boolean) { keepScreenOn = v; prefs.edit().putBoolean("keepScreenOn", v).apply() }
    fun updateOrientation(v: Orientation) { orientation = v; prefs.edit().putString("orientation", v.name).apply() }
    fun updateProgressMode(v: ProgressMode) { progressMode = v; prefs.edit().putString("progressMode", v.name).apply() }
    fun updateWikipedia(v: Boolean) { wikipedia = v; prefs.edit().putBoolean("wikipedia", v).apply() }
    fun updateAskAi(v: String?) { askAi = v; prefs.edit().putString("askAi", v).apply() }
    fun updateHighlightColor(v: HighlightColor) { highlightColor = v; prefs.edit().putString("highlightColor", v.name).apply() }
    fun updateGlassBlur(v: Boolean) { glassBlur = v; prefs.edit().putBoolean("glassBlur", v).apply() }
    fun updateAnimatePageTurns(v: Boolean) { animatePageTurns = v; prefs.edit().putBoolean("animatePageTurns", v).apply() }

    /**
     * Folds one page's reading time into the speed estimate. Pages read faster than a skim or slower than
     * a break are ignored, so flipping through or putting the phone down doesn't skew it.
     */
    fun recordPage(chars: Int, millis: Long) {
        if (chars < 200 || millis < 2_000 || millis > 10 * 60_000) return
        val sample = chars / (millis / 1000f)
        if (sample < 2f || sample > 120f) return
        charsPerSecond = charsPerSecond * .9f + sample * .1f
        prefs.edit().putFloat("charsPerSecond", charsPerSecond).apply()
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T = runCatching { enumValueOf<T>(name!!) }.getOrDefault(default)

    companion object {
        /** 250 words per minute at about five characters a word plus a space. */
        const val DefaultCharsPerSecond = 25f
        const val AskEachTime = ""
    }
}
