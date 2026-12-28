package cloud.dopp.homes.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.NotizJson
import cloud.dopp.homes.data.Suche
import org.json.JSONObject

/**
 * A page of things Homes finds, by the one field in its head (gestaltung ADR 0002): what the phone knows is narrowed at
 * once, what Homes finds in the texts follows; without a net the first stands. The plus in the field makes a new one.
 */
abstract class SuchBlatt(@StringRes titel: Int, seite: String, lesen: Napi.Endpoint, @StringRes private val hinweis: Int, @StringRes private val dazu: Int) : Blatt(titel, seite, lesen) {
    protected lateinit var feld: EditText
    private val haupt = Handler(Looper.getMainLooper())
    private val suchen = Runnable { holen() }

    /** What Homes said last without a search. */
    private var alles: JSONObject? = null

    /** Everything is in the answer the phone has: Homes is not asked while one types. */
    protected open val imTelefon = false

    protected val gesucht: String get() = feld.text.toString().trim()

    /** The plus. */
    protected abstract fun neu()

    /** [o] drawn, of its things only those with every one of [worte]; [sucht]: Homes still looks. */
    protected abstract fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup)

    override fun behalten(o: JSONObject): Boolean = suche(o).isEmpty()

    private fun suche(o: JSONObject) = HomesHttp.text(o, NotizJson.SUCHE).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kopf = findViewById<Kopf>(R.id.blatt_titel)
        kopf.gross = Kopf.vonAussen(this, savedInstanceState)
        layoutInflater.inflate(R.layout.such_feld, kopf)
        feld = findViewById(R.id.such_feld)
        feld.setHint(hinweis)
        findViewById<ImageButton>(R.id.such_dazu).apply {
            isVisible = true
            contentDescription = getString(dazu)
            setOnClickListener { neu() }
        }
        feld.doAfterTextChanged {
            nochmalZeichnen()
            haupt.removeCallbacks(suchen)
            if (!imTelefon) haupt.postDelayed(suchen, RUHE_MS)
        }
    }

    override fun onPause() {
        haupt.removeCallbacks(suchen)
        super.onPause()
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        if (imTelefon) return zeigen(o, Suche.worte(gesucht), false, inhalt)
        if (behalten(o)) alles = o
        val da = suche(o) == gesucht
        zeigen(if (da) o else alles ?: o, if (da) emptyList() else Suche.worte(gesucht), !da, inhalt)
    }

    /** A row that opens something: an arrow says so. */
    protected fun reihe(ziel: ViewGroup, titel: String, text: String?, los: (() -> Unit)?) = zeile(ziel, titel, text?.takeIf { it.isNotEmpty() }).apply {
        findViewById<View>(R.id.zeile_weiter).isVisible = los != null
        los?.let { setOnClickListener { _ -> it() } }
    }

    private companion object {
        const val RUHE_MS = 300L
    }
}
