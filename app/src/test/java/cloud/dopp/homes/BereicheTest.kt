package cloud.dopp.homes

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.Bereiche.START
import cloud.dopp.homes.Bereiche.bereich
import cloud.dopp.homes.Bereiche.kacheln
import cloud.dopp.homes.Bereiche.kann
import cloud.dopp.homes.Bereiche.name
import cloud.dopp.homes.Bereiche.stand
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.kann.KannBereich
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.standort.StandortStore
import cloud.dopp.homes.ui.EinstellungenActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.StartDevices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * One start page for the app and the web (owner 2026-12-23): the tiles are the areas Homes puts there (`ort` `kachel`), in its
 * order and words, what is seldom needed is behind the gear (`ort` `zahnrad`); a screen of the app's own it does not know is
 * left out; before Homes said what the box can do there are no tiles.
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

    private fun start(): HomeActivity {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        return a
    }

    private fun geoeffnet(a: android.app.Activity): Intent? = shadowOf(a).nextStartedActivity

    private fun einrichtung(bereiche: String) =
        EinrichtungStore.neu(ctx(), """{"version":1,"offen":0,"module":[],"bereiche":{$bereiche}}""")

    @Test
    fun theListIsReadAsHomesSendsIt() {
        val k = Kann.lesen(kann(START))!!
        assertEquals(18, k.bereiche!!.size)
        assertEquals(
            KannBereich("ausloeser", "Auslöser", "ausloeser", null, "zahnrad", null, app = false, nurTelefon = true),
            k.bereiche!!.first { it.id == "ausloeser" },
        )
        assertEquals("/dokumente", k.bereiche!!.first { it.id == "dokumente" }.pfad)
        assertNull("none sent", Kann.lesen(kann(null))!!.bereiche)
        assertEquals("an entry without its id is left out", 0, Kann.lesen(kann(listOf("""{"name":"Ohne"}""")))!!.bereiche!!.size)
    }

    @Test
    fun theTwelveTilesAreHomesInItsOrderAndWords() {
        KannStore.neu(ctx(), kann(START), "\"k\"")
        einrichtung(""""dokumente":{"stand":"3 diese Woche"},"auftraege":{"stand":"1 läuft"}""")
        val a = start()
        val k = kacheln(a)
        assertEquals(
            listOf("Kalender", "Einkauf", "Notizen", "Kontakte", "Fotos", "Dokumente", "Dateien", "Hören", "Energie", "Archiv", "Standort", "Werkstatt"),
            k.map { it.name() },
        )
        assertEquals("Homes' line", "3 diese Woche", k[5].stand())
        assertEquals("1 läuft", k[11].stand())
        assertTrue("never an empty tile: ${k.map { it.stand() }}", k.all { it.stand().isNotBlank() })
        fun tippen(name: String): Intent? {
            k.single { it.name() == name }.performClick()
            return geoeffnet(a)
        }
        assertEquals("cloud.dopp.homes.einkauf.EinkaufActivity", tippen("Einkauf")?.component?.className)
        assertEquals("https://homes.example/hoeren-sehen", tippen("Hören")?.dataString)
        assertEquals("cloud.dopp.homes.laufwerk.ZuhauseActivity", tippen("Dateien")?.component?.className)
        assertEquals("cloud.dopp.homes.auftraege.AuftraegeActivity", tippen("Werkstatt")?.component?.className)
        assertTrue("the archive itself", tippen("Archiv")?.dataString.orEmpty().startsWith("https://"))
    }

    @Test
    fun anAreaTheAppHasNoScreenForAndNoListAreNoTiles() {
        KannStore.neu(ctx(), kann(listOf(bereich("dokumente", "Dokumente"), bereich("zauberstab", "Zauberstab", pfad = null))), "\"k\"")
        assertEquals(listOf("Dokumente"), kacheln(start()).map { it.name() })
        KannStore.clear(ctx())
        val a = start()
        assertEquals("nothing known: no tiles, no head over nothing", View.GONE, a.findViewById<View>(R.id.ueberblick_section).visibility)
    }

    /** The area `podcasts` is the app's own player (owner 2026-12-24), also when Homes names its page; the tile „Hören“ is not touched. */
    @Test
    fun podcastsOpensTheAppsPlayer() {
        KannStore.neu(ctx(), kann(listOf(bereich("podcasts", "Podcasts"))), "\"k\"")
        val a = start()
        kacheln(a).single().performClick()
        assertEquals("cloud.dopp.homes.hoeren.player.HoerenActivity", geoeffnet(a)?.component?.className)
    }

    /** The phone knows better than Homes what it does itself: Dateien not switched on here, the location not recorded here. */
    @Test
    fun theTilesSayWhatThisPhoneDoesNot() {
        KannStore.neu(ctx(), kann(START), "\"k\"")
        einrichtung(""""standort":{"stand":"heute 08:40"}""")
        val k = kacheln(start()).associate { it.name() to it.stand() }
        assertEquals("zu Hause, noch aus", k["Dateien"])
        assertEquals(false, StandortStore(ctx()).an())
        assertEquals("Aufzeichnung ist aus", k["Standort"])
    }

    private fun zeilen(a: EinstellungenActivity): List<View> =
        a.findViewById<ViewGroup>(R.id.zahnrad_haus).let { g -> (0 until g.childCount).map { g.getChildAt(it) } }

    private fun View.titel() = findViewById<TextView>(R.id.einr_titel).text.toString()

    /** Behind the gear: the phone's own first, Homes' areas there, then what has time; each opens its place. */
    @Test
    fun theGearHoldsWhatIsSeldomNeeded() {
        KannStore.neu(ctx(), kann(START).dropLast(1) + ",\"apps_url\":\"https://apps.example/\"}", "\"k\"")
        val start = start()
        start.findViewById<View>(R.id.zahnrad).performClick()
        assertEquals(EinstellungenActivity::class.java.name, geoeffnet(start)?.component?.className)
        val a = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().get()
        val z = zeilen(a)
        assertEquals("Meine Daten is behind Daten sichern", listOf("Apps", "Box", "Wenn du mal Zeit hast", "Unterwegs schalten"), z.map { it.titel() })
        val sichert = a.findViewById<ViewGroup>(R.id.zahnrad_sichert).let { g -> (0 until g.childCount).map { g.getChildAt(it) } }
        assertEquals("aus", sichert.single { it.titel() == "Standort aufzeichnen" }.findViewById<TextView>(R.id.einr_unter).text.toString())
        fun tippen(titel: String): Intent? {
            z.single { it.titel() == titel }.performClick()
            return geoeffnet(a)
        }
        assertEquals("Laib's list itself", "https://apps.example/", tippen("Apps")?.dataString)
        assertEquals("https://homes.example/fuer-dich", tippen("Wenn du mal Zeit hast")?.dataString)
        assertEquals("not an https address: none", null, Kann.lesen(kann(START).dropLast(1) + ",\"apps_url\":\"javascript:x\"}")!!.appsUrl)
    }

    /** New devices: a row only where Homes says it is there for this person (an admin's device, homes ADR 0016). */
    @Test
    fun homesSetupIsBehindAnAdminsGear() {
        fun gear(mehr: String): Pair<EinstellungenActivity, View?> {
            KannStore.neu(ctx(), JSONObject(kann(START)).apply { getJSONObject("app").put("mehr", JSONArray(mehr)) }.toString(), "\"k\"")
            val a = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().get()
            return a to zeilen(a).singleOrNull { it.titel() == "Homes Setup" }
        }
        assertNull(gear("""["gaeste"]""").second)
        val (a, zeile) = gear("""["homes-setup"]""")
        zeile!!.performClick()
        assertEquals("https://homes.example/box/setup/", geoeffnet(a)?.dataString)
    }

    /** „Kontakt teilen“ is on Homes' Kontakte (owner 2026-12-23): its link opens the app's own screen. */
    @Test
    fun homesKontakteOpensTheContactExchange() {
        val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("cloud.dopp.homes://austausch")).addCategory(Intent.CATEGORY_BROWSABLE)
        val ziel = ctx().packageManager.resolveActivity(i, 0)?.activityInfo?.name
        assertEquals("cloud.dopp.homes.teilen.AustauschActivity", ziel)
    }

    /** The tile is the one place for contacts (owner 2026-12-24): its screen is the app's own. */
    @Test
    fun theTileKontakteOpensTheAppsOwnScreen() {
        KannStore.neu(ctx(), kann(listOf(bereich("kontakte", "Kontakte"), bereich("notizen", "Notizen"))), "\"k\"")
        val a = start()
        val zeile = a.findViewById<ViewGroup>(R.id.ueberblick_group).getChildAt(0) as ViewGroup
        assertEquals("Nachsehen, anrufen, teilen", zeile.getChildAt(0).findViewById<TextView>(R.id.bereich_stand).text.toString())
        assertTrue(zeile.getChildAt(0).performClick())
        assertEquals("cloud.dopp.homes.kontakte.KontakteActivity", geoeffnet(a)?.component?.className)
    }

    @Test
    fun unpairedThereIsNoGear() {
        TokenStore.clear(ctx())
        assertEquals(View.GONE, start().findViewById<View>(R.id.zahnrad).visibility)
    }

    /** One height for every tile (owner 2026-12-07): a two-line line, a short one and the hint alike; a longer line is cut at two. */
    @Test
    fun everyTileIsTheSameHeight() {
        KannStore.neu(ctx(), kann(listOf(bereich("dokumente", "Dokumente"), bereich("musik", "Musik"), bereich("standort", "Standortverlauf"))), "\"k\"")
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
            assertEquals(2, it.findViewById<TextView>(R.id.bereich_stand).maxLines)
            assertEquals(2, it.findViewById<TextView>(R.id.bereich_stand).minLines)
            assertEquals(1, it.findViewById<TextView>(R.id.bereich_name).maxLines)
        }
    }

    private fun mikro(a: HomeActivity) = a.findViewById<View>(R.id.sprechen_mikro)

    /** Sprechen (owner 2026-12-07: the tile goes, „so wenig dahinter“): no tile, the head's mic while Homes offers it. */
    @Test
    fun sprechenIsTheHeadsMicNotATile() {
        KannStore.neu(ctx(), kann(listOf(bereich("standort", "Standortverlauf"), bereich("sprechen", "Sprechen", null))), "\"k\"")
        val a = start()
        assertEquals("no Sprechen tile", listOf("Standortverlauf"), kacheln(a).map { it.name() })
        assertEquals(View.VISIBLE, mikro(a).visibility)
        assertEquals("Sprechen", mikro(a).contentDescription)
        assertEquals("idle: no line under the head", View.GONE, a.findViewById<View>(R.id.sprechen_zeile).visibility)
    }

    /** Never a dead button: no mic while Homes does not list Sprechen, against an older Homes, or unpaired. */
    @Test
    fun noMicWhereHomesOffersNoSprechen() {
        KannStore.neu(ctx(), kann(listOf(bereich("standort", "Standortverlauf"))), "\"k\"")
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
        KannStore.neu(ctx(), kann(listOf(bereich("sprechen", "Sprechen", null))), "\"k\"")
        TokenStore.clear(ctx())
        assertEquals("unpaired: no mic", View.GONE, mikro(start()).visibility)
    }
}
