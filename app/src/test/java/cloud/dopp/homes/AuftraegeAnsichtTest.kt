package cloud.dopp.homes

import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.ArbeiterWahl
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Bild
import cloud.dopp.homes.auftraege.Eingabe
import cloud.dopp.homes.auftraege.Eintrag
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.ObenBlende
import cloud.dopp.homes.auftraege.Kontext
import cloud.dopp.homes.auftraege.Verlauf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The Aufträge' screen as the owner asked for it (2026-12-04: „nur angezeigt, was benötigt wird … grandios einfach
 * zu bedienen … verständlich“): the list's order and its fold, what a row and the head show, the gauge only where it
 * means something, the head that shrinks for the keyboard, the mic that becomes the send arrow, and the worker
 * sheet that actually switches.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuftraegeAnsichtTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun k(id: String, stand: String, art: String = "auftrag", zeit: String = "2026-12-04T10:00:00Z", link: String? = null, kontext: Kontext? = null) =
        Karte(id, id, stand, art, "qwen", zeit, kontext, link)

    @Test
    fun wasAufDichWartetZuerstDannWasLaeuftDannDerRestErledigtApart() {
        val o = Ansicht.ordnen(
            listOf(
                k("fertig", "fertig"),
                k("blockiert", "blockiert", "box-aufgabe"),
                k("laeuft-alt", "laeuft", zeit = "2026-12-04T08:00:00Z"),
                k("laeuft-neu", "laeuft", zeit = "2026-12-04T11:00:00Z"),
                k("frage", "rueckfrage"),
                k("freigabe", "pruefung", "freigabe", link = "https://laib.example/inbox/1"),
                k("archiv", "archiviert", zeit = "2026-12-04T12:00:00Z"),
                k("bereit", "bereit", zeit = "2026-12-04T09:00:00Z"),
            ),
        )
        assertEquals(listOf("frage", "freigabe", "laeuft-neu", "bereit", "laeuft-alt", "blockiert"), o.offen.map { it.id })
        assertEquals("done ones newest first, apart", listOf("archiv", "fertig"), o.erledigt.map { it.id })
    }

    @Test
    fun derGaugeNurWoErEtwasSagt() {
        val kx = Kontext(48_000, 131_000, null)
        assertTrue(Ansicht.gaugeInListe(k("a", "laeuft", kontext = kx)))
        assertFalse("asking: no line in the list", Ansicht.gaugeInListe(k("a", "rueckfrage", kontext = kx)))
        assertTrue("asking: the card's head has it", Ansicht.gaugeInKarte(k("a", "rueckfrage", kontext = kx)))
        assertFalse("done: none in the card", Ansicht.gaugeInKarte(k("a", "fertig", kontext = kx)))
        assertFalse("archived: none", Ansicht.gaugeInKarte(k("a", "archiviert", kontext = kx)))
        assertFalse("no context: none", Ansicht.gaugeInKarte(k("a", "laeuft")))
        assertEquals("48k/131k", Ansicht.kontext(ctx, kx))
    }

    @Test
    fun eineFreigabeZeigtAufDieInboxNichtFragtDich() {
        val f = k("f", "rueckfrage", "freigabe", link = "https://laib.example/inbox/41")
        assertEquals("● In der Inbox freigeben ›", Ansicht.zeilenMeta(ctx, f).toString())
        assertEquals(R.string.auftraege_inbox, Ansicht.linkWort(f))
        val b = k("b", "blockiert", "box-aufgabe", link = "https://laib.example/aufgaben/u")
        assertEquals("● Blockiert · In Laib ansehen ›", Ansicht.zeilenMeta(ctx, b).toString())
        assertNull("a card of the board's own opens itself", Ansicht.linkWort(k("a", "laeuft", link = "https://x")))
        assertNull("no link, no way", Ansicht.linkWort(k("f", "rueckfrage", "freigabe")))
        assertTrue(Ansicht.zeilenMeta(ctx, k("a", "laeuft")).toString().startsWith("● Läuft · "))
    }

    @Test
    fun derKopfSchrumpftFuerDieTastaturUndBeimZurueckLesen() {
        assertFalse("at the end, no keyboard: the whole head", Ansicht.kopfKlein(tastatur = false, amEnde = true))
        assertTrue("keyboard open", Ansicht.kopfKlein(tastatur = true, amEnde = true))
        assertTrue("reading further up", Ansicht.kopfKlein(tastatur = false, amEnde = false))
    }

    @Test
    fun dieWahlNurAufDieFrageDerAnderenSeite() {
        fun e(von: String, wahl: List<String>?) = Eintrag(von, von, "", "?", emptyList(), wahl)
        val karte = k("a", "rueckfrage")
        assertEquals(listOf("Ja", "Nein"), Ansicht.wahl(Verlauf(karte, listOf(e("du", null), e("arbeiter", listOf("Ja", "Nein"))))))
        assertNull("answered: gone", Ansicht.wahl(Verlauf(karte, listOf(e("arbeiter", listOf("Ja")), e("du", null)))))
        assertNull(Ansicht.wahl(Verlauf(karte, emptyList())))
    }

    @Test
    fun mikroWirdSendenUndStopp() {
        assertEquals(Eingabe.Knopf.MIKRO, Eingabe.knopf("", false))
        assertEquals(Eingabe.Knopf.MIKRO, Eingabe.knopf("  ", false))
        assertEquals(Eingabe.Knopf.SENDEN, Eingabe.knopf("Hallo", false))
        assertEquals(Eingabe.Knopf.STOPP, Eingabe.knopf("Hallo", true))
        assertEquals("Drucker prüfen", Eingabe.titel("\n  Drucker prüfen \nim Flur", "x"))
        assertEquals("foto.jpg", Eingabe.titel("", "foto.jpg"))
        assertEquals(60, Eingabe.titel("a".repeat(80), "x").length)
    }

    /** On the screen itself: the list's line says „Diktieren“ while empty and „Senden“ once he typed. */
    @Test
    fun dasFeldTauschtMikroGegenSenden() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        val neu = a.findViewById<View>(R.id.auftraege_neu)
        val feld = neu.findViewById<EditText>(R.id.eingabe_feld)
        val knopf = neu.findViewById<ImageButton>(R.id.eingabe_knopf)
        assertEquals("Was soll die Box tun?", feld.hint.toString())
        assertEquals("Diktieren", knopf.contentDescription)
        feld.setText("Drucker prüfen")
        assertEquals("Senden", knopf.contentDescription)
        feld.setText("")
        assertEquals("Diktieren", knopf.contentDescription)
    }

    @Test
    fun dieArbeiterWahlWechseltWirklich() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        val gerufen = mutableListOf<String>()
        var antwort: ((Antwort<String?>) -> Unit)? = null
        val w = ArbeiterWahl(a, "qwen") { auf, fertig ->
            gerufen += auf
            antwort = fertig
        }
        w.dialog.show()
        assertTrue("the current one is marked", w.zeileVon("qwen").isSelected)
        assertFalse(w.zeileVon("claude").isSelected)
        w.zeileVon("claude").performClick()
        assertEquals(listOf("claude"), gerufen)
        assertFalse("no second tap while it runs", w.zeileVon("qwen").isEnabled)
        antwort!!(Antwort.Nein(422, "Claude ist heute nicht erreichbar."))
        assertEquals("failed: said in the sheet", "Claude ist heute nicht erreichbar.", w.status.text.toString())
        assertTrue("still Qwen", w.zeileVon("qwen").isSelected)
        assertTrue(w.zeileVon("claude").isEnabled)
        w.zeileVon("claude").performClick()
        antwort!!(Antwort.Ok("Ab der nächsten Nachricht arbeitet Claude Code daran."))
        assertTrue("the mark moved", w.zeileVon("claude").isSelected)
        assertFalse(w.zeileVon("qwen").isSelected)
        assertEquals("Ab der nächsten Nachricht arbeitet Claude Code daran.", w.status.text.toString())
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assertFalse("then the sheet goes", w.dialog.isShowing)
        assertEquals(listOf("claude", "claude"), gerufen)
    }

    @Test
    fun einSvgStehtInSeinerForm() {
        assertEquals(220f / 640f, Bild.verhaeltnis("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 220">""")!!, 0.001f)
        assertEquals(0.5f, Bild.verhaeltnis("""<svg width="200" height="100">""")!!, 0.001f)
        assertNull(Bild.verhaeltnis("<svg>"))
    }

    /** Owner 2026-12-04: with the keyboard open the live line stays whole — the thread fades at its top only. */
    @Test
    fun derVerlaufBlendetNurObenAus() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        val s = a.findViewById<ObenBlende>(R.id.auftraege_scroll)
        assertEquals(0f, s.bottomFadingEdgeStrength, 0f)
        assertTrue(s.isVerticalFadingEdgeEnabled)
        assertTrue("at its end", Ansicht.amEnde(hoehe = 2000, y = 1000, fenster = 1000, schwelle = 48))
        assertTrue("within the threshold", Ansicht.amEnde(2000, 960, 1000, 48))
        assertFalse("reading further up", Ansicht.amEnde(2000, 500, 1000, 48))
        assertFalse("the keyboard shrank the window: no longer at the end until scrolled", Ansicht.amEnde(2000, 1000, 600, 48))
    }

    /** Unfolded with a card open there is one field, the card's; the list's comes back with no card open. */
    @Test
    @Config(qualifiers = "w700dp-h900dp")
    fun aufgeklapptNurEinFeld() {
        assertTrue(Ansicht.neuesFeld(zweiSpalten = false, karteOffen = true))
        assertFalse(Ansicht.neuesFeld(zweiSpalten = true, karteOffen = true))
        val i = android.content.Intent(ctx, AuftraegeActivity::class.java).setData(android.net.Uri.parse("cloud.dopp.homes://auftrag/a-17"))
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup().get()
        assertEquals("both panes", View.VISIBLE, a.findViewById<View>(R.id.auftraege_liste_pane).visibility)
        assertEquals(View.GONE, a.findViewById<View>(R.id.auftraege_neu).visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.auftraege_antwort).visibility)
        a.oeffne(null)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.auftraege_neu).visibility)
    }

    /** The worker chip: neutral, no second dot after it, and a 48 dp target though it looks small. */
    @Test
    fun derArbeiterIstNeutralUndGutZuTreffen() {
        val g = Ansicht.mindestens(android.graphics.Rect(100, 200, 160, 225), 126)
        assertEquals(126, g.height())
        assertEquals(126, g.width())
        assertEquals(213, g.centerY())
        assertEquals(android.graphics.Rect(0, 0, 300, 200), Ansicht.mindestens(android.graphics.Rect(0, 0, 300, 200), 126))
        val i = android.content.Intent(ctx, AuftraegeActivity::class.java).setData(android.net.Uri.parse("cloud.dopp.homes://auftrag/a-17"))
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup().get()
        val karte = Karte("a-17", "Spiel", "laeuft", "auftrag", "qwen", "2026-12-04T10:00:00Z", Kontext(48_000, 131_000, null), null)
        a.karte.zeigen(Antwort.Ok(Verlauf(karte, emptyList())))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        val meta = a.findViewById<android.view.ViewGroup>(R.id.auftraege_meta)
        val texte = (0 until meta.childCount).map { (meta.getChildAt(it) as android.widget.TextView) }
        assertEquals(listOf("● Läuft · ", "Qwen 4 ▾", "48k/131k"), texte.map { it.text.toString() })
        val chip = texte[1]
        assertEquals("neutral, not the accent", ctx.getColor(R.color.homes_text), chip.currentTextColor)
        val pane = a.findViewById<android.view.ViewGroup>(R.id.auftraege_karte_pane)
        val r = android.graphics.Rect()
        chip.getDrawingRect(r)
        pane.offsetDescendantRectToMyCoords(chip, r)
        val d = ctx.resources.displayMetrics.density
        // a thumb 23 dp below its middle is inside a 48 dp target, whatever the word's own height
        val nah = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, r.centerX().toFloat(), r.centerY() + 23 * d, 0)
        assertTrue("the chip takes the touch", pane.touchDelegate!!.onTouchEvent(nah))
        val weit = maxOf(r.height() / 2f, 24 * d) + 10 * d
        val fern = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, r.centerX().toFloat(), r.centerY() + weit, 0)
        assertFalse("but not one beyond it", pane.touchDelegate!!.onTouchEvent(fern))
    }
}
