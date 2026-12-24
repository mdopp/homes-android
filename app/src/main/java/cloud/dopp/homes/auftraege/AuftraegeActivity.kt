package cloud.dopp.homes.auftraege

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import cloud.dopp.homes.HomesConfig
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.ausloeser.AusloeserActivity
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/**
 * Aufträge (laib ADR 0038 §4; the owner's redesign 2026-12-04: minimal, self-explanatory, room for the keyboard): the
 * Auftragsbrett on the admin's phone. The list in the order of what waits for him ([Ansicht.ordnen]), the done ones
 * folded under „Erledigt (n)“, and below it one line like a chat's that files a new card; a card is its chat
 * ([KarteAnsicht]). Folded one pane: the list, or the card with its back arrow; from 600 dp wide (unfolded, a tablet)
 * the list and the card side by side. The open card survives a fold or unfold, a turn and a recreate; switched away
 * and back (the launcher's icon too, HomeActivity is no singleTask any more: the owner's field test 2026-12-06) the
 * screen is exactly as he left it, and after Android dropped it in the background the card, the place he read and the
 * folded „Erledigt“ come back from the saved state. A real close (swiped away) starts fresh. Opened from
 * Mehr, by `cloud.dopp.homes://auftrag/<id>` and by Homes' `https://www.<domain>/auftraege/<id>` (the Bote's nudge);
 * by `…/auftraege/besprechen/<n>` from Laib's Inbox („Mit der Box besprechen“, laib#1429) it asks Homes for the card
 * that talks entry n through and opens it, saying so in place while it asks and why when it could not.
 * Looks again every few seconds while a card runs, now and then otherwise, and only while it is on screen. What a
 * card is and does is the board's; the app shows it.
 */
class AuftraegeActivity : ComponentActivity() {

    internal var client: AuftraegeClient? = null
    internal var offen: String? = null
    private var karten: List<Karte> = emptyList()
    private var erledigtAuf = false
    /** What „Mit der Box besprechen“ says above the list while Homes files the card, or why it could not. */
    private var hinweis: String? = null
    private val haupt = Handler(Looper.getMainLooper())
    private var sichtbar = false
    /** Has Homes answered the list since the screen opened (the kept one no longer draws over it)? */
    private var geladen = false
    /** The open card whose chat Homes has answered since it opened (the kept one no longer draws over it), and the
     *  one drawn from what is kept or its row until then (a failed answer is said over it). */
    private var frisch: String? = null
    private var platzhalter: String? = null
    internal lateinit var karte: KarteAnsicht
        private set
    internal lateinit var skills: SkillsAnsicht
        private set
    internal lateinit var weg: Wegraeumen
        private set

    /** Which tab the list pane shows: the board's cards, or the skills (the owner's sketch 2026-12-06). */
    internal var tab = TAB_AUFTRAEGE
        private set

    /** The skill whose detail is open (where a card opens); null: none. */
    internal var skillWahl: String? = null
        private set
    private lateinit var neu: Eingabe
    private val nochmal = Runnable { laden() }

    /** The tabs' sideways swipe, before the views get a touch. */
    private val tabWisch by lazy { TabWisch(this) { super@AuftraegeActivity.dispatchTouchEvent(it) } }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = tabWisch.nimmt(ev) || super.dispatchTouchEvent(ev)

    /** Is the keyboard open now (the window's insets say so)? */
    internal var tastatur = false
        private set

