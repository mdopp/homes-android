package cloud.dopp.homes

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.kann.KannBereich
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.StartDevices
import org.junit.After
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * „Alles auf einen Blick“ from Homes' one list of areas (homes ADR 0001 §13, owner 2026-12-06): the tiles are the
 * areas Homes marks `app`, in its order and words; a screen of the app's own it does not know is left out; against
 * a Homes that sends no list the app keeps its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BereicheTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun gekoppelt() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    @After
    fun zu() {
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
        StartDevices.clear(ctx())
        EinrichtungStore.clear(ctx())
        KannStore.clear(ctx())
        ctx().getSharedPreferences("start_bereiche", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun bereich(id: String, name: String, app: Boolean, pfad: String? = "/$id", nurTelefon: Boolean = false) =
        """{"id":"$id","name":"$name","icon":"$id"${pfad?.let { ",\"pfad\":\"$it\"" } ?: ""},"app":$app,"nur_telefon":$nurTelefon}"""

    private val katalog = listOf(
        bereich("start", "Start", false, "/start"),
        bereich("zusammen", "So hängt alles zusammen", false), // the web's, no tile (owner 2026-12-06: the app's overview is the reference)
        bereich("kalender", "Kalender", false),
        bereich("dokumente", "Dokumente", true),
        bereich("meine-daten", "Meine Daten", false),
        bereich("ausloeser", "Auslöser", true, null, nurTelefon = true),
        bereich("zauberstab", "Zauberstab", true, null, nurTelefon = true), // a newer Homes' screen this app lacks
        bereich("homes", "Homes", true, "/start"),
    )

    private fun kann(bereiche: List<String>?) =
        """{"version":1,"module":[],"app":{"widgets":[],"teilen":[],"konto":[],"sicherung":[],"mehr":["ausloeser"]}""" +
            (bereiche?.let { ",\"bereiche\":[${it.joinToString(",")}]" } ?: "") + "}"

    private fun kacheln(a: HomeActivity): List<View> {
        val g = a.findViewById<ViewGroup>(R.id.ueberblick_group)
        return (0 until g.childCount).map { g.getChildAt(it) as ViewGroup }.flatMap { z -> (0 until z.childCount).map { z.getChildAt(it) } }
            .filter { it.findViewById<TextView>(R.id.bereich_name) != null }
    }

    private fun View.name() = findViewById<TextView>(R.id.bereich_name).text.toString()

    private fun start(): HomeActivity {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        return a
    }

    @Test
    fun theListIsReadAsHomesSendsIt() {
        val k = Kann.lesen(kann(katalog))!!
        assertEquals(8, k.bereiche!!.size)
        assertEquals(
            KannBereich("ausloeser", "Auslöser", "ausloeser", null, null, null, app = true, nurTelefon = true),
            k.bereiche!!.first { it.id == "ausloeser" },
        )
        assertEquals("/dokumente", k.bereiche!!.first { it.id == "dokumente" }.pfad)
        assertNull("an older Homes sends none: the app keeps its own", Kann.lesen(kann(null))!!.bereiche)
        assertEquals("an entry without its id is left out", 0, Kann.lesen(kann(listOf("""{"name":"Ohne"}""")))!!.bereiche!!.size)
    }

    @Test
    fun theTilesAreHomesAreasInItsOrderAndWords() {
        KannStore.neu(ctx(), kann(katalog), "\"k\"")
        EinrichtungStore.neu(
            ctx(),
            """{"version":1,"offen":0,"module":[{"name":"dokumente","titel":"Dokumente","icon":"dokumente","oeffnen":true,""" +
                """"web":"https://homes.example/dokumente","stand":"3 neu","nur_web":true}],"bereiche":{}}""",
        )
        val a = start()
        val k = kacheln(a)
        assertEquals("Homes itself is the head's link, no tile (owner 2026-12-07)", listOf("Dokumente", "Auslöser"), k.map { it.name() })
        assertEquals("3 neu", k[0].findViewById<TextView>(R.id.bereich_stand).text.toString())
        k[0].performClick() // its page in Homes
        val geoeffnet = shadowOf(a).nextStartedActivity
        assertTrue("Dokumente opens its page: $geoeffnet", geoeffnet?.dataString.orEmpty().endsWith("/dokumente"))
        k[1].performClick() // the app's own screen
        assertEquals("cloud.dopp.homes.ausloeser.AusloeserActivity", shadowOf(a).nextStartedActivity?.component?.className)
    }

    @Test
    fun withoutHomesListTheAppKeepsItsOwn() {
        KannStore.neu(ctx(), kann(null), "\"k\"")
        val namen = kacheln(start()).map { it.name() }
        assertTrue("the app's own list, „Kontakt teilen“ always: $namen", "Kontakt teilen" in namen)
        assertTrue("no tile „Homes“ (owner 2026-12-07): $namen", "Homes" !in namen)
    }

    /** Apps (owner 2026-12-09): the tile opens Laib's list (`apps_url`); a Homes that sends none, its own /apps. */
    @Test
    fun appsOpensLaibsList() {
        val apps = listOf(bereich("dokumente", "Dokumente", true), bereich("apps", "Apps", true, "/apps"))
        KannStore.neu(ctx(), kann(apps).dropLast(1) + ",\"apps_url\":\"https://apps.example/\"}", "\"k\"")
        var a = start()
        var k = kacheln(a)
        assertEquals(listOf("Dokumente", "Apps"), k.map { it.name() })
        assertEquals("Alle Seiten der Box", stand(k[1]).text.toString())
        k[1].performClick()
        assertEquals("https://apps.example/", shadowOf(a).nextStartedActivity?.dataString)
        KannStore.neu(ctx(), kann(apps), "\"k2\"")
        a = start()
        kacheln(a)[1].performClick()
        assertEquals("https://homes.example/apps", shadowOf(a).nextStartedActivity?.dataString)
        assertEquals("not an https address: none", null, Kann.lesen(kann(apps).dropLast(1) + ",\"apps_url\":\"javascript:x\"}")!!.appsUrl)
    }

    private fun stand(k: View) = k.findViewById<TextView>(R.id.bereich_stand)

    private fun einrichtung(bereiche: String) =
        EinrichtungStore.neu(ctx(), """{"version":1,"offen":0,"module":[],"bereiche":{$bereiche}}""")

    /** Owner field feedback 2026-12-07: „Homes →“ beside the title, as „Alle →“ beside „Deine Geräte“, opens Homes' start page. */
    @Test
    fun homesIsTheHeadsLink() {
        KannStore.neu(ctx(), kann(katalog), "\"k\"")
        val a = start()
        val link = a.findViewById<TextView>(R.id.ueberblick_homes)
        val alle = a.findViewById<TextView>(R.id.devices_all)
        assertEquals(View.VISIBLE, link.visibility)
        assertEquals("Homes →", link.text.toString())
        assertEquals("the same link as „Alle →“", alle.currentTextColor, link.currentTextColor)
        assertEquals(alle.textSize, link.textSize, 0f)
        assertEquals(alle.minHeight, link.minHeight)
        link.performClick()
        assertEquals("https://homes.example/start", shadowOf(a).nextStartedActivity?.dataString)
    }

    /** Every tile says a line (owner 2026-12-07): Werkstatt what runs there, Kontakt teilen its hint, never an empty tile. */
    @Test
    fun everyTileSaysALine() {
        val ids = listOf(
            bereich("dokumente", "Dokumente", true),
            bereich("auftraege", "Werkstatt", true, null, nurTelefon = true),
            bereich("austausch", "Kontakt teilen", true, null, nurTelefon = true),
            bereich("archiv", "Dein Archiv", true, "/meine-daten/archiv"),
        )
        KannStore.neu(ctx(), kann(ids), "\"k\"")
        einrichtung(""""auftraege":{"stand":"2 laufen · 1 wartet auf den Start"},"dokumente":{"stand":"3 diese Woche"}""")
        var k = kacheln(start())
        assertEquals(listOf("Dokumente", "Werkstatt", "Kontakt teilen"), k.map { it.name() }) // no archive offered: no tile
        assertEquals(listOf("3 diese Woche", "2 laufen · 1 wartet auf den Start", "QR-Code oder Berührung"), k.map { stand(it).text.toString() })
        assertTrue(k.all { stand(it).visibility == View.VISIBLE })
        // an older Homes says no line for the Aufträge, or the board is silent: the hint, never empty
        einrichtung("")
        k = kacheln(start())
        assertEquals(listOf("Briefe und Belege", "Was die Box für dich baut", "QR-Code oder Berührung"), k.map { stand(it).text.toString() })
        // and without Homes' list the app's own tiles too
        KannStore.neu(ctx(), kann(null).replace("\"mehr\":[\"ausloeser\"]", "\"mehr\":[\"ausloeser\",\"auftraege\"]"), "\"k\"")
        einrichtung(""""auftraege":{"stand":"Gerade nichts in Arbeit"}""")
        val eigene = kacheln(start()).associate { it.name() to stand(it).text.toString() }
        assertEquals("Gerade nichts in Arbeit", eigene["Werkstatt"])
        assertEquals("QR-Code oder Berührung", eigene["Kontakt teilen"])
    }

    /** „Meine Dateien“ zu Hause (owner's field test 2026-12-22): last in the grid while the box has the network drive, switched on or not. */
    @Test
    fun theFilesAtHomeAreATile() {
        val ohne = kann(listOf(bereich("dokumente", "Dokumente", true)))
        val mit = JSONObject(ohne).apply {
            put("module", (optJSONArray("module") ?: JSONArray()).put(JSONObject("""{"name":"netzlaufwerk","titel":"Netzlaufwerk","an":true}""")))
        }.toString()
        KannStore.neu(ctx(), ohne, "\"k\"")
        assertEquals(listOf("Dokumente"), kacheln(start()).map { it.name() })
        KannStore.neu(ctx(), mit, "\"l\"")
        val a = start()
        val k = kacheln(a).last()
        assertEquals("Meine Dateien" to "zu Hause, noch aus", k.name() to stand(k).text.toString())
        k.performClick()
        assertEquals("cloud.dopp.homes.laufwerk.ZuhauseActivity", shadowOf(a).nextStartedActivity?.component?.className)
    }

    /** One height for every tile (owner 2026-12-07): a two-line line, a short one and the hint alike; a longer line is cut at two. */
    @Test
    fun everyTileIsTheSameHeight() {
        KannStore.neu(ctx(), kann(listOf(bereich("dokumente", "Dokumente", true), bereich("musik", "Musik", true), bereich("standort", "Standortverlauf", true))), "\"k\"")
        einrichtung(
            """"dokumente":{"stand":"12 diese Woche, darunter drei Rechnungen und ein Brief vom Finanzamt, der eine Antwort will"},""" +
                """"standort":{"stand":"heute"}""",
        )
        val k = kacheln(start())
        val breite = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
        val frei = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val hoehen = k.map { it.measure(breite, frei); it.measuredHeight }
        assertEquals("one height: $hoehen", 1, hoehen.distinct().size)
        assertTrue(hoehen[0] > 0)
        k.forEach {
            assertEquals(2, stand(it).maxLines)
            assertEquals(2, stand(it).minLines)
            assertEquals(1, it.findViewById<TextView>(R.id.bereich_name).maxLines)
        }
    }

    private fun mikro(a: HomeActivity) = a.findViewById<View>(R.id.sprechen_mikro)

    /** Sprechen (owner 2026-12-07: the tile goes, „so wenig dahinter“): no tile, the head's mic while Homes offers it. */
    @Test
    fun sprechenIsTheHeadsMicNotATile() {
        KannStore.neu(ctx(), kann(listOf(bereich("standort", "Standortverlauf", true), bereich("sprechen", "Sprechen", true))), "\"k\"")
        val a = start()
        assertEquals("no Sprechen tile", listOf("Standortverlauf"), kacheln(a).map { it.name() })
        assertEquals(View.VISIBLE, mikro(a).visibility)
        assertEquals("Sprechen", mikro(a).contentDescription)
        assertEquals("idle: no line under the head", View.GONE, a.findViewById<View>(R.id.sprechen_zeile).visibility)
    }

    /** Never a dead button: no mic while Homes does not list Sprechen, against an older Homes, or unpaired. */
    @Test
    fun noMicWhereHomesOffersNoSprechen() {
        KannStore.neu(ctx(), kann(listOf(bereich("standort", "Standortverlauf", true))), "\"k\"")
        assertEquals("the sprechen module off", View.GONE, mikro(start()).visibility)
        KannStore.neu(ctx(), kann(null), "\"k\"")
        EinrichtungStore.neu(
            ctx(),
            """{"version":1,"offen":0,"module":[{"name":"sprechen","titel":"Sprechen","icon":"sprechen","oeffnen":true,""" +
                """"web":"https://homes.example/sprechen","nur_web":true}],"bereiche":{}}""",
        )
        val alt = start()
        assertEquals("an older Homes, no list: no mic", View.GONE, mikro(alt).visibility)
        assertTrue("and no tile either", kacheln(alt).none { it.name() == "Sprechen" })
        KannStore.neu(ctx(), kann(listOf(bereich("sprechen", "Sprechen", true))), "\"k\"")
        TokenStore.clear(ctx())
        assertEquals("unpaired: no mic", View.GONE, mikro(start()).visibility)
    }
}
