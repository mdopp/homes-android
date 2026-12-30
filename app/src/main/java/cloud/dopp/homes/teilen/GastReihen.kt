package cloud.dopp.homes.teilen

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import org.json.JSONObject

/** Guests as rows: who waits for a yes, who is invited, who is in. What a button on a row does is [antworten]'s. */
internal class GastReihen(private val a: Activity, private val antworten: (JSONObject) -> Unit) {
    private var vorbeiAuf = false

    /** Who waits first, then a row for each invitation with its one state; what is over is folded. A tap opens an invitation. With [worte] only those they fit; false when that is nobody. */
    fun liste(o: JSONObject, inhalt: ViewGroup, worte: List<String>): Boolean {
        val alle = objekte(o, GaesteJson.EINLADUNGEN).filter { e -> passt(worte, e, FuerDichJson.NAME, BlattJson.TEXT, GaesteJson.DARF) || objekte(e, GaesteJson.DABEI).any { passt(worte, it, BlattJson.TITEL) } }
        val fragen = objekte(o, GaesteJson.FRAGEN).filter { passt(worte, it, BlattJson.TITEL) }
        val vorbei = objekte(o, GaesteJson.VORBEI).filter { passt(worte, it, BlattJson.TITEL) }
        if (worte.isNotEmpty() && (alle + fragen + vorbei).isEmpty()) return false
        val k = a.karte(inhalt, a.getString(R.string.gast))
        fragen.forEach { f -> person(k, f) { oeffnen(wessen(f)) } }
        for (e in alle) {
            val id = e.optString(FuerDichJson.ID)
            if (objekte(e, GaesteJson.DABEI).isEmpty() && fragen.any { wessen(it) == id }) continue // who waits stands for it
            gast(k, e.optString(FuerDichJson.NAME), e.optString(BlattJson.TEXT), emptyList()) { oeffnen(id) }
        }
        if ((alle + fragen).isEmpty() && worte.isEmpty()) a.zeile(k, null, a.getString(R.string.gaeste_keiner))
        if (vorbei.isNotEmpty()) vorbeiZeigen(vorbei, inhalt)
        return true
    }

    /** What is over, folded under its count. */
    private fun vorbeiZeigen(vorbei: List<JSONObject>, inhalt: ViewGroup) {
        val v = a.karte(inhalt, a.getString(R.string.fuer_dich_zu, a.getString(R.string.gaeste_vorbei), vorbei.size))
        vorbei.forEach { a.zeile(v, it.optString(BlattJson.TITEL), it.optString(BlattJson.TEXT)) }
        v.isVisible = vorbeiAuf
        (v.parent as View).setOnClickListener {
            vorbeiAuf = !vorbeiAuf
            v.isVisible = vorbeiAuf
        }
    }

    private fun passt(worte: List<String>, e: JSONObject, vararg felder: String) = worte.isEmpty() || Suche.passt(worte, felder.joinToString("\n") { e.optString(it) })

    private fun oeffnen(id: String) = a.startActivity(EinladenActivity.intent(a, id))

    /** The invitation the button of the row [z] names: `<invitation>.<person>`. */
    fun wessen(z: JSONObject) = objekte(z, FuerDichJson.KNOEPFE).firstOrNull()?.optString(FuerDichJson.NAME).orEmpty().substringBefore('.')

    /** Somebody, with their buttons on the row: Homes' words, the fitting one filled and last. */
    fun person(ziel: ViewGroup, z: JSONObject, auf: (() -> Unit)? = null) =
        gast(ziel, z.optString(BlattJson.TITEL), z.optString(BlattJson.TEXT), objekte(z, FuerDichJson.KNOEPFE).sortedBy { it.optBoolean(FuerDichJson.HAUPT) }, auf)

    private fun gast(ziel: ViewGroup, name: String, text: String, knoepfe: List<JSONObject>, auf: (() -> Unit)?) {
        val v = a.layoutInflater.inflate(R.layout.item_gast, ziel, false)
        v.findViewById<TextView>(R.id.gast_kreis).text = KontaktFragenActivity.initialen(name)
        v.findViewById<TextView>(R.id.gast_name).text = name
        val wartet = knoepfe.any { it.optBoolean(FuerDichJson.HAUPT) }
        v.findViewById<TextView>(R.id.gast_text).apply {
            this.text = text
            if (wartet) setTextColor(a.getColor(R.color.gestaltung_accent))
        }
        v.findViewById<View>(R.id.gast_weiter).isVisible = knoepfe.isEmpty()
        val reihe = v.findViewById<ViewGroup>(R.id.gast_knoepfe)
        for (k in knoepfe) {
            val b = a.layoutInflater.inflate(R.layout.gast_knopf, reihe, false) as TextView
            b.text = k.optString(FuerDichJson.WORT)
            if (k.optBoolean(FuerDichJson.HAUPT)) {
                b.setBackgroundResource(R.drawable.btn_homes)
                b.setTextColor(a.getColor(R.color.gestaltung_accent_ink))
            } else if (k.has(FuerDichJson.FRAGE)) {
                b.setTextColor(a.getColor(R.color.gestaltung_bad)) // asks first: somebody goes
            }
            b.setOnClickListener { antworten(k) }
            reihe.addView(b)
        }
        auf?.let { v.setOnClickListener { _ -> it() } }
        ziel.addView(v)
    }
}
