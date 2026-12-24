package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.ui.padForSystemBars
import java.util.concurrent.Executors

/**
 * „Podcasts und Hörbücher“ (owner 2026-12-24): what is begun on top, then the newest episodes, the podcasts, the books
 * of the box; with [FEED] one podcast and all its episodes. It stands at once from what the phone knows and asks Homes
 * and the publishers behind it. A tap plays, the button beside it keeps the piece on the phone.
 */
class PlayerListeActivity : AppCompatActivity(), ListeTaten {
    private lateinit var ablage: Ablage
    private lateinit var stand: TextView
    private lateinit var nochmal: View
    private lateinit var ziehen: SwipeRefreshLayout
    private val ansicht = ListeAnsicht(this)
    private val hinten = Executors.newSingleThreadExecutor()
    private val zeichner = Executors.newSingleThreadExecutor()
    private val uhr = Handler(Looper.getMainLooper())
    private val geaendert: () -> Unit = { zeichnen() }
    private val feed: String? by lazy { intent.getStringExtra(FEED) }
    private var alle = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hoeren)
        padForSystemBars(findViewById(R.id.hoeren_root))
        ablage = Ablage.von(this)
        stand = findViewById(R.id.hoeren_stand)
        nochmal = findViewById(R.id.hoeren_nochmal)
        nochmal.setOnClickListener { holen() }
        ziehen = findViewById(R.id.hoeren_ziehen)
        ziehen.setColorSchemeResources(R.color.gestaltung_accent)
        ziehen.setProgressBackgroundColorSchemeResource(R.color.gestaltung_card)
        ziehen.setOnRefreshListener { holen(true) }
        findViewById<RecyclerView>(R.id.hoeren_liste).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = ansicht
            itemAnimator = null
        }
        feed?.let { f -> findViewById<TextView>(R.id.hoeren_kopf).text = ablage.podcasts.firstOrNull { it.feed == f }?.titel.orEmpty() }
    }

    override fun onStart() {
        super.onStart()
        ablage.hoeren.add(geaendert)
        zeichnen()
        if (gefragt == 0L || SystemClock.elapsedRealtime() - gefragt > FRISCH) holen()
    }

    override fun onStop() {
        super.onStop()
        ablage.hoeren.remove(geaendert)
        uhr.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        super.onDestroy()
        hinten.shutdown()
        zeichner.shutdown()
    }

    /**
     * Asks Homes and the publishers; meanwhile and afterwards the line under the head says how it stands, pulled down
     * ([vonHand]) also what is new or that nothing is.
     */
    private fun holen(vonHand: Boolean = false) {
        sagen(getString(R.string.hoeren_holt), false)
        hinten.execute {
            val vorher = ablage.podcasts
            val warum = Abgleich.holen(applicationContext)
            uhrzeit(warum)
            val satz = warum ?: if (vonHand) neues(ablage.neuSeit(vorher)) else null
            runOnUiThread {
                ziehen.isRefreshing = false
                sagen(satz, warum != null)
                zeichnen()
            }
        }
    }

    private fun neues(n: Int): String = if (n == 0) getString(R.string.hoeren_nichts_neues) else resources.getQuantityString(R.plurals.hoeren_neu_da, n, n)

    private fun uhrzeit(warum: String?) {
        ohneNetz = warum == getString(R.string.hoeren_kein_netz)
        gefragt = if (warum == null) SystemClock.elapsedRealtime() else 0
    }

    private fun sagen(satz: String?, wieder: Boolean) {
        stand.text = satz
        stand.isVisible = satz != null
        nochmal.isVisible = wieder
    }

    /** Draws what the phone knows; again each second while something loads. */
    private fun zeichnen() {
        if (zeichner.isShutdown) return
        zeichner.execute {
            val liste = Liste(applicationContext, ablage, Speicher.von(applicationContext), ohneNetz)
            val p = ablage.podcasts.firstOrNull { it.feed == feed }
            val zeilen = if (p == null) liste.alles(alle) else liste.podcast(p)
            runOnUiThread {
                ansicht.submitList(zeilen)
                uhr.removeCallbacksAndMessages(null)
                if (Laden.laeuft.isNotEmpty() || ablage.wuensche().containsValue(Wunsch.JETZT)) uhr.postDelayed({ zeichnen() }, SEKUNDE)
            }
        }
    }

    override fun spielen(s: Stueck) = startActivity(SpielerActivity.intent(this, s.id))

    override fun knopf(s: Stueck, tat: Tat) {
        when (tat) {
            Tat.LADEN -> Laden.holen(applicationContext, s)
            Tat.NICHT_LADEN -> hinten.execute { Laden.weg(applicationContext, s) }
            Tat.ENTFERNEN -> fragen(getString(R.string.hoeren_weg_frage, s.titel), R.string.hoeren_weg) { hinten.execute { Laden.weg(applicationContext, s) } }
        }
    }

    private fun fragen(satz: String, ja: Int, dann: () -> Unit) {
        AlertDialog.Builder(this).setMessage(satz)
            .setPositiveButton(ja) { _, _ -> dann() }
            .setNegativeButton(R.string.hoeren_nein, null).show()
    }

    override fun podcast(p: Podcast) = startActivity(Intent(this, PlayerListeActivity::class.java).putExtra(FEED, p.feed))

    override fun alleBuecher() {
        alle = true
        zeichnen()
    }

    override fun abonnieren(link: String) {
        ansicht.abonniert = true
        sagen(getString(R.string.hoeren_abonniert_gerade), false)
        hinten.execute {
            val a = HoerenClient.fuer(this)?.abonnieren(link)
            if (a is Antwort.Ok) Abgleich.holen(applicationContext)
            runOnUiThread {
                ansicht.abonniert = false
                sagen(antwort(a), false)
            }
        }
    }

    private fun antwort(a: Antwort<String>?): String = when (a) {
        null -> getString(R.string.share_not_paired)
        is Antwort.Ok -> a.wert
        else -> Abgleich.warum(this, a)
    }

    override fun immer(p: Podcast, an: Boolean) {
        ablage.immerNeueste(p.feed, an)
        Laden.neueste(applicationContext)
    }

    override fun beenden(p: Podcast) = fragen(getString(R.string.hoeren_ende_frage, p.titel), R.string.hoeren_beenden) {
        sagen(getString(R.string.hoeren_endet), false)
        hinten.execute {
            val a = HoerenClient.fuer(this)?.beenden(p.feed)
            if (a is Antwort.Ok) Abgleich.holen(applicationContext)
            runOnUiThread { if (a is Antwort.Ok) finish() else sagen(antwort(a), false) }
        }
    }

    companion object {
        private const val FEED = "feed"
        private const val SEKUNDE = 1000L
        private const val FRISCH = 5 * 60 * 1000L

        /** When Homes and the publishers were last asked with success; and whether the last time there was no net. */
        @Volatile private var gefragt = 0L

        @Volatile private var ohneNetz = false

        fun intent(ctx: Context) = Intent(ctx, PlayerListeActivity::class.java)
    }
}
