package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.ReiheBlatt
import cloud.dopp.homes.hoeren.player.SpielerActivity.Companion.zurueckZu
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.padForSystemBars

/** What plays in one room, whoever laid it on: the known player, for that speaker alone (owner 2026-12-28). */
class RaumActivity : AppCompatActivity(), SpielerAnsicht.Taten {
    private lateinit var ansicht: SpielerAnsicht
    private val uhr = Handler(Looper.getMainLooper())
    private val wiedergabe by lazy { Wiedergabe(this) {} }
    private var id: String? = null

    /** As it was last; it stays on the screen when it is over there. */
    private var raum: Raum? = null
    private var satz: String? = null
    private var reihe: ReiheBlatt? = null
    private val neu = { zeichnen() }

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_spieler)
        padForSystemBars(findViewById(R.id.spieler_root))
        ansicht = SpielerAnsicht(findViewById(R.id.spieler_root), this)
        id = savedInstanceState?.getString(RAUM) ?: intent.getStringExtra(RAUM)
        zurueckZu(Intent(this, HomeActivity::class.java), HoerenActivity.intent(this))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        id = intent.getStringExtra(RAUM)
        raum = null
        satz = null
        zeichnen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(RAUM, id)
    }

    override fun onStart() {
        super.onStart()
        Haus.hoeren(neu)
        Haus.lesen(this)
        takt()
    }

    override fun onStop() {
        super.onStop()
        Haus.nichtHoeren(neu)
        uhr.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        super.onDestroy()
        wiedergabe.ende()
    }

    private fun takt() {
        Haus.lesen(this, NACHFRAGEN)
        zeichnen()
        uhr.postDelayed(::takt, TAKT)
    }

    private fun zeichnen() {
        val jetzt = Haus.raum(id)
        raum = jetzt ?: raum
        reihe?.zeigen()
        val r = raum ?: return
        val z = r.stand(this)
        ansicht.zeigen(if (jetzt != null) z.copy(satz = satz) else z.copy(satz = satz ?: getString(R.string.hoeren_box_vorbei, r.box.name), spielt = false, wo = r.sekunden))
    }

    private fun mit(was: (Raum) -> Unit) = Haus.raum(id)?.let(was) ?: Unit

    private fun sagen(nein: String?) {
        satz = nein
        if (!isDestroyed) zeichnen()
    }

    private fun tun(was: Befehl, wert: Double = 0.0) = mit { Haus.steuern(this, it, was, wert, ::sagen) }

    override fun pause() = mit { Haus.pause(this, it, ::sagen) }

    override fun springen(vor: Boolean) = mit { r -> if (r.musik) tun(if (vor) Befehl.VOR else Befehl.ZURUECK) else suchen(r.wo() + if (vor) SPRUNG else -SPRUNG) }

    override fun suchen(sekunden: Double) = tun(Befehl.SPRINGEN, sekunden.coerceAtLeast(0.0))

    override fun laut(wert: Double) = tun(Befehl.LAUT, wert)

    override fun reihe() = mit { reihe = ReiheBlatt(this, wiedergabe, it.box) { reihe = null } }

    override fun schlaf() = mit { r ->
        SpielerActivity.schlafBlatt(this, r.stand(this)) { minuten, ende -> if (minuten == Schlafuhr.NACH_DIESEM) tun(Befehl.SCHLAFBIS, ende ?: 0.0) else tun(Befehl.SCHLAF, minuten.toDouble()) }
    }

    /** To another room, with its list and its place, for everybody. */
    override fun lautsprecher() = mit { r ->
        BoxenBlatt(this, wiedergabe, r.stueck(), r.box, handy = null) { nach ->
            sagen(getString(R.string.hoeren_box_startet, nach!!.name))
            Haus.umziehen(this, r.box, nach) { nein ->
                if (nein == null) id = nach.id
                sagen(nein)
            }
        }
    }

    override fun tempo() = Unit
    override fun kapitel(vor: Boolean) = Unit
    override fun herz() = Unit
    override fun webseite() = Unit

    companion object {
        private const val RAUM = "raum"
        private const val TAKT = 500L
        private const val NACHFRAGEN = 3000L
        private const val SPRUNG = 30.0

        fun intent(ctx: Context, id: String) = Intent(ctx, RaumActivity::class.java).putExtra(RAUM, id)
    }
}
