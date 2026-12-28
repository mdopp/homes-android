package cloud.dopp.homes.freund

import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.Oeffnen
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.FreundJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.request
import cloud.dopp.homes.sicherung.Anzeige
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.StandortImportActivity
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.Frage
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * „Mein Ordner“ (homes ADR 0012): what a friend keeps at their hosts', from anywhere. A tap says what can be done with a
 * file; what is added goes there one after the other, and the button says how far it is.
 */
class OrdnerActivity : Blatt(R.string.freund_ordner, "freund-ordner", Napi.FREUND_DATEIEN) {
    override val http: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = MINUTE, write = MINUTE) }

    /** The file that the running call is about. */
    private var name = ""

    private val dazu = ArrayDeque<Uri>()

    private val waehlen = registerForActivityResult(OpenMultipleDocuments()) {
        dazu += it
        naechste()
    }

    override fun anfrage(e: Napi.Endpoint?, body: RequestBody?): Request? =
        if (e == null || e === Napi.FREUND_DATEIEN) super.anfrage(e, body) else frage(e, name, body.takeIf { e === Napi.FREUND_ABLEGEN })

    private fun frage(e: Napi.Endpoint, name: String, body: RequestBody? = null): Request? {
        return e.request(ServerStore.baseUrl(this) ?: return null, TokenStore.get(this) ?: return null, e.path.replace("{name}", Uri.encode(name)), body)
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, FreundJson.DATEIEN)
        val frei = getString(R.string.freund_frei, Anzeige.groesse(o.optLong(FreundJson.FREI)))
        zeile(inhalt, null, if (alle.isEmpty()) getString(R.string.freund_leer) + " " + frei else frei)
        if (alle.isNotEmpty()) karte(inhalt, null).let { k -> alle.forEach { datei(k, it) } }
        val rand = findViewById<ViewGroup>(R.id.blatt_rand)
        val b = layoutInflater.inflate(R.layout.gaeste_knopf, rand, false) as TextView
        b.id = R.id.freund_ablegen
        b.setText(R.string.freund_ablegen)
        b.setOnClickListener { waehlen.launch(arrayOf("*/*")) }
        rand.addView(b)
    }

    private fun datei(k: ViewGroup, d: JSONObject) {
        val n = d.optString(FreundJson.NAME)
        val gross = Anzeige.groesse(d.optLong(FreundJson.GROESSE))
        zeile(k, n, gross).setOnClickListener {
            Frage.menue(
                this, n, gross,
                listOf(
                    ActionItem(R.string.freund_speichern, icon = R.drawable.ic_laden) to { speichern(n) },
                    ActionItem(R.string.wort_loeschen, icon = R.drawable.ic_nicht) to { Frage.weg(this, n, R.string.freund_loeschen_frage) { loeschen(n) } },
                ),
            )
        }
    }

    private fun loeschen(n: String) {
        name = n
        tun(Napi.FREUND_LOESCHEN, JSONObject(), null, R.string.wort_moment) { if (it != null) leiste.sagen(getString(R.string.radio_weg, n)) }
    }

    /** The next chosen file; one that is refused ends the row, its reason stays in sight. */
    private fun naechste() {
        val uri = dazu.removeFirstOrNull()
        if (uri == null) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        uri ?: return
        val (n, gross) = StandortImportActivity.beschreibe(contentResolver, uri)
        name = Hochladen.name(n)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val b = Hochladen(contentResolver, uri, gross) { p -> runOnUiThread { knopf()?.text = getString(R.string.freund_laeuft, p) } }
        tun(Napi.FREUND_ABLEGEN, b, knopf(), R.string.freund_legt_ab) { o ->
            if (o == null) dazu.clear()
            naechste()
        }
    }

    private fun knopf(): TextView? = findViewById(R.id.freund_ablegen)

    /** [n] into the phone's Downloads, by way of the cache; where the phone has no such place (before Android 10), Android asks where to. */
    private fun speichern(n: String) {
        leiste.sagen(getString(R.string.wort_laedt))
        val ziel = Oeffnen.Telefon(this)
        thread(name = "freund-datei") {
            val datei = File(File(cacheDir, Oeffnen.ORDNER).apply { mkdirs() }, Hochladen.name(n))
            val art = MimeTypeMap.getSingleton().getMimeTypeFromExtension(datei.extension.lowercase()) ?: "application/octet-stream"
            val da = geholt(n, datei)
            val liegt = da && ziel.speichern(datei, art)
            if (liegt || !da) datei.delete()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (da && !liegt) ziel.teilen(datei, art) else leiste.sagen(getString(if (liegt) R.string.freund_gespeichert else R.string.blatt_ging_nicht, n))
            }
        }
    }

    private fun geholt(n: String, datei: File): Boolean {
        val r = frage(Napi.FREUND_DATEI, n) ?: return false
        return try {
            http.newCall(r).execute().use { a ->
                a.body?.takeIf { a.isSuccessful }?.byteStream()?.let { ein -> datei.outputStream().use(ein::copyTo) } != null
            }
        } catch (ignored: IOException) {
            false
        }
    }

    private companion object {
        const val MINUTE = 60L
    }
}
