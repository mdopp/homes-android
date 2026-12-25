package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.hoeren.player.SpielerActivity.Companion.zurueckZu
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.ui.padForSystemBars
import java.util.concurrent.Executors

/**
 * „Podcasts, Bücher, Radio“ (owner 2026-12-24, -25): what one goes on with first, then the podcasts, the books by
 * author, the house's stations, which are added and deleted on a page of their own ([SENDER]); one field searches them all. With [FEED] one podcast and all its episodes, with [AUTOR] one author's
 * books. It stands at once from what the phone knows and asks Homes and the publishers behind it. A tap plays, the sign
 * beside it keeps the piece on the phone, then plays it right here; stop puts it out of „Weiter“.
 */
class PlayerListeActivity : AppCompatActivity(), ListeTaten {
    private lateinit var ablage: Ablage
    private lateinit var stand: TextView
    private lateinit var nochmal: TextView
    private lateinit var leiste: LaeuftGerade
    private lateinit var ziehen: SwipeRefreshLayout
    private val ansicht = ListeAnsicht(this)
    private val hinten = Executors.newSingleThreadExecutor()
    private val zeichner = Executors.newSingleThreadExecutor()
    private val uhr = Handler(Looper.getMainLooper())
    private val geaendert: () -> Unit = { zeichnen() }
    private lateinit var suche: EditText
    private lateinit var ort: Ort
    /** The stations found for the word in the field; null: none looked for. */
    private var gefunden: List<Pair<Stueck, Boolean>>? = null
    private val suchUhr = Handler(Looper.getMainLooper())
    private var gezeigt: Pair<Ort, String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hoeren)
        padForSystemBars(findViewById(R.id.hoeren_root))
        ablage = Ablage.von(this)
        stand = findViewById(R.id.hoeren_stand)
        nochmal = findViewById(R.id.hoeren_nochmal)
        ziehen = findViewById(R.id.hoeren_ziehen)
        ziehen.setColorSchemeResources(R.color.gestaltung_accent)
        ziehen.setProgressBackgroundColorSchemeResource(R.color.gestaltung_card)
        ziehen.setOnRefreshListener { holen(true) }
        findViewById<RecyclerView>(R.id.hoeren_liste).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = ansicht
            itemAnimator = null
        }
        ort = Ort(Reiter.entries[savedInstanceState?.getInt(REITER) ?: 0], intent.getStringExtra(FEED), intent.getStringExtra(AUTOR), intent.getBooleanExtra(SENDER, false))
        (ort.autor ?: ablage.podcasts.firstOrNull { it.feed == ort.feed }?.titel)?.let { findViewById<TextView>(R.id.hoeren_kopf).text = it }
        suche = findViewById(R.id.hoeren_suche)
        zurueckZu(Intent(this, HomeActivity::class.java), suche = suche)
        if (ort.sender) {
            findViewById<TextView>(R.id.hoeren_kopf).setText(R.string.radio_sender)
            suche.setHint(R.string.radio_name)
        }
        suche.doAfterTextChanged { if (ort.sender) senderSuchen() else zeichnen() }
        REITER_KNOEPFE.forEach { (id, r) -> findViewById<View>(id).setOnClickListener { zu(r) } }
        leiste = LaeuftGerade(this) { zeichnen() }
        zu(ort.reiter)
        if (savedInstanceState == null && intent.getBooleanExtra(NEU, false)) {
            zu(Reiter.PODCASTS)
            neu()
        }
    }

    private fun zu(r: Reiter) {
        ort = ort.copy(reiter = r)
        REITER_KNOEPFE.forEach { (id, seiner) -> findViewById<View>(id).isSelected = seiner == r }
        zeichnen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(REITER, ort.reiter.ordinal)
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
        listOf(uhr, suchUhr).forEach { it.removeCallbacksAndMessages(null) }
        hinten.execute { Laden.aufraeumen(applicationContext) } // what was put away, once it can no longer be taken back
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

    private fun sagen(satz: String?, wieder: Boolean, knopf: Int = R.string.hoeren_noch_einmal, tat: () -> Unit = { holen() }) {
        stand.text = satz
        stand.isVisible = satz != null
        nochmal.isVisible = wieder
        nochmal.setText(knopf)
        nochmal.setOnClickListener { tat() }
    }

    /** Draws what the phone knows; again each second while something loads. */
    private fun zeichnen() {
        if (zeichner.isShutdown) return
        val wo = ort
        val worte = suche.text.toString()
        findViewById<View>(R.id.hoeren_reiter).isVisible = wo.feed == null && wo.autor == null && !wo.sender && worte.isBlank()
        findViewById<View>(R.id.hoeren_reiter_radio).isVisible = ablage.sender != null
        val treffer = gefunden
        val spielt = leiste.spielt
        zeichner.execute {
            val zeilen = Liste(applicationContext, ablage, Speicher.von(applicationContext), ohneNetz, spielt).run { if (wo.sender) senderSeite(treffer) else zeilen(wo, worte) }
            runOnUiThread {
                val woanders = gezeigt != wo to worte
                gezeigt = wo to worte
                ansicht.submitList(zeilen) { if (woanders) findViewById<RecyclerView>(R.id.hoeren_liste).scrollToPosition(0) }
                uhr.removeCallbacksAndMessages(null)
                if (Laden.laeuft.isNotEmpty() || ablage.wuensche().containsValue(Wunsch.JETZT)) uhr.postDelayed({ zeichnen() }, SEKUNDE)
            }
        }
    }

    override fun spielen(s: Stueck) = startActivity(SpielerActivity.intent(this, s.id))

    override fun laden(s: Stueck, tat: Tat) {
        when (tat) {
            Tat.LADEN, Tat.NOCHMAL -> Laden.holen(applicationContext, s)
            Tat.STOPPEN -> hinten.execute { Laden.weg(applicationContext, s) }
            Tat.DA, Tat.SPIELT -> if (s.nurBox) spielen(s) else leiste.tippen(s) // its screen has the speakers
        }
    }

    override fun weglegen(s: Stueck) {
        val zurueck = ablage.weglegen(s.id)
        leiste.aufhoeren(s)
        sagen(getString(R.string.hoeren_weggelegt, s.titel), true, R.string.auftraege_rueckgaengig) {
            zurueck()
            sagen(null, false)
        }
    }

    override fun halten(s: Stueck) = if (s.radio != null) KachelIcon.sender(this, s) else fragen(getString(R.string.hoeren_weg_frage, s.titel), R.string.hoeren_weg) { hinten.execute { Laden.weg(applicationContext, s) } }

    private fun fragen(satz: String, ja: Int, dann: () -> Unit) {
        AlertDialog.Builder(this).setMessage(satz)
            .setPositiveButton(ja) { _, _ -> dann() }
            .setNegativeButton(R.string.hoeren_nein, null).show()
    }

    override fun oeffnen(o: Ort) = startActivity(Intent(this, PlayerListeActivity::class.java).putExtra(FEED, o.feed).putExtra(AUTOR, o.autor).putExtra(SENDER, o.sender))

    override fun sortieren() {
        val worte = Ordnung.entries.map { getString(it.wort) }.toTypedArray()
        AlertDialog.Builder(this).setSingleChoiceItems(worte, ablage.ordnung.ordinal) { d, i ->
            ablage.ordnen(Ordnung.entries[i])
            d.dismiss()
        }.show()
    }

    override fun neu() {
        val v = layoutInflater.inflate(R.layout.dialog_podcast, null)
        AlertDialog.Builder(this).setTitle(R.string.hoeren_dazu).setView(v)
            .setPositiveButton(R.string.hoeren_abonnieren) { _, _ -> v.findViewById<EditText>(R.id.hoeren_link).text.toString().trim().ifEmpty { null }?.let(::abonnieren) }
            .setNegativeButton(R.string.hoeren_nein, null).show()
    }

    private fun abonnieren(link: String) {
        sagen(getString(R.string.hoeren_abonniert_gerade), false)
        hinten.execute {
            val a = HoerenClient.fuer(this)?.abonnieren(link)
            if (a is Antwort.Ok) Abgleich.holen(applicationContext)
            runOnUiThread {
                sagen(antwort(a), false)
            }
        }
    }

    private fun antwort(a: Antwort<*>?): String = when (a) {
        null -> getString(R.string.share_not_paired)
        is Antwort.Ok -> a.wert.toString()
        else -> Abgleich.warum(this, a)
    }

    /** Asks Homes for stations once the typing rests; what was typed over meanwhile is dropped. */
    private fun senderSuchen() {
        val was = suche.text.toString().trim()
        suchUhr.removeCallbacksAndMessages(null)
        sagen(if (was.isEmpty()) null else getString(R.string.radio_sucht), false)
        if (was.isEmpty()) {
            gefunden = null
            return zeichnen()
        }
        suchUhr.postDelayed({
            bitten({ it.senderSuchen(was) }) { a ->
                if (was != suche.text.toString().trim()) return@bitten
                gefunden = if (a is Antwort.Ok) a.wert else null
                sagen(if (a is Antwort.Ok) null else antwort(a), a !is Antwort.Ok, tat = ::senderSuchen)
            }
        }, TIPPT)
    }

    override fun sender(z: Zeile.Sender) = if (z.eigen) {
        fragen(getString(R.string.radio_weg_frage, z.stueck.titel), R.string.hoeren_weg) { senderWeg(z.stueck) }
    } else {
        senderDazu(z.stueck)
    }

    private fun senderDazu(s: Stueck) {
        sagen(getString(R.string.radio_dazu_laeuft, s.titel), false)
        bitten({ it.senderDazu(s) }) { sagen(antwort(it), false) }
    }

    private fun senderWeg(s: Stueck) {
        sagen(getString(R.string.radio_weg_laeuft, s.titel), false)
        leiste.aufhoeren(s)
        bitten({ it.senderWeg(s) }) { a ->
            if (a is Antwort.Ok) sagen(getString(R.string.radio_weg, s.titel), true, R.string.auftraege_rueckgaengig) { senderDazu(s) } else sagen(antwort(a), false)
        }
    }

    /** Asks Homes behind the screen, takes over the stations it has then, and draws. */
    private fun <T> bitten(was: (HoerenClient) -> Antwort<T>, dann: (Antwort<T>?) -> Unit) {
        hinten.execute {
            val c = HoerenClient.fuer(this)
            val a = c?.let(was)
            if (c != null && a is Antwort.Ok) Abgleich.radio(ablage, c)
            runOnUiThread {
                dann(a)
                zeichnen()
            }
        }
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
        private const val AUTOR = "autor"
        private const val SENDER = "sender"
        private const val REITER = "reiter"
        private const val NEU = "neu"
        private val REITER_KNOEPFE = mapOf(R.id.hoeren_reiter_weiter to Reiter.WEITER, R.id.hoeren_reiter_podcasts to Reiter.PODCASTS, R.id.hoeren_reiter_buecher to Reiter.BUECHER, R.id.hoeren_reiter_radio to Reiter.RADIO)
        private const val SEKUNDE = 1000L
        private const val TIPPT = 500L
        private const val FRISCH = 5 * 60 * 1000L

        /** When Homes and the publishers were last asked with success; and whether the last time there was no net. */
        @Volatile private var gefragt = 0L

        @Volatile private var ohneNetz = false

        fun intent(ctx: Context) = Intent(ctx, PlayerListeActivity::class.java)

        /** The page to add and delete radio stations. */
        fun sender(ctx: Context) = intent(ctx).putExtra(SENDER, true)

        /** At once with the question for a podcast's link. */
        fun dazu(ctx: Context) = intent(ctx).putExtra(NEU, true)
    }
}
