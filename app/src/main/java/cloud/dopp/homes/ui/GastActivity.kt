package cloud.dopp.homes.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.teilen.Tresor
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * „Zu Gast“ (owner 2026-12-26: „ja“ to the app for guests; homes ADR 0007 §9): who visits scans the QR code of their hosts,
 * says a name, waits for a yes and switches what the invitation names, nothing else of the app. Homes' page behind the
 * link, asked for as data: it decides every tap, only in the house's Wi-Fi. The link and what Homes gave this phone for it
 * (a cookie) are kept in the [Tresor]; no device token is involved.
 */
class GastActivity : KartenBlatt(R.string.gast, "gast", null, null) {

    override val direkt = true
    override val stumm = R.string.gast_stumm

    override val http: OkHttpClient by lazy {
        HomesHttp.client(connect = 8, read = 35).newBuilder().followRedirects(false).addInterceptor { c ->
            val r = c.request().newBuilder().header("Accept", "application/json")
            Tresor.lesen(this, KEKS)?.let { r.header("Cookie", it) }
            c.proceed(r.build()).also { a -> a.header("Set-Cookie")?.let { Tresor.schreiben(this, KEKS, it.substringBefore(';')) } }
        }.build()
    }

    override fun anfrage(e: Napi.Endpoint?, body: RequestBody?): Request? =
        Tresor.lesen(this, LINK)?.let { l -> Request.Builder().url(l).apply { body?.let(::post) }.build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            bereich(R.drawable.ic_modul_kontakte, R.color.bereich_menschen)
            gross = true
        }
    }

    /** The yes comes, a lamp is switched elsewhere: asked again while this is open. */
    override fun wartet(o: JSONObject): Boolean = o.optString(STAND) in setOf("wartet", DRIN)

    override fun getan(o: JSONObject) {
        HomesHttp.text(o, BlattJson.FEHLER)?.let { leiste.sagen(it) }
    }

    override fun koerper(k: JSONObject): RequestBody = FormBody.Builder().add("geraet", k.optString(FuerDichJson.NAME))
        .add(FuerDichJson.TUN, k.optString(FuerDichJson.TUN)).add(WERT, k.optString(WERT)).build()

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        zeile(karte(inhalt, HomesHttp.text(o, BlattJson.TITEL)), null, HomesHttp.text(o, BlattJson.TEXT))
        when (o.optString(STAND)) {
            "name" -> name(inhalt)
            DRIN -> {
                HomesHttp.text(o, BlattJson.FEHLER)?.let { zeile(inhalt, null, it) }
                karten(o, inhalt)
            }
        }
    }

    private fun name(inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.gast_name, inhalt)
        val feld = v.findViewById<EditText>(R.id.gast_name)
        v.findViewById<Button>(R.id.gast_los).setOnClickListener {
            tun(null, FormBody.Builder().add(FuerDichJson.NAME, feld.text.toString().trim()).build(), it as TextView, R.string.blatt_moment) { o -> o?.let(::getan) }
        }
    }

    companion object {
        private const val LINK = "gast_link"
        private const val KEKS = "gast_keks"
        private const val STAND = "stand"
        private const val DRIN = "drin"
        private const val WERT = "wert"
        private val FORM = Regex("https://[^/?#@]+/gast/[A-Za-z0-9_-]{20,}")

        /** [text] as a guest's link, or null; only https, nothing behind it. */
        fun link(text: String): String? = text.trim().takeIf(FORM::matches)

        /** Whose guest this phone is; null when nobody's. */
        fun bei(ctx: Context): String? = Tresor.lesen(ctx, LINK)?.toUri()?.host

        /** A guest at [link] from now on; at another one than before as nobody yet. */
        fun merken(ctx: Context, link: String) {
            if (Tresor.lesen(ctx, LINK) != link) Tresor.schreiben(ctx, KEKS, null)
            Tresor.schreiben(ctx, LINK, link)
        }

        fun intent(ctx: Context) = Intent(ctx, GastActivity::class.java)
    }
}
