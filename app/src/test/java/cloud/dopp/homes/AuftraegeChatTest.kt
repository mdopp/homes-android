package cloud.dopp.homes

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.net.Uri
import android.os.Looper
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Eintrag
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.Markdown
import cloud.dopp.homes.auftraege.Verlauf
import cloud.dopp.homes.ui.HomeActivity
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * The owner's field test of the Aufträge on the foldable (2026-12-06): the chat does not jump while a card runs, a
 * line is drawn once (by its stable id), the answers' Markdown is drawn, his line shows at once and stays (sending →
 * sent, or failed / timed out with „Nochmal senden“), a choice is a chip that sends, one send/stop button halts a
 * running card, and the app comes back where it was (HomeActivity no singleTask).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuftraegeChatTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var server: MockWebServer

    /** What Homes answers a message, and how late (s); the rest of /napi says 404, so a poll changes nothing. */
    @Volatile private var nachricht: MockResponse = MockResponse().setBody("""{"id":"t_5","geweckt":true}""")

    @Volatile private var anhalten: MockResponse = MockResponse().setBody("""{"id":"t_5","stand":"besprechung"}""")
    private val gesendet = mutableListOf<String>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path.orEmpty().endsWith("/nachricht") -> {
                    synchronized(gesendet) { gesendet += request.body.readUtf8() }
                    nachricht
                }
                request.path.orEmpty().endsWith("/anhalten") -> anhalten
                else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"nicht hier"}""")
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun karte(stand: String = "laeuft") = Karte("t_5", "Werkstatt", stand, "auftrag", "qwen", "2026-12-06T21:48:00Z", null)

    private fun e(id: String, von: String, text: String, wahl: List<String>? = null) =
        Eintrag(von, if (von == "du") "Du" else "Qwen 4", "2026-12-06T21:5${id.last()}:00Z", text, emptyList(), wahl, id)

    private fun offen(): AuftraegeActivity {
        val i = Intent(ctx, AuftraegeActivity::class.java).setData(Uri.parse("cloud.dopp.homes://auftrag/t_5"))
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup().get()
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        a.client = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
        return a
    }

    private fun warte(bis: () -> Boolean) {
        repeat(150) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The words on screen under [v]: visible views only. */
    private fun texte(v: View): List<String> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { texte(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun verlauf(a: AuftraegeActivity) = a.findViewById<ViewGroup>(R.id.auftraege_verlauf)
    private fun brett(a: AuftraegeActivity) = verlauf(a).getChildAt(0) as ViewGroup
    private fun wartend(a: AuftraegeActivity) = verlauf(a).getChildAt(1) as ViewGroup
    private fun feld(a: AuftraegeActivity) = a.findViewById<View>(R.id.auftraege_antwort).findViewById<EditText>(R.id.eingabe_feld)
    private fun knopf(a: AuftraegeActivity) = a.findViewById<View>(R.id.auftraege_antwort).findViewById<ImageButton>(R.id.eingabe_knopf)

    @Test
    fun markdownWirdGezeichnetNichtRoh() {
        val s = Markdown.spans("# Befund\n**Aktueller Zustand:**\n- Alle 3 Dienste laufen\n  - werkstatt\n1. erst `laib status`\n[Homes](https://www.example.org) und javascript:x\n```\nlaib status\n```", 0, 40) as Spanned
        val t = s.toString()
        assertFalse("no raw markup: $t", t.contains("**") || t.contains("# ") || t.contains("```") || t.contains("`"))
        assertTrue(t, t.contains("Aktueller Zustand:") && t.contains("• Alle 3 Dienste laufen") && t.contains("1. erst laib status"))
        val fett = s.getSpans(0, s.length, StyleSpan::class.java).filter { it.style == Typeface.BOLD }.map { t.substring(s.getSpanStart(it), s.getSpanEnd(it)) }
        assertTrue(fett.toString(), "Aktueller Zustand:" in fett && "Befund" in fett)
        assertTrue("a list item hangs under its mark", s.getSpans(0, s.length, LeadingMarginSpan::class.java).size >= 3)
        val links = s.getSpans(0, s.length, URLSpan::class.java).map { it.url }
        assertEquals("only http(s) is a link", listOf("https://www.example.org"), links)
        assertTrue("the code block's line is there", t.contains("laib status\n") || t.endsWith("laib status"))
        assertEquals("plain text stays plain", "Hallo, wie geht's?", Markdown.spans("Hallo, wie geht's?", 0, 40).toString())
        assertEquals("a lone star is text", "3 * 4 = 12", Markdown.spans("3 * 4 = 12", 0, 40).toString())
    }

    @Test
    fun eineZeileEinmalUndNurAngehaengt() {
        val a = listOf(e("k1", "du", "Hallo"), e("k2", "arbeiter", "Status"), e("k2", "arbeiter", "Status"))
        assertEquals("the same id twice: once", listOf("k1", "k2"), Ansicht.eindeutig(a).map(Ansicht::schluessel))
        val ohneId = Eintrag("arbeiter", "Qwen 4", "2026-12-06T21:51:00Z", "Status", emptyList(), null)
        assertEquals("an older Homes: who, when, what", 1, Ansicht.eindeutig(listOf(ohneId, ohneId)).size)
        val k = listOf(e("k1", "du", "Hallo"), e("k2", "arbeiter", "Status"))
        assertEquals("appended: the drawn ones stay", listOf(0, 1, null), Ansicht.behalten(k, k + e("k3", "arbeiter", "Neu")))
        assertEquals("nothing changed: all stay", listOf(0, 1), Ansicht.behalten(k, k))
        assertEquals("a changed line alone is drawn anew", listOf(0, null), Ansicht.behalten(k, listOf(k[0], k[1].copy(text = "Status: grün"))))
        assertEquals("one gone: the rest stays", listOf(1), Ansicht.behalten(k, listOf(k[1])))
        assertEquals("the speaker before changed: drawn anew (who and when)", listOf(null), Ansicht.behalten(listOf(k[1], e("k3", "arbeiter", "Mehr")), listOf(e("k3", "arbeiter", "Mehr"))))
        val p = Ansicht.Ausstehend("Ja", wahl = true, schonDa = 1)
        assertFalse("his earlier „Ja“ is not this one", Ansicht.angekommen(p, listOf(e("k1", "du", "Ja"))))
        assertTrue(Ansicht.angekommen(p, listOf(e("k1", "du", "Ja"), e("k3", "du", " Ja "))))
    }

    /** Field test 2026-12-06, point 1: a poll appends, the first bubble is the same view, a reader further up stays. */
    @Test
    fun einPollSpringtNicht() {
        val a = offen()
        val v1 = Verlauf(karte(), listOf(e("k1", "du", "Die Werkstatt läuft nicht"), e("k2", "arbeiter", "**Status:** grün")))
        a.karte.zeigen(Antwort.Ok(v1))
        val erste = brett(a).getChildAt(0)
        assertEquals(2, brett(a).childCount)
        assertTrue("Markdown drawn in the bubble", texte(brett(a)).contains("Status: grün"))
        // the gauge moved and the same line came twice: nothing is drawn again
        a.karte.zeigen(Antwort.Ok(Verlauf(karte().copy(kontext = cloud.dopp.homes.auftraege.Kontext(9, 10, null)), v1.eintraege + v1.eintraege.last())))
        assertEquals("no line twice", 2, brett(a).childCount)
        assertSame("the first bubble is the same view: no redraw, no jump", erste, brett(a).getChildAt(0))
        // he reads further up: a new line is appended and offered, not scrolled to
        a.karte.wieder(120)
        a.karte.zeigen(Antwort.Ok(Verlauf(karte(), v1.eintraege + e("k3", "arbeiter", "Noch eins"))))
        a.karte.zeigen(Antwort.Ok(Verlauf(karte(), v1.eintraege + e("k3", "arbeiter", "Noch eins") + e("k4", "arbeiter", "Und noch eins"))))
        assertEquals(4, brett(a).childCount)
        assertSame(erste, brett(a).getChildAt(0))
        assertFalse(a.karte.amEnde)
        val neue = a.findViewById<TextView>(R.id.auftraege_neue)
        assertEquals("„↓ Neu“", View.VISIBLE, neue.visibility)
        neue.performClick()
        assertEquals(View.GONE, neue.visibility)
    }

    /**
     * The owner 2026-12-06 („nicht 20 Minuten auf einen Zwischenstand warten“, laib Ablauf L-111): the working line at
     * the thread's end says the worker's step and minutes, one line, new at each look on the same view; it is gone
     * when the card does not run (idle in the Besprechung, done, failed).
     */
    @Test
    fun dieArbeitszeileZeigtDenSchrittLive() {
        val a = offen()
        val linie = verlauf(a).getChildAt(2) as TextView
        val zeilen = listOf(e("k1", "du", "Die Werkstatt läuft nicht"))
        fun iso(ms: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))
        val lauf = iso(System.currentTimeMillis() - 6 * 60_000 - 30_000)
        fun zeig(stand: String, jetzt: cloud.dopp.homes.auftraege.Jetzt?) =
            a.karte.zeigen(Antwort.Ok(Verlauf(karte(stand).copy(jetzt = jetzt), zeilen)))

        zeig("besprechung", null)
        assertEquals("idle: no working line", View.GONE, linie.visibility)
        zeig("laeuft", null)
        assertEquals(View.VISIBLE, linie.visibility)
        assertTrue(linie.text.toString(), linie.text.endsWith(" arbeitet …"))
        zeig("laeuft", cloud.dopp.homes.auftraege.Jetzt("liest die Logs von werkstatt", lauf, 6, lauf))
        assertTrue(linie.text.toString(), linie.text.endsWith(" arbeitet · liest die Logs von werkstatt · 6 min"))
        assertEquals("one line, no bar", 1, linie.maxLines)
        zeig("laeuft", cloud.dopp.homes.auftraege.Jetzt("lässt die Tests laufen", lauf, 7, lauf))
        assertSame("the same line, the next step", linie, verlauf(a).getChildAt(2))
        assertTrue(linie.text.toString(), linie.text.endsWith(" arbeitet · lässt die Tests laufen · 6 min"))
        assertEquals("nothing else appeared", 3, verlauf(a).childCount)
        for (st in listOf("fertig", "blockiert")) {
            zeig("laeuft", cloud.dopp.homes.auftraege.Jetzt("schreibt den Vorschlag", lauf, 8, lauf))
            zeig(st, cloud.dopp.homes.auftraege.Jetzt("schreibt den Vorschlag", lauf, 8, lauf))
            assertEquals("$st: the line is gone", View.GONE, linie.visibility)
        }
    }

    /**
     * Field report 2026-12-07: a card waiting in Qwen's queue said „arbeitet“, and the line stayed. Now: waiting says so
     * with the cards ahead, running says the step, a silent worker is said without breathing, and the end clears it.
     */
    @Test
    fun dieLiveZeileWartetArbeitetSchweigtUndEndet() {
        val a = offen()
        val linie = verlauf(a).getChildAt(2) as TextView
        val zeilen = listOf(e("k1", "du", "Bau eine Automation"))
        fun iso(ms: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))
        fun zeig(k: Karte) = a.karte.zeigen(Antwort.Ok(Verlauf(k, zeilen)))

        zeig(karte("bereit").copy(vor = 2))
        assertEquals(View.VISIBLE, linie.visibility)
        assertEquals("Wartet auf Qwen 4 · 2 Aufträge davor", linie.text.toString())
        zeig(karte("fertig"))
        assertEquals("waiting → done: the line is gone", View.GONE, linie.visibility)
        val alt = iso(System.currentTimeMillis() - 20 * 60_000 - 30_000)
        zeig(karte("laeuft").copy(jetzt = cloud.dopp.homes.auftraege.Jetzt("liest die Logs", iso(System.currentTimeMillis()), 8, alt)))
        assertTrue("running: the step", linie.text.endsWith(" arbeitet · liest die Logs · 20 min"))
        zeig(karte("laeuft").copy(jetzt = cloud.dopp.homes.auftraege.Jetzt("lässt die Tests laufen", alt, 9, alt)))
        assertEquals("Qwen 4 meldet sich seit 20 min nicht – du kannst ihn anhalten.", linie.text.toString())
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        assertEquals("said, not breathing", 1f, linie.alpha)
        zeig(karte("blockiert"))
        assertEquals("the run ended: gone", View.GONE, linie.visibility)
    }

    /** Point 7: idle → sending (bubble at once, field empty) → sent → the board has it (the bubble is the board's). */
    @Test
    fun seineZeileStehtSofortDaUndBleibt() {
        val a = offen()
        a.karte.zeigen(Antwort.Ok(Verlauf(karte(), listOf(e("k1", "du", "Hallo")))))
        assertEquals("idle: nothing on its way", 0, wartend(a).childCount)
        feld(a).setText("Die Claude App meldet das sie sich nicht verbinden kann.")
        knopf(a).performClick()
        assertEquals("the field is empty at once", "", feld(a).text.toString())
        assertEquals(1, wartend(a).childCount)
        assertTrue("sending: marked", texte(wartend(a)).containsAll(listOf("Die Claude App meldet das sie sich nicht verbinden kann.", "wird gesendet …")))
        warte { "wird gesendet …" !in texte(wartend(a)) }
        assertEquals("sent: the bubble stays, unmarked", listOf("Die Claude App meldet das sie sich nicht verbinden kann."), texte(wartend(a)))
        assertTrue(gesendet.single().contains("\"text\":\"Die Claude App meldet"))
        a.karte.zeigen(Antwort.Ok(Verlauf(karte(), listOf(e("k1", "du", "Hallo"), e("k2", "du", "Die Claude App meldet das sie sich nicht verbinden kann.")))))
        assertEquals("on the board now: the board's bubble, not two", 0, wartend(a).childCount)
        assertEquals(2, brett(a).childCount)
    }

    /** Point 7: failed and timed out — the bubble stays with the reason, the words back in the field, „Nochmal senden“ works. */
    @Test
    fun abgelehntOderZuLangsamSagtWarumUndBietetNochmal() {
        val a = offen()
        a.karte.zeigen(Antwort.Ok(Verlauf(karte(), emptyList())))
        nachricht = MockResponse().setResponseCode(503).setBody("""{"fehler":"Das Auftragsbrett antwortet gerade nicht."}""")
        feld(a).setText("Starte die Session")
        knopf(a).performClick()
        warte { texte(wartend(a)).any { it.startsWith("Nicht gesendet") } }
        assertTrue(texte(wartend(a)).toString(), texte(wartend(a)).containsAll(listOf("Starte die Session", "Nicht gesendet: Das Auftragsbrett antwortet gerade nicht.", "Nochmal senden")))
        assertEquals("only now his words are back in the field", "Starte die Session", feld(a).text.toString())
        // „Nochmal senden“, and this time Homes is too slow
        nachricht = MockResponse().setBody("{}").setBodyDelay(3, TimeUnit.SECONDS)
        val nochmal = (0 until wartend(a).getChildAt(0).let { it as ViewGroup }.childCount).map { (wartend(a).getChildAt(0) as ViewGroup).getChildAt(it) }
            .first { (it as? TextView)?.text.toString() == "Nochmal senden" }
        nochmal.performClick()
        assertEquals("the field lets go of it", "", feld(a).text.toString())
        assertEquals("one bubble, sending again", listOf("Starte die Session", "wird gesendet …"), texte(wartend(a)))
        warte { texte(wartend(a)).any { it.startsWith("Nicht gesendet") } }
        assertTrue(texte(wartend(a)).toString(), texte(wartend(a)).contains("Nicht gesendet: Homes hat nicht rechtzeitig geantwortet. Versuch es gleich noch einmal."))
    }

    /** Point 8: the question's choices are chips; a tap sends that choice like his words, and the chips go. */
    @Test
    fun eineWahlIstEinChipDerSendet() {
        val a = offen()
        a.karte.zeigen(Antwort.Ok(Verlauf(karte("rueckfrage"), listOf(e("k1", "arbeiter", "Speicher untersuchen?", listOf("Ja, untersuchen", "Nur den Zustand"))))))
        val chips = a.findViewById<View>(R.id.auftraege_antwort).findViewById<ViewGroup>(R.id.eingabe_wahl)
        assertEquals(View.VISIBLE, chips.visibility)
        assertEquals(listOf("Ja, untersuchen", "Nur den Zustand"), texte(chips))
        chips.getChildAt(1).performClick()
        assertEquals("the chips go at the tap", View.GONE, chips.visibility)
        assertEquals(listOf("Nur den Zustand", "wird gesendet …"), texte(wartend(a)))
        warte { "wird gesendet …" !in texte(wartend(a)) }
        assertTrue(gesendet.single().contains("\"wahl\":\"Nur den Zustand\""))
        assertEquals("a question asks: the round button is the mic, not the stop", "Diktieren", knopf(a).contentDescription)
    }

    /** Point 5: one send/stop button — under a running card the stop square halts it: „Hält an …“, then what came of it. */
    @Test
    fun derStoppKnopfHaeltAn() {
        val a = offen()
        a.karte.zeigen(Antwort.Ok(Verlauf(karte("laeuft"), emptyList())))
        val status = a.findViewById<View>(R.id.auftraege_antwort).findViewById<TextView>(R.id.eingabe_status)
        assertEquals("Anhalten", knopf(a).contentDescription)
        feld(a).setText("Und?")
        assertEquals("text typed: the arrow", "Senden", knopf(a).contentDescription)
        feld(a).setText("")
        anhalten = MockResponse().setBody("""{"id":"t_5","stand":"besprechung"}""").setBodyDelay(200, TimeUnit.MILLISECONDS)
        knopf(a).performClick()
        assertEquals("running: said on the line", "Hält an …", status.text.toString())
        assertFalse("no second tap", knopf(a).isEnabled)
        warte { status.text.toString() != "Hält an …" }
        assertEquals("Angehalten. Der Auftrag ist wieder in der Besprechung.", status.text.toString())
        assertTrue(knopf(a).isEnabled)
        anhalten = MockResponse().setResponseCode(409).setBody("""{"fehler":"Dieser Auftrag läuft nicht mehr."}""")
        knopf(a).performClick()
        warte { status.text.toString() != "Hält an …" }
        assertEquals("failed: Homes' sentence", "Dieser Auftrag läuft nicht mehr.", status.text.toString())
    }

    /** Point 4: the launcher's or the taskbar's tap brings the task back as it was; a recreate keeps the card. */
    @Test
    fun zurueckWieEsWar() {
        val info = ctx.packageManager.getActivityInfo(android.content.ComponentName(ctx, HomeActivity::class.java), 0)
        assertEquals("no singleTask: it would clear the open card above it", ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
        val i = Intent(ctx, AuftraegeActivity::class.java).setData(Uri.parse("cloud.dopp.homes://auftrag/t_5"))
        val c = Robolectric.buildActivity(AuftraegeActivity::class.java, i).setup()
        c.recreate()
        assertEquals("t_5", c.get().offen)
    }
}
