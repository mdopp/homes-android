package cloud.dopp.homes

import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Brief
import cloud.dopp.homes.auftraege.Eintrag
import cloud.dopp.homes.auftraege.Jetzt
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.ObenBlende
import cloud.dopp.homes.auftraege.Verlauf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The owner's field report 2026-12-07: „In der App springt der Chat immer noch alle paar Sekunden ganz nach unten. So
 * dass man nicht wirklich lesen kann.“ A reader further up stays where he reads through refreshes — the working line's
 * step and minutes, the live line coming and going, the choices above the field, a changed line, a new one (then
 * „↓ Neu“) — and through the head folding its brief away as he leaves the end; within a line of the end, or after
 * sending, the thread follows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h800dp")
class AuftraegeScrollTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun offen(): AuftraegeActivity {
        val i = Intent(ctx, AuftraegeActivity::class.java).setData(Uri.parse("cloud.dopp.homes://auftrag/t_5"))
        return Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup().get()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val zeilen = (1..30).map {
        Eintrag(if (it % 3 == 0) "du" else "arbeiter", if (it % 3 == 0) "Du" else "Qwen 4", "2026-12-07T19:%02d:00Z".format(it), "Zeile $it, etwas Text\nund eine zweite Zeile", emptyList(), null, "k$it")
    }

    private var mitBrief = true

    private fun karte(stand: String = "laeuft", schritt: Int = 0, antwortet: Boolean = false) = Karte(
        "t_5", "Werkstatt", stand, "auftrag", "qwen", "2026-12-07T19:00:00Z", null,
        brief = Brief("Die Werkstatt prüfen", "sie läuft", "nichts löschen").takeIf { mitBrief }, antwortet = antwortet,
        jetzt = Jetzt("Schritt $schritt", null, schritt, null),
    )

    private fun scroll(a: AuftraegeActivity) = a.findViewById<ObenBlende>(R.id.auftraege_scroll)
    private fun brett(a: AuftraegeActivity) = a.findViewById<ViewGroup>(R.id.auftraege_verlauf).getChildAt(0) as ViewGroup
    private fun ende(a: AuftraegeActivity) = scroll(a).let { it.getChildAt(0).height - it.height }
    private fun fensterY(v: View) = IntArray(2).also(v::getLocationInWindow)[1]

    private fun zeig(a: AuftraegeActivity, k: Karte, e: List<Eintrag> = zeilen) {
        a.karte.zeigen(Antwort.Ok(Verlauf(k, e)))
        idle()
    }

    /** His hand moves the thread to [y] (a scroll outside layout, as a drag's). */
    private fun hand(a: AuftraegeActivity, y: Int) {
        scroll(a).scrollTo(0, y)
        idle()
    }

    /** The bubble that shows at the window's top line of the thread, and where it is in the window. */
    private fun gelesen(a: AuftraegeActivity): Pair<View, Int> {
        val s = scroll(a)
        val b = brett(a)
        val v = (0 until b.childCount).map(b::getChildAt).first { it.bottom + b.top > s.scrollY + s.height / 2 }
        return v to fensterY(v)
    }

