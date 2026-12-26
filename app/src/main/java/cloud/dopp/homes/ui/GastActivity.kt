package cloud.dopp.homes.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * The door for who visits (owner 2026-12-26; homes ADR 0007 §9): they scanned the QR code of their hosts, say a name here and
 * wait for a yes. Then the app is the household's own with less in it (the same day: „sie soll die gleiche sein“): the start
 * page opens ([Gast.rein]) and this screen is gone. It comes back to say why somebody is no longer in.
 */
class GastActivity : Blatt(R.string.gast, "gast", null) {
    init { delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES } // as the start page

    override val stumm = R.string.gast_stumm

    override val http: OkHttpClient by lazy { Gast.http(this) }

    override fun anfrage(e: Napi.Endpoint?, body: RequestBody?): Request? = Gast.anfrage(this, body)

    /** Whether somebody is in is asked each time. */
    override fun behalten(o: JSONObject): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<View>(R.id.blatt_oben).isVisible = false
    }

    /** The yes comes: asked again while this is open. */
    override fun wartet(o: JSONObject): Boolean = o.optString(STAND) in setOf("wartet", DRIN)

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        if (o.optString(STAND) == DRIN && Gast.rein(this)) {
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return finish()
        }
        layoutInflater.inflate(R.layout.gast_kopf, inhalt)
        inhalt.findViewById<TextView>(R.id.home_claim).text = listOfNotNull(HomesHttp.text(o, BlattJson.TITEL), HomesHttp.text(o, BlattJson.TEXT)).joinToString("\n")
        if (o.optString(STAND) == "name") name(inhalt)
    }

    private fun name(inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.gast_name, inhalt)
        val feld = v.findViewById<EditText>(R.id.gast_name)
        v.findViewById<Button>(R.id.gast_los).setOnClickListener {
            tun(null, FormBody.Builder().add(FuerDichJson.NAME, feld.text.toString().trim()).build(), it as TextView, R.string.blatt_moment) { o ->
                o?.let { HomesHttp.text(it, BlattJson.FEHLER) }?.let(leiste::sagen)
            }
        }
    }

    companion object {
        private const val STAND = "stand"
        private const val DRIN = "drin"

        fun intent(ctx: Context) = Intent(ctx, GastActivity::class.java)
    }
}
