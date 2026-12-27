package cloud.dopp.homes.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.FrageJson
import cloud.dopp.homes.data.Suche
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the button [knopf] asks for, from below: a line of text, one of several, any of them; many are searched. [los] gets
 * the button's own words with what was filled in. It stays open until Homes took it: a refusal stands here, and nothing typed is lost.
 */
internal class FrageBlatt(a: Activity, titel: String, private val knopf: JSONObject, private val los: (JSONObject) -> Unit) {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val inflater: LayoutInflater = LayoutInflater.from(dialog.context)
    private val felder = objekte(knopf, FrageJson.FELDER).map { Feld(it) }
    private val ja: TextView
    private val nein: TextView

    init {
        val v = inflater.inflate(R.layout.sheet_frage, FrameLayout(dialog.context), false)
        v.findViewById<TextView>(R.id.frage_titel).text = titel
        val ziel = v.findViewById<ViewGroup>(R.id.frage_felder)
        felder.forEach { it.zeichnen(ziel) }
        nein = v.findViewById(R.id.frage_nein)
        ja = v.findViewById(R.id.frage_ja)
        ja.text = knopf.optString(FrageJson.WORT)
        ja.setOnClickListener {
            nein.isVisible = false
            ja.isEnabled = false
            ja.text = HomesHttp.text(knopf, FrageJson.LAEUFT) ?: ja.context.getString(R.string.fuer_dich_moment)
            los(ausgefuellt())
        }
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    /** Homes said no, or nothing: why, and the button is there again. */
    fun abgelehnt(satz: String) {
        nein.text = satz
        nein.isVisible = true
        ja.isEnabled = true
        ja.text = knopf.optString(FrageJson.WORT)
    }

    private fun ausgefuellt(): JSONObject {
        val mit = JSONObject(knopf.optJSONObject(FrageJson.MIT)?.toString() ?: "{}")
        felder.forEach { f -> mit.put(f.name, JSONArray(f.werte())) }
        return mit
    }

    private inner class Feld(private val f: JSONObject) {
        val name: String = f.optString(FrageJson.NAME)
        private val wahl = objekte(f, FrageJson.WAHL).map { it.optString(FrageJson.WERT) to it.optString(FrageJson.WORT) }
        private val an = objekte(f, FrageJson.WAHL).filter { it.optBoolean(FrageJson.AN) }.mapTo(linkedSetOf()) { it.optString(FrageJson.WERT) }
        private val viele = f.optBoolean(FrageJson.VIELE)
        private val frei = f.optBoolean(FrageJson.FREI)
        private var text: EditText? = null
        private lateinit var chips: ViewGroup

        /** What was typed counts where it may be another than those named, and none is chosen. */
        fun werte(): List<String> {
            val getippt = text?.text?.toString()?.trim().orEmpty()
            return if (wahl.isEmpty()) listOf(getippt) else an.toList().ifEmpty { listOf(getippt).filter { frei && it.isNotEmpty() } }
        }

        fun zeichnen(ziel: ViewGroup) {
            HomesHttp.text(f, FrageJson.WORT)?.let { w ->
                ziel.addView((inflater.inflate(R.layout.frage_wort, ziel, false) as TextView).apply { text = w })
            }
            if (wahl.isEmpty() || frei || wahl.size > ALLE) {
                text = (inflater.inflate(R.layout.frage_text, ziel, false) as EditText).apply {
                    setText(HomesHttp.text(f, FrageJson.WERT))
                    hint = HomesHttp.text(f, FrageJson.HINWEIS) ?: if (wahl.isEmpty()) null else context.getString(if (frei) R.string.frage_frei else R.string.frage_suchen)
                    contentDescription = HomesHttp.text(f, FrageJson.WORT)
                    if (wahl.isNotEmpty()) doAfterTextChanged { chips() }
                    ziel.addView(this)
                }
            }
            if (wahl.isEmpty()) return
            chips = inflater.inflate(R.layout.kontakt_gruppen, ziel, false) as ViewGroup
            ziel.addView(chips)
            chips()
        }

        /** What is chosen first, then what fits the field; of many only the first few. */
        private fun chips() {
            chips.removeAllViews()
            val worte = Suche.worte(text?.text?.toString().orEmpty())
            val (da, rest) = wahl.partition { it.first in an }
            val passend = rest.filter { Suche.passt(worte, it.second) }
            for ((wert, wort) in da + if (wahl.size > ALLE) passend.take(WENIGE) else passend) {
                val c = inflater.inflate(R.layout.austausch_chip, chips, false) as CheckBox
                c.text = wort
                c.isChecked = wert in an
                c.setOnClickListener {
                    val jetzt = c.isChecked
                    if (!viele) an.clear()
                    if (jetzt) an += wert else an -= wert
                    if (!viele || wahl.size > ALLE) chips()
                }
                chips.addView(c)
            }
        }
    }

    private fun objekte(o: JSONObject, key: String): List<JSONObject> = o.optJSONArray(key).let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) } }

    private companion object {
        /** So many stand there at once; of more the first [WENIGE], and the field finds the others. */
        const val ALLE = 24
        const val WENIGE = 12
    }
}
