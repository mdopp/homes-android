package cloud.dopp.homes.widget

import android.app.Activity
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.LiedBlatt

/**
 * What a screen of the app asks, each a sheet from below (owner 2026-12-27: „immer die selben Controlls“): yes or no,
 * one of several, a word. No screen opens an AlertDialog (scripts/einmal.py).
 */
object Frage {
    /** [titel], what it means, and the one thing that can be done; [nein] when the sheet is put away. */
    fun ja(a: Activity, titel: CharSequence, text: CharSequence?, ja: ActionItem, nein: () -> Unit = {}, dann: () -> Unit) =
        ActionDialog.show(a, titel, text, ActionSheet(listOf(ja)), { dann() }, nein, paintScrim = false)

    /** One of [worte], the one of today checked. */
    fun wahl(a: Activity, @StringRes titel: Int, worte: List<String>, jetzt: Int = -1, dann: (Int) -> Unit) = LiedBlatt(a, a.getString(titel), "").run {
        worte.forEachIndexed { i, w -> mit(if (i == jetzt) R.drawable.ic_check else 0, w) { dann(i) } }
        dialog.show()
    }

    /** Where a word is typed: what goes there, what stands there, and which keyboard. */
    class Feld(@param:StringRes val hinweis: Int, val bisher: String = "", val art: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)

    /** A word typed; an empty one changes nothing. */
    fun wort(a: Activity, titel: CharSequence, f: Feld, ja: ActionItem, nein: () -> Unit = {}, dann: (String) -> Unit) {
        lateinit var feld: EditText
        val blatt = ja(a, titel, null, ja, nein) { feld.text.toString().trim().ifEmpty { null }?.let(dann) ?: nein() }
        blatt.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        feld = blatt.findViewById<EditText>(R.id.ad_feld)!!.apply {
            isVisible = true
            inputType = InputType.TYPE_CLASS_TEXT or f.art
            setHint(f.hinweis)
            setText(f.bisher)
            setSelection(text.length)
        }
    }
}
