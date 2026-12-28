package cloud.dopp.homes.einkauf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.RezeptJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.notizen.NotizActivity
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * Einkauf's second half (owner 2026-12-24, „Ja beides“): what we could cook. „Auf die Liste“ puts a recipe's ingredients on
 * the household's list ([Zutaten]); „Auf der Liste“ while one of them is still open there. A tap on the recipe opens it.
 */
class RezepteActivity : Blatt(R.string.einkauf_titel, HomesPages.REZEPTE, Napi.REZEPTE) {

    private lateinit var feld: EditText

    private val notiz = registerForActivityResult(NotizActivity.Oeffnen()) { korb ->
        korb?.let { k -> leiste.sagen(getString(R.string.notiz_geloescht)) { tun(Napi.NOTIZ_TUN, NotizActivity.zurueck(k), null, R.string.notiz_holt) { } } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kopf = findViewById<Kopf>(R.id.blatt_titel)
        kopf.bereich(R.drawable.ic_modul_einkauf, R.color.bereich_einkauf)
        layoutInflater.inflate(R.layout.such_feld, kopf)
        layoutInflater.inflate(R.layout.einkauf_reiter, findViewById(R.id.blatt_oben))
        findViewById<View>(R.id.einkauf_reiter_rezepte).isSelected = true
        findViewById<View>(R.id.einkauf_reiter_liste).setOnClickListener { finish() }
        feld = findViewById(R.id.such_feld)
        feld.setHint(R.string.rezepte_feld)
        feld.doAfterTextChanged { nochmalZeichnen() }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, RezeptJson.REZEPTE)
        val q = feld.text.toString().trim()
        val zeigen = Suche.worte(q).let { w -> alle.filter { Suche.passt(w, it.optString(RezeptJson.TITEL)) } }
        val k = karte(inhalt, null)
        if (zeigen.isEmpty()) {
            layoutInflater.inflate(R.layout.item_rezept, k, false).also(k::addView).apply {
                findViewById<TextView>(R.id.rezept_titel).text = if (alle.isEmpty()) getString(R.string.rezepte_keine) else getString(R.string.suche_nichts, q)
                findViewById<View>(R.id.rezept_drauf).isVisible = false
            }
        }
        zeigen.forEach { k.addView(rezept(k, it)) }
    }

    private fun rezept(k: ViewGroup, r: JSONObject): View {
        val v = layoutInflater.inflate(R.layout.item_rezept, k, false)
        val titel = r.optString(RezeptJson.TITEL)
        val zutaten = worte(r, RezeptJson.ZUTATEN)
        val wie = resources.getQuantityString(R.plurals.rezepte_zutaten, zutaten.size, zutaten.size)
        val fuer = r.optInt(RezeptJson.PORTIONEN)
        v.findViewById<TextView>(R.id.rezept_titel).text = titel
        v.findViewById<TextView>(R.id.rezept_unter).text = if (zutaten.isEmpty()) getString(R.string.rezepte_ohne) else if (fuer > 0) getString(R.string.rezepte_fuer, wie, fuer) else wie
        HomesPages.notiz(Uri.decode(HomesHttp.text(r, RezeptJson.PFAD)))?.let { n -> v.setOnClickListener { notiz.launch(NotizActivity.Ziel(n)) } }
        val z = Zutaten(this, titel, zutaten)
        v.findViewById<TextView>(R.id.rezept_drauf).apply {
            isVisible = z.geht
            isEnabled = !z.drauf
            if (z.drauf) {
                setText(R.string.rezepte_steht)
                setTextColor(getColor(R.color.gestaltung_muted))
            }
            setOnClickListener { z.draufsetzen(leiste, ::nochmalZeichnen) }
        }
        return v
    }

    companion object {
        fun oeffnen(von: EinkaufActivity) = von.startActivity(Intent(von, RezepteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }
}
