package cloud.dopp.homes

import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Anleitungen
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Bild
import cloud.dopp.homes.auftraege.Brief
import cloud.dopp.homes.auftraege.Eingabe
import cloud.dopp.homes.auftraege.Eintrag
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.ObenBlende
import cloud.dopp.homes.auftraege.Kontext
import cloud.dopp.homes.auftraege.ModellAuswahl
import cloud.dopp.homes.auftraege.ModellChip
import cloud.dopp.homes.auftraege.ModellWahl
import cloud.dopp.homes.auftraege.Modelle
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
 * means something, the head that shrinks for the keyboard, the mic that becomes the send arrow, the model chip that
 * stays, and the model sheet that actually switches (laib ADR 0038, amendment 2026-12-05).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuftraegeAnsichtTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun k(id: String, stand: String, art: String = "auftrag", zeit: String = "2026-12-04T10:00:00Z", kontext: Kontext? = null) =
        Karte(id, id, stand, art, "qwen", zeit, kontext)

    @Test
    fun wasAufDichWartetZuerstDannWasLaeuftDannDerRestErledigtApart() {
        val o = Ansicht.ordnen(
            listOf(
                k("fertig", "fertig"),
                k("blockiert", "blockiert"),
                k("laeuft-alt", "laeuft", zeit = "2026-12-04T08:00:00Z"),
                k("laeuft-neu", "laeuft", zeit = "2026-12-04T11:00:00Z"),
                k("frage", "rueckfrage"),
                k("pruefung", "pruefung", zeit = "2026-12-04T10:30:00Z"),
                k("archiv", "archiviert", zeit = "2026-12-04T12:00:00Z"),
                k("bereit", "bereit", zeit = "2026-12-04T09:00:00Z"),
            ),
        )
        assertEquals(listOf("blockiert", "frage", "laeuft-neu", "pruefung", "bereit", "laeuft-alt"), o.offen.map { it.id })
        assertEquals("done ones newest first, apart", listOf("archiv", "fertig"), o.erledigt.map { it.id })
    }

    /** The Besprechung (owner 2026-12-05): quiet, after what waits for him, „Los“ only there, „Anhalten“ where a worker has it. */
    @Test
    fun dieBesprechungIstLeiseUndHatIhreKnoepfe() {
        val o = Ansicht.ordnen(listOf(k("rest", "blockiert").copy(ruht = true), k("bespr", "besprechung"), k("frage", "rueckfrage")))
        assertEquals(listOf("frage", "bespr", "rest"), o.offen.map { it.id })
        val b = k("b", "besprechung")
        val farbe = (Ansicht.standZeile(ctx, b, mitZeit = false) as android.text.Spanned).let { s ->
            s.getSpans(0, s.length, android.text.style.ForegroundColorSpan::class.java).single().foregroundColor
        }
        assertEquals("neutral, not the accent nor green", ctx.getColor(R.color.gestaltung_muted), farbe)
        assertEquals("● Besprechung", Ansicht.standZeile(ctx, b, mitZeit = false).toString())
        assertTrue(Ansicht.losZeigen(b))
        assertFalse("not on a running card", Ansicht.losZeigen(k("l", "laeuft")))
        assertFalse("not on a card of another kind", Ansicht.losZeigen(k("f", "besprechung", "andere")))
        assertFalse(Ansicht.losZeigen(null))
        assertFalse("his words typed: the send arrow is the one action (field report 2026-12-07)", Ansicht.losZeigen(b, feldLeer = false))
        listOf("laeuft", "bereit").forEach { assertTrue(it, Ansicht.anhaltenZeigen(k("x", it))) }
        listOf("besprechung", "rueckfrage", "fertig", "blockiert", "archiviert", "pruefung").forEach { assertFalse(it, Ansicht.anhaltenZeigen(k("x", it))) }
        assertFalse("no card", Ansicht.anhaltenZeigen(null))
        assertFalse("not on a card of another kind", Ansicht.anhaltenZeigen(k("x", "laeuft", "andere")))
        assertFalse("not polled fast while it rests", Ansicht.schnell(b))
        assertTrue("fast while the household model writes", Ansicht.schnell(b.copy(antwortet = true)))
        val mitBrief = b.copy(brief = Brief("Seite", "", ""))
        assertTrue(Ansicht.briefZeigen(mitBrief, kopfKlein = false))
        assertFalse("the keyboard open: gone with the head's second line", Ansicht.briefZeigen(mitBrief, kopfKlein = true))
        assertFalse("no brief, no block", Ansicht.briefZeigen(b, kopfKlein = false))
        assertTrue(Ansicht.briefAenderbar(b))
        assertFalse("after „Los“ it is the worker's order", Ansicht.briefAenderbar(k("x", "laeuft")))
    }

    /** On the screen: a card in the Besprechung shows its brief folded, unfolds it, and has „Los“ beside the field. */
    @Test
    fun eineBesprechungAufDemSchirm() {
        val i = android.content.Intent(ctx, AuftraegeActivity::class.java).setData(android.net.Uri.parse("cloud.dopp.homes://auftrag/t_5"))
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup().get()
        val karte = Karte("t_5", "Urlaubsfotos", "besprechung", "auftrag", "qwen", "2026-12-05T10:00:00Z", null, brief = Brief("Eine Seite mit den Urlaubsfotos", "", "Nur das Album Urlaub"), antwortet = true)
        val v = Verlauf(karte, listOf(Eintrag("du", "Du", "", "Bau eine Seite", emptyList(), null), Eintrag("hausmodell", "Homes", "", "Welches Album?", emptyList(), null)))
        a.karte.zeigen(Antwort.Ok(v))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        val los = a.findViewById<View>(R.id.auftraege_antwort).findViewById<android.widget.TextView>(R.id.eingabe_los)
        assertEquals("„Los“ beside the field", View.VISIBLE, los.visibility)
        assertEquals("Los", los.text.toString())
        assertEquals(View.GONE, a.findViewById<View>(R.id.auftraege_neu).findViewById<View>(R.id.eingabe_los).visibility)
        // field report 2026-12-07: with his words typed „Los“ goes, so they cannot be left behind; cleared, it is back
        val feld = a.findViewById<View>(R.id.auftraege_antwort).findViewById<android.widget.EditText>(R.id.eingabe_feld)
        feld.setText("Schau nach, welche Lampen es gibt")
        assertEquals("typed: no „Los“", View.GONE, los.visibility)
        feld.text.clear()
        assertEquals("empty again: „Los“ back", View.VISIBLE, los.visibility)
        val box = a.findViewById<View>(R.id.auftraege_brief)
        assertEquals(View.VISIBLE, box.visibility)
        val zeile = a.findViewById<android.widget.TextView>(R.id.brief_zeile)
        assertEquals("Brief ▸ Eine Seite mit den Urlaubsfotos", zeile.text.toString())
        assertEquals(View.GONE, a.findViewById<View>(R.id.brief_ganz).visibility)
        box.performClick()
        assertEquals("Brief ▾", zeile.text.toString())
        val ganz = a.findViewById<android.widget.TextView>(R.id.brief_ganz).text.toString()
        assertTrue(ganz, ganz.contains("Fertig, wenn …\nnoch offen") && ganz.contains("Grenzen\nNur das Album Urlaub"))
        assertEquals("„Ändern“ in the Besprechung", View.VISIBLE, a.findViewById<View>(R.id.brief_aendern).visibility)
        val texte = a.findViewById<android.view.ViewGroup>(R.id.auftraege_verlauf).let { l -> (0 until l.childCount).map { l.getChildAt(it) } }
        assertTrue("the household model's live line", texte.any { (it as? android.widget.TextView)?.text.toString() == "Homes antwortet …" })
        // after „Los“ the card runs: no „Los“, the round button is the stop square, the brief can no longer be changed
        a.karte.zeigen(Antwort.Ok(v.copy(karte = karte.copy(stand = "laeuft", antwortet = false))))
        assertEquals(View.GONE, los.visibility)
        assertEquals("Anhalten", a.findViewById<View>(R.id.auftraege_antwort).findViewById<ImageButton>(R.id.eingabe_knopf).contentDescription)
        assertEquals(View.GONE, a.findViewById<View>(R.id.brief_aendern).visibility)
    }

    @Test
    fun derGaugeNurWoErEtwasSagt() {
        val kx = Kontext(48_000, 131_000, null)
        assertTrue(Ansicht.gaugeInListe(k("a", "laeuft", kontext = kx)))
        assertFalse("asking: no line in the list", Ansicht.gaugeInListe(k("a", "rueckfrage", kontext = kx)))
        assertEquals("48k", Ansicht.tausend(kx.benutzt))
    }

    /** laib Ablauf L-111: the working line says the worker's step and the run's minutes, one line, no bar. */
    @Test
    fun dieArbeitszeileSagtDenSchrittUndDieMinuten() {
        val lauf = "2026-12-06T21:00:00Z"
        val start = Ansicht.ms(lauf)!!
        fun j(text: String = "liest die Logs", seit: String? = lauf) = cloud.dopp.homes.auftraege.Jetzt(text, seit, 6, seit)
        val laeuft = k("a", "laeuft")
        assertEquals("before the first step", "Qwen 4 arbeitet …", Ansicht.arbeitet(ctx, "Qwen 4", laeuft, start + 600_000))
        assertEquals("a step, under a minute", "Qwen 4 arbeitet · liest die Logs", Ansicht.arbeitet(ctx, "Qwen 4", laeuft.copy(jetzt = j()), start + 59_000))
        assertEquals("Qwen 4 arbeitet · liest die Logs · 6 min", Ansicht.arbeitet(ctx, "Qwen 4", laeuft.copy(jetzt = j()), start + 6 * 60_000 + 30_000))
        val frisch = cloud.dopp.homes.auftraege.Jetzt("lässt die Tests laufen", "2026-12-06T22:10:00Z", 40, lauf)
        assertEquals("running long, its step fresh", "Qwen 4 arbeitet · lässt die Tests laufen · 75 min", Ansicht.arbeitet(ctx, "Qwen 4", laeuft.copy(jetzt = frisch), start + 75 * 60_000))
        assertEquals("no run start: no minutes", "Qwen 4 arbeitet · liest die Logs", Ansicht.arbeitet(ctx, "Qwen 4", laeuft.copy(jetzt = j(seit = null)), start + 600_000))
        for (st in listOf("fertig", "blockiert", "rueckfrage")) {
            assertEquals("$st: no step", "Qwen 4 arbeitet …", Ansicht.arbeitet(ctx, "Qwen 4", k("a", st).copy(jetzt = j()), start + 600_000))
        }
    }

    /** Field report 2026-12-07: a card in its lane's queue said „Qwen 4 arbeitet …“ while a model test held the lane. */
    @Test
    fun dieLiveZeileSagtWartenUndSchweigenEhrlich() {
        val lauf = "2026-12-07T18:00:00Z"
        val start = Ansicht.ms(lauf)!!
        val bereit = k("a", "bereit")
        assertEquals("waiting, Homes says nothing ahead", "Wartet auf Qwen 4 …", Ansicht.arbeitet(ctx, "Qwen 4", bereit, start))
        assertEquals("Wartet auf Qwen 4 · 1 Auftrag davor", Ansicht.arbeitet(ctx, "Qwen 4", bereit.copy(vor = 1), start))
        assertEquals("Wartet auf Qwen 4 · 2 Aufträge davor", Ansicht.arbeitet(ctx, "Qwen 4", bereit.copy(vor = 2), start))
        assertEquals("in review nobody works", "Wird geprüft …", Ansicht.arbeitet(ctx, "Qwen 4", k("a", "pruefung"), start))
        val laeuft = k("a", "laeuft").copy(jetzt = cloud.dopp.homes.auftraege.Jetzt("liest die Logs", lauf, 3, lauf))
        val knapp = start + (Ansicht.STILL_MIN - 1) * 60_000
        assertEquals("a step 14 min old still works", "Qwen 4 arbeitet · liest die Logs · 14 min", Ansicht.arbeitet(ctx, "Qwen 4", laeuft, knapp))
        assertNull(Ansicht.still(laeuft, knapp))
        assertEquals(20L, Ansicht.still(laeuft, start + 20 * 60_000))
        assertEquals(
            "silent 20 min: said, with what he can do",
            "Qwen 4 meldet sich seit 20 min nicht – du kannst ihn anhalten.",
            Ansicht.arbeitet(ctx, "Qwen 4", laeuft, start + 20 * 60_000),
        )
        assertNull("done: never silent", Ansicht.still(laeuft.copy(stand = "fertig"), start + 60 * 60_000))
    }

    @Test
    fun eineZeileSagtIhrenStandUndIhreZeit() {
        assertTrue(Ansicht.standZeile(ctx, k("a", "laeuft")).toString().startsWith("● Läuft · "))
    }

    /** The standing card „Wissen“ while it asks nothing (owner 2026-12-22): no question, not among what waits, quiet. */
    @Test
    fun wasNurSteht_fragtNicht() {
        val steht = AuftraegeClient.karteAus(org.json.JSONObject("""{"id":"w","titel":"Wissen","stand":"rueckfrage","ruht":true}"""))!!
        val zeile = Ansicht.standZeile(ctx, steht, mitZeit = false) as android.text.Spanned
        assertEquals("● Zum Nachlesen", zeile.toString())
        assertEquals(
            ctx.getColor(R.color.gestaltung_muted),
            zeile.getSpans(0, zeile.length, android.text.style.ForegroundColorSpan::class.java).single().foregroundColor,
        )
        assertEquals(listOf("l", "w"), Ansicht.ordnen(listOf(steht, k("l", "laeuft"))).offen.map { it.id })
        assertFalse(AuftraegeClient.karteAus(org.json.JSONObject("""{"id":"w","titel":"Wissen","stand":"rueckfrage"}"""))!!.ruht)
    }

    /**
     * Field bug 2026-12-08 (laib Ablauf L-158): a card that is stuck says so with its sentence as Homes sent it, never
     * a code of its own; a card that only asks has no sentence there, and a sentence on another state is not shown.
     */
    @Test
    fun einFehlerSagtSeinenSatz() {
        val satz = "Gemma 4 E4B kann keine Aufträge bearbeiten – sein Gedächtnis ist zu klein (33k, ein Auftrag braucht 64k)."
        val f = k("f", "blockiert").copy(grund = satz)
        assertEquals("● Kommt nicht weiter · $satz", Ansicht.standZeile(ctx, f, mitZeit = false).toString())
        assertTrue(Ansicht.standZeile(ctx, f).toString().endsWith(" · $satz"))
        assertEquals("● Kommt nicht weiter", Ansicht.standZeile(ctx, k("f", "blockiert"), mitZeit = false).toString())
        assertEquals("● Fragt dich", Ansicht.standZeile(ctx, k("q", "rueckfrage").copy(grund = satz), mitZeit = false).toString())
        val parsed = cloud.dopp.homes.auftraege.AuftraegeClient.karteAus(
            org.json.JSONObject("""{"id":"t_1","titel":"x","stand":"blockiert","grund":"$satz"}"""),
        )
        assertEquals(satz, parsed?.grund)
        assertNull(cloud.dopp.homes.auftraege.AuftraegeClient.karteAus(org.json.JSONObject("""{"id":"t_2","stand":"blockiert"}"""))?.grund)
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
        assertEquals("a running card, nothing typed: the stop square halts it", Eingabe.Knopf.ANHALTEN, Eingabe.knopf("", false, anhaltbar = true))
        assertEquals("typed under a running card: the arrow", Eingabe.Knopf.SENDEN, Eingabe.knopf("Und?", false, anhaltbar = true))
        assertEquals("recording wins", Eingabe.Knopf.STOPP, Eingabe.knopf("", true, anhaltbar = true))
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

    private val boxModelle = Modelle(
        listOf(
            ModellWahl("qwen3.6-35b-a3b", "Qwen 3.6", "Qwen 3.6 35B-A3B", "131k Kontext · das Hausmodell, teilt die Grafikkarte mit der Sprache", 131_072, true),
            ModellWahl("qwen3.8-27b", "Qwen 3.8 27B", "Qwen 3.8 27B", "82k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer", 81_920, true),
            ModellWahl("qwen4-35b-a3b", "Qwen 4", "Qwen 4 35B-A3B (Test)", "33k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer", 32_768, true),
            ModellWahl("claude", "Claude", "Claude Code", "Claude Code — die Aufgabe verlässt das Haus", null, false),
        ),
        null,
    )

    @Test
    fun dieModellWahlZeigtDieModelleDerBoxUndWechseltWirklich() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        val gerufen = mutableListOf<String>()
        var liste: ((Antwort<Modelle>) -> Unit)? = null
        var antwort: ((Antwort<String?>) -> Unit)? = null
        val w = ModellAuswahl(a, "qwen4-35b-a3b", Kontext(48_000, 131_000, null), laden = { liste = it }) { m, fertig ->
            gerufen += m
            antwort = fertig
        }
        w.dialog.show()
        assertEquals("loading said while Homes answers", "Lädt die Modelle der Box …", w.status.text.toString())
        assertNull(w.zeileVon("qwen4-35b-a3b"))
        val kontext = w.dialog.findViewById<android.widget.TextView>(R.id.modell_kontext)!!
        assertEquals("the exact fill", "Kontext: 48k von 131k", kontext.text.toString())
        liste!!(Antwort.Ok(boxModelle))
        assertEquals("every model Homes lists, no list of the app's own", 4, w.dialog.findViewById<android.view.ViewGroup>(R.id.modell_zeilen)!!.childCount)
        assertTrue("the current one is ticked", w.zeileVon("qwen4-35b-a3b")!!.isSelected)
        assertFalse(w.zeileVon("claude")!!.isSelected)
        val zeile = w.zeileVon("qwen3.8-27b")!!.findViewById<android.widget.TextView>(R.id.modell_zeile)
        assertEquals("82k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer", zeile.text.toString())
        w.zeileVon("qwen3.8-27b")!!.performClick()
        assertEquals(listOf("qwen3.8-27b"), gerufen)
        assertEquals("„Wechselt …“ on the tapped row", "Wechselt …", zeile.text.toString())
        assertFalse("no second tap while it runs", w.zeileVon("claude")!!.isEnabled)
        antwort!!(Antwort.Nein(400, "Dieses Modell hat die Box nicht (mehr)."))
        assertEquals("failed: said in the sheet", "Dieses Modell hat die Box nicht (mehr).", w.status.text.toString())
        assertTrue("still Qwen 4", w.zeileVon("qwen4-35b-a3b")!!.isSelected)
        assertEquals("its line back", "82k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer", zeile.text.toString())
        w.zeileVon("claude")!!.performClick()
        antwort!!(Antwort.Ok("Claude arbeitet jetzt daran: die Aufgabe verlässt das Haus und geht über das Abo an Anthropic."))
        assertTrue("the tick moved", w.zeileVon("claude")!!.isSelected)
        assertFalse(w.zeileVon("qwen4-35b-a3b")!!.isSelected)
        assertTrue(w.status.text.startsWith("Claude arbeitet jetzt daran"))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assertFalse("then the sheet goes", w.dialog.isShowing)
    }

    @Test
    fun dieAnleitungenStehenInEinerRuhigenZeile() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        fun zeile(an: Anleitungen) = ModellAuswahl(a, null, null, laden = {}, anleitungen = an) { _, _ -> }
            .also { it.dialog.show() }.dialog.findViewById<android.widget.TextView>(R.id.modell_anleitungen)!!
        val beide = zeile(Anleitungen(listOf("Schreiben für Menschen", "Geräte im Haus finden"), listOf("Fertig heißt geprüft")))
        assertEquals(View.VISIBLE, beide.visibility)
        assertEquals("Anleitungen: Schreiben für Menschen, Geräte im Haus finden · selbst geöffnet: Fertig heißt geprüft", beide.text.toString())
        assertEquals("Anleitungen: Schreiben für Menschen", zeile(Anleitungen(listOf("Schreiben für Menschen"), emptyList())).text.toString())
    }

    @Test
    fun ohneDieListeSagtDieWahlWarum() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        val w = ModellAuswahl(a, null, null, laden = { it(Antwort.Offline) }) { _, _ -> }
        w.dialog.show()
        assertEquals(View.GONE, w.dialog.findViewById<View>(R.id.modell_kontext)!!.visibility)
        assertEquals("nothing recorded, no line", View.GONE, w.dialog.findViewById<View>(R.id.modell_anleitungen)!!.visibility)
        assertFalse("not the loading line any more", w.status.text.toString().startsWith("Lädt"))
        val nurClaude = ModellAuswahl(a, null, null, laden = { it(Antwort.Ok(Modelle(boxModelle.wahl.takeLast(1), "Die Modelle der Box sind gerade nicht zu sehen."))) }) { _, _ -> }
        nurClaude.dialog.show()
        val hinweis = nurClaude.dialog.findViewById<android.widget.TextView>(R.id.modell_hinweis)!!
        assertEquals(View.VISIBLE, hinweis.visibility)
        assertEquals("Die Modelle der Box sind gerade nicht zu sehen.", hinweis.text.toString())
    }

    @Test
    fun derChipFaerbtSichMitDemKontext() {
        assertEquals(R.color.gestaltung_ok, ModellChip.farbe(0.37f))
        assertEquals(R.color.gestaltung_warn, ModellChip.farbe(0.5f))
        assertEquals(R.color.gestaltung_accent, ModellChip.farbe(0.7f))
        assertEquals(R.color.gestaltung_bad, ModellChip.farbe(0.85f))
        assertEquals(R.color.gestaltung_bad, ModellChip.farbe(1f))
        assertEquals(0.5f, ModellChip.anteil(Kontext(70_000, 140_000, null))!!, 0.0001f)
        assertEquals("over the window is full, not more", 1f, ModellChip.anteil(Kontext(200, 100, null))!!, 0.0001f)
        assertNull(ModellChip.anteil(null))
        assertEquals("Qwen 4, Kontext 37 Prozent voll", ModellChip.beschreibung(ctx, "Qwen 4", ModellChip.anteil(Kontext(48_000, 131_000, null))))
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

    /** The model chip in the title row (owner 2026-12-05): the name its only text, filled to the context, 48 dp to hit, also with the keyboard open (e2e: auftraege-tippen). */
    @Test
    fun derModellChipStehtInDerTitelzeile() {
        val i = android.content.Intent(ctx, AuftraegeActivity::class.java).setData(android.net.Uri.parse("cloud.dopp.homes://auftrag/a-17"))
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup().get()
        val karte = Karte("a-17", "Spiel", "laeuft", "auftrag", "qwen", "2026-12-04T10:00:00Z", Kontext(48_000, 131_000, null), "qwen4-35b-a3b", "Qwen 4")
        a.karte.zeigen(Antwort.Ok(Verlauf(karte, emptyList())))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        val chip = a.findViewById<android.widget.TextView>(R.id.auftraege_modell)
        assertEquals(View.VISIBLE, chip.visibility)
        assertEquals("the name is its only text", "Qwen 4", chip.text.toString())
        assertEquals("Qwen 4, Kontext 37 Prozent voll", chip.contentDescription)
        val fill = ((chip.background as android.graphics.drawable.InsetDrawable).drawable as android.graphics.drawable.LayerDrawable).getDrawable(1)
        assertEquals("filled to 48k of 131k", 3664, fill.level)
        assertTrue("a thumb's target", chip.minHeight >= (48 * ctx.resources.displayMetrics.density).toInt())
        val kopf = a.findViewById<android.view.ViewGroup>(R.id.auftraege_kopf)
        val zu = (0 until kopf.childCount).map { kopf.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
        assertEquals("one head line: back, title, chip, Wegräumen (2026-12-07) — no state line, no second gauge (field test 2026-12-06)", 4, zu.size)
        assertEquals("beside them only a trial's „Probe“ (laib ADR 0039 §6), gone here", 5, kopf.childCount)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.auftraege_wegraeumen).visibility)
        assertEquals(View.GONE, a.findViewById<View>(R.id.auftraege_probe).visibility)
        val knopf = a.findViewById<View>(R.id.auftraege_antwort).findViewById<ImageButton>(R.id.eingabe_knopf)
        assertEquals("stopping is the field's round button", "Anhalten", knopf.contentDescription)
        a.karte.kopf() // the head redrawn (as for the keyboard: e2e auftraege-tippen) leaves the chip where it is
        assertEquals("the chip stays", View.VISIBLE, chip.visibility)
        // a card before its first run has no model yet: its lane's name
        a.karte.zeigen(Antwort.Ok(Verlauf(karte.copy(modell = null, modellName = null, kontext = null, titel = "Neu"), emptyList())))
        assertEquals("Qwen 4", chip.text.toString())
        assertEquals("Qwen 4, Modell wählen", chip.contentDescription)
    }
}
