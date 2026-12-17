// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.util.Log
import android.view.inputmethod.ExtractedTextRequest
import androidx.core.content.ContextCompat
import com.diegonmarcos.superapp.autofill.AutocompleteContract
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AiEngine
import helium314.keyboard.latin.AiTask
import helium314.keyboard.latin.AiTaskModels
import helium314.keyboard.latin.AiTaskRouting
import helium314.keyboard.latin.GrammarHighlights
import helium314.keyboard.latin.GrammarPopup
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.asStore
import helium314.keyboard.latin.autocomplete.AutocompletePage
import helium314.keyboard.latin.autocomplete.AutocompleteStore
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.GrammarMode
import helium314.keyboard.latin.utils.prefs

/**
 * The CI screenshot job's hands (ship-cloud-keyboard.yml, ac_cloud-keyboard/ci/keyboard-screenshots.sh). Registered ONLY in
 * a debuggable build, only for a sender holding android.permission.DUMP (the adb shell), so a release keyboard has no such
 * door. Each command does what a tap would do, deterministically, and logs one line under [TAG] the job reads back:
 *
 *   adb shell am broadcast -a com.diegonmarcos.cloudkeyboard.debug.CMD --es cmd <cmd> --es arg <arg>
 *
 *   code <KEY>    press a key code by name (ALPHA, EMOJI, AUTOCOMPLETE, GRAMMAR_MODE, ...)
 *   text <chars>  type the characters (into the emoji search box when it is open)
 *   search        what a tap on the emoji panel's search field sends (EmojiPalettesView.beginSearch, inline in the panel)
 *   page <id>     show an Autocomplete page (ids, addresses, urls, secrets)
 *   seed <json>   replace the Autocomplete store with the rows of <json> (made-up rows only)
 *   geometry      log where the toolbar strip is on the screen
 *   grammar <id>  set the Grammar Check mode (auto_correct | highlight | off)
 *   select <n|end> move the cursor (a tap into a highlighted word opens its popup)
 *   popup <replace|ignore> press the highlight popup action
 *   marks         log the highlight marks, the ignores, the popup and the field text
 *   layout <name> switch to the main layout <name> (#1413: unexpected) for the current language
 *   devkb         log whether Dev Keyboard (corner swipes) is on and the main layout in use
 *   state         log the panel, the grammar mode, the Autocomplete page and the emoji search box height
 *   navpages      #1698 log every declared nav page as tab/id=route (KbTab, the walk's list: a page declared is a page walked)
 *   nav <id>      #1698 open the declared nav page (or bottom tab) <id> in the running settings window
 */
