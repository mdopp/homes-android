package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.addCallback
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.Napi.WunschWort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.hoeren.MusikDateienActivity
import cloud.dopp.homes.hoeren.PlatteActivity
import cloud.dopp.homes.hoeren.WuenscheActivity
import cloud.dopp.homes.hoeren.musik.Ansicht
import cloud.dopp.homes.hoeren.musik.Art
import cloud.dopp.homes.hoeren.musik.LiedBlatt
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MZeile
import cloud.dopp.homes.hoeren.musik.MusikClient
import cloud.dopp.homes.hoeren.musik.MusikSeite
import cloud.dopp.homes.hoeren.musik.Seiten
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.ZuhauseActivity
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.Ueberblick
import cloud.dopp.homes.ui.padForSystemBars
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage

/**
 * „Hören“, the one page for music, podcasts, books and radio (owner 2026-12-25: „Könnte da nicht einiges direkt in die
 * "Musik" integriert werden?“): its parts ([Reiter]) stay on top, one field searches them all, plus adds. On pages of
 * their own: what was heard ([GEHOERT]), one podcast ([FEED]), one author's books ([AUTOR]), the stations to add and
 * delete ([DAZU]). It stands at once from what the phone knows and asks Homes and the publishers behind it. A tap
 * plays, the sign beside it keeps the piece on the phone, then plays it right here; stop puts it out of „Weiter“.
 */
class HoerenActivity : MusikSeite(), ListeTaten {
    private lateinit var ablage: Ablage
    private lateinit var stand: TextView
    private lateinit var nochmal: TextView
    private lateinit var ziehen: SwipeRefreshLayout
    private val ansicht = Ansicht(this, ListeAnsicht(this))
    private val uhr = Handler(Looper.getMainLooper())
    private val geaendert: () -> Unit = { zeichnen() }
    private lateinit var suche: EditText
    private lateinit var ort: Ort
    /** What was found for the words in the field, to be added; null: nothing looked for. */
    private var gefunden: List<Zeile.Fund>? = null
    private val suchUhr = Handler(Looper.getMainLooper())
    private var gezeigt: Pair<Ort, String>? = null

    /** The areas this box has under „Hören“; none known: all are shown. */
    private val da by lazy { Ueberblick.bereiche(this, Ueberblick.HOEREN).map { it.id } }

    private val gast by lazy { ServerStore.zuGast(this) }

