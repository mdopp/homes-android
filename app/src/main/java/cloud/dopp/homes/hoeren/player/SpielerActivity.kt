package cloud.dopp.homes.hoeren.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.hoeren.musik.Dazu
import cloud.dopp.homes.hoeren.musik.LiedBlatt
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MusikActivity
import cloud.dopp.homes.hoeren.musik.MusikClient
import cloud.dopp.homes.hoeren.musik.ReiheBlatt
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Art as Musikart
import cloud.dopp.homes.ui.padForSystemBars
import cloud.dopp.homes.widget.Frage
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The piece that plays, here or on a speaker: pause, 30 seconds back and forth, the bar over the whole, the chapters,
 * the speed or the speaker's volume. The service plays; closing this screen stops nothing. Opened with an [ID] it plays
 * that piece, else it shows what played last.
 */
class SpielerActivity : VonUnten(), SpielerAnsicht.Taten {
    private lateinit var ablage: Ablage
    private lateinit var ansicht: SpielerAnsicht
    private lateinit var wiedergabe: Wiedergabe
    private val hinten = Executors.newSingleThreadExecutor()

    /** The piece on the screen. */
    private var id: String? = null
    private var kapitelVon: String? = null

    /** The station asked about, and what it plays. */
    private var senderVon: String? = null
    private var sender: Ueber? = null
    private var dazu: Dazu? = null
    private val stueck: Stueck? get() = id?.let { Lieder.finden(this, it) }
    private var reihe: ReiheBlatt? = null

