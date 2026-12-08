package cloud.dopp.homes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftragTeilenActivity
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.Paket
import cloud.dopp.homes.auftraege.Sendung
import cloud.dopp.homes.auftraege.Teil
import cloud.dopp.homes.auftraege.TeilenBlatt
import cloud.dopp.homes.auftraege.TeilenBlatt.Zustand
import cloud.dopp.homes.seite.Seite
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The share sheet of Teilen → Homes (homes-android#355), drawn as the owner sees it: dark, on a 411 dp and a 360 dp
 * phone, in each state — the page loading, read (its picture, title, facts, „Wohin?“ with three open cards, one of
 * them long), sending with its step, done, the page blocked and photographed instead, nothing but the link, sending
 * failed, sending timed out —, and the read one beside the Aufträge list with the same cards. Demo data only: a
 * made-up car listing and made-up cards. Asserted on each: no text cut but a card's title past two lines, every
 * button 48 dp high and inside the sheet on one line, every row 48 dp high, and the sheet's main button on screen
 * without scrolling while the keyboard is closed. Into `build/widget-preview/teilen-<state>-<width>.png` (and
 * `$WIDGET_PREVIEW_DIR`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class TeilenBlattPreviewTest {

    @Test fun zeichne411() = alle("411")

    @Test
    @Config(qualifiers = "w360dp-h780dp-night-xxhdpi")
    fun zeichne360() = alle("360")

    /** Every state drawn first, then what is wrong said all at once: a picture of each to look at even when red. */
    private fun alle(breite: String) {
        val falsch = ZUSTAENDE.flatMap { (name, machen) -> draw("$name-$breite", machen).second }
        if (falsch.isNotEmpty()) befunde("teilen-befunde-$breite", falsch) // CI keeps only pictures: what failed, to read
        assertTrue(falsch.joinToString("\n"), falsch.isEmpty())
    }

    private fun draw(name: String, machen: TeilenBlatt.(Activity) -> Unit): Pair<Bitmap, List<String>> {
        val falsch = mutableListOf<String>()
        fun pruefe(satz: String, ok: Boolean) {
            if (!ok) falsch += "$name: $satz"
        }
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val b = TeilenBlatt(a)
        b.dialog.show()
        ShadowLooper.idleMainLooper()
        b.machen(a)
        ShadowLooper.idleMainLooper()
        val d = a.resources.displayMetrics.density
        val w = (a.resources.configuration.screenWidthDp * d).toInt()
        val h = (a.resources.configuration.screenHeightDp * d).toInt()
        // what a phone shows: the status bar on top, three-button navigation below; the sheet rises from the bottom,
        // at most as tall as the space between them
        val oben = (STATUS_DP * d).toInt()
        val sichtbar = h - oben - (NAV_DP * d).toInt()
        val panel = b.dialog.findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet)!!
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sichtbar, View.MeasureSpec.AT_MOST))
        panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)
        val top = oben + (sichtbar - panel.measuredHeight).coerceAtLeast(0)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        val canvas = Canvas(bmp)
        canvas.save()
        canvas.clipRect(0, oben, w, oben + sichtbar)
        canvas.translate(0f, top.toFloat())
        panel.draw(canvas)
        canvas.restore()
        speichern("teilen-$name", bmp)

        // a card's title stops after two lines, as the list's after one: the only text allowed to end in „…“
        texte(panel).filter { it.isShown && it.id != R.id.zeile_titel }.forEach { t ->
            val l = t.layout
            pruefe("„${t.text}“ is cut", l != null && (0 until l.lineCount).none { l.getEllipsisCount(it) > 0 })
        }
        listOf(b.senden, b.abbrechen).filter { it.isShown }.forEach { k ->
            val r = imPanel(panel, k)
            pruefe("„${k.text}“ outside the sheet", r.left >= 0 && r.right <= panel.width)
            pruefe("„${k.text}“ under 48 dp high", k.height >= 48 * d - 1)
            pruefe("„${k.text}“ on more than one line", k.layout != null && k.layout.lineCount == 1)
        }
        val ziele = b.dialog.findViewById<ViewGroup>(R.id.teilen_ziele)!!
        (0 until ziele.childCount).map(ziele::getChildAt).filter { it.isClickable && it.isShown }.forEach { z ->
            pruefe("a card's row under 48 dp high", z.height >= 48 * d - 1)
        }
        val senden = imPanel(panel, b.senden)
        pruefe("„${b.senden.text}“ below the screen, only reached by scrolling", top + senden.bottom <= oben + sichtbar)
        return bmp to falsch
    }

    private fun befunde(name: String, zeilen: List<String>) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f }
        val bmp = Bitmap.createBitmap(2400, 40 * zeilen.size + 40, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        c.drawColor(a.getColor(R.color.gestaltung_bg))
        p.color = a.getColor(R.color.gestaltung_ink)
        zeilen.forEachIndexed { i, z -> c.drawText(z, 20f, 40f + 40 * i, p) }
        speichern(name, bmp)
    }

    private fun speichern(name: String, bmp: Bitmap) =
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

    /** The Aufträge list with the same cards beside the share sheet, read: the two should look like one app. */
    @Test
    fun nebenDenAuftraegen() {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody(LISTE)
        }
        server.start()
        try {
            val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
            val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
            a.client = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
            a.laden()
            var n = 0
            while (n++ < 150 && a.findViewById<ViewGroup>(R.id.auftraege_liste).childCount < 3) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
            val root = a.findViewById<View>(R.id.auftraege_root)
            val d = a.resources.displayMetrics.density
            val w = (a.resources.configuration.screenWidthDp * d).toInt()
            val h = (a.resources.configuration.screenHeightDp * d).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h - (STATUS_DP * d).toInt(), View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            val blatt = draw("2-gelesen-411", ZUSTAENDE[1].second).first
            val luecke = (16 * d).toInt()
            val beide = Bitmap.createBitmap(w * 2 + luecke, h, Bitmap.Config.ARGB_8888)
            beide.eraseColor(a.getColor(R.color.gestaltung_line))
            val c = Canvas(beide)
            c.save()
            c.clipRect(0, 0, w, h)
            c.drawColor(a.getColor(R.color.gestaltung_bg))
            c.translate(0f, STATUS_DP * d)
            root.draw(c)
            c.restore()
            c.drawBitmap(blatt, (w + luecke).toFloat(), 0f, null)
            speichern("teilen-neben-auftraegen-411", beide)
            assertTrue("the list shows the cards", a.findViewById<ViewGroup>(R.id.auftraege_liste).childCount >= 3)
        } finally {
            server.shutdown()
        }
    }

    private fun imPanel(panel: ViewGroup, v: View): Rect = Rect(0, 0, v.width, v.height).also { panel.offsetDescendantRectToMyCoords(v, it) }

    private fun texte(v: View): List<TextView> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texte(v.getChildAt(it)) }
        is TextView -> if (v is Button) emptyList() else listOf(v)
        else -> emptyList()
    }

    companion object {
        private const val STATUS_DP = 24
        private const val NAV_DP = 48

        private const val URL = "https://suchen.mobile.de/fahrzeuge/details.html?id=987654321"
        private const val ORT = "mobile.de"
        private const val TITEL = "Hyundai Ioniq 5 · 58 kWh · 2022"
        private const val LANG = "t_lang"

        /**
         * Made-up open cards: one asking, one running, one with a long title (chosen: the last share went there) — and
         * the box's own, which the sheet leaves out, as the list Homes gives.
         */
        private fun karten() = AuftragTeilenActivity.ziele(
            listOf(
                Karte("t_wissen", "Wissen", "blockiert", "auftrag", null, "", null),
                Karte("t_pruefung", "Laib-Prüfung: Release v2.60.0", "blockiert", "auftrag", null, "", null),
            ) + meine(),
        )

        private fun meine() = listOf(
            Karte("t_wallbox", "Wallbox für die Garage anmelden", "rueckfrage", "auftrag", null, "", null),
            Karte("t_ostsee", "Ferienwohnung an der Ostsee mit Ladesäule", "laeuft", "auftrag", null, "", null),
            Karte(LANG, "Gebrauchtes E-Auto finden: Ioniq 5 oder ID.4 vergleichen, Reichweite im Winter, Ladeleistung und Preise in der Nähe", "blockiert", "auftrag", null, "", null),
        )

        /** A made-up listing's first picture: a car's shape in the house's own colours. */
        private fun auto(a: Activity): Bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            c.drawColor(a.getColor(R.color.gestaltung_panel))
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = a.getColor(R.color.gestaltung_muted)
            c.drawRect(0f, 170f, 320f, 240f, p)
            p.color = a.getColor(R.color.gestaltung_accent)
            c.drawRoundRect(RectF(40f, 110f, 280f, 175f), 24f, 24f, p)
            c.drawRoundRect(RectF(90f, 70f, 230f, 130f), 30f, 30f, p)
            p.color = a.getColor(R.color.gestaltung_ink)
            c.drawCircle(95f, 175f, 24f, p)
            c.drawCircle(225f, 175f, 24f, p)
        }

        /** A made-up screenshot of a page: a head, a picture, lines of text. */
        private fun bildschirmfoto(a: Activity): Bitmap = Bitmap.createBitmap(240, 480, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            c.drawColor(a.getColor(R.color.gestaltung_ink))
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = a.getColor(R.color.gestaltung_accent)
            c.drawRect(0f, 0f, 240f, 40f, p)
            p.color = a.getColor(R.color.gestaltung_muted)
            c.drawRect(16f, 56f, 224f, 200f, p)
            (0 until 10).forEach { i -> c.drawRect(16f, 216f + i * 24f, if (i % 3 == 2) 140f else 224f, 228f + i * 24f, p) }
        }

        /** The made-up listing as the phone's reader gives it. */
        private val SEITE = Seite(
            URL, TITEL, null, "Gepflegter Ioniq 5 aus erster Hand, scheckheftgepflegt, Wärmepumpe, 11 kW an Bord.",
            listOf("Erstzulassung" to "03/2022", "Kilometerstand" to "41.000 km", "Preis" to "31.900 €", "Leistung" to "160 kW (218 PS)"),
            emptyList(),
        )

        /** The same cards as the share sheet's, as Homes lists them, for the Aufträge list beside it. */
        private const val LISTE = """{"karten":[
            {"id":"t_wallbox","titel":"Wallbox für die Garage anmelden","stand":"rueckfrage","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-08T06:10:00Z"},
            {"id":"t_ostsee","titel":"Ferienwohnung an der Ostsee mit Ladesäule","stand":"laeuft","art":"auftrag","arbeiter":"claude","aktualisiert":"2026-12-08T06:00:00Z"},
            {"id":"t_lang","titel":"Gebrauchtes E-Auto finden: Ioniq 5 oder ID.4 vergleichen, Reichweite im Winter, Ladeleistung und Preise in der Nähe","stand":"blockiert","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-07T20:00:00Z"}]}"""

        private fun TeilenBlatt.gelesen(a: Activity) {
            vorschau(TITEL, ORT, auto(a), AuftragTeilenActivity.auszug(SEITE))
            ziele(karten(), null, LANG)
            lage(a.getString(R.string.teilen_gelesen_bilder, a.resources.getQuantityString(R.plurals.teilen_bilder, 6, 6)), Zustand.BEREIT)
            bereit = true
        }

        private val PAKET = Paket(TITEL, (1..6).map { i -> Teil("hyundai-ioniq-5-bild-$i.jpg", true) { error("never sent") } }, "", "Inserat mit Text und 6 Bildern")

        private fun TeilenBlatt.sendet(a: Activity, stufe: Sendung.Stufe) {
            gelesen(a)
            sendet = true
            lage(AuftragTeilenActivity.stufe(a, PAKET, stufe), Zustand.LAEUFT)
        }

        /** Each state as the activity puts it on the sheet (AuftragTeilenActivity: zeigen, lesen, gelesen, senden). */
        private val ZUSTAENDE: List<Pair<String, TeilenBlatt.(Activity) -> Unit>> = listOf(
            "1-laedt" to { a ->
                vorschau(ORT, null, null)
                lage(a.getString(R.string.teilen_laedt_seite), Zustand.LAEUFT)
            },
            "2-gelesen" to { a -> gelesen(a) },
            "3-sendet" to { a -> sendet(a, Sendung.Stufe.Datei(PAKET.teile[2], 3, 3)) },
            "4-fertig" to { a ->
                sendet(a, Sendung.Stufe.Zeile)
                fertig(AuftragTeilenActivity.fertigSatz(a, PAKET, titelVon(LANG)), LANG)
            },
            "5-foto" to { a ->
                vorschau(TITEL, ORT, bildschirmfoto(a))
                ziele(karten(), null, LANG)
                lage(a.getString(R.string.teilen_als_foto), Zustand.BEREIT)
                bereit = true
            },
            "6-nur-link" to { a ->
                vorschau(ORT, null, null)
                ziele(karten(), null, LANG)
                lage(a.getString(R.string.teilen_nur_link), Zustand.FEHLER)
                bereit = true
            },
            "7-fehler" to { a ->
                sendet(a, Sendung.Stufe.Anlegen)
                lage(a.getString(R.string.auftraege_offline), Zustand.FEHLER)
            },
            "8-zeit" to { a ->
                sendet(a, Sendung.Stufe.Zeile)
                lage(a.getString(R.string.auftraege_zeit), Zustand.ZEIT)
            },
        )
    }
}
