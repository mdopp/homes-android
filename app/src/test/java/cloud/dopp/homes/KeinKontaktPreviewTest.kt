package cloud.dopp.homes

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import cloud.dopp.homes.fragen.KeinKontakt
import cloud.dopp.homes.fragen.KeinKontakt.Weg
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Share → „Daten erfragen (Homes)“ with something that is no contact (owner 2026-12-08), drawn as the owner sees it:
 * dark, on a 411 dp and a 360 dp phone, like the share sheet of „An einen Auftrag“ (TeilenBlattPreviewTest) — a shared
 * link with both ways, a shared text with both, and a phone without the Aufträge, where only „Merken“ is offered.
 * Demo data only. Asserted on each: every button 48 dp high, inside the sheet, on one line, and on screen without
 * scrolling. Into `build/widget-preview/kein-kontakt-<state>-<width>.png` (and `$WIDGET_PREVIEW_DIR`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class KeinKontaktPreviewTest {

    @Test fun zeichne411() = alle("411")

    @Test
    @Config(qualifiers = "w360dp-h780dp-night-xxhdpi")
    fun zeichne360() = alle("360")

    private fun alle(breite: String) {
        val falsch = ZUSTAENDE.flatMap { (name, z) -> draw("$name-$breite", z.first, z.second) }
        assertTrue(falsch.joinToString("\n"), falsch.isEmpty())
    }

    private fun draw(name: String, geteilt: Intent, wege: Set<Weg>): List<String> {
        val falsch = mutableListOf<String>()
        fun pruefe(satz: String, ok: Boolean) {
            if (!ok) falsch += "$name: $satz"
        }
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val b = KeinKontakt(a, geteilt, wege)
        b.vorschau(KeinKontakt.vorschau(geteilt.getStringExtra(Intent.EXTRA_SUBJECT), geteilt.getStringExtra(Intent.EXTRA_TEXT), null))
        b.dialog.show()
        ShadowLooper.idleMainLooper()
        val d = a.resources.displayMetrics.density
        val w = (a.resources.configuration.screenWidthDp * d).toInt()
        val h = (a.resources.configuration.screenHeightDp * d).toInt()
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
        speichern("kein-kontakt-$name", bmp)

        listOf<Button>(b.merken, b.auftrag, b.abbrechen).filter { it.isShown }.forEach { k ->
            val r = Rect(0, 0, k.width, k.height).also { panel.offsetDescendantRectToMyCoords(k, it) }
            pruefe("„${k.text}“ outside the sheet", r.left >= 0 && r.right <= panel.width)
            pruefe("„${k.text}“ under 48 dp high", k.height >= 48 * d - 1)
            pruefe("„${k.text}“ on more than one line", k.layout != null && k.layout.lineCount == 1)
            pruefe("„${k.text}“ below the screen", top + r.bottom <= oben + sichtbar)
        }
        return falsch
    }

    private fun speichern(name: String, bmp: Bitmap) =
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

    companion object {
        private const val STATUS_DP = 24
        private const val NAV_DP = 48

        private fun geteilt(betreff: String?, text: String) =
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).also { i -> betreff?.let { i.putExtra(Intent.EXTRA_SUBJECT, it) } }

        private val LINK = geteilt("Kürbissuppe mit Ingwer und Kokosmilch", "https://www.chefkoch.example/rezepte/1234567/kuerbissuppe-mit-ingwer.html")
        private val PROSA = geteilt(
            null,
            "Der Herbst im Garten\nWenn die Blätter fallen, ist Zeit für die Tulpenzwiebeln: zehn Zentimeter tief, die Spitze nach oben, " +
                "und vor dem ersten Frost noch einmal gießen.",
        )

        private val ZUSTAENDE: List<Pair<String, Pair<Intent, Set<Weg>>>> = listOf(
            "1-link" to (LINK to setOf(Weg.MERKEN, Weg.AUFTRAG)),
            "2-text" to (PROSA to setOf(Weg.MERKEN, Weg.AUFTRAG)),
            "3-nur-merken" to (LINK to setOf(Weg.MERKEN)),
        )
    }
}