    /** The podcast whose newest episode is being asked for. */
    private var sucht: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_spieler)
        padForSystemBars(findViewById(R.id.spieler_root))
        ablage = Ablage.von(this)
        ansicht = SpielerAnsicht(findViewById(R.id.spieler_root), this)
        wiedergabe = Wiedergabe(this) { zeichnen() }.fragend(this)
        if (savedInstanceState != null) intent.removeExtra(ID) // turned, not opened again
    }

    override fun darunter() = liste(this, id)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        wiedergabe.verbinden {
            intent.getStringExtra(FEED)?.let { return@verbinden neueste(it) }
            val gewollt = intent.getStringExtra(ID)?.let { Lieder.finden(this, it) }
            intent.removeExtra(ID)
            id = gewollt?.id ?: id ?: wiedergabe.laufendes() ?: ablage.zuletzt
            if (stueck == null) { // nothing heard yet: the list to choose from
                if (isTaskRoot) startActivity(HoerenActivity.intent(this)) // else it lies below
                finish()
            } else if (gewollt != null && gewollt.id != wiedergabe.laufendes()) wiedergabe.spielen(gewollt)
        }
    }

    /** Asks [feed] what is newest and plays that; what the phone knows of it when no answer comes soon. */
    private fun neueste(feed: String) {
        intent.removeExtra(FEED)
        fun podcast() = ablage.podcasts.firstOrNull { it.feed == feed }
        fun dran() {
            if (sucht != feed || isDestroyed) return
            sucht = null
            val s = podcast()?.folgen?.firstOrNull() ?: return finish() // its page lies below and says why
            id = s.id
            if (s.id != wiedergabe.laufendes()) wiedergabe.spielen(s) else zeichnen()
        }
        sucht = feed
        id = podcast()?.folgen?.firstOrNull()?.id
        zeichnen()
        hinten.execute {
            try {
                podcast()?.let { ablage.folgen(Feed.laden(feed, it.titel)) }
            } catch (ignored: IOException) {
                // no net, or the publisher is silent: the newest the phone knows
            }
            runOnUiThread(::dran)
        }
        window.decorView.postDelayed(::dran, GEDULD)
    }

    override fun onStop() {
        super.onStop()
        wiedergabe.trennen()
    }

    override fun onDestroy() {
        super.onDestroy()
        wiedergabe.ende()
        hinten.shutdown()
    }

    private fun zeichnen() {
        wiedergabe.laufendes()?.takeIf { Stueck.istMusik(it) && Stueck.istMusik(id) }?.let { id = it } // the next song came
        reihe?.zeigen()
        val s = stueck ?: return
        val z = wiedergabe.stand(s).run { copy(stueck = stueck.copy(web = ablage.seite(s), text = if (s.radio == null) s.text else sender?.takeIf { senderVon == s.radio }?.text.orEmpty()), dazu = this@SpielerActivity.dazu?.takeIf { it.lied == s.musik }) }
        ansicht.zeigen(if (sucht == null) z else z.copy(satz = getString(R.string.hoeren_sucht_neueste)))
        Ueber.quelle(findViewById(R.id.ueber_quelle), sender?.takeIf { s.radio != null && senderVon == s.radio })
        kapitelHolen(s)
        s.radio?.let(::senderHolen)
        dazuHolen(s.musik ?: return)
    }

    /** An episode's chapters are looked for once it is on the screen; without a net another time. */
    private fun kapitelHolen(s: Stueck) {
        if (s.musik != null || s.teile.isEmpty()) return
        if (s.kapitel != null || kapitelVon == s.id) return
        kapitelVon = s.id
        hinten.execute {
            try {
                ablage.kapitel(s.id, Kapitel.holen(applicationContext, s))
            } catch (ignored: IOException) {
                // no net: the next time it is opened
            }
        }
    }

    /** What the station is; at once what the phone knows. */
    private fun senderHolen(adresse: String) {
        if (senderVon == adresse) return
        senderVon = adresse
        sender = null
        hinten.execute {
            fun zeigen() = Ueber.gemerkt(applicationContext, Wer.SENDER, adresse).let { u -> runOnUiThread { if (senderVon == adresse && !isDestroyed) { sender = u; zeichnen() } } }
            zeigen()
            if (Ueber.holen(applicationContext, Wer.SENDER, adresse)) zeigen()
        }
    }

    /** A song's wave and words, once it is on the screen. */
    private fun dazuHolen(lied: String) {
        if (dazu?.lied == lied) return
        dazu = Dazu(lied)
        hinten.execute { Dazu.holen(applicationContext, lied).let { d -> runOnUiThread { if (dazu?.lied == lied) dazu = d } } }
    }

    private fun mit(was: (Stueck) -> Unit) = stueck?.let(was) ?: Unit

    override fun pause() = mit(wiedergabe::pause)

    override fun springen(vor: Boolean) = mit { if (it.musik != null) wiedergabe.lied(vor) else wiedergabe.springen(it, vor) }

    override fun suchen(sekunden: Double) = mit { wiedergabe.suchen(it, sekunden) }

    override fun kapitel(vor: Boolean) = mit { s -> Kapitel.ziel(s.kapitel.orEmpty(), wiedergabe.stand(s).wo, vor)?.let { wiedergabe.suchen(s, it) } }

    override fun laut(wert: Double) = wiedergabe.laut(wert)

    override fun herz() = mit { s ->
        val lied = s.musik ?: return@mit
        Sammlung.von(this).run { mitHerz(lied, !herz(lied)) }
        hinten.execute { MusikClient.fuer(this)?.nachreichen(Sammlung.von(this)) }
        zeichnen()
    }

    override fun webseite() = mit { s -> ablage.seite(s)?.let { Abschnitte.oeffnen(this, it.toUri()) } }

    /** To the band, or to the author's books. */
    override fun wer() = mit { s -> wessen(this, s)?.let(::startActivity) }

    override fun reihe() {
        reihe = ReiheBlatt(this, wiedergabe) { reihe = null }
    }

    /** It stops, here or on a speaker: in some minutes, or after this song or chapter; an episode and a station have nothing after them. */
    override fun schlaf() = mit { s ->
        schlafBlatt(this, wiedergabe.stand(s)) { minuten, ende -> wiedergabe.schlafen(s, minuten, ende) }
    }

    override fun tempo() = Frage.wahl(this, R.string.hoeren_tempo_wort, SpielerAnsicht.TEMPI.map { SpielerAnsicht.tempoWort(this, it) }, SpielerAnsicht.TEMPI.indexOf(ablage.tempo)) { wiedergabe.tempo(SpielerAnsicht.TEMPI[it]) }

    override fun lautsprecher() = mit { s -> BoxenBlatt(this, wiedergabe, s, wiedergabe.stand(s).box, hinten = hinten) { b -> if (b == null) wiedergabe.hierWeiter(s) else wiedergabe.dorthin(s, b) } }

    companion object {
        private const val ID = "id"
        private const val FEED = "feed"
        private const val GEDULD = 4000L
        private val SCHLAF = listOf(15, 30, 45)
        private const val STUNDE = 60

        /** The page of who made [s]: its band, or its author's books. */
        fun wessen(ctx: Context, s: Stueck): Intent? {
            val band = s.musik?.let { Sammlung.von(ctx).lied(it) }?.band
            return if (band != null) MusikActivity.intent(ctx, MOrt(Musikart.BAND, band)) else if (s.buch != null) HoerenActivity.autor(ctx, s.von) else null
        }

        /** When what [z] shows is to stop: in some minutes, or with this song or chapter, which ends at the seconds [stellen] hears. */
        fun schlafBlatt(a: Activity, z: Spielstand, stellen: (Int, Double?) -> Unit) {
            val s = z.stueck
            val b = LiedBlatt(a, a.getString(R.string.schlafuhr), z.box?.let { a.getString(R.string.schlaf_box, it.name) } ?: a.getString(R.string.schlaf_wie))
            val ende = if (s.musik != null) z.dauer else Kapitel.ende(s.kapitel.orEmpty(), z.wo, z.dauer).takeIf { z.springt }
            val nach = ende?.takeIf { it > 0 }?.let { Schlafuhr.NACH_DIESEM to a.getString(if (s.musik != null) R.string.schlaf_nach_lied else R.string.schlaf_nach_kapitel) }
            val zeiten = SCHLAF.map { it to a.getString(R.string.wort_minuten, it) } + (STUNDE to a.getString(R.string.schlaf_stunde)) + listOfNotNull(nach)
            val alle = if (z.schlaf == null) zeiten else zeiten + (Schlafuhr.AUS to a.getString(R.string.schlaf_aus))
            alle.forEach { (minuten, wort) -> b.mit(if (minuten == Schlafuhr.AUS) R.drawable.ic_nicht else R.drawable.ic_mond, wort) { stellen(minuten, ende) } }
            b.dialog.show()
        }

        /** What lies below the player: „Hören“, at the part of [id], else of what played last. */
        private fun liste(ctx: Context, id: String? = null) = HoerenActivity.intent(ctx, Reiter.von(id ?: Ablage.von(ctx).zuletzt))

        /** The list, and over it what plays or played last. */
        fun hinterListe(ctx: Context) = arrayOf(liste(ctx), Intent(ctx, SpielerActivity::class.java))

        /** Plays the newest episode of [feed]. */
        fun neueste(ctx: Context, feed: String) = Intent(ctx, SpielerActivity::class.java).putExtra(FEED, feed)

        fun intent(ctx: Context, id: String) = Intent(ctx, SpielerActivity::class.java).putExtra(ID, id)
    }
}