class KeyboardDebugReceiver(private val ime: LatinIME) : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val cmd = intent.getStringExtra("cmd") ?: return
        val arg = intent.getStringExtra("arg").orEmpty()
        val result = runCatching { run(cmd, arg) }.getOrElse { "error ${it.javaClass.simpleName}: ${it.message}" }
        Log.i(TAG, "$cmd -> $result")
    }

    private fun press(code: Int) = ime.mKeyboardActionListener.onCodeInput(code, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)

    private fun run(cmd: String, arg: String): String {
        val switcher = KeyboardSwitcher.getInstance()
        return when (cmd) {
            "code" -> { press(code(arg)); "ok" }
            "text" -> { arg.codePoints().forEach { press(it) }; "ok" }
            "search" -> { switcher.emojiPalettesView.beginSearch(); "ok" }
            "page" -> {
                val p = AutocompletePage.of(arg) ?: return "unknown page"
                switcher.autocompleteView.showPage(p); "ok"
            }
            "seed" -> {
                val rows = AutocompleteContract.parse(arg)
                AutocompleteStore.open(ime).replaceAll(rows, System.currentTimeMillis())
                "seeded ${rows.size}"
            }
            "layout" -> {
                val st = helium314.keyboard.latin.utils.SubtypeUtilsAdditional.createDummyAdditionalSubtype(
                    helium314.keyboard.latin.RichInputMethodManager.getInstance().currentSubtypeLocale, arg)
                helium314.keyboard.latin.utils.SubtypeSettings.addEnabledSubtype(ime.prefs(), st)
                ime.switchToSubtype(st); "ok"
            }
            // #1781 HandWrite (CI scene): the pad's bounds, the download of a language model, what the panel holds.
            "hwpad" -> switcher.handwriteView.padBounds().joinToString(",", "pad=")
            "hwdownload" -> {
                val e = helium314.keyboard.keyboard.handwrite.Handwriting.engine ?: return "no engine"
                hwDownload = "running"
                e.download(arg) { ok, why -> hwDownload = (if (ok) "ok " else "failed ") + why }
                "started"
            }
            "hwcommit" -> { switcher.handwriteView.controller.commitCandidate(0); "ok" }
            "hwdelay" -> { ime.prefs().edit().putInt(helium314.keyboard.keyboard.handwrite.HandwriteSettings.PREF_AUTOCOMMIT_MS, arg.toInt()).commit(); "ok" }
            "hwstate" -> {
                val c = switcher.handwriteView.controller
                "hw download=$hwDownload candidates=${c.candidates.joinToString("|")} recognition=${c.recognition?.javaClass?.simpleName ?: "none"} " +
                    "strokes=${c.capture.strokes.size} mode=${switcher.viewMode}"
            }
            "devkb" -> "on=${helium314.keyboard.keyboard.CornerSwipe.enabled} layout=${
                helium314.keyboard.latin.RichInputMethodManager.getInstance().currentSubtype.rawSubtype.let { helium314.keyboard.latin.utils.LayoutType.getMainLayoutFromExtraValue(it.extraValue) }}"
            "geometry" -> {
                val strip = switcher.stripContainer
                val at = IntArray(2).also { strip.getLocationOnScreen(it) }
                "strip=${at[0]},${at[1]},${strip.width},${strip.height} density=${ime.resources.displayMetrics.density}"
            }
            "state" -> {
                val ac = switcher.autocompleteView
                "mode=${switcher.viewMode} grammar=${GrammarMode.read(ime.prefs()).id} autocompletePage=${ac.currentPage.id} " +
                    "rows=${ac.rowCount} emojiBarActive=${ime.isEmojiSearchBarActive} emojiSearching=${switcher.emojiPalettesView.searching} emojiBarHeightPx=${ime.emojiSearchBarHeightPx} " +
                    "density=${ime.resources.displayMetrics.density} " +
                    "numpad=${switcher.isShowingKeyboardId(helium314.keyboard.keyboard.KeyboardId.ELEMENT_NUMPAD)} " +
                    "lastPanel=${helium314.keyboard.keyboard.LastPanelMemory(ime.prefs()).remembered()}"
            }
            // Grammar Check ▸ Highlight popup (CI screenshots): set the mode, move the cursor, press the popup's actions.
            // The Grammar ENGINE ("off" | "local" | "remote" | "ai"); unset it reads as off, so Highlight would mark nothing.
            "grammar-engine" -> { ime.prefs().edit().putString(helium314.keyboard.latin.settings.Settings.PREF_GRAMMAR_MODE, arg)
                // "Capitalise I" is off by default (#1077); the Highlight shots mark a lowercase i, so it is switched on here.
                .putBoolean(helium314.keyboard.latin.settings.Settings.PREF_GRAMMAR_FIX_CAPITALIZE_I, true).apply(); "ok" }
            "grammar" -> { GrammarMode.write(ime.prefs(), GrammarMode.fromId(arg) ?: return "unknown mode"); "ok" }
            "select" -> {
                val ic = ime.currentInputConnection ?: return "no connection"
                val at = if (arg == "end") fieldText().length else arg.toInt()
                ic.setSelection(at, at); "ok $at"
            }
            "popup" -> when (arg) {
                "replace" -> "replace=${GrammarPopup.replace(ime)}"
                "ignore" -> "ignore=${GrammarPopup.ignore(ime)}"
                else -> "unknown action"
            }
            // Configs ▸ AI Routing (CI screenshots): "aimodel translate=google/gemini-2.5-flash", "airoute grammar=openrouter".
            "aimodel" -> {
                val (t, id) = arg.split("=", limit = 2)
                AiTaskModels.set(ime.prefs().asStore(), AiTask.entries.first { it.id == t }, id); "ok"
            }
            "airoute" -> {
                val (t, e) = arg.split("=", limit = 2)
                val task = AiTask.entries.first { it.id == t }
                AiTaskRouting.choose(ime.prefs().asStore(), task, AiEngine.fromId(e) ?: return "unknown engine")
                val r = AiTaskRouting.resolution(ime, task)
                "chosen=${r.chosen.id} active=${r.active?.id ?: "none"} fallback=${r.fallback?.id ?: "none"} reason=${r.reason}"
            }
            // Draft Answer (CI screenshots): put a made-up message on the clipboard, open the source picker, read the panel.
            // "answer-draft" shows a made-up reply in the draft box: CI holds no AI key, so the real Generate cannot run there.
            "clip" -> {
                val cm = ime.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("ci", arg)); "ok"
            }
            "navpages" -> helium314.keyboard.settings.KbTab.entries.flatMap { t -> t.allPages.map { "${t.id}/${it.id}=${it.route}" } }
                .joinToString(" ")
            "nav" -> {
                val tab = helium314.keyboard.settings.KbTab.byId(arg)
                val route = tab?.route ?: helium314.keyboard.settings.KbTab.entries.flatMap { it.allPages }.firstOrNull { it.id == arg }?.route
                    ?: return "unknown page $arg"
                helium314.keyboard.settings.SettingsDestination.navigateTo(route); "route=$route"
            }
            "answer-pick" -> { ime.enhanceBar?.showSourcePicker() ?: return "no panel"; "ok" }
            "answer-draft" -> { ime.enhanceBar?.showAnswer(arg) ?: return "no panel"; "ok" }
            "answer" -> ime.enhanceBar?.debugState() ?: "no panel"
            "marks" -> {
                val s = GrammarHighlights.session
                "marks=${s.all.size} ignored=${s.ignoredCount} popup=${GrammarPopup.isShowing} " +
                    "shown=${GrammarPopup.shownIssue?.let { "${it.original}->${it.suggestion}@${it.start}" } ?: "-"} " +
                    "at=${s.all.joinToString(",") { "${it.start}..${it.end}" }} field=[${fieldText()}]"
            }
            // The Unexpected theme (CI screenshots): "theme unexpected_kb" applies a Themes preset, "fnlayer" taps Fn, "keypos g" logs a key's
            // centre and size on the screen (to swipe it), "fieldtext" logs the field.
            "theme" -> {
                val preset = helium314.keyboard.settings.KbThemePreset.entries.firstOrNull { it.id == arg } ?: return "unknown theme"
                helium314.keyboard.settings.KbThemePreset.apply(ime, preset)
                "theme=${helium314.keyboard.settings.KbThemePreset.current(ime).id}"
            }
            "fnlayer" -> { press(KeyCode.FN); "fn=${helium314.keyboard.keyboard.UnexpectedKb.fn}" }
            "themestate" -> "theme=${helium314.keyboard.settings.KbThemePreset.current(ime).id} active=${helium314.keyboard.keyboard.UnexpectedKb.active} " +
                "fn=${helium314.keyboard.keyboard.UnexpectedKb.fn} keys=${switcher.mainKeyboardView?.keyboard?.sortedKeys?.size}"
            "keypos" -> {
                val view = switcher.mainKeyboardView ?: return "no view"
                val at = IntArray(2).also { view.getLocationOnScreen(it) }
                // "U+20AC" names a key by code point (a shell cannot be trusted to pass a non-ASCII label through am)
                val want = if (arg.startsWith("U+")) String(Character.toChars(arg.substring(2).toInt(16))) else arg
                val key = view.keyboard?.sortedKeys?.firstOrNull {
                    if (arg == "space") it.code == 32 else if (arg == "delete") it.code == KeyCode.DELETE else if (arg.startsWith("u+")) it.label?.let { l -> l.isNotEmpty() && l.codePointAt(0) == arg.substring(2).toIntOrNull(16) } == true
                    else it.label.equals(want, ignoreCase = true)
                } ?: return "no key $arg among [" + view.keyboard?.sortedKeys?.joinToString(" ") { k -> "${k.label}/${k.code}" } + "]"
                "key=$arg ${at[0] + key.x + key.width / 2} ${at[1] + key.y + key.height / 2} ${key.width} ${key.height}"
            }
            "fieldtext" -> "field=[${fieldText()}]"
            // the field's selection, to read back what the compass key did: "sel=<start>,<end> len=<n>"
            "selinfo" -> ime.currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)
                ?.let { "sel=${it.selectionStart},${it.selectionEnd} len=${it.text?.length ?: 0}" } ?: "no connection"
            else -> "unknown command"
        }
    }

    private fun fieldText(): String =
        ime.currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString().orEmpty()

    private fun code(name: String): Int = when (name) {
        "ALPHA" -> KeyCode.ALPHA
        "EMOJI" -> KeyCode.EMOJI
        "EMOJI_SEARCH" -> KeyCode.EMOJI_SEARCH
        "AUTOCOMPLETE" -> KeyCode.AUTOCOMPLETE
        "HANDWRITE" -> KeyCode.HANDWRITE
        "ANSWER_BAR" -> KeyCode.ANSWER_BAR
        "GRAMMAR_MODE" -> KeyCode.GRAMMAR_MODE
        "CLIPBOARD" -> KeyCode.CLIPBOARD
        "NUMPAD" -> KeyCode.NUMPAD
        "DEV_KEYBOARD" -> KeyCode.DEV_KEYBOARD
        "GRABBER" -> KeyCode.GRABBER // #1793
        else -> error("unknown key $name")
    }

    private var hwDownload = "-"

    companion object {
        const val ACTION = "com.diegonmarcos.cloudkeyboard.debug.CMD"
        const val TAG = "KbdShot"

        /** The receiver, registered, in a debuggable build; null (and nothing registered) in any other. */
        @JvmStatic
        fun registerIfDebuggable(ime: LatinIME): KeyboardDebugReceiver? {
            if (ime.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
            val receiver = KeyboardDebugReceiver(ime)
            ContextCompat.registerReceiver(ime, receiver, IntentFilter(ACTION), "android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED)
            return receiver
        }
    }
}
