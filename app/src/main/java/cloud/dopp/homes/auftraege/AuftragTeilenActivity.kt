package cloud.dopp.homes.auftraege

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.TeilenBlatt.Zustand
import cloud.dopp.homes.data.Napi.Brett
import cloud.dopp.homes.seite.Adresse
import cloud.dopp.homes.seite.Bilder
import cloud.dopp.homes.seite.Gelesen
import cloud.dopp.homes.seite.Seite
import cloud.dopp.homes.seite.SeitenLeser
import cloud.dopp.homes.ui.PhotoShare
import cloud.dopp.homes.ui.ShareActivity
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionSheet
import kotlin.concurrent.thread

/**
 * Share → „An einen Auftrag“ (laib ADR 0038 §4; Teilen → Homes, owner 2026-12-08): a web page, a text, a screenshot,
 * a photo or any file onto a card or a new one, in one sheet ([TeilenBlatt]). A shared web address is read on the
 * phone itself ([SeitenLeser]: the box gets 403 from mobile.de, the phone does not) — text and key-value rows, up to
 * six pictures, or a screenshot when the text will not come, or only the link, said honestly — while the open cards
 * load; then „Senden“ puts it on the chosen card through [Sendung]. Enabled only while Homes offers the Aufträge to
 * this phone (an admin's, kann/Teilen.kt). Translucent with its own task, like the other share targets; the page
 * loads invisibly behind the sheet.
 */
class AuftragTeilenActivity : ComponentActivity() {