    /** The system back while only one pane shows: from a card to where it was opened (the list, or a skill's detail),
     *  from a skill's detail to the skills. */
    private val zurListe = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = zurueck()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_auftraege)
        client = clientFuer(this)?.also { c -> c.merke = { name, body -> Vorrat.merke(applicationContext, name, body) } }
        offen = savedInstanceState?.getString(OFFEN) ?: idAus(intent?.data)
        tab = savedInstanceState?.getString(TAB) ?: TAB_AUFTRAEGE
        skillWahl = savedInstanceState?.getString(SKILL)
        weg = Wegraeumen(this)
        karte = KarteAnsicht(this)
        skills = SkillsAnsicht(this)
        erledigtAuf = savedInstanceState?.getBoolean(ERLEDIGT_AUF) ?: false
        savedInstanceState?.takeIf { it.containsKey(GELESEN) }?.let { karte.wieder(it.getInt(GELESEN)) }
        neu = Eingabe(this, findViewById(R.id.auftraege_neu), null)
        einruecken()
        findViewById<View>(R.id.auftraege_zurueck).setOnClickListener { oeffne(null) }
        findViewById<View>(R.id.auftraege_tab_auftraege).setOnClickListener { zeigeTab(TAB_AUFTRAEGE) }
        findViewById<View>(R.id.auftraege_tab_skills).setOnClickListener { zeigeTab(TAB_SKILLS) }
        findViewById<View>(R.id.auftraege_tab_automationen).run {
            visibility = if (KannStore.kann(context)?.hat(Liste.MEHR, KannKey.AUSLOESER) == true) View.VISIBLE else View.GONE
            setOnClickListener { startActivity(Intent(context, AusloeserActivity::class.java)) } // the family's own screen, the same for all
        }
        if (client == null) findViewById<TextView>(R.id.auftraege_liste_status).setText(R.string.auftraege_nicht_gekoppelt)
        onBackPressedDispatcher.addCallback(this, zurListe)
        anordnen()
        if (client != null) ausVorrat()
        if (savedInstanceState == null) inboxAus(intent?.data)?.let(::besprechen)
    }

    /** The list and the skills as Homes said them last time, drawn at once (read off the main thread); Homes' answer,
     *  when it comes, draws over them in place. Nothing kept: „Lädt …“ until it answers. */
    private fun ausVorrat() {
        if (!geladen) findViewById<TextView>(R.id.auftraege_liste_status).setText(R.string.auftraege_laedt)
        offen?.let(::karteAusVorrat) // opened by a link: its card too
        thread(name = "auftraege-vorrat") {
            val liste = Vorrat.lies(this, AuftraegeClient.VORRAT_LISTE)?.let { AuftraegeClient.kartenAus(HomesHttp.json(it)) }
            val sk = Vorrat.lies(this, AuftraegeClient.VORRAT_SKILLS)?.let { Skills.skillsAus(HomesHttp.json(it)) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (liste != null && !geladen) zeigeListe(Antwort.Ok(liste))
                sk?.let(skills::ausVorrat)
            }
        }
    }

    /** Edge to edge (the same on every Android): the root padded by the system bars, and by the keyboard while it is
     *  open, so the field sits right above it and nothing hides under the header or the keys. */
    private fun einruecken() {
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.auftraege_root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            val auf = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (auf != tastatur) {
                tastatur = auf
                karte.kopf()
            }
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (inboxAus(intent.data) != null || idAus(intent.data) != null) tab = TAB_AUFTRAEGE // a link opens a card: the Aufträge in front
        inboxAus(intent.data)?.let(::besprechen) ?: idAus(intent.data)?.let(::oeffne)
    }

    /** „Mit der Box besprechen“ (laib#1429): Homes files or finds the card for Inbox entry [n]; then it opens. */
    private fun besprechen(n: Int) {
        val c = client ?: return
        oeffne(null)
        hinweis = getString(R.string.auftraege_besprechen_laeuft, n)
        zeigeListe()
        thread(name = "auftraege-besprechen") {
            val a = c.besprechen(n)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (a is Antwort.Ok) {
                    oeffne(a.wert)
                } else {
                    hinweis = satz(this, a, R.string.auftraege_besprechen_homes_alt)
                    zeigeListe()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(OFFEN, offen)
        outState.putBoolean(ERLEDIGT_AUF, erledigtAuf)
        outState.putString(TAB, tab)
        outState.putString(SKILL, skillWahl)
        karte.merken()?.let { outState.putInt(GELESEN, it) }
    }

    /** Fold, unfold, turn: handled here (the manifest's configChanges), so the card, its field and a recording stay. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        anordnen()
        zeigeListe()
    }

    override fun onResume() {
        super.onResume()
        sichtbar = true
        laden()
        skills.laden() // the Skills tab beside it ready before it is tapped
    }

    override fun onPause() {
        super.onPause()
        sichtbar = false
        haupt.removeCallbacks(nochmal)
        weg.jetzt() // leaving: a card waiting out „Rückgängig“ is cleared now, not lost
    }

    override fun onDestroy() {
        karte.weg()
        neu.weg()
        super.onDestroy()
    }

    /** Opens [id] (null: back to the list), drawn at once from what is kept, and fetches it beside the list. */
    fun oeffne(id: String?) {
        offen = id
        frisch = null
        platzhalter = null
        if (hinweis != null) findViewById<TextView>(R.id.auftraege_liste_status).text = null // the talk's line ends with it
        hinweis = null
        karte.leeren()
        anordnen()
        zeigeListe()
        if (id != null) karteAusVorrat(id)
        laden()
    }

    /** The card's chat as kept from the last time, else its row's title and state: never an empty pane while Homes
     *  is asked; its answer draws over it in place. */
    private fun karteAusVorrat(id: String) {
        karten.firstOrNull { it.id == id }?.let { platzhalter = id; karte.zeigen(Antwort.Ok(Verlauf(it, emptyList()))) }
        thread(name = "auftrag-vorrat") {
            val v = Vorrat.lies(this, AuftraegeClient.vorratKarte(id))?.let { AuftraegeClient.verlaufAus(HomesHttp.json(it)) }
            runOnUiThread { if (v != null && wartetAuf(id)) platzhalter = id.also { karte.zeigen(Antwort.Ok(v)) } }
        }
    }

    /** Is [id] open, and Homes' answer for it not yet drawn? */
    private fun wartetAuf(id: String) = !isDestroyed && offen == id && frisch != id

    /** Back while one pane shows: a card closes (to the list or the skill it came from), a skill's detail closes. */
    fun zurueck() = if (offen != null) oeffne(null) else waehleSkill(null)

    /** The list pane's tab: the board's cards or the skills; the skills are asked for when their tab first shows. */
    fun zeigeTab(t: String) {
        tab = t
        if (t == TAB_SKILLS) skills.laden()
        zeigeListe()
        skillsGezeigt()
    }

    /** A skill's detail opens where a card opens (beside the list unfolded, the whole screen folded); null closes it. */
    fun waehleSkill(name: String?) {
        if (name != skillWahl) skills.vergessen()
        skillWahl = name
        if (name != null && offen != null) {
            offen = null
            karte.leeren()
        }
        anordnen()
        skillsGezeigt()
    }

    /** The skills drawn again: the list (the chosen row marked) and the open detail. */
    fun skillsGezeigt() {
        skills.listeZeichnen()
        skills.detailZeichnen()
        anordnen()
    }

    private fun zeige(id: Int, ja: Boolean) {
        findViewById<View>(id).visibility = if (ja) View.VISIBLE else View.GONE
    }

    /** The list pane's tab: its heads (the one in front ink), its list, and the empty right pane's hint. */
    private fun tabZeigen(skillsTab: Boolean) {
        zeige(R.id.auftraege_liste_scroll, !skillsTab)
        zeige(R.id.skills_pane, skillsTab)
        findViewById<TextView>(R.id.auftraege_tab_auftraege).setTextColor(getColor(if (skillsTab) R.color.gestaltung_faint else R.color.gestaltung_ink))
        findViewById<TextView>(R.id.auftraege_tab_skills).setTextColor(getColor(if (skillsTab) R.color.gestaltung_ink else R.color.gestaltung_faint))
        findViewById<TextView>(R.id.auftraege_karte_leer).setText(if (skillsTab) R.string.skills_waehlen else R.string.auftraege_waehlen)
    }

    /** One pane or two, by the width the window has now. */
    private fun anordnen() {
        val zwei = breit(this)
        val liste = findViewById<View>(R.id.auftraege_liste_pane)
        val karte = findViewById<View>(R.id.auftraege_karte_pane)
        val p = Ansicht.panes(zwei, tab == TAB_SKILLS, offen != null, Skills.gewaehlt(skills.skills, skillWahl) != null)
        zeige(R.id.auftraege_liste_pane, p.liste)
        zeige(R.id.auftraege_karte_pane, p.rechts)
        zeige(R.id.skill_detail, p.detail)
        zeige(R.id.auftraege_karte_inhalt, !p.detail)
        zeige(R.id.skill_zurueck, !zwei)
        val skillsTab = tab == TAB_SKILLS
        tabZeigen(skillsTab)
        // side by side: the list two fifths of the width, the card the rest; else each the whole width
        val listeBreite = if (zwei) resources.displayMetrics.widthPixels * 2 / 5 else LinearLayout.LayoutParams.MATCH_PARENT
        liste.layoutParams = LinearLayout.LayoutParams(listeBreite, LinearLayout.LayoutParams.MATCH_PARENT)
        karte.layoutParams = if (zwei) {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        zeige(R.id.auftraege_zurueck, !zwei)
        zurListe.isEnabled = p.zurueck
        // unfolded with a card open: only the card's field, not a second one for a new card beside it; none on the Skills tab
        zeige(R.id.auftraege_neu, !skillsTab && Ansicht.neuesFeld(zwei, offen != null))
        this.karte.anordnen(offen == null)
    }

    /** The list and, when one is open, the card; then the next look, sooner while something runs. */
    fun laden() {
        haupt.removeCallbacks(nochmal)
        val c = client ?: return
        val id = offen
        thread(name = "auftraege") {
            // the open card beside the list, not after it
            val karteHolen = id?.let { i -> FutureTask(Callable { c.zeige(i) }).also { thread(name = "auftraege-karte", block = it::run) } }
            val liste = c.liste()
            val verlauf = karteHolen?.get()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                geladen = true
                zeigeListe(liste)
                if (verlauf != null && id == offen) {
                    when {
                        verlauf is Antwort.Ok -> frisch = id
                        platzhalter == id && frisch != id -> karte.sage(satz(this, verlauf)) // over what is kept or the row: still said
                    }
                    karte.zeigen(verlauf)
                }
                // sooner while something runs or the household model writes its answer (the open card's own word too)
                val schnell = karten.any(Ansicht::schnell) || (verlauf is Antwort.Ok && Ansicht.schnell(verlauf.wert.karte))
                if (sichtbar) haupt.postDelayed(nochmal, if (schnell) SCHNELL_MS else LANGSAM_MS)
            }
        }
    }

    private fun zeigeListe(liste: Antwort<List<Karte>>? = null) {
        val status = findViewById<TextView>(R.id.auftraege_liste_status)
        when (liste) {
            null -> Unit
            is Antwort.Ok -> {
                karten = liste.wert
                weg.gesehen(karten)
                status.text = if (karten.isEmpty()) getString(R.string.auftraege_leer) else null
            }
            else -> status.text = satz(this, liste)
        }
        hinweis?.let { status.text = it }
        status.visibility = if (status.text.isNullOrEmpty() || tab == TAB_SKILLS) View.GONE else View.VISIBLE
        if (weg.haeltListe()) return // a row in his hand: drawn when he lets go
        val box = findViewById<LinearLayout>(R.id.auftraege_liste)
        box.removeAllViews()
        val o = Ansicht.ordnen(karten.filter { it.id !in weg.versteckt })
        o.offen.forEach { box.addView(zeile(it, false)) }
        if (o.erledigt.isEmpty()) return
        box.addView(Ansicht.erledigtZeile(this, o.erledigt.size, erledigtAuf) { erledigtAuf = !erledigtAuf; zeigeListe() })
        if (erledigtAuf) o.erledigt.forEach { box.addView(zeile(it, true)) }
    }

    /** The list drawn again from what it has (a card cleared away or back). */
    fun listeNeu() = zeigeListe()

    /** A row: tapped, its card opens; swiped aside, long pressed or by TalkBack's action, it is cleared away ([Wegraeumen]). */
    private fun zeile(k: Karte, leise: Boolean): View =
        weg.anRow(Ansicht.zeile(findViewById(R.id.auftraege_liste), k, k.id == offen, leise) { oeffne(k.id) }, k)

    companion object {
        private const val OFFEN = "offen"
        private const val ERLEDIGT_AUF = "erledigt_auf"
        private const val GELESEN = "gelesen"
        private const val TAB = "tab"
        private const val SKILL = "skill"
        const val TAB_AUFTRAEGE = "karten"
        const val TAB_SKILLS = "skills"
        private const val SCHNELL_MS = 4_000L
        private const val LANGSAM_MS = 20_000L
        private const val BREIT_DP = 600
        private const val AUFTRAG_HOST = "auftrag"
        private const val AUFTRAEGE_PFAD = "auftraege"

        fun breit(ctx: Context): Boolean = ctx.resources.configuration.screenWidthDp >= BREIT_DP

        /** The client of the paired Homes; null when the phone is not paired. */
        fun clientFuer(ctx: Context): AuftraegeClient? {
            val base = ServerStore.baseUrl(ctx) ?: return null
            val token = TokenStore.get(ctx) ?: return null
            return AuftraegeClient(base, token)
        }

        /** The card a link names: `cloud.dopp.homes://auftrag/<id>` or `https://<homes>/auftraege/<id>`. */
        fun idAus(uri: Uri?): String? {
            uri ?: return null
            val teile = uri.pathSegments.orEmpty()
            val id = when {
                HomesConfig.SCHEME.equals(uri.scheme, ignoreCase = true) && AUFTRAG_HOST.equals(uri.host, ignoreCase = true) && teile.size == 1 -> teile[0]
                teile.size == 2 && teile[0] == AUFTRAEGE_PFAD -> teile[1]
                else -> null
            }
            return id?.takeIf { ID.matches(it) }
        }

        /**
         * The Inbox entry a „Mit der Box besprechen“ link names (laib#1429): `cloud.dopp.homes://auftrag/besprechen/<n>`
         * or `https://<homes>/auftraege/besprechen/<n>`; null for any other link.
         */
        fun inboxAus(uri: Uri?): Int? {
            uri ?: return null
            val teile = uri.pathSegments.orEmpty()
            val n = when {
                HomesConfig.SCHEME.equals(uri.scheme, ignoreCase = true) && AUFTRAG_HOST.equals(uri.host, ignoreCase = true) &&
                    teile.size == 2 && teile[0] == BESPRECHEN -> teile[1]
                teile.size == 3 && teile[0] == AUFTRAEGE_PFAD && teile[1] == BESPRECHEN -> teile[2]
                else -> null
            }
            return n?.takeIf { INBOX.matches(it) }?.toInt()
        }

        fun start(ctx: Context, id: String?) {
            val i = Intent(ctx, AuftraegeActivity::class.java)
            if (id != null) i.data = "${HomesConfig.SCHEME}://$AUFTRAG_HOST/${Uri.encode(id)}".toUri()
            if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }

        /** A failed call to the person: Homes' sentence, or ours (no answer, no network, a code; a 404 without a sentence is an older Homes: [fehlt]). */
        fun satz(ctx: Context, a: Antwort<*>, fehlt: Int = R.string.auftraege_homes_alt): String = when (a) {
            is Antwort.Nein -> a.satz ?: if (a.code == 404) ctx.getString(fehlt) else ctx.getString(R.string.auftraege_nein, a.code)
            Antwort.Zeit -> ctx.getString(R.string.auftraege_zeit)
            Antwort.Offline -> ctx.getString(R.string.auftraege_offline)
            is Antwort.Ok -> ""
        }

        private val ID = Regex("[A-Za-z0-9_.-]{1,64}")
        private const val BESPRECHEN = "besprechen"
        private val INBOX = Regex("[1-9][0-9]{0,8}")
    }
}
