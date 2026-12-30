package cloud.dopp.homes.ui

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.ZertifikateJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.request
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.widget.HomesPages
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import kotlin.concurrent.thread

/**
 * One of Homes' pages as a screen of the app (owner 2026-12-24: „Musik braucht gerade sehr lange… Das bisschen was da ist
 * sollte in die App.“): the last answer there at once ([Vorrat]), the new one drawn in place behind it. A quiet line says
 * when Homes does not answer. [seite]: what it is called at Homes, and kept under here.
 */
abstract class Blatt(@StringRes private val titel: Int, private val seite: String, private val lesen: Napi.Endpoint?, frist: Long = 50) : AppCompatActivity() {

    /** What Homes said, and how: [code] 0 when nobody answered in time. */
    private class Antwort(val code: Int, val o: JSONObject?) {
        val gut get() = code in 200..299 && o != null
    }

    /** [frist]: how long an answer may take; a wish asks what the box has first, up to 45 s. */
    protected open val http: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = frist) }
    protected lateinit var leiste: Leiste
    private val haupt = Handler(Looper.getMainLooper())
    private val nochmal = Runnable { holen() }

    /** The name what Homes said is kept under on the phone. */
    protected open val vorrat: String get() = seite.trim('/')
    private var gezeigt: JSONObject? = null
    private var gezeichnet: String? = null
    private var antwort: Antwort? = null
    private var vorn = false
    private var laeuft = false

    /** The question asked last; an older one's answer is not shown any more. */
    private var frage = 0

    /** The page's one new thing, at the bottom edge under the thumb; drawn once. */
    protected fun randKnopf(@StringRes wort: Int, tap: (Button) -> Unit) {
        val rand = findViewById<ViewGroup>(R.id.blatt_rand)
        if (rand.findViewWithTag<View>(wort) != null) return
        rand.addView(
            (layoutInflater.inflate(R.layout.gaeste_knopf, rand, false) as Button).apply {
                tag = wort
                setText(wort)
                setOnClickListener { tap(this) }
            },
        )
    }

    /** What is asked of whom: Homes, as this phone's person; null while there is none. [e] null: a page that is not Homes' own API. */
    protected open fun anfrage(e: Napi.Endpoint?, body: RequestBody?): Request? {
        return e?.request(ServerStore.baseUrl(this) ?: return null, TokenStore.get(this) ?: return null, if (e === lesen) pfad(e) else e.path, body)
    }

    /** What is asked for: [e]'s path with what narrows it. */
    protected open fun pfad(e: Napi.Endpoint): String = e.path

    /** Whether [o] is kept for the next time. */
    protected open fun behalten(o: JSONObject): Boolean = true

    /** What to say when nobody answered as Homes does; none: that it is silent. */
    protected open val stumm: Int? = null

    /** [o] into [inhalt], and what stands below the screen's own part into [unten]; both are empty. */
    protected abstract fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup)

    /** Whether the head starts large when one comes from outside Homes ([Kopf]); not for one single thing's page. */
    protected open val kopfGross = true

    /** Something in [o] is about to change: ask again in a moment. */
    protected open fun wartet(o: JSONObject): Boolean = false

    /** What a screen with more than Homes' answer draws before one ever came; it stays when the box has no such answer. */
    protected open val ohne: JSONObject? = null

    /** What was done was answered with [antwort]: into the page's [ganz], as it stands. */
    protected open fun einfuegen(ganz: JSONObject, antwort: JSONObject) = antwort.keys().forEach { ganz.put(it, antwort.get(it)) }

    /** [neu] came: what it lacks because a service was silent, from the [alt] one. */
    protected open fun ergaenzen(neu: JSONObject, alt: JSONObject) = Unit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_blatt)
        Leiste.einruecken(findViewById(R.id.blatt_root))
        findViewById<Kopf>(R.id.blatt_titel).run {
            text = getString(this@Blatt.titel)
            gross = Kopf.vonAussen(this@Blatt, savedInstanceState) && kopfGross
        }
        leiste = Leiste(this)
        ausVorrat()
    }

    /** What the phone kept of this page is what it shows, until Homes answers. */
    protected fun ausVorrat() {
        gezeigt = HomesHttp.json(Vorrat.lies(this, vorrat)) ?: ohne ?: gezeigt
    }

    override fun onResume() {
        super.onResume()
        vorn = true
        nochmalZeichnen()
        holen()
    }

    override fun onPause() {
        vorn = false
        haupt.removeCallbacks(nochmal)
        super.onPause()
    }

    /** What the phone itself knows changed: drawn anew. */
    protected fun nochmalZeichnen() {
        gezeichnet = null
        neuZeichnen()
    }

    protected fun oeffnen(pfad: String) {
        ServerStore.baseUrl(this)?.let { Abschnitte.oeffnen(this, HomesPages.url(it, pfad).toUri()) }
    }

    // --- with Homes -----------------------------------------------------------------

    protected open fun holen() {
        haupt.removeCallbacks(nochmal)
        if (!laeuft) rufe(lesen, null, ::angekommen) // else what is being done brings the new state
    }

    private fun rufe(e: Napi.Endpoint?, body: RequestBody?, fertig: (Antwort) -> Unit) {
        val dies = ++frage
        thread(name = "blatt") {
            val a = anfrage(e, body)?.let { r -> HomesHttp.rufe(http, r, Antwort(0, null), Antwort(0, null)) { c, b -> Antwort(c, HomesHttp.json(b)) } } ?: Antwort(ENTKOPPELT, null)
            runOnUiThread { if (!isDestroyed && dies == frage) fertig(a) }
        }
    }

    private fun angekommen(a: Antwort) {
        if (a.code == HTTP_NOT_FOUND && lesen != null && ohne != null) return // what the phone has itself stays
        antwort = a
        if (a.gut) a.o?.let(::merken)
        neuZeichnen()
        if (vorn && gezeigt?.let(::wartet) == true) haupt.postDelayed(nochmal, NOCHMAL_MS)
    }

    private fun merken(neu: JSONObject) {
        gezeigt?.let { ergaenzen(neu, it) }
        gezeigt = neu
        if (behalten(neu)) Vorrat.merke(this, vorrat, neu.toString())
    }

    /**
     * What a [knopf] does: it (none: the bar) says [warte] at once; then the new state is shown and [fertig] has the answer. Refused or
     * not heard: Homes' sentence or ours, [fertig] has null, and the state is asked for again.
     */
    protected fun tun(e: Napi.Endpoint, body: JSONObject, knopf: TextView?, @StringRes warte: Int, fertig: (JSONObject?) -> Unit) = tun(e, body.asBody(), knopf, warte, fertig)

    protected fun tun(e: Napi.Endpoint?, body: RequestBody, knopf: TextView?, @StringRes warte: Int, fertig: (JSONObject?) -> Unit) {
        if (laeuft) return leiste.sagen(getString(R.string.wort_moment))
        laeuft = true
        knopf?.setText(warte) ?: leiste.warten(getString(warte))
        rufe(e, body) { a ->
            laeuft = false
            if (knopf == null) leiste.still()
            gezeichnet = null // the buttons back to their words
            val o = a.o.takeIf { a.gut }
            if (o != null) {
                antwort = a
                val neu = JSONObject(gezeigt?.toString() ?: "{}")
                einfuegen(neu, JSONObject(o.toString()).apply { EINMAL.forEach(::remove) })
                merken(neu)
            } else {
                abgelehnt(HomesHttp.text(a.o, BlattJson.FEHLER) ?: getString(R.string.blatt_ging_nicht))
            }
            neuZeichnen()
            fertig(o)
            if (vorn) holen()
        }
    }

    /** Homes said no, or nothing: [satz], where it was tried. */
    protected open fun abgelehnt(satz: String) = leiste.sagen(satz)

    // --- what the screen shows --------------------------------------------------------

    private fun neuZeichnen() {
        findViewById<TextView>(R.id.blatt_stand).apply {
            text = stand()
            isVisible = text.isNotEmpty()
        }
        val o = gezeigt ?: return
        val jetzt = o.toString()
        if (jetzt == gezeichnet) return
        gezeichnet = jetzt
        val inhalt = findViewById<ViewGroup>(R.id.blatt_inhalt)
        val unten = findViewById<ViewGroup>(R.id.blatt_unten)
        inhalt.removeAllViews()
        unten.removeAllViews()
        findViewById<ViewGroup>(R.id.blatt_rand).removeAllViews()
        zeichnen(o, inhalt, unten)
    }

    private fun stand(): String {
        val a = antwort
        val leer = gezeigt == null
        return when {
            a == null -> if (leer) getString(R.string.blatt_laedt) else ""
            a.gut -> ""
            a.code == ENTKOPPELT -> getString(R.string.einkauf_entkoppelt)
            else -> HomesHttp.text(a.o, BlattJson.FEHLER) ?: getString(
                stumm ?: when {
                    leer -> R.string.blatt_nichts
                    a.code == 0 -> R.string.blatt_kein_netz
                    else -> R.string.blatt_stumm
                },
            )
        }
    }

    protected companion object {
        /** Said once, in the answer that makes it: for [tun]'s fertig alone, never kept on the phone. */
        val EINMAL = listOf(ZertifikateJson.LINK, ZertifikateJson.PASSWORT)
        private const val ENTKOPPELT = 401
        private const val NOCHMAL_MS = 10_000L

        /** The words of [o]'s list [key]. */
        fun worte(o: JSONObject, key: String): List<String> = (o.optJSONArray(key) ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } }
    }
}

/** The objects of [o]'s list [key]. */
internal fun objekte(o: JSONObject, key: String): List<JSONObject> = (o.optJSONArray(key) ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }

/** A card in [ziel] under [titel]; what is returned takes its rows. */
internal fun Activity.karte(ziel: ViewGroup, titel: String?): ViewGroup {
    val v = layoutInflater.inflate(R.layout.blatt_karte, ziel, false)
    v.findViewById<TextView>(R.id.karte_titel).apply {
        text = titel
        isVisible = titel != null
    }
    ziel.addView(v)
    return v.findViewById(R.id.karte_zeilen)
}

/** A row in [karte]: [titel], and quieter [text]; either may be missing. */
internal fun Activity.zeile(karte: ViewGroup, titel: String?, text: String?): View {
    val v = layoutInflater.inflate(R.layout.item_blatt_zeile, karte, false)
    listOf(R.id.zeile_titel to titel, R.id.zeile_unter to text).forEach { (id, was) ->
        v.findViewById<TextView>(id).apply {
            this.text = was
            isVisible = was != null
        }
    }
    karte.addView(v)
    return v
}