    private fun hat(vararg id: String) = da.isEmpty() && !gast || id.any(da::contains)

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
        ort = Ort(Reiter.entries[(savedInstanceState ?: intent.extras)?.getInt(REITER) ?: 0], intent.getStringExtra(FEED), intent.getStringExtra(AUTOR), Reiter.entries.getOrNull(intent.getIntExtra(DAZU, -1)), intent.getBooleanExtra(GEHOERT, false))
        val kopf = findViewById<Kopf>(R.id.hoeren_kopf)
        kopf.gross = Kopf.vonAussen(this, savedInstanceState) && ort.teil
        werIstDas(ort.autor.orEmpty())
        suche = findViewById(R.id.such_feld)
        benennen(kopf)
        onBackPressedDispatcher.addCallback(this) { zurueck() }
        findViewById<View>(R.id.such_dazu).run {
            contentDescription = getString(R.string.hoeren_hinzufuegen)
            isVisible = ort.teil && !gast
            setOnClickListener { hinzufuegen() }
        }
        findViewById<View>(R.id.such_zeile).isVisible = !ort.gehoert
        suche.doAfterTextChanged { if (ort.dazu != null) finden() else zeichnen() }
        REITER_KNOEPFE.forEach { (id, r) -> findViewById<View>(id).setOnClickListener { zu(r) } }
        findViewById<View>(R.id.hoeren_sortieren).setOnClickListener { sortieren() }
        leiste = LaeuftGerade(this) { zeichnen() }
        zu(ort.reiter)
        if (savedInstanceState == null) intent.getStringExtra(LINK)?.let(suche::setText)
    }

    /** What the page is called and what its field finds. */
    private fun benennen(kopf: Kopf) {
        val podcasts = ort.dazu == Reiter.PODCASTS
        when {
            ort.dazu != null -> kopf.text = getString(if (podcasts) R.string.hoeren_podcasts else R.string.radio_sender)
            ort.gehoert -> kopf.text = getString(R.string.gehoert_titel)
            else -> (ort.autor ?: ablage.podcasts.firstOrNull { it.feed == ort.feed }?.titel)?.let { kopf.text = it }
        }
        suche.setHint(if (podcasts) R.string.hoeren_dazu_name else if (ort.dazu != null) R.string.radio_name else if (gast) R.string.hoeren_suche_gast else R.string.hoeren_suche)
    }

    /** A word searched for is a step of its own. */
    private fun zurueck() = if (suche.text.isEmpty()) finish() else suche.setText("")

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
        sammlung.hoeren.add(geaendert)
        zeichnen()
        if (gefragt == 0L || SystemClock.elapsedRealtime() - gefragt > FRISCH) holen()
    }

    override fun onStop() {
        super.onStop()
        ablage.hoeren.remove(geaendert)
        sammlung.hoeren.remove(geaendert)
        listOf(uhr, suchUhr).forEach { it.removeCallbacksAndMessages(null) }
        hinten.execute { Laden.aufraeumen(applicationContext) } // what was put away, once it can no longer be taken back
    }

    /**
     * Asks Homes and the publishers; meanwhile and afterwards the line under the head says how it stands, pulled down
     * ([vonHand]) also what is new or that nothing is.
     */
    /** Asks who the author is; nobody's page asks nothing. */
    private fun werIstDas(autor: String) = hinten.execute { if (Ueber.holen(applicationContext, Wer.AUTOR, autor)) runOnUiThread { zeichnen() } }

    private fun holen(vonHand: Boolean = false) {
        if (ablage.podcasts.isEmpty() && !sammlung.hat) sagen(getString(R.string.hoeren_holt), false)
        hinten.execute {
            val vorher = ablage.podcasts
            val musik = if (ort.teil) musikHolen() else null
            if (hat(KannKey.RADIO)) HoerenClient.fuer(applicationContext)?.let { Abgleich.radio(ablage, it) }
            val warum = if (hat(KannKey.PODCASTS)) Abgleich.holen(applicationContext) else musik
            uhrzeit(warum)
            val satz = warum ?: if (vonHand) neues(ablage.neuSeit(vorher)) else null
            runOnUiThread {
                ziehen.isRefreshing = false
                sagen(satz, warum != null)
                if (warum == null) stand.postDelayed({ if (stand.text == satz) sagen(null) }, KURZ)
                zeichnen()
            }
        }
    }

    /** The music first, it comes at once; what was done without a net goes before it. Why it did not come; null also where the box has none. */
    private fun musikHolen(): String? {
        val c = MusikClient.fuer(this) ?: return getString(R.string.share_not_paired)
        if (!gast) {
            (c.seite() as? Antwort.Ok)?.let { Vorrat.merke(this, Alles.SEITE, it.wert.toString()) }
            c.nachreichen(sammlung)
        }
        val a = c.holen(sammlung)
        if (a is Antwort.Ok) cloud.dopp.homes.hoeren.musik.Vorrat.anstossen(applicationContext)
        return if (a is Antwort.Ok || (a as? Antwort.Nein)?.code == 404) null else antwort(a)
    }

    private fun neues(n: Int): String = if (n == 0) getString(R.string.hoeren_nichts_neues) else resources.getQuantityString(R.plurals.hoeren_neu_da, n, n)

    private fun uhrzeit(warum: String?) {
        ohneNetz = warum == getString(R.string.hoeren_kein_netz)
        gefragt = if (warum == null) SystemClock.elapsedRealtime() else 0
    }

    override fun sagen(satz: String?) = sagen(satz, false)

    private fun sagen(satz: String?, wieder: Boolean, knopf: Int = R.string.wort_noch_einmal, tat: () -> Unit = { holen() }) {
        stand.text = satz
        stand.isVisible = satz != null
        nochmal.isVisible = wieder
        nochmal.setText(knopf)
        nochmal.setOnClickListener { tat() }
    }

    /** Draws what the phone knows; again each second while something loads. */
    override fun zeichnen() {
        if (zeichner.isShutdown) return
        val wo = ort
        val worte = suche.text.toString()
        findViewById<View>(R.id.hoeren_reiter).isVisible = wo.teil && worte.isBlank()
        findViewById<View>(R.id.hoeren_sortieren).isVisible = wo.reiter == Reiter.BUECHER && ablage.buecher.isNotEmpty()
        findViewById<View>(R.id.hoeren_reiter_musik).isVisible = hat(KannKey.MUSIK_FUER_DICH, KannKey.MUSIK)
        findViewById<View>(R.id.hoeren_reiter_podcasts).isVisible = hat(KannKey.PODCASTS)
        findViewById<View>(R.id.hoeren_reiter_buecher).isVisible = hat(KannKey.PODCASTS) && !gast
        findViewById<View>(R.id.hoeren_reiter_radio).isVisible = ablage.sender != null
        val treffer = gefunden
        val spielt = leiste.spielt
        zeichner.execute {
            val speicher = Speicher.von(applicationContext)
            val liste = Liste(applicationContext, ablage, speicher, ohneNetz, spielt)
            val lied = spielt?.takeIf(Stueck::istMusik)?.removePrefix(Stueck.musikId(""))
            val zeilen = if (wo.dazu != null) liste.dazuSeite(wo.dazu, treffer, worte).map(MZeile::Andere) else Alles(applicationContext, ablage, sammlung, liste, Seiten(applicationContext, sammlung, lied, speicher.lieder(), ohneNetz || Lieder.ohneNetz(this))).zeilen(wo, worte)
            runOnUiThread {
                val woanders = gezeigt != wo to worte
                gezeigt = wo to worte
                ansicht.submitList(zeilen) { if (woanders) findViewById<RecyclerView>(R.id.hoeren_liste).scrollToPosition(0) }
                uhr.removeCallbacksAndMessages(null)
                if (Laden.laeuft.isNotEmpty() || ablage.wuensche().containsValue(Wunsch.JETZT)) uhr.postDelayed({ zeichnen() }, SEKUNDE)
            }
        }
    }

    override fun schein(b: Bitmap?) = Bilder.schein(findViewById(R.id.hoeren_root), b)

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
        sagen(getString(R.string.hoeren_weggelegt, s.titel), true, R.string.wort_rueckgaengig) {
            zurueck()
            sagen(null, false)
        }
    }

    override fun halten(s: Stueck) = if (s.radio != null) senderHalten(s) else if (gast) Unit else Frage.weg(this, s.titel, R.string.hoeren_weg_frage) { hinten.execute { Laden.weg(applicationContext, s) } }

    /** A station held: its icon, and, for the house, out of the list. */
    private fun senderHalten(s: Stueck) = if (gast) KachelIcon.sender(this, s) else Frage.menue(
        this, s.titel, null,
        listOf(
            ActionItem(R.string.kachel_als_icon, icon = R.drawable.ic_ctl_plus) to { KachelIcon.sender(this, s) },
            ActionItem(R.string.radio_aus_liste, icon = R.drawable.ic_nicht) to { Frage.weg(this, s.titel, R.string.radio_weg_frage) { senderWeg(s) } },
        ),
    )

    override fun oeffnen(o: Ort) = startActivity(intent(this, o.reiter).putExtra(FEED, o.feed).putExtra(AUTOR, o.autor).putExtra(DAZU, o.dazu?.ordinal ?: -1).putExtra(GEHOERT, o.gehoert))

    override fun oeffnen(o: MOrt) = when (o.art) {
        Art.GEHOERT -> oeffnen(Ort(gehoert = true))
        Art.RADIO -> zu(Reiter.RADIO)
        Art.PODCASTS -> zu(Reiter.PODCASTS)
        Art.BUECHER -> zu(Reiter.BUECHER)
        Art.PODCAST -> oeffnen(Ort(feed = o.was))
        Art.WUENSCHE -> startActivity(WuenscheActivity.intent(this, o.was))
        Art.DATEIEN -> startActivity(Intent(this, MusikDateienActivity::class.java))
        else -> super.oeffnen(o)
    }

    override fun wuenschen(was: String) = startActivity(WuenscheActivity.intent(this, WunschWort.MUSIK, WunschWort.BUCH, titel = was))

    /** Plus: everything that can be put here, each where it is done. */
    private fun hinzufuegen() {
        val b = LiedBlatt(this, getString(R.string.hoeren_hinzufuegen), getString(R.string.hoeren_was_dazu))
        if (hat(KannKey.PODCASTS)) b.mit(R.drawable.ic_modul_podcasts, getString(R.string.hoeren_dazu_podcast)) { oeffnen(Ort(dazu = Reiter.PODCASTS)) }
        if (ablage.sender != null) b.mit(R.drawable.ic_radio, getString(R.string.radio_sender)) { oeffnen(Ort(dazu = Reiter.RADIO)) }
        if (hat(KannKey.PLATTE, KannKey.DISCOGS)) b.mit(R.drawable.ic_modul_platte, getString(R.string.hoeren_dazu_platte)) { startActivity(Intent(this, PlatteActivity::class.java)) }
        if (hat(KannKey.PODCASTS)) b.mit(R.drawable.ic_buch, getString(R.string.hoeren_dazu_buch)) { buchDazu() }
        if (hat(KannKey.MUSIK)) {
            b.mit(R.drawable.ic_modul_musik, getString(R.string.musik_dateien)) { oeffnen(MOrt(Art.DATEIEN)) }
            b.mit(R.drawable.ic_wunsch, getString(R.string.wort_wunsch)) { wuenschen("") }
        }
        b.dialog.show()
    }

    private fun buchDazu() {
        val auf = listOf(ActionItem(R.string.widget_confirm_open, ActionTone.PRIMARY, icon = R.drawable.ic_modul_netzlaufwerk)).filter { Laufwerk.angeboten(KannStore.kann(this)) && Laufwerk.an(this) }
        ActionDialog.show(this, getString(R.string.hoeren_dazu_buch), getString(R.string.hoeren_dazu_buch_wie), ActionSheet(auf), { ZuhauseActivity.oeffnen(this) }, {}, paintScrim = false)
    }

    private fun sortieren() = Frage.wahl(this, R.string.musik_sortieren, Ordnung.entries.map { getString(it.wort) }, ablage.ordnung.ordinal) { ablage.ordnen(Ordnung.entries[it]) }

    private fun abonnieren(link: String) {
        sagen(getString(R.string.hoeren_abonniert_gerade), false)
        hinten.execute {
            val a = HoerenClient.fuer(this)?.abonnieren(link)
            if (a is Antwort.Ok) Abgleich.holen(applicationContext)
            runOnUiThread {
                sagen(antwort(a), false)
                gefunden = gefunden?.map { if (a is Antwort.Ok && it.podcast == link) it.copy(unten = getString(R.string.hoeren_dazu_schon), da = true) else it }
                zeichnen()
            }
        }
    }

    /** Asks Homes for stations or podcasts once the typing rests; what was typed over meanwhile is dropped. A link finds the podcast behind it. */
    private fun finden() {
        val was = suche.text.toString().trim()
        val podcasts = ort.dazu == Reiter.PODCASTS
        suchUhr.removeCallbacksAndMessages(null)
        val leer = was.isEmpty()
        sagen(if (leer) null else getString(if (podcasts) R.string.hoeren_dazu_sucht else R.string.radio_sucht), false)
        if (leer) {
            gefunden = null
            return zeichnen()
        }
        suchUhr.postDelayed({
            val liste = Liste(applicationContext, ablage, Speicher.von(applicationContext), ohneNetz)
            bitten({ c -> if (podcasts) c.podcastsSuchen(Liste.link(was) ?: was).dann { l -> Antwort.Ok(l.map { liste.fund(it) }) } else c.senderSuchen(was).dann { l -> Antwort.Ok(l.map { (s, da) -> liste.fund(s, da) }) } }) { a ->
                if (was != suche.text.toString().trim()) return@bitten
                gefunden = if (a is Antwort.Ok) a.wert else null
                sagen(if (a is Antwort.Ok) null else antwort(a), a !is Antwort.Ok, tat = ::finden)
            }
        }, TIPPT)
    }

    override fun dazu(z: Zeile.Fund) = z.sender?.let(::senderDazu) ?: abonnieren(z.podcast)

    private fun senderDazu(s: Stueck) {
        sagen(getString(R.string.radio_dazu_laeuft, s.titel), false)
        bitten({ it.senderDazu(s) }) { sagen(antwort(it), false) }
    }

    private fun senderWeg(s: Stueck) {
        sagen(getString(R.string.radio_weg_laeuft, s.titel), false)
        leiste.aufhoeren(s)
        bitten({ it.senderWeg(s) }) { a ->
            if (a is Antwort.Ok) sagen(getString(R.string.radio_weg, s.titel), true, R.string.wort_rueckgaengig) { senderDazu(s) } else sagen(antwort(a), false)
        }
    }

    /** Asks Homes behind the screen, takes over the stations it has then, and draws. */
    private fun <T> bitten(was: (HoerenClient) -> Antwort<T>, dann: (Antwort<T>?) -> Unit) {
        hinten.execute {
            val c = HoerenClient.fuer(this)
            val a = c?.let(was)
            if (c != null && a is Antwort.Ok && ort.dazu != Reiter.PODCASTS) Abgleich.radio(ablage, c)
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

    override fun webseite(p: Podcast) = p.seite?.let { Abschnitte.oeffnen(this, it.toUri()) } ?: Unit

    override fun alsIcon(feed: String) = KachelIcon.podcast(this, feed)

    override fun beenden(p: Podcast) = Frage.weg(this, p.titel, R.string.hoeren_ende_frage, R.string.hoeren_beenden) {
        sagen(getString(R.string.hoeren_endet), false)
        hinten.execute {
            val a = HoerenClient.fuer(this)?.beenden(p.feed)
            if (a is Antwort.Ok) Abgleich.holen(applicationContext)
            runOnUiThread { if (a is Antwort.Ok) finish() else sagen(antwort(a), false) }
        }
    }

    companion object {
        /** The books of one author. */
        fun autor(ctx: Context, name: String) = intent(ctx, Reiter.BUECHER).putExtra(AUTOR, name)

        private const val FEED = "feed"
        private const val AUTOR = "autor"
        private const val DAZU = "dazu"
        private const val LINK = "link"
        private const val REITER = "reiter"
        private const val GEHOERT = "gehoert"
        private val REITER_KNOEPFE = mapOf(R.id.hoeren_reiter_alles to Reiter.ALLES, R.id.hoeren_reiter_musik to Reiter.MUSIK, R.id.hoeren_reiter_podcasts to Reiter.PODCASTS, R.id.hoeren_reiter_buecher to Reiter.BUECHER, R.id.hoeren_reiter_radio to Reiter.RADIO)
        private const val SEKUNDE = 1000L
        private const val TIPPT = 500L
        private const val KURZ = 4000L
        private const val FRISCH = 5 * 60 * 1000L

        /** When Homes and the publishers were last asked with success; and whether the last time there was no net. */
        @Volatile private var gefragt = 0L

        @Volatile private var ohneNetz = false

        /** Another person's phone from now on: their Homes is asked at once. */
        fun vergessen() {
            gefragt = 0
        }

        /** The page that adds a podcast, with the one behind [link] looked for. */
        fun podcastDazu(ctx: Context, link: String) = intent(ctx).putExtra(DAZU, Reiter.PODCASTS.ordinal).putExtra(LINK, link)

        fun podcast(ctx: Context, feed: String) = intent(ctx, Reiter.PODCASTS).putExtra(FEED, feed)

        fun intent(ctx: Context, r: Reiter = Reiter.ALLES) = Intent(ctx, HoerenActivity::class.java).putExtra(REITER, r.ordinal)
    }
}
