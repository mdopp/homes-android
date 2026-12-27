package cloud.dopp.homes.hoeren

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.exifinterface.media.ExifInterface
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.DiscogsJson
import cloud.dopp.homes.data.Napi.DiscogsWort
import cloud.dopp.homes.data.Napi.PlatteJson
import cloud.dopp.homes.data.Napi.SatzJson
import cloud.dopp.homes.data.json
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.laufwerk.Vorschau
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.HomesPages
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlin.concurrent.thread
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * „Platte erfassen“ and one's own Discogs on one screen (owner 2026-12-24: „Ja“ to both in the app itself): the camera
 * reads the barcode, else a photo or the number on the sleeve; Homes finds the pressings, and only „Das ist sie“ puts one
 * into the person's collection. Without their Discogs the screen is the way to connect it, in the browser and back.
 */
class PlatteActivity : Blatt(R.string.platte_titel, HomesPages.PLATTE, Napi.DISCOGS, frist = 95) {

    private lateinit var feld: EditText

    /** What the last search found, or what was just put into the collection; kept while the camera is in front. */
    private var gefunden: JSONObject? = null

    private val scanner = registerForActivityResult(ScanContract()) { r -> r.contents?.let { suchen(it, R.id.platte_scannen) } }
    private val kamera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) foto() }
    private val erlaubnis = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        if (ja) aufnehmen() else leiste.sagen(getString(R.string.scannen_erlaubnis))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fest = findViewById<ViewGroup>(R.id.blatt_fest)
        layoutInflater.inflate(R.layout.platte_form, fest)
        fest.isVisible = false
        feld = findViewById(R.id.platte_feld)
        feld.setOnEditorActionListener { _, _, _ -> tippen(); true }
        findViewById<View>(R.id.platte_suchen).setOnClickListener { tippen() }
        findViewById<View>(R.id.platte_scannen).setOnClickListener {
            scanner.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.PRODUCT_CODE_TYPES).setPrompt(getString(R.string.platte_scan_hinweis))
                    .setBeepEnabled(false).setOrientationLocked(false),
            )
        }
        findViewById<View>(R.id.platte_foto).setOnClickListener {
            val darf = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (darf) aufnehmen() else erlaubnis.launch(Manifest.permission.CAMERA)
        }
        zeigen(HomesHttp.json(savedInstanceState?.getString(GEFUNDEN)))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(GEFUNDEN, gefunden?.toString())
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val verbunden = o.optBoolean(DiscogsJson.VERBUNDEN)
        findViewById<View>(R.id.blatt_fest).isVisible = verbunden
        if (!verbunden) {
            val v = layoutInflater.inflate(R.layout.discogs_verbinden, inhalt, false)
            v.findViewById<TextView>(R.id.discogs_verbinden).apply { setOnClickListener { discogs(DiscogsWort.VERBINDEN, this, R.string.discogs_oeffnet) } }
            inhalt.addView(v)
            return
        }
        findViewById<TextView>(R.id.platte_konto).apply {
            text = getString(R.string.discogs_verbunden, o.optString(DiscogsJson.NAME))
            setOnClickListener {
                Frage.ja(this@PlatteActivity, getString(R.string.discogs_trennen), getString(R.string.discogs_trennen_frage), ActionItem(R.string.discogs_trennen, ActionTone.PRIMARY, icon = R.drawable.ic_nicht)) {
                    discogs(DiscogsWort.TRENNEN, this, R.string.discogs_trennt)
                }
            }
        }
    }

    private fun discogs(was: String, knopf: TextView, @StringRes warte: Int) = tun(Napi.DISCOGS_TUN, Napi.DISCOGS_TUN.json(was), knopf, warte) { a ->
        HomesHttp.text(a, DiscogsJson.WEITER)?.toUri()?.takeIf { it.scheme == "https" }?.let { Abschnitte.oeffnen(this, it) }
        if (was == DiscogsWort.TRENNEN && a != null) zeigen(null)
        HomesHttp.text(a, SatzJson.SATZ)?.let(leiste::sagen)
    }

    // --- finding it -------------------------------------------------------------------

    private fun tippen() {
        val nummer = feld.text.toString().trim()
        if (nummer.isEmpty()) {
            feld.requestFocus()
            return leiste.sagen(getString(R.string.platte_nummer_fehlt))
        }
        suchen(nummer, R.id.platte_suchen)
    }

    /** By the [nummer] scanned or typed: only digits, and enough of them, are a barcode. */
    private fun suchen(nummer: String, knopf: Int) {
        val ziffern = nummer.filterNot { it == ' ' || it == '-' }
        val barcode = ziffern.length >= BARCODE && ziffern.all(Char::isDigit)
        suchen(knopf, R.string.wort_sucht) { addFormDataPart(Napi.PLATTE.body[if (barcode) 0 else 1], if (barcode) ziffern else nummer) }
    }

    private fun suchen(knopf: Int, @StringRes warte: Int, was: MultipartBody.Builder.() -> Unit) {
        val k = findViewById<TextView>(knopf)
        val wort = k.text
        tun(Napi.PLATTE, MultipartBody.Builder().setType(MultipartBody.FORM).apply(was).build(), k, warte) { a ->
            k.text = wort
            if (a != null) zeigen(a) // refused: the bar says why, what was typed stays
        }
    }

    private fun bild() = File(cacheDir, "scan/platte.jpg").apply { parentFile?.mkdirs() }

    private fun aufnehmen() {
        val ziel: Uri = FileProvider.getUriForFile(this, "$packageName.dateien", bild())
        if (runCatching { kamera.launch(ziel) }.isFailure) leiste.sagen(getString(R.string.scannen_keine_kamera))
    }

    private fun foto() {
        thread(name = "platte") {
            val jpeg = runCatching { klein(bild()) }.getOrNull()
            bild().delete()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (jpeg == null) return@runOnUiThread leiste.sagen(getString(R.string.platte_kein_foto))
                suchen(R.id.platte_foto, R.string.platte_liest) { addFormDataPart(Napi.PLATTE.body[2], "platte.jpg", jpeg.toRequestBody(JPEG)) }
            }
        }
    }

    /** [f] small enough to send, and upright. */
    private fun klein(f: File): ByteArray? {
        val b = Vorschau.kleiner(f.readBytes(), KANTE) ?: return null
        val drehen = Matrix().apply { postRotate(ExifInterface(f).rotationDegrees.toFloat()) }
        val gerade = Bitmap.createBitmap(b, 0, 0, b.width, b.height, drehen, true)
        return ByteArrayOutputStream().also { gerade.compress(Bitmap.CompressFormat.JPEG, QUALITAET, it) }.toByteArray()
    }

    // --- which one it is ----------------------------------------------------------------

    /** [o] above the buttons: what was put in, or the pressings to choose from with what could not be read. */
    private fun zeigen(o: JSONObject?) {
        gefunden = o
        val ziel = findViewById<ViewGroup>(R.id.platte_gefunden)
        ziel.removeAllViews()
        findViewById<View>(R.id.platte_wie).isVisible = o == null
        findViewById<TextView>(R.id.platte_scannen).setText(if (o == null) R.string.platte_scannen else R.string.platte_naechste)
        o ?: return
        HomesHttp.text(o, SatzJson.SATZ)?.let { satz ->
            zeile(karte(ziel, getString(R.string.platte_drin)), null, satz)
            return
        }
        val treffer = objekte(o, PlatteJson.TREFFER)
        val k = karte(ziel, getString(if (treffer.isEmpty()) R.string.platte_keine else R.string.platte_frage))
        val gelesen = worte(o, PlatteJson.NOTIZEN) + listOfNotNull(HomesHttp.text(o, PlatteJson.GELESEN)) + listOfNotNull(getString(R.string.platte_keine_wie).takeIf { treffer.isEmpty() })
        if (gelesen.isNotEmpty()) zeile(k, null, gelesen.joinToString("\n"))
        treffer.forEach { t -> k.addView(treffer(k, t)) }
    }

    private fun treffer(karte: ViewGroup, t: JSONObject): View {
        val v = layoutInflater.inflate(R.layout.item_platte, karte, false)
        Bilder.zeigen(v.findViewById(R.id.platte_bild), listOf(Napi.PLATTE_BILD.target(t.optString(PlatteJson.RELEASE))))
        v.findViewById<TextView>(R.id.platte_name).text = t.optString(PlatteJson.NAME)
        v.findViewById<TextView>(R.id.platte_text).text = listOfNotNull(HomesHttp.text(t, PlatteJson.TEXT), HomesHttp.text(t, PlatteJson.GRUND)).joinToString("\n")
        v.findViewById<TextView>(R.id.platte_ja).apply {
            setOnClickListener {
                val body = Napi.PLATTE_DAZU.json(t.optInt(PlatteJson.RELEASE), t.optString(PlatteJson.KUENSTLER), t.optString(PlatteJson.TITEL))
                tun(Napi.PLATTE_DAZU, body, this, R.string.platte_traegt_ein) { a ->
                    setText(R.string.platte_ist_sie)
                    if (a == null) return@tun
                    feld.setText("")
                    zeigen(a)
                }
            }
        }
        return v
    }

    private companion object {
        const val GEFUNDEN = "gefunden"

        /** The fewest digits of a barcode. */
        const val BARCODE = 8

        /** A photo's longer edge ends between this and twice as much. */
        const val KANTE = 1000
        const val QUALITAET = 85
        val JPEG = "image/jpeg".toMediaType()
    }
}
