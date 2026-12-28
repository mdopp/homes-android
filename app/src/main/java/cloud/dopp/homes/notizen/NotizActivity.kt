package cloud.dopp.homes.notizen

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.NotizJson
import cloud.dopp.homes.data.Napi.NotizTun
import cloud.dopp.homes.data.Napi.RezeptJson
import cloud.dopp.homes.einkauf.Zutaten
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * One note, or a recipe (owner 2026-12-26): to read, and with a tap to write in, in the same place. Leaving saves; what
 * could not be saved stays on the phone ([Entwurf]). Somebody else's change is never overwritten: one's own text becomes
 * a note beside it. A recipe keeps the screen on, and its ingredients go on the shopping list.
 */
class NotizActivity : Blatt(R.string.notiz, HomesPages.NOTIZEN, Napi.NOTIZ) {
    override val kopfGross = false

    /** Which note; null while it is a new one. */
    private var name: String? = null

    /** What the text being written builds on, „“ for a new one; null: one reads. */
    private var stand: String? = null
    private var vorher = ""
    private var vorherThemen = ""
    private var anders = false
    private var gescheitert = false

    private val titel by lazy { findViewById<EditText>(R.id.notiz_titel) }
    private val text by lazy { findViewById<EditText>(R.id.notiz_text) }
    private val themen by lazy { findViewById<EditText>(R.id.notiz_themen) }
    private val speichern by lazy { findViewById<Button>(R.id.notiz_speichern) }
    private val zurueck by lazy { onBackPressedDispatcher.addCallback(this, false) { verlassen() } }

    override val vorrat get() = "notiz-" + name.orEmpty().let { Integer.toHexString(it.hashCode()) + it.length }

    override val ohne get() = if (name == null) JSONObject() else null

    override fun behalten(o: JSONObject): Boolean = name != null && o.has(NotizJson.HTML)

    override fun pfad(e: Napi.Endpoint): String = e.target(name)

    /** A new note has nothing to ask for. */
    override fun holen() {
        if (name != null) super.holen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        name = savedInstanceState?.getString(NAME) ?: intent.getStringExtra(NAME)
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_notizen, R.color.bereich_papier)
        layoutInflater.inflate(R.layout.notiz_schreiben, findViewById(R.id.blatt_fest))
        val wurzel = findViewById<ViewGroup>(R.id.blatt_root)
        wurzel.addView(layoutInflater.inflate(R.layout.notiz_speichern, wurzel, false), 1)
        speichern.setOnClickListener { sichern() }
        val e = Entwurf.lies(this, name)
        when {
            e != null -> schreiben(e.stand, e.titel, e.text, e.themen)
            name == null -> schreiben("", intent.getStringExtra(TITEL).orEmpty(), "", "")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(NAME, name)
    }

    override fun onPause() {
        if (stand != null) Entwurf.merke(this, name, Entwurf(titel.text.toString(), text.text.toString(), themen.text.toString(), stand.orEmpty()).takeIf { geschrieben() })
        super.onPause()
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val schreibt = stand != null
        findViewById<View>(R.id.blatt_fest).isVisible = schreibt
        speichern.isVisible = schreibt
        zurueck.isEnabled = schreibt
        if (schreibt) {
            anders = name != null && o.optString(NotizJson.STAND) != stand
            findViewById<View>(R.id.notiz_anders).isVisible = anders
            titel.isVisible = name == null
            speichern.setText(if (anders) R.string.notiz_als_neue else R.string.wort_speichern)
            return
        }
        lesen(o, inhalt)
    }

