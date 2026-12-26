package cloud.dopp.homes.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.data.Napi.GastSpieltJson
import cloud.dopp.homes.hoeren.musik.Dazu
import cloud.dopp.homes.hoeren.player.SpielerAnsicht
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import okhttp3.RequestBody
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * The player for a guest (owner 2026-12-26: „Auf jeden Fall soll der Player 1:1 sein“): the family's screen and drawing
 * ([SpielerAnsicht]) for what the guest started on a speaker of the hosts. Homes says how it stands and takes every tap; when
 * something else plays there the screen closes.
 */
class GastSpielerActivity : AppCompatActivity(), SpielerAnsicht.Taten {
    private lateinit var ansicht: SpielerAnsicht
    private val http by lazy { Gast.http(applicationContext) }
    private val hinten = Executors.newSingleThreadExecutor()
    private val haupt = Handler(Looper.getMainLooper())
    private var o: JSONObject? = null
    private var gesagt = 0L
    private var dazu: Dazu? = null
    private var satz: String? = null
    private var tippt = 0

    private val uhr = object : Runnable {
        override fun run() {
            zeichnen()
            haupt.postDelayed(this, SEKUNDE)
        }
    }
    private val nochmal = Runnable { rufe(null) }

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_spieler)
        padForSystemBars(findViewById(R.id.spieler_root))
        ansicht = SpielerAnsicht(findViewById(R.id.spieler_root), this)
        Gast.zuletzt?.let(::angekommen)
    }

    override fun onStart() {
        super.onStart()
        uhr.run()
        rufe(null)
    }

    override fun onStop() {
        super.onStop()
        haupt.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        super.onDestroy()
        hinten.shutdown()
    }

    private fun rufe(body: RequestBody?, dann: (JSONObject?) -> Unit = {}) {
        haupt.removeCallbacks(nochmal)
        if (body != null) tippt++
        hinten.execute {
            val neu = Gast.anfrage(this, body)?.let { r -> HomesHttp.rufe(http, r, null, null) { c, b -> HomesHttp.json(b).takeIf { c == HTTP_OK } } }
            runOnUiThread {
                if (body != null) tippt--
                if (isDestroyed) return@runOnUiThread
                satz = if (neu == null) getString(R.string.gast_stumm) else HomesHttp.text(neu, BlattJson.FEHLER)
                if (neu != null && tippt == 0) angekommen(neu) // else what the next tap brings
                zeichnen()
                dann(neu)
                haupt.removeCallbacks(nochmal)
                haupt.postDelayed(nochmal, NOCHMAL)
            }
        }
    }

    private fun angekommen(neu: JSONObject) {
        o = neu
        gesagt = SystemClock.elapsedRealtime()
        Gast.zuletzt = neu
        val s = Gast.spielt(neu) ?: return finish()
        val lied = s.optString(GastSpieltJson.LIED)
        if (lied.isEmpty() || dazu?.lied == lied) return
        dazu = Dazu(lied)
        hinten.execute { Gast.dazu(this, http, lied)?.let { d -> runOnUiThread { if (!isDestroyed && dazu?.lied == lied) { dazu = d; zeichnen() } } } }
    }

    private fun zeichnen() {
        val s = o?.let(Gast::spielt) ?: return
        val lied = s.optString(GastSpieltJson.LIED)
        val z = Gast.stand(s, Gast.boxen(o!!).size, (SystemClock.elapsedRealtime() - gesagt) / SEKUNDE.toDouble(), dazu?.takeIf { it.lied == lied })
        ansicht.zeigen(z.copy(satz = satz ?: getString(if (z.spielt) R.string.gast_spielt else R.string.gast_haelt, z.box?.name)))
    }

    private fun steuern(was: String) {
        val s = o?.let(Gast::spielt) ?: return
        satz = getString(R.string.blatt_moment)
        zeichnen()
        rufe(Gast.tipp(s.optString(GastSpieltJson.BOX), Gast.STEUERN, was))
    }

    override fun pause() = steuern(if (o?.let(Gast::spielt)?.let { Gast.stand(it, 0).spielt } == true) "pause" else "weiter")

    override fun springen(vor: Boolean) = steuern(if (vor) "vor" else "zurueck")

    override fun suchen(sekunden: Double) = steuern("springen:$sekunden")

    override fun laut(wert: Double) = steuern("laut:$wert")

    /** The same on another of the speakers the invitation names; the old one is held. */
    override fun lautsprecher() {
        val jetzt = o ?: return
        val s = Gast.spielt(jetzt) ?: return
        val hier = s.optString(GastSpieltJson.BOX)
        val boxen = Gast.boxen(jetzt)
        val items = boxen.map { ActionItem(0, if (it.id == hier) ActionTone.PRIMARY else ActionTone.NORMAL, icon = R.drawable.ic_lautsprecher, wort = it.name) }
        ActionDialog.show(this, s.optString(BlattJson.TITEL), getString(R.string.gast_wo), ActionSheet(items), { i ->
            if (boxen[i].id != hier) {
                satz = getString(R.string.gast_startet)
                rufe(Gast.tipp(hier, Gast.STEUERN, "pause"))
                rufe(Gast.tipp(boxen[i].id, s.optString(FuerDichJson.TUN), s.optString(GaesteJson.WERT)))
            }
        }, {}, paintScrim = false)
    }

    // not a guest's: hidden on a speaker, or without a heart
    override fun tempo() = Unit
    override fun kapitel(vor: Boolean) = Unit
    override fun herz() = Unit
    override fun reihe() = Unit
    override fun schlaf() = Unit
    override fun webseite() = Unit

    companion object {
        private const val SEKUNDE = 1_000L
        private const val NOCHMAL = 5_000L
        private const val HTTP_OK = 200

        fun intent(ctx: android.content.Context) = Intent(ctx, GastSpielerActivity::class.java)
    }
}
