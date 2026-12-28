package cloud.dopp.homes.hoeren

import cloud.dopp.homes.ui.objekte
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.MixJson
import cloud.dopp.homes.data.Napi.MixWort
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Neue Bands entdecken“ (owner 2026-12-27, instead of Homes' page): the person's mix and the bands that go with theirs.
 * Who was never asked what they like is asked first ([BandsActivity]).
 */
class MixActivity : Blatt(R.string.musik_entdecken, HomesPages.MUSIK_FUER_DICH, Napi.MIX) {
    private var gefragt = false
    private var alleCharts = false
    private val band = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringExtra(BandActivity.SATZ)?.let { leiste.sagen(it) } }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        if (!o.optBoolean(MixJson.GEFRAGT)) {
            if (!gefragt) startActivity(Intent(this, BandsActivity::class.java))
            gefragt = true // back from there without an answer: this page, not the question again
        }
        val (da, neu) = objekte(o, MixJson.VORSCHLAEGE).partition { it.optBoolean(MixJson.DA) }
        listOf(R.string.wort_neu_fuer_dich to neu, R.string.mix_da to da).filter { it.second.isNotEmpty() }.forEach { (titel, bands) ->
            val k = karte(inhalt, getString(titel))
            bands.forEach { b -> bandReihe(k, b) { band.launch(BandActivity.intent(this, b.optString(MixJson.ID))) } }
        }
        zumWuenschen(inhalt, R.string.mix_neuheiten, objekte(o, MixJson.NEUHEITEN))
        val charts = objekte(o, MixJson.CHARTS)
        val k = zumWuenschen(inhalt, R.string.mix_charts, if (alleCharts) charts else charts.take(ERSTE), zaehlen = true)
        if (k != null && !alleCharts && charts.size > ERSTE) {
            knopf(k, getString(R.string.mix_charts_alle, charts.size), null) {
                alleCharts = true
                nochmalZeichnen()
            }
        }
        meinMix(o, inhalt)
    }

    /** What is made of all this, at the end: this page is for what one does not know yet. */
    private fun meinMix(o: JSONObject, inhalt: ViewGroup) {
        val mix = karte(inhalt, getString(R.string.musik_mix))
        val lieder = o.optInt(MixJson.LIEDER)
        if (lieder > 0) {
            knopf(mix, resources.getQuantityString(R.plurals.musik_lieder_zahl, lieder, lieder), HomesHttp.text(o, MixJson.WANN)) { mischen(o) }
        } else {
            knopf(mix, getString(R.string.mix_anlegen), getString(R.string.mix_was)) { tun(MixWort.MISCHEN) }
        }
        knopf(mix, getString(R.string.mix_bands), objekte(o, MixJson.BANDS).filter { it.optBoolean(MixJson.MAG) }.joinToString { it.optString(MixJson.NAME) }) { startActivity(Intent(this, BandsActivity::class.java)) }
    }

    /** Records or songs, each to wish for with a tap; null: none came. */
    private fun zumWuenschen(ziel: ViewGroup, titel: Int, was: List<JSONObject>, zaehlen: Boolean = false): ViewGroup? {
        if (was.isEmpty()) return null
        val k = karte(ziel, getString(titel))
        was.forEachIndexed { i, w ->
            val name = w.optString(MixJson.NAME)
            val z = zeile(k, if (zaehlen) getString(R.string.mix_platz, i + 1, name) else name, HomesHttp.text(w, MixJson.TEXT))
            if (w.optBoolean(MixJson.WUNSCH)) {
                z.findViewById<TextView>(R.id.zeile_wort).setText(R.string.wort_wuenschen)
                z.setOnClickListener { tun(MixWort.WUNSCH, w.optString(MixJson.ID)) }
            }
        }
        return k
    }

    private fun mischen(o: JSONObject) = Frage.menue(
        this, getString(R.string.musik_mix), getString(R.string.mix_was),
        listOfNotNull(
            ActionItem(R.string.mix_neu_mischen, icon = R.drawable.ic_refresh) to { tun(MixWort.MISCHEN) },
            (ActionItem(R.string.mix_aus, icon = R.drawable.ic_nicht) to { tun(MixWort.AUS) }).takeIf { o.optBoolean(MixJson.AN) },
        ),
    )

    private fun tun(was: String, id: String? = null) = tun(Napi.MIX_TUN, JSONObject().put(FuerDichJson.TUN, was).putOpt(MixJson.ID, id), null, if (was == MixWort.MISCHEN) R.string.musik_mischt else R.string.wort_moment) { o -> HomesHttp.text(o, BlattJson.SATZ)?.let { leiste.sagen(it) } }

    private companion object {
        const val ERSTE = 5
    }
}