    @Test
    fun weiterObenBleibtErDurchJedenRefresh() {
        val zeile = TextView(ctx).apply { setTextAppearance(R.style.Text_Homes_Body) }.lineHeight
        // a line and a bit up (where every poll pulled him back down before), a few lines up (where the brief folding
        // did), and far up; a card with a brief and one without
        for (brief in listOf(true, false)) for (abstand in listOf(zeile * 4 / 3, zeile * 2, zeile * 4, zeile * 8, 2000)) {
            mitBrief = brief
            val a = offen()
            zeig(a, karte())
            assertEquals("a card opens at its end", ende(a), scroll(a).scrollY)
            hand(a, ende(a) - abstand)
            assertFalse("$abstand px up: not at the end", a.karte.amEnde)
            val (v, wo) = gelesen(a)
            assertEquals("$abstand: the brief folded away, the text he reads did not move", wo, fensterY(v))
            hand(a, scroll(a).scrollY - 1) // the next pixel of his drag up: no jump to the end
            assertFalse("$abstand: still up", a.karte.amEnde)
            val y = scroll(a).scrollY
            val erste = brett(a).getChildAt(0)
            val refreshes = listOf(
                { zeig(a, karte(schritt = 1)) }, // the working line's step
                { zeig(a, karte(schritt = 2)) },
                { zeig(a, karte(stand = "besprechung")) }, // the live line gone
                { zeig(a, karte(stand = "besprechung", antwortet = true)) }, // „Homes antwortet …“
                { zeig(a, karte(schritt = 3), zeilen.dropLast(1) + zeilen.last().copy(wahl = listOf("Ja", "Nein"))) }, // choices above the field
                { zeig(a, karte(schritt = 3), zeilen.dropLast(1) + zeilen.last().copy(text = "Zeile 30, geändert")) }, // a line changed
                { zeig(a, karte(schritt = 4), zeilen.dropLast(1) + zeilen.last().copy(text = "Zeile 30, geändert")) },
            )
            refreshes.forEachIndexed { i, r ->
                r()
                assertEquals("$abstand, refresh $i: where he reads", y, scroll(a).scrollY)
                assertFalse(a.karte.amEnde)
                assertSame("$abstand, refresh $i: no line drawn anew", erste, brett(a).getChildAt(0))
            }
            assertEquals("no „↓ Neu“ for a changed line", View.GONE, a.findViewById<View>(R.id.auftraege_neue).visibility)
            zeig(a, karte(schritt = 5), zeilen + Eintrag("arbeiter", "Qwen 4", "2026-12-07T20:00:00Z", "Neu", emptyList(), null, "k99"))
            assertEquals("$abstand: a new line does not take him down", y, scroll(a).scrollY)
            val neu = a.findViewById<TextView>(R.id.auftraege_neue)
            assertEquals("„↓ Neu“ instead", View.VISIBLE, neu.visibility)
            assertEquals("↓ Neu", neu.text.toString())
            neu.performClick()
            idle()
            assertEquals("its tap goes down", ende(a), scroll(a).scrollY)
            assertTrue(a.karte.amEnde)
        }
    }

    @Test
    fun amEndeFolgtEr() {
        val a = offen()
        zeig(a, karte())
        val e = zeilen + Eintrag("arbeiter", "Qwen 4", "2026-12-07T20:00:00Z", "Neu\nmit\nvier\nZeilen", emptyList(), null, "k99")
        zeig(a, karte(schritt = 1), e)
        assertEquals("a new line at the end: followed", ende(a), scroll(a).scrollY)
        zeig(a, karte(stand = "besprechung"), e)
        zeig(a, karte(schritt = 2), e) // the live line back under the last line
        assertEquals("the live line stays whole at the end", ende(a), scroll(a).scrollY)
        // within one line of the end counts as the end
        hand(a, ende(a) - TextView(ctx).apply { setTextAppearance(R.style.Text_Homes_Body) }.lineHeight / 2)
        assertTrue(a.karte.amEnde)
        zeig(a, karte(schritt = 3), e + Eintrag("arbeiter", "Qwen 4", "2026-12-07T20:01:00Z", "Noch eins", emptyList(), null, "k100"))
        assertEquals(ende(a), scroll(a).scrollY)
        // far up, he sends: his line is followed
        hand(a, 100)
        assertFalse(a.karte.amEnde)
        val http = okhttp3.OkHttpClient.Builder().connectTimeout(1, java.util.concurrent.TimeUnit.SECONDS).build()
        a.client = cloud.dopp.homes.auftraege.AuftraegeClient("http://127.0.0.1:9", "tok", http, http)
        a.karte.senden("Weiter so", wahl = false)
        idle()
        assertTrue(a.karte.amEnde)
        assertEquals("his own line: to the end", ende(a), scroll(a).scrollY)
    }
}
