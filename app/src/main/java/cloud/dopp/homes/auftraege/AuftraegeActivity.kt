package cloud.dopp.homes.auftraege

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.net.toUri
import cloud.dopp.homes.HomesConfig
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.padForSystemBars
import kotlin.concurrent.thread

/**
 * Aufträge (laib ADR 0038 §4, owner 2026-12-04): the Auftragsbrett on the admin's phone. The cards with their state,
 * worker and context gauge; a card is its chat. Folded one pane: the list, or the card with „← Aufträge“; from
 * 600 dp wide (unfolded, a tablet) the list and the card side by side. The open card survives a fold or unfold, a
 * turn and a recreate. Opened from Mehr, by `cloud.dopp.homes://auftrag/<id>` and by Homes'
 * `https://www.<domain>/auftraege/<id>` (the Bote's nudge). Looks again every few seconds while a card runs, now
 * and then otherwise, and only while it is on screen. What a card is and does is the board's; the app shows it.
 */
class AuftraegeActivity : ComponentActivity() {

    internal var client: AuftraegeClient? = null
    internal var offen: String? = null
    private var karten: List<Karte> = emptyList()
    private val haupt = Handler(Looper.getMainLooper())
    private var sichtbar = false
    private lateinit var karte: KarteAnsicht
    private val nochmal = Runnable { laden() }

    /** The system back: from a card to the list while only one pane shows. */
    private val zurListe = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = oeffne(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auftraege)
        padForSystemBars(findViewById(R.id.auftraege_root))
        client = clientFuer(this)
        offen = savedInstanceState?.getString(OFFEN) ?: idAus(intent?.data)
        karte = KarteAnsicht(this)
        findViewById<Button>(R.id.auftraege_zurueck).setOnClickListener { oeffne(null) }
        findViewById<Button>(R.id.auftraege_neu).setOnClickListener { client?.let { c -> NeuDialog.zeigen(this, c, "") { id -> oeffne(id) } } }
        if (client == null) findViewById<TextView>(R.id.auftraege_liste_status).setText(R.string.auftraege_nicht_gekoppelt)
        onBackPressedDispatcher.addCallback(this, zurListe)
        anordnen()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        idAus(intent.data)?.let(::oeffne)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(OFFEN, offen)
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
    }

    override fun onPause() {
        super.onPause()
        sichtbar = false
        haupt.removeCallbacks(nochmal)
    }

    override fun onDestroy() {
        karte.weg()
        super.onDestroy()
    }

    /** Opens [id] (null: back to the list), and fetches it at once. */
    fun oeffne(id: String?) {
        offen = id
        karte.leeren()
        anordnen()
        zeigeListe()
        laden()
    }

    /** One pane or two, by the width the window has now. */
    private fun anordnen() {
        val zwei = breit(this)
        val liste = findViewById<View>(R.id.auftraege_liste_pane)
        val karte = findViewById<View>(R.id.auftraege_karte_pane)
        liste.visibility = if (zwei || offen == null) View.VISIBLE else View.GONE
        karte.visibility = if (zwei || offen != null) View.VISIBLE else View.GONE
        // side by side: the list two fifths of the width, the card the rest; else each the whole width
        val listeBreite = if (zwei) resources.displayMetrics.widthPixels * 2 / 5 else LinearLayout.LayoutParams.MATCH_PARENT
        liste.layoutParams = LinearLayout.LayoutParams(listeBreite, LinearLayout.LayoutParams.MATCH_PARENT)
        karte.layoutParams = if (zwei) {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        findViewById<View>(R.id.auftraege_zurueck).visibility = if (zwei) View.GONE else View.VISIBLE
        zurListe.isEnabled = offen != null && !zwei
        val leer = offen == null
        findViewById<View>(R.id.auftraege_karte_leer).visibility = if (leer) View.VISIBLE else View.GONE
        listOf(R.id.auftraege_kopf, R.id.auftraege_scroll, R.id.auftraege_eingabe).forEach {
            findViewById<View>(it).visibility = if (leer) View.GONE else View.VISIBLE
        }
    }

    /** The list and, when one is open, the card; then the next look, sooner while something runs. */
    fun laden() {
        haupt.removeCallbacks(nochmal)
        val c = client ?: return
        val id = offen
        thread(name = "auftraege") {
            val liste = c.liste()
            val verlauf = id?.let(c::zeige)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                zeigeListe(liste)
                if (verlauf != null && id == offen) karte.zeigen(verlauf)
                if (sichtbar) haupt.postDelayed(nochmal, if (bewegt()) SCHNELL_MS else LANGSAM_MS)
            }
        }
    }

    private fun bewegt(): Boolean = karten.any { Ansicht.bewegt(it.stand) }

    private fun zeigeListe(liste: Antwort<List<Karte>>? = null) {
        val status = findViewById<TextView>(R.id.auftraege_liste_status)
        when (liste) {
            null -> Unit
            is Antwort.Ok -> {
                karten = liste.wert
                status.text = if (karten.isEmpty()) getString(R.string.auftraege_leer) else null
            }
            else -> status.text = satz(this, liste)
        }
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val box = findViewById<LinearLayout>(R.id.auftraege_liste)
        box.removeAllViews()
        karten.forEach { k -> box.addView(Ansicht.zeile(this, k, k.id == offen) { oeffne(k.id) }) }
    }

    /** The field of the open card, for the dictation and the link. */
    internal val feld: EditText get() = findViewById(R.id.auftraege_feld)

    companion object {
        private const val OFFEN = "offen"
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
                HomesConfig.SCHEME.equals(uri.scheme, ignoreCase = true) && AUFTRAG_HOST.equals(uri.host, ignoreCase = true) -> teile.firstOrNull()
                teile.size == 2 && teile[0] == AUFTRAEGE_PFAD -> teile[1]
                else -> null
            }
            return id?.takeIf { ID.matches(it) }
        }

        fun start(ctx: Context, id: String?) {
            val i = Intent(ctx, AuftraegeActivity::class.java)
            if (id != null) i.data = "${HomesConfig.SCHEME}://$AUFTRAG_HOST/${Uri.encode(id)}".toUri()
            if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }

        /** What a failed call says to the person: Homes' sentence, or ours for no answer, no network, a bare code. */
        fun satz(ctx: Context, a: Antwort<*>): String = when (a) {
            is Antwort.Nein -> a.satz ?: ctx.getString(R.string.auftraege_nein, a.code)
            Antwort.Zeit -> ctx.getString(R.string.auftraege_zeit)
            Antwort.Offline -> ctx.getString(R.string.auftraege_offline)
            is Antwort.Ok -> ""
        }

        private val ID = Regex("[A-Za-z0-9_.-]{1,64}")
    }
}