    private lateinit var blatt: TeilenBlatt
    private var leser: SeitenLeser? = null
    private var gelesen: Gelesen? = null
    private var bilder: List<Bilder.Bild> = emptyList()
    private var sendung: Sendung? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        val text = ShareActivity.sharedText(intent?.getStringExtra(Intent.EXTRA_SUBJECT), intent?.getStringExtra(Intent.EXTRA_TEXT))
        val dateien = intent?.let(PhotoShare::uris).orEmpty()
        val client = AuftraegeActivity.clientFuer(this)
        when {
            client == null -> ende(getString(R.string.auftraege_nicht_gekoppelt))
            text == null && dateien.isEmpty() -> ende(getString(R.string.auftrag_teilen_nichts))
            else -> zeigen(client, text, dateien)
        }
    }

    override fun onDestroy() {
        leser?.ende()
        super.onDestroy()
    }

    private fun zeigen(client: AuftraegeClient, text: String?, dateien: List<Uri>) {
        val wurzel = FrameLayout(this)
        setContentView(wurzel)
        blatt = TeilenBlatt(this)
        blatt.dialog.setOnDismissListener { finish() }
        blatt.oeffnen = { id ->
            AuftraegeActivity.start(this, id)
            blatt.dialog.dismiss()
        }
        blatt.beimSenden = { senden(client, text, dateien) }
        blatt.dialog.show()
        val url = Adresse.aus(text)
        if (url == null) {
            blatt.vorschau(Eingabe.titel(text.orEmpty(), dateien.firstOrNull()?.let { TeilenPaket.name(this, it) }.orEmpty()), dateiZeile(dateien), null)
            blatt.lage(getString(R.string.teilen_bereit), Zustand.BEREIT)
            blatt.bereit = true
            dateien.firstOrNull()?.let { u -> vorschauBild { klein(this, u) } }
        } else {
            blatt.vorschau(Adresse.ort(url), null, null) // the site while it loads; never the raw address as a title
            lesen(wurzel, url)
        }
        laden(client)
    }

    private fun dateiZeile(dateien: List<Uri>): String? = when (dateien.size) {
        0 -> null
        1 -> TeilenPaket.name(this, dateien[0])
        else -> resources.getQuantityString(R.plurals.teilen_dateien, dateien.size, dateien.size)
    }

    /** The open cards, the last one a share went to on top. */
    private fun laden(client: AuftraegeClient) {
        thread(name = FADEN) {
            val liste = client.liste()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (liste is Antwort.Ok) blatt.ziele(ziele(liste.wert), null, letzte(this)) else blatt.ziele(null, AuftraegeActivity.satz(this, liste), null)
            }
        }
    }

    /** The page read on the phone, each step said; its pictures fetched as the browser would; what came of it said. */
    private fun lesen(wurzel: FrameLayout, url: String) {
        val l = SeitenLeser(this, wurzel)
        leser = l
        l.schritt = { s ->
            val satz = when (s) {
                SeitenLeser.Schritt.LAEDT -> R.string.teilen_laedt_seite
                SeitenLeser.Schritt.LIEST -> R.string.teilen_liest_text
                SeitenLeser.Schritt.FOTO -> R.string.teilen_macht_foto
            }
            blatt.lage(getString(satz), Zustand.LAEUFT)
        }
        l.lesen(url) { g ->
            if (g is Gelesen.Text && g.seite.bilder.isNotEmpty()) {
                blatt.vorschau(g.seite.titel.ifBlank { Adresse.ort(url) }, Adresse.ort(url), null, auszug(g.seite))
                blatt.lage(getString(R.string.teilen_laedt_bilder), Zustand.LAEUFT)
                val ua = l.userAgent
                thread(name = FADEN) {
                    val b = Bilder.holen(g.seite.bilder, url, ua, cookie = { CookieManager.getInstance().getCookie(it) })
                    val erstes = b.firstOrNull()?.bytes?.let { kleinAus(it) }
                    runOnUiThread { if (!isDestroyed) gelesen(g, b, erstes) }
                }
            } else {
                gelesen(g, emptyList(), (g as? Gelesen.Foto)?.jpeg?.let { kleinAus(it) })
            }
            wurzel.post { l.ende() } // not from within its own callback
        }
    }

    private fun gelesen(g: Gelesen, b: List<Bilder.Bild>, bild: Bitmap?) {
        gelesen = g
        bilder = b
        val ort = Adresse.ort(g.url)
        when (g) {
            is Gelesen.Text -> {
                blatt.vorschau(g.seite.titel.ifBlank { ort }, ort, bild, auszug(g.seite))
                val satz = if (b.isEmpty()) getString(R.string.teilen_gelesen) else getString(R.string.teilen_gelesen_bilder, resources.getQuantityString(R.plurals.teilen_bilder, b.size, b.size))
                blatt.lage(satz, Zustand.BEREIT)
            }
            is Gelesen.Foto -> {
                blatt.vorschau(g.titel ?: ort, ort, bild)
                blatt.lage(getString(R.string.teilen_als_foto), Zustand.BEREIT)
            }
            is Gelesen.NurLink ->
                blatt.lage(getString(if (g.zeit) R.string.teilen_nur_link_zeit else R.string.teilen_nur_link), if (g.zeit) Zustand.ZEIT else Zustand.FEHLER)
        }
        blatt.bereit = true
    }

    /** „Senden“: the share's package made once (with the note as it stands), then sent; again, it goes on. */
    private fun senden(client: AuftraegeClient, text: String?, dateien: List<Uri>) {
        val app = applicationContext
        val s = sendung ?: run {
            val notiz = blatt.notiz.text.toString()
            val g = gelesen
            val p = if (g == null) {
                TeilenPaket.ausTeilen(app, text, dateien, notiz)
            } else {
                TeilenPaket.mit(TeilenPaket.ausSeite(app, g, bilder, notiz), TeilenPaket.ausTeilen(app, null, dateien, ""))
            }
            Sendung(app, client, p)
        }
        sendung = s
        val ziel = blatt.ziel.takeIf { it != TeilenBlatt.NEU }
        blatt.sendet = true
        blatt.lage(getString(R.string.auftraege_sendet), Zustand.LAEUFT)
        thread(name = FADEN) {
            val r = s.senden(ziel) { st -> runOnUiThread { if (!isDestroyed) blatt.lage(stufe(app, s.paket, st), Zustand.LAEUFT) } }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                when (r) {
                    is Antwort.Ok -> {
                        merken(app, r.wert)
                        blatt.fertig(fertigSatz(app, s.paket, s.paket.titel.takeIf { ziel == null } ?: blatt.titelVon(r.wert)), r.wert)
                    }
                    Antwort.Zeit -> blatt.lage(AuftraegeActivity.satz(this, r), Zustand.ZEIT)
                    else -> blatt.lage(AuftraegeActivity.satz(this, r), Zustand.FEHLER)
                }
            }
        }
    }

    private fun vorschauBild(machen: () -> Bitmap?) {
        thread(name = FADEN) {
            val b = machen()
            runOnUiThread { if (!isDestroyed && b != null) blatt.bild(b) }
        }
    }

    /** No sheet: the app's own dialog (as Share → Homes' answer), the sentence and „Fertig“. */
    private fun ende(satz: String) {
        ActionDialog.show(this, getString(R.string.auftrag_teilen_label), satz, ActionSheet(emptyList()), {}, { finish() }, footer = getString(R.string.auftrag_teilen_schliessen))
    }

    companion object {
        private const val FADEN = "auftrag-teilen"
        private const val ABLAGE = "auftrag_teilen"
        private const val LETZTE = "letzte"
        private const val VORSCHAU_PX = 256
        private const val AUSZUG_ECKDATEN = 2
        private const val AUSZUG_TEXT = 120

        /**
         * The cards a share may go to: a person's own open cards, the one asking first — not done or archived, no
         * skill's trial, and none the box keeps for itself (field report 2026-12-08: „Wissen“, „Laib-Prüfung: …“ and
         * „Modelltest: …“ stood among his cards; Homes does not say who made a card, so their titles tell).
         */
        fun ziele(karten: List<Karte>): List<Karte> = karten
            .filter { it.art == Brett.AUFTRAG && it.stand != Brett.ARCHIVIERT && it.stand != Brett.FERTIG }
            .filter { it.skill?.probe != true && !SYSTEM.containsMatchIn(it.titel) }
            .sortedByDescending { it.stand == Brett.RUECKFRAGE }

        private val SYSTEM = Regex("""^(Wissen$|Laib-Prüfung:|Modelltest:|Modellausschau)""")

        /** Done: what went onto which card („Inserat mit Text und 6 Bildern liegt beim Auftrag „…“.“). */
        fun fertigSatz(ctx: Context, p: Paket, titel: String): String =
            p.was?.let { ctx.getString(R.string.teilen_fertig_was, it, titel) } ?: ctx.getString(R.string.teilen_fertig, titel)

        /** [karten] with the card [letzte] (the last share's) first. */
        fun reihe(karten: List<Karte>, letzte: String?): List<Karte> = karten.sortedByDescending { it.id == letzte }

        /** The card the last share went to, kept on this phone only. */
        private fun letzte(ctx: Context): String? = ctx.getSharedPreferences(ABLAGE, Context.MODE_PRIVATE).getString(LETZTE, null)

        private fun merken(ctx: Context, id: String) = ctx.getSharedPreferences(ABLAGE, Context.MODE_PRIVATE).edit { putString(LETZTE, id) }

        /** The line while it sends: making the card, the file (pictures counted), writing the line. */
        fun stufe(ctx: Context, p: Paket, s: Sendung.Stufe): String = when (s) {
            Sendung.Stufe.Anlegen -> ctx.getString(R.string.teilen_legt_an)
            Sendung.Stufe.Zeile -> ctx.getString(R.string.teilen_schreibt)
            is Sendung.Stufe.Datei ->
                if (s.teil.bild && p.bilder > 1) {
                    ctx.getString(R.string.teilen_haengt_bilder, ctx.resources.getQuantityString(R.plurals.teilen_bilder, p.bilder, p.bilder), "${s.bildNr}", "${p.bilder}")
                } else {
                    ctx.getString(R.string.teilen_haengt_an, s.teil.name)
                }
        }

        /** A few of the page's facts for the sheet's card („Erstzulassung 03/2022 · Kilometerstand 41.000 km“: two, so it fits a 360 dp phone), else its text's start. */
        fun auszug(s: Seite): String? = s.eckdaten.take(AUSZUG_ECKDATEN).joinToString(" · ") { (k, v) -> "$k $v" }
            .ifBlank { s.text.take(AUSZUG_TEXT).substringBeforeLast(' ').trim().takeIf { it.isNotEmpty() }?.let { "$it …" }.orEmpty() }
            .takeIf { it.isNotBlank() }

        /** A small picture for the sheet, from bytes. */
        private fun kleinAus(bytes: ByteArray): Bitmap? = runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = probe(o) })
        }.getOrNull()

        private fun klein(ctx: Context, u: Uri): Bitmap? = runCatching {
            if (ctx.contentResolver.getType(u)?.startsWith("image/") != true) return null
            ctx.contentResolver.openInputStream(u)?.use { it.readBytes() }?.let { kleinAus(it) }
        }.getOrNull()

        private fun probe(o: BitmapFactory.Options): Int {
            var n = 1
            while (o.outWidth / (n * 2) >= VORSCHAU_PX && o.outHeight / (n * 2) >= VORSCHAU_PX) n *= 2
            return n
        }
    }
}