    // --- reading ------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility") // only remembers where; the click itself is the view's own
    private fun lesen(o: JSONObject, inhalt: ViewGroup) {
        if (!o.has(NotizJson.HTML)) return
        val rezept = o.optJSONObject(NotizJson.REZEPT)
        findViewById<Kopf>(R.id.blatt_titel).text = getString(if (rezept != null) R.string.notiz_rezept else R.string.notiz)
        layoutInflater.inflate(R.layout.notiz_lesen, inhalt)
        val fest = HomesHttp.text(o, NotizJson.FEST)
        inhalt.findViewById<TextView>(R.id.notiz_name).text = o.optString(BlattJson.TITEL)
        inhalt.findViewById<TextView>(R.id.notiz_lesen).apply {
            text = NotizText.lesbar(context, o.optString(NotizJson.HTML))
            var x = 0f
            var y = 0f
            setOnTouchListener { _, e ->
                x = e.x
                y = e.y
                false
            }
            setOnClickListener {
                val link = NotizText.link(this, x, y)
                if (link != null) folgen(link) else if (fest == null) aendern(o)
            }
        }
        val quelle = HomesHttp.text(o, NotizJson.QUELLE)
        if (fest != null) zeile(inhalt, null, fest)
        quelle?.let { q ->
            zeile(inhalt, getString(R.string.wort_webseite), q.toUri().host).apply {
                findViewById<View>(R.id.zeile_weiter).isVisible = true
                setOnClickListener { folgen(q) }
            }.let { z -> inhalt.removeView(z); inhalt.addView(z, inhalt.indexOfChild(inhalt.findViewById(R.id.notiz_lesen)) + 1) }
        }
        val zu = worte(o, NotizJson.TAGS)
        inhalt.findViewById<TextView>(R.id.notiz_themen_lesen).apply {
            isVisible = zu.isNotEmpty()
            text = zu.joinToString(" ") { "#$it" }
        }
        inhalt.findViewById<View>(R.id.notiz_aendern).apply {
            isVisible = fest == null
            setOnClickListener { aendern(o) }
        }
        inhalt.findViewById<Button>(R.id.notiz_loeschen).apply { setOnClickListener { loeschen(o, this) } }
        kochen(o, rezept, inhalt.findViewById(R.id.notiz_drauf))
    }