/** One band to find: its most-heard songs, to wish for, and whether there should be more like it. */
class BandActivity : Blatt(R.string.musik_entdecken, HomesPages.MUSIK_FUER_DICH, Napi.MIX) {
    override val vorrat = "band"

    override fun pfad(e: Napi.Endpoint): String = e.target(intent.getStringExtra(MixJson.ID))

    /** Of this band only: another one must not show it. */
    override fun behalten(o: JSONObject): Boolean = false

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val b = o.optJSONObject(MixJson.BAND) ?: return
        bandReihe(inhalt, b, null)
        val lieder = worte(b, MixJson.LIEDER)
        val k = karte(inhalt, getString(R.string.mix_lieder))
        if (lieder.isEmpty()) zeile(k, null, getString(R.string.mix_lieder_nicht))
        lieder.forEach { l ->
            val z = zeile(k, l, null)
            if (b.optBoolean(MixJson.WUNSCH)) {
                z.findViewById<TextView>(R.id.zeile_wort).setText(R.string.wort_wuenschen)
                z.setOnClickListener { senden(MixWort.WUNSCH, l) { leiste.sagen(it) } }
            }
        }
        val u = layoutInflater.inflate(R.layout.band_urteil, unten, false).also(unten::addView)
        u.findViewById<View>(R.id.band_ja).setOnClickListener { senden(MixWort.JA, null, ::fertig) }
        u.findViewById<View>(R.id.band_nein).setOnClickListener { senden(MixWort.NEIN, null, ::fertig) }
    }

    private fun senden(was: String, lied: String?, dann: (String) -> Unit) {
        val body = JSONObject().put(FuerDichJson.TUN, was).put(MixJson.ID, intent.getStringExtra(MixJson.ID)).putOpt(MixJson.NAME, lied)
        tun(Napi.MIX_TUN, body, null, R.string.wort_moment) { o -> HomesHttp.text(o, BlattJson.SATZ)?.let(dann) }
    }

    private fun fertig(satz: String) {
        setResult(RESULT_OK, Intent().putExtra(SATZ, satz))
        finish()
    }

    companion object {
        const val SATZ = "satz"

        fun intent(ctx: Context, id: String) = Intent(ctx, BandActivity::class.java).putExtra(MixJson.ID, id)
    }
}

/** The picture of the band [b], or the sign that stands for one. */
internal fun bandBild(v: ImageView, b: JSONObject) =
    Bilder.zeigen(v, listOfNotNull(HomesHttp.text(b, MixJson.BILD)?.let { Napi.MIX_BILD.target(it) }), R.drawable.ic_band)

private fun Activity.knopf(ziel: ViewGroup, titel: String, text: String?, los: () -> Unit) = zeile(ziel, titel, text?.takeIf { it.isNotEmpty() }).run {
    findViewById<View>(R.id.zeile_weiter).isVisible = true
    setOnClickListener { los() }
}

private fun Activity.bandReihe(ziel: ViewGroup, b: JSONObject, los: (() -> Unit)?) {
    val v = layoutInflater.inflate(R.layout.item_musik_lied, ziel, false)
    listOf(R.id.musik_nr, R.id.musik_ende).forEach { v.findViewById<View>(it).isVisible = false }
    v.findViewById<TextView>(R.id.musik_titel).text = b.optString(MixJson.NAME)
    v.findViewById<TextView>(R.id.musik_unten).text = b.optString(BlattJson.TEXT)
    v.findViewById<ImageView>(R.id.musik_zeichen).apply { if (los == null) isVisible = false else setImageResource(R.drawable.ic_weiter_pfeil) }
    v.findViewById<ImageView>(R.id.musik_bild).apply { setBackgroundResource(R.drawable.hoeren_rund) }.let { bandBild(it, b) }
    v.isClickable = los != null
    los?.let { v.setOnClickListener { _ -> it() } }
    ziel.addView(v)
}
