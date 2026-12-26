package cloud.dopp.homes

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Eintrag
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.Skill
import cloud.dopp.homes.auftraege.SkillMarke
import cloud.dopp.homes.auftraege.Skills
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
 * The Skills tab (laib ADR 0039 §6; the owner's sketch 2026-12-06): Homes' list read with today's fields and
 * tomorrow's, the search and the groups, the detail where a card opens (never unfolded in place), and each button's
 * states — idle, running („läuft …“ on the button), done (the new card's chat opens, back returns to the skill),
 * failed and timed out (the reason under it, the button free again). A trial's card says „Probe“ and offers
 * „Was davon in den Skill übernehmen?“, which opens an edit card with the trial linked. No approve anywhere.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SkillsTest {

    private lateinit var server: MockWebServer

    @Volatile private var aktion: MockResponse = MockResponse().setBody("""{"id":"t_9"}""")

    @Volatile private var skillsAntwort: MockResponse = MockResponse().setBody(LISTE)
    private val gesendet = mutableListOf<String>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    p == "/napi/skills" -> skillsAntwort
                    request.method == "POST" && p.startsWith("/napi/skills/") -> {
                        synchronized(gesendet) { gesendet += "$p ${request.body.readUtf8()}" }
                        aktion
                    }
                    p == "/napi/auftraege" -> MockResponse().setBody("""{"karten":[]}""")
                    p.startsWith("/napi/auftraege/") -> MockResponse().setBody(PROBE_KARTE)
                    else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"nicht hier"}""")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun client(): AuftraegeClient {
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        return AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
    }

    private fun offen(): AuftraegeActivity {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        a.client = client()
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

    private fun texte(v: View): List<String> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { texte(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun sichtbar(a: AuftraegeActivity, id: Int): Boolean {
        var v: View? = a.findViewById(id)
        while (v != null) {
            if (v.visibility != View.VISIBLE) return false
            v = v.parent as? View
        }
        return true
    }

    private fun liste(a: AuftraegeActivity) = a.findViewById<ViewGroup>(R.id.skills_liste)

    private fun zeile(a: AuftraegeActivity, titel: String): View {
        val l = liste(a)
        return (0 until l.childCount).map { l.getChildAt(it) }.first { it.contentDescription == titel }
    }

    private fun knopf(a: AuftraegeActivity, id: Int) = a.findViewById<TextView>(id)

    // ── Homes' list, read ─────────────────────────────────────────────────────────

    @Test
    fun dieListeMitDenNeuenFeldernUndOhne() {
        val r = Skills.skillsAus(JSONObject(LISTE))!!
        assertEquals(listOf("versionen", "aktualisierung", "fuehre-mich", "alt"), r.map { it.name })
        val v = r[0]
        assertEquals("Pflicht · täglich 05:30 · Hand: ops", v.kopf)
        assertEquals(listOf("updates", "propose"), v.werkzeuge)
        assertEquals("Zuletzt heute 05:30: 2 Vorschläge", v.zuletzt)
        assertEquals("laib", v.quelle)
        val alt = r[3]
        assertEquals("a skill as an older Homes sends it: its name as the title, every new field empty", "Alt", alt.titel)
        assertEquals("pflicht", alt.art)
        assertEquals(listOf("", "", "", ""), listOf(alt.kopf, alt.hand, alt.zuletzt, alt.naechstes))
        assertTrue(alt.werkzeuge.isEmpty())
        assertNull("no list is no answer", Skills.skillsAus(JSONObject("{}")))
    }

    @Test
    fun eineKarteSagtIhrenSkill() {
        val k = AuftraegeClient.karteAus(JSONObject(PROBE_KARTE))!!
        assertEquals(SkillMarke("versionen", "Versionen", true), k.skill)
        val ohne = AuftraegeClient.karteAus(JSONObject("""{"id":"t_1","titel":"x"}"""))!!
        assertNull(ohne.skill)
        assertNull("a skill without a name is none", AuftraegeClient.karteAus(JSONObject("""{"id":"t_1","skill":{"titel":"x"}}"""))!!.skill)
    }

    // ── the rules ─────────────────────────────────────────────────────────────────

    private val alle = Skills.skillsAus(JSONObject(LISTE))!!

    @Test
    fun gruppenInIhrerOrdnungUndDieSuche() {
        assertEquals(listOf("pflicht", "grundsatz"), Skills.gruppen(alle, "").map { it.first })
        assertEquals(listOf("versionen", "aktualisierung", "alt"), Skills.gruppen(alle, "")[0].second.map { it.name })
        assertEquals("over the description too, any case, every word", listOf("versionen"), Skills.gruppen(alle, "NACHT stände").flatMap { it.second }.map { it.name })
        assertEquals("over the name", listOf("fuehre-mich"), Skills.gruppen(alle, "fuehre").flatMap { it.second }.map { it.name })
        assertTrue("nothing found: no group at all", Skills.gruppen(alle, "zzz").isEmpty())
        val neu = alle + Skill("x", "X", "", "rezept")
        assertEquals("an art Homes adds later comes last", "rezept", Skills.gruppen(neu, "").last().first)
    }

    @Test
    fun eineZeileSagtBeiPflichtenWann() {
        assertEquals("Versionen" to "täglich 05:30", Skills.zeile(alle[0]))
        assertEquals("Fuehre mich" to null, Skills.zeile(alle[2]))
        assertEquals("Täglich 05:30", Skills.gross("täglich 05:30"))
    }

    @Test
    fun einKnopfLaeuftKlapptScheitertOderWartetZuLange() {
        val ak = Skills.Aktion()
        val satz: (Antwort<*>) -> String = { if (it == Antwort.Zeit) "zu langsam" else (it as? Antwort.Nein)?.satz.orEmpty() }
        assertNull("idle", ak.laeuft)
        assertTrue(ak.starte("ausprobieren"))
        assertEquals("running", "ausprobieren", ak.laeuft)
        assertFalse("no second tap while it runs", ak.starte("bearbeiten"))
        assertEquals("done: the card's id", "t_9", ak.ende(Antwort.Ok("t_9"), satz))
        assertNull(ak.laeuft)
        assertNull(ak.fehler)
        ak.starte("bearbeiten")
        assertNull("failed", ak.ende(Antwort.Nein(503, "Das Auftragsbrett antwortet gerade nicht."), satz))
        assertEquals("Das Auftragsbrett antwortet gerade nicht.", ak.fehler)
        assertTrue("free again", ak.starte("bearbeiten"))
        assertNull("timed out", ak.ende(Antwort.Zeit, satz))
        assertEquals("zu langsam", ak.fehler)
    }

    @Test
    fun dieDetailsOeffnenWoEineKarteOeffnet() {
        val telefon = Ansicht.panes(zwei = false, skillsTab = true, karteOffen = false, skillOffen = true)
        assertEquals("folded: the detail alone, back to the list", Ansicht.Panes(liste = false, rechts = true, detail = true, zurueck = true), telefon)
        val tablet = Ansicht.panes(zwei = true, skillsTab = true, karteOffen = false, skillOffen = true)
        assertEquals("unfolded: beside the list", Ansicht.Panes(liste = true, rechts = true, detail = true, zurueck = false), tablet)
        assertFalse("a card opened from it is in front", Ansicht.panes(zwei = false, skillsTab = true, karteOffen = true, skillOffen = true).detail)
        assertEquals("the Aufträge tab never shows a skill", false, Ansicht.panes(zwei = true, skillsTab = false, karteOffen = false, skillOffen = true).detail)
    }

    @Test
    fun uebernehmenErstWennDieProbeEtwasGesagtHat() {
        val k = Karte("t_8", "Probe: Versionen", "laeuft", "auftrag", "qwen", "", null, skill = SkillMarke("versionen", "Versionen", true))
        val du = Eintrag("du", "Du", "", "Spiel es durch.", emptyList(), null, "w")
        val er = Eintrag("arbeiter", "Qwen 4", "", "3 neue Stände gefunden.", emptyList(), null, "l1")
        assertFalse(Skills.uebernehmenZeigen(k, listOf(du)))
        assertTrue(Skills.uebernehmenZeigen(k, listOf(du, er)))
        assertFalse("an edit card is no trial", Skills.uebernehmenZeigen(k.copy(skill = SkillMarke("versionen", "Versionen", false)), listOf(du, er)))
        assertFalse(Skills.uebernehmenZeigen(k.copy(skill = null), listOf(du, er)))
    }

    // ── on the screen ─────────────────────────────────────────────────────────────

    @Test
    fun derTabDieSucheUndDasDetail() {
        val a = offen()
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        assertFalse("no field for a new card on the Skills tab", sichtbar(a, R.id.auftraege_neu))
        warte { a.skills.skills != null }
        val t = texte(liste(a))
        assertTrue(t.toString(), t.containsAll(listOf("Pflichten (3)", "Grundsätze (1)", "+ Neuer Skill")))
        assertTrue(t.toString(), t.contains("Versionen · täglich 05:30"))
        a.findViewById<EditText>(R.id.skills_suche).setText("zzz")
        assertEquals("Nichts gefunden für „zzz“. Ein Stück vom Wort reicht.", a.findViewById<TextView>(R.id.skills_status).text.toString())
        a.findViewById<EditText>(R.id.skills_suche).setText("")
        zeile(a, "Versionen").performClick()
        assertTrue("folded: the detail is the screen", sichtbar(a, R.id.skill_detail))
        assertFalse(sichtbar(a, R.id.skills_liste))
        val d = texte(a.findViewById(R.id.skill_detail))
        assertTrue(d.toString(), d.containsAll(listOf("Versionen", "Pflicht · täglich 05:30 · Hand: ops", "Täglich 05:30", "updates", "propose", "Bearbeiten", "Ausprobieren")))
        assertTrue("the instruction drawn as Markdown, not raw", d.any { it.contains("Datenbank immer AUFPASSEN") && !it.contains("**") })
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("back: the list again", sichtbar(a, R.id.skills_liste))
        zeile(a, "Fuehre mich").performClick()
        assertTrue(texte(a.findViewById(R.id.skill_detail)).contains("die des Arbeiters, keine eigene Grenze"))
    }

    @Test
    fun ausprobierenOeffnetDieKarteUndZurueckZumSkill() {
        val a = offen()
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        warte { a.skills.skills != null }
        zeile(a, "Versionen").performClick()
        aktion = MockResponse().setBody("""{"id":"t_9"}""").setBodyDelay(300, TimeUnit.MILLISECONDS)
        knopf(a, R.id.skill_ausprobieren).performClick()
        assertEquals("running: on the button itself", "läuft …", knopf(a, R.id.skill_ausprobieren).text.toString())
        assertFalse("both held while it runs", knopf(a, R.id.skill_bearbeiten).isEnabled)
        warte { a.offen == "t_9" }
        assertEquals("done: the new card's chat", "t_9", a.offen)
        assertTrue(synchronized(gesendet) { gesendet.toString() }, synchronized(gesendet) { gesendet.single() }.startsWith("/napi/skills/versionen/ausprobieren"))
        warte { sichtbar(a, R.id.auftraege_probe) }
        assertTrue("a trial's card says „Probe“", sichtbar(a, R.id.auftraege_probe))
        assertEquals("Ausprobieren", knopf(a, R.id.skill_ausprobieren).text.toString())
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("back from the card: the skill it came from", sichtbar(a, R.id.skill_detail))
    }

    @Test
    fun abgelehntOderZuLangsamSagtEsUnterDenKnoepfen() {
        val a = offen()
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        warte { a.skills.skills != null }
        zeile(a, "Versionen").performClick()
        aktion = MockResponse().setResponseCode(503).setBody("""{"fehler":"Das Auftragsbrett antwortet gerade nicht."}""")
        knopf(a, R.id.skill_bearbeiten).performClick()
        warte { sichtbar(a, R.id.skill_fehler) }
        assertEquals("Das Auftragsbrett antwortet gerade nicht.", a.findViewById<TextView>(R.id.skill_fehler).text.toString())
        assertTrue("free again", knopf(a, R.id.skill_bearbeiten).isEnabled)
        assertEquals("Bearbeiten", knopf(a, R.id.skill_bearbeiten).text.toString())
        assertNull("no card opened", a.offen)
        aktion = MockResponse().setBody("{}").setBodyDelay(3, TimeUnit.SECONDS)
        knopf(a, R.id.skill_bearbeiten).performClick()
        warte { a.findViewById<TextView>(R.id.skill_fehler).text.startsWith("Homes hat nicht") }
        assertEquals("Homes hat nicht rechtzeitig geantwortet. Versuch es gleich noch einmal.", a.findViewById<TextView>(R.id.skill_fehler).text.toString())
    }

    @Test
    fun dieListeScheitertUndEinTippVersuchtesNochmal() {
        skillsAntwort = MockResponse().setResponseCode(503).setBody("""{"fehler":"Laib gibt Homes die Skills noch nicht."}""")
        val a = offen()
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        val status = a.findViewById<TextView>(R.id.skills_status)
        warte { status.text.startsWith("Laib") }
        assertTrue(status.text.toString(), status.text.startsWith("Laib gibt Homes die Skills noch nicht."))
        assertFalse("no „Neuer Skill“ before there is a list", texte(liste(a)).contains("+ Neuer Skill"))
        skillsAntwort = MockResponse().setBody(LISTE)
        status.performClick()
        warte { a.skills.skills != null }
        assertTrue(texte(liste(a)).contains("+ Neuer Skill"))
    }

    @Test
    fun einAeltererHomesKenntDieSkillsNochNicht() {
        skillsAntwort = MockResponse().setResponseCode(404).setBody("""{"ok":false,"reason":"not_found"}""")
        val a = offen()
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        val status = a.findViewById<TextView>(R.id.skills_status)
        warte { status.text.startsWith("Homes auf der Box") }
        assertEquals("the update brings them: no bare 404", "Homes auf der Box kennt die Skills noch nicht – das kommt mit dem nächsten Homes-Update.\n" +
            "Antippen, um es noch einmal zu versuchen.", status.text.toString())
        assertFalse(texte(liste(a)).contains("+ Neuer Skill"))
        skillsAntwort = MockResponse().setBody(LISTE)
        status.performClick()
        warte { a.skills.skills != null }
        assertTrue("after the update a tap loads them", texte(liste(a)).contains("+ Neuer Skill"))
    }

    @Test
    fun neuerSkillLegtDieKarteAn() {
        val a = offen()
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        warte { a.skills.skills != null }
        val neu = (0 until liste(a).childCount).map { liste(a).getChildAt(it) }.first { (it as? TextView)?.text == "+ Neuer Skill" }
        neu.performClick()
        warte { a.offen == "t_9" }
        assertEquals("t_9", a.offen)
        assertTrue(synchronized(gesendet) { gesendet.single() }.startsWith("/napi/skills/neu"))
    }

    @Test
    fun ausDerProbeInDenSkill() {
        val a = offen()
        a.oeffne("t_8")
        a.karte.zeigen(Antwort.Ok(AuftraegeClient.verlaufAus(JSONObject(PROBE_KARTE))!!))
        val v = a.findViewById<ViewGroup>(R.id.auftraege_verlauf)
        val chip = (0 until v.childCount).map { v.getChildAt(it) }.filterIsInstance<ViewGroup>().flatMap { g -> (0 until g.childCount).map { g.getChildAt(it) } }
            .first { (it as? TextView)?.text == "Was davon in den Skill übernehmen?" } as TextView
        aktion = MockResponse().setBody("""{"id":"t_10"}""").setBodyDelay(300, TimeUnit.MILLISECONDS)
        chip.performClick()
        assertEquals("läuft …", chip.text.toString())
        warte { a.offen == "t_10" }
        assertEquals("t_10", a.offen)
        assertEquals("/napi/skills/versionen/bearbeiten {\"probe\":\"t_8\"}", synchronized(gesendet) { gesendet.single() })
    }

    @Test
    fun nirgendsEinFreigeben() {
        val woerter = listOf("Freigeben", "Zustimmen", "Genehmigen", "approve")
        RepoFiles.mainKotlin().filter { it.path.contains("/auftraege/Skill") }.forEach { f ->
            woerter.forEach { w -> assertFalse("${f.name} offers $w: Homes never decides", f.readText().contains("\"$w")) }
        }
        val s = ctxStrings()
        woerter.forEach { w -> assertFalse("a skill string says $w", s.any { it.contains(w) }) }
    }

    private fun ctxStrings(): List<String> {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        return R.string::class.java.fields.filter { it.name.startsWith("skills_") }.map { c.getString(it.getInt(null)) }
    }

    internal companion object {
        const val LISTE = """{"skills":[
            {"name":"versionen","titel":"Versionen","beschreibung":"Jede Nacht — neue Stände aller Images geprüft.","art":"pflicht","quelle":"laib",
             "hand":"ops","ausloeser":"täglich 05:30","kopf":"Pflicht · täglich 05:30 · Hand: ops","werkzeuge":["updates","propose"],
             "text":"Das Skript prüft die Stände.\n\n- Eine **Datenbank immer AUFPASSEN**","status":"aktiv",
             "zuletzt":"Zuletzt heute 05:30: 2 Vorschläge","naechstes":"Nächstes Mal morgen 05:30"},
            {"name":"aktualisierung","titel":"Aktualisierung","beschreibung":"Einmal pro Woche.","art":"pflicht","ausloeser":"samstags 10:00",
             "kopf":"Pflicht · samstags 10:00 · Hand: ops","werkzeuge":["updates"],"text":"x","status":"ruht"},
            {"name":"fuehre-mich","titel":"Fuehre mich","beschreibung":"Eine Frage nach der anderen.","art":"grundsatz","quelle":"laib",
             "ausloeser":"wenn die Beschreibung zur Aufgabe passt","kopf":"Grundsatz · Werkstatt","werkzeuge":[],"text":"# Fragen\nEine nach der anderen."},
            {"name":"alt","description":"so sagt es ein altes Homes nicht"},
            {"titel":"ohne Namen"}]}"""

        const val PROBE_KARTE = """{"id":"t_8","titel":"Probe: Versionen","stand":"laeuft","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-06T22:50:00Z",
            "skill":{"name":"versionen","titel":"Versionen","probe":true},
            "verlauf":[{"id":"w","von":"du","name":"Du","zeit":"2026-12-06T22:50:00Z","text":"Spiel den Lauf durch.","anhaenge":[]},
                       {"id":"l1","von":"arbeiter","name":"Qwen 4","zeit":"2026-12-06T22:51:00Z","text":"3 neue Stände gefunden.","anhaenge":[]}]}"""
    }
}