    /** What a recipe has besides: the screen stays on, the ingredients go on the list. */
    private fun kochen(o: JSONObject, rezept: JSONObject?, knopf: Button) {
        if (rezept != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val was = rezept?.let { worte(it, RezeptJson.ZUTATEN) }.orEmpty()
        val z = Zutaten(this, o.optString(BlattJson.TITEL), was)
        knopf.isVisible = z.geht
        knopf.isEnabled = !z.drauf
        if (z.drauf) knopf.setText(R.string.notiz_steht)
        knopf.setOnClickListener { z.draufsetzen(leiste, ::nochmalZeichnen) }
    }

    private fun folgen(link: String) {
        val uri = link.toUri()
        when {
            uri.scheme == null -> HomesPages.page(link)?.let(::oeffnen)
            uri.scheme in SICHER -> Abschnitte.oeffnen(this, uri)
        }
    }

    private fun loeschen(o: JSONObject, knopf: Button) {
        val body = JSONObject().put(FuerDichJson.TUN, NotizTun.LOESCHEN).put(NotizJson.NAME, name).put(NotizJson.STAND, o.optString(NotizJson.STAND))
        tun(Napi.NOTIZ_TUN, body, knopf, R.string.wort_loescht) { a ->
            a ?: return@tun
            Entwurf.merke(this, name, null)
            setResult(Activity.RESULT_OK, Intent().putExtra(KORB, HomesHttp.text(a, NotizJson.KORB)))
            finish()
        }
    }

    // --- writing ------------------------------------------------------------------------

    private fun aendern(o: JSONObject) {
        schreiben(o.optString(NotizJson.STAND), o.optString(BlattJson.TITEL), o.optString(BlattJson.TEXT), worte(o, NotizJson.TAGS).joinToString(", "))
        nochmalZeichnen()
        text.requestFocus()
        text.setSelection(text.length())
        WindowCompat.getInsetsController(window, text).show(WindowInsetsCompat.Type.ime())
    }

    private fun schreiben(auf: String, name: String, was: String, zu: String) {
        stand = auf
        gescheitert = false
        titel.setText(name)
        text.setText(was)
        themen.setText(zu)
        val neu = Entwurf.lies(this, this.name) == null
        vorher = if (neu) was else NIE
        vorherThemen = if (neu) zu else NIE
        if (this.name == null) (if (name.isEmpty()) titel else text).requestFocus()
    }

    private fun geschrieben() =
        if (name == null) text.text.isNotBlank() || titel.text.isNotBlank() else text.text.toString() != vorher || themen.text.toString() != vorherThemen

    /** Back: what was written is saved first; what cannot be saved just now is kept, and the next back leaves. */
    private fun verlassen() {
        when {
            gescheitert -> finish()
            geschrieben() -> sichern()
            name == null -> finish()
            else -> gelesen()
        }
    }

    private fun gelesen() {
        stand = null
        WindowCompat.getInsetsController(window, text).hide(WindowInsetsCompat.Type.ime())
        nochmalZeichnen()
    }

    /** Saved up to [was]; what came after it is still being written. */
    private fun weiter(a: JSONObject, was: String, zu: String) {
        stand = a.optString(NotizJson.STAND)
        vorher = was
        vorherThemen = zu
        nochmalZeichnen()
    }

    private fun sichern() {
        if (!geschrieben()) return verlassen()
        val was = text.text.toString()
        val zu = themen.text.toString()
        val heisst = titel.text.toString().trim().ifEmpty { was.lineSequence().first { it.isNotBlank() }.trim().take(TITEL_MAX) }
        val body = if (name == null || anders) {
            JSONObject().put(FuerDichJson.TUN, NotizTun.NEU).put(BlattJson.TITEL, if (name == null) heisst else getString(R.string.notiz_fassung, heisst)).put(BlattJson.TEXT, was)
        } else {
            JSONObject().put(FuerDichJson.TUN, NotizTun.SPEICHERN).put(NotizJson.NAME, name).put(BlattJson.TEXT, was).put(NotizJson.STAND, stand)
        }
        if (zu != vorherThemen || anders && zu.isNotEmpty()) body.put(NotizJson.TAGS, zu)
        tun(Napi.NOTIZ_TUN, body, speichern, R.string.wort_speichert) { a ->
            gescheitert = a == null
            if (a == null) return@tun
            Entwurf.merke(this, name, null)
            name = a.optString(NotizJson.NAME)
            if (text.text.toString() == was && themen.text.toString() == zu) gelesen() else weiter(a, was, zu) // written on meanwhile
            HomesHttp.text(a, BlattJson.SATZ)?.let { leiste.sagen(it) }
        }
    }

    /** Which note to open; none: a new one with [titel]. */
    class Ziel(val name: String?, val titel: String = "")

    /** Opens one; back comes what brings it back when it was deleted. */
    class Oeffnen : ActivityResultContract<Ziel, String?>() {
        override fun createIntent(context: Context, input: Ziel): Intent = intent(context, input.name).putExtra(TITEL, input.titel)
        override fun parseResult(resultCode: Int, intent: Intent?): String? = intent?.getStringExtra(KORB)
    }

    companion object {
        private const val NAME = "name"
        private const val TITEL = "titel"
        private const val KORB = "korb"
        private const val TITEL_MAX = 80
        private const val NIE = "\u0000"
        private val SICHER = setOf("https", "http", "mailto", "tel")

        fun intent(ctx: Context, name: String?): Intent = Intent(ctx, NotizActivity::class.java).putExtra(NAME, name)

        /** The wish to have [korb] back. */
        fun zurueck(korb: String): JSONObject = JSONObject().put(FuerDichJson.TUN, NotizTun.HOLEN).put(FuerDichJson.ID, korb)
    }
}
