package cloud.dopp.homes

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Geraet
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.GeraetBlatt
import cloud.dopp.homes.ui.GeraetFahren
import cloud.dopp.homes.ui.GeraetWorte
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.StartDevices
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.verbindung.Zustand
import cloud.dopp.homes.widget.DeviceLook
import cloud.dopp.homes.widget.WidgetActionReceiver
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The robot vacuum in the app (owner 2026-12-15: the tile and the device sheet as on the web, mdopp/homes
 * internal/napi/geraet.go): its tile says Homes' words („lädt · 46 %“) and has its buttons by its state (▶ ❚❚ ⌂,
 * owner 2026-12-16), each answering at once („hält an …“), washed while it works; a tap or a long
 * press opens its sheet with the four buttons, the care bars, the last run, the map on Homes and the
 * automations that use it, whose switches answer at once and go back on a refusal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class SaugerTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    /** Robert's card as Homes sends it: its words, and in "sauger" the tile's [knoepfe] (none out of reach). */
    private fun robert(state: String, text: String, vararg knoepfe: String) =
        """{"entity_id":"vacuum.robert","name":"Robert","domain":"vacuum","state":"$state","page":"/raeume/vacuum.robert","text":"$text","wort":"x"""" +
            (
                if (knoepfe.isEmpty()) ""","sauger":{}"""
                else ""","sauger":{"tippen":"vacuum.start","knoepfe":[${knoepfe.joinToString(",") { "\"$it\"" }}],"batterie":46,"flaeche":12.5,"flaeche_einheit":"m²"}"""
            ) + "}"

    private val docked = arrayOf("vacuum.start", "vacuum.return_to_base")

    private fun favorites(card: String) = """{"ok":true,"favorites":[$card]}"""

    private val blatt = """{"ok":true,"card":${robert("docked", "lädt · 46 %", *docked)},
        "automationen":[{"entity_id":"automation.morgens","name":"Robert saugt werktags um 9","an":true,"zuletzt_ms":1765699200000},
                        {"entity_id":"automation.akku","name":"Robert heim","an":false},
                        {"entity_id":"automation.urlaub","name":"Urlaub","an":true,"weg":true}],
        "sauger":{"tippen":"vacuum.start","batterie":46,"erreichbar":true,
                  "pflege":[{"name":"Filter","prozent":12,"bald":true,"typ":"heap","frage":"Neuen Filter eingesetzt? Robert zählt dann wieder ab 100 %."},{"name":"Hauptbürste","prozent":63,"bald":false}],
                  "flaeche_text":"12,5 m²","dauer_text":"23 min","mopp":"nicht angebracht",
                  "letzte":{"zeit_ms":1765789200000,"wie":"fertig"},"karte":"/napi/geraet/karte?entity_id=vacuum.robert",
                  "karte_seite":"/raeume/vacuum.robert#karte","kann_raeume":true,"hauskarte":"/hauskarte",
                  "raeume":[{"area_id":"kueche","name":"Küche"},{"area_id":"flur","name":"Flur"}]},
        "einstellungen":[
          {"entity_id":"vacuum.robert","name":"Saugkraft","art":"saugkraft","wert":"normal","dienst":"vacuum.set_fan_speed","erreichbar":true,
           "optionen":[{"wert":"quiet","text":"Leise"},{"wert":"normal","text":"Normal"},{"wert":"max","text":"Stark"}]},
          {"entity_id":"number.robert_durchgaenge","name":"Reinigungsdurchgänge","art":"number","wert":"1","dienst":"number.set_value","erreichbar":true,"min":1,"max":4,"schritt":1},
          {"entity_id":"switch.robert_boost","name":"Teppich-Boost","art":"switch","wert":"on","dienst":"switch.turn_off","erreichbar":true},
          {"entity_id":"select.robert_wasser","name":"Wasserdurchfluss","art":"select","wert":"medium","dienst":"select.select_option","erreichbar":false,
           "optionen":[{"wert":"low","text":"Wenig"},{"wert":"medium","text":"Mittel"}]}]}"""

    @Before
    fun paired() {
        ServerStore.clear(ctx())
        StartDevices.clear(ctx())
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    private fun open(card: String): HomeActivity {
        StartDevices.save(ctx(), favorites(card))
        return Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get().also { ShadowLooper.idleMainLooper() }
    }

    /** The screen's own read went to a port nothing listens on; then Homes answers again, so a tap is not greyed. */
    private fun reachable() {
        val until = System.currentTimeMillis() + 10_000
        while (Verbindung.zustand(ctx()) != Zustand.BOX_WEG && System.currentTimeMillis() < until) Thread.sleep(20)
        Verbindung.ergebnis(ctx(), null, 200)
        ShadowLooper.idleMainLooper()
    }

    private fun words(tile: View): String? = tile.findViewById<TextView>(R.id.row_room).takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    private fun calls(a: HomeActivity) = shadowOf(a.application).broadcastIntents.filter { it.action == WidgetActionReceiver.ACTION_TAP }

    private fun <T : View> all(v: View, type: Class<T>): List<T> =
        (if (type.isInstance(v)) listOf(type.cast(v)!!) else emptyList()) +
            (if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it), type) } else emptyList())

    private fun texts(d: BottomSheetDialog) = all(d.window!!.decorView, TextView::class.java).map { it.text.toString() }

    /** The card's "sauger": the tile's buttons as Homes names them by its state; none out of reach. */
    @Test
    fun theCardCarriesItsButtons() {
        val c = ApiClient.parseFavorites(favorites(robert("docked", "lädt · 46 %", *docked)))!!.single()
        assertEquals(docked.toList(), c.saugerKnoepfe)
        assertEquals(listOf(R.string.sauger_saugen, R.string.sauger_zur_station), GeraetWorte.knoepfe(c).map { it.label })
        assertEquals(listOf(R.string.sauger_startet, R.string.sauger_kommt_heim), GeraetWorte.knoepfe(c).map { it.laeuft })
        val weg = ApiClient.parseFavorites(favorites(robert("unavailable", "nicht erreichbar")))!!.single()
        assertTrue(weg.saugerKnoepfe.isEmpty())
        assertTrue(GeraetWorte.knoepfe(weg).isEmpty())
        assertEquals(
            "a service Homes does not name for the tile is no button",
            listOf("vacuum.pause"),
            GeraetWorte.knoepfe(c.copy(saugerKnoepfe = listOf("vacuum.send_command", "vacuum.locate", "vacuum.pause"))).map { it.service },
        )
        assertTrue("a lamp is no vacuum", GeraetWorte.knoepfe(Card("light.x", "x", "light", null, "on", null, saugerKnoepfe = docked.toList())).isEmpty())
    }

    /** `/napi/geraet`'s reply, every part the sheet shows. */
    @Test
    fun theSheetParsesAsHomesSendsIt() {
        val g = ApiClient.parseGeraet(blatt)!!
        assertEquals("Robert", g.card.name)
        assertEquals(listOf("automation.morgens", "automation.akku", "automation.urlaub"), g.automationen.map { it.entityId })
        assertEquals(1765699200000L, g.automationen[0].zuletztMs)
        assertNull(g.automationen[1].zuletztMs)
        assertTrue(g.automationen[2].weg)
        val s = g.sauger!!
        assertEquals(listOf("Filter" to true, "Hauptbürste" to false), s.pflege.map { it.name to it.bald })
        assertEquals("12,5 m²", s.flaecheText)
        assertEquals("fertig", s.letzteWie)
        assertEquals("/raeume/vacuum.robert#karte", s.karteSeite)
        assertNull("no card is no answer", ApiClient.parseGeraet("""{"ok":false,"error":"x"}"""))
        assertNull(ApiClient.parseGeraet("<html>"))
        val lampe = ApiClient.parseGeraet("""{"ok":true,"card":{"entity_id":"light.k","name":"K","domain":"light","state":"on"},"automationen":[],"automationen_fehlt":"sagt nicht"}""")!!
        assertNull(lampe.sauger)
        assertEquals("sagt nicht", lampe.automationenFehlt)
    }

    @Test
    fun whenIsSaidAsHomesSaysIt() {
        val z = java.util.TimeZone.getTimeZone("Europe/Berlin")
        val now = 1765789200000L // 2025-12-15 10:00 in Berlin
        assertEquals("heute 10:00", GeraetWorte.wann(now, now, z))
        assertEquals("gestern 09:00", GeraetWorte.wann(now - 25 * 3_600_000L, now, z))
        assertEquals("13.12., 10:00", GeraetWorte.wann(now - 48 * 3_600_000L, now, z))
    }

    private fun knoepfe(tile: View): List<ImageButton> =
        tile.findViewById<ViewGroup>(R.id.row_controls).takeIf { it.visibility == View.VISIBLE }?.let { all(it, ImageButton::class.java) } ?: emptyList()

    /**
     * The tile's pill (owner 2026-12-16: „Die Karte hier sollte Knöpfe haben damit man sieht was man auslöst.“):
     * docked, paused, idle or stuck ▶ Saugen and ⌂ Zur Station, cleaning ❚❚ Pause and ⌂ Zur Station, on its way
     * home ❚❚ alone, out of reach none; each a picture named for a screen reader.
     */
    @Test
    fun itsPillHasWhatItCanDoNext() {
        for ((state, sends) in listOf(
            "docked" to listOf("Saugen", "Zur Station"),
            "paused" to listOf("Saugen", "Zur Station"),
            "error" to listOf("Saugen", "Zur Station"),
            "cleaning" to listOf("Pause", "Zur Station"),
            "returning" to listOf("Pause"),
        )) {
            val knoepfe = mapOf("Saugen" to "vacuum.start", "Pause" to "vacuum.pause", "Zur Station" to "vacuum.return_to_base")
            val a = open(robert(state, "x", *sends.map { knoepfe.getValue(it) }.toTypedArray()))
            val tile = Kacheln.of(a).single()
            assertEquals(state, sends.map { "Robert: $it" }, knoepfe(tile).map { it.contentDescription.toString() })
            a.finish()
        }
        val weg = Kacheln.of(open(robert("unavailable", "nicht erreichbar"))).single()
        assertTrue("out of reach: no button", knoepfe(weg).isEmpty())
        assertEquals("nicht erreichbar", words(weg))
    }

    /** One press: the state, the button, the service it calls, the tile's words at once. */
    private data class Druck(val state: String, val button: String, val service: String, val says: String)

    /** A button calls its own service at once, one call through the device receiver, and the tile says what runs. */
    @Test
    fun aButtonCallsItsServiceAndSaysSoAtOnce() {
        for (d in listOf(
            Druck("docked", "Robert: Saugen", "vacuum.start", "startet …"),
            Druck("cleaning", "Robert: Pause", "vacuum.pause", "hält an …"),
            Druck("cleaning", "Robert: Zur Station", "vacuum.return_to_base", "fährt heim …"),
        )) {
            val a = open(robert(d.state, "x", *(if (d.state == "docked") docked else arrayOf("vacuum.pause", "vacuum.return_to_base"))))
            reachable()
            val tile = Kacheln.of(a).single()
            shadowOf(a.application).clearBroadcastIntents()
            knoepfe(tile).single { it.contentDescription == d.button }.performClick()
            ShadowLooper.idleMainLooper()
            val one = calls(a).single()
            assertEquals("vacuum.robert", one.getStringExtra(WidgetActionReceiver.EXTRA_ENTITY))
            assertEquals(d.service, one.getStringExtra(WidgetActionReceiver.EXTRA_SERVICE))
            assertEquals(d.button, d.says, words(tile))
            a.finish()
        }
    }

    /** A tap on the tile itself starts nothing: it opens the sheet, as a long press does. */
    @Test
    fun aTapOnTheTileOpensItsSheet() {
        for (card in listOf(robert("docked", "lädt · 46 %", *docked), robert("unavailable", "nicht erreichbar"))) {
            val a = open(card)
            reachable()
            shadowOf(a.application).clearBroadcastIntents()
            Kacheln.of(a).single().performClick()
            ShadowLooper.idleMainLooper()
            assertTrue("no call", calls(a).isEmpty())
            val d = ShadowDialog.getLatestDialog() as BottomSheetDialog
            assertTrue(d.isShowing)
            assertTrue(texts(d).contains("Robert"))
            d.dismiss()
            a.finish()
        }
    }

    /**
     * Owner 2026-12-16: „wenn er saugt ist er aktiv also farblich gehighlighted“. Cleaning and on its way home it
     * wears the lamps' „on“ colour and the tile its wash; docked, paused and idle stay quiet; stuck is red, as a
     * jammed lock; out of reach faint.
     */
    @Test
    fun atWorkItIsHighlighted() {
        fun card(state: String) = Card("vacuum.robert", "Robert", "vacuum", null, state, null)
        for ((state, ton) in listOf(
            "cleaning" to DeviceLook.Ton.WARN, "returning" to DeviceLook.Ton.WARN,
            "docked" to DeviceLook.Ton.MUTED, "paused" to DeviceLook.Ton.MUTED, "idle" to DeviceLook.Ton.MUTED,
            "error" to DeviceLook.Ton.BAD, "unavailable" to DeviceLook.Ton.FAINT,
        )) {
            assertEquals(state, ton, DeviceLook.tint("vacuum", null, card(state)))
        }
        for ((state, washed) in listOf("cleaning" to true, "returning" to true, "docked" to false, "paused" to false, "error" to true)) {
            val a = open(robert(state, "x", "vacuum.pause"))
            // drawn while the screen's first read failed (greyed): drawn again now that Homes answers; a second read of
            // the start that fails late greys it once more (red on CI twice, 2026-12-22), so until it holds
            var mal = 0
            do {
                reachable()
                HomeActivity::class.java.getDeclaredMethod("renderDevices").apply { isAccessible = true }.invoke(a)
                ShadowLooper.idleMainLooper()
            } while (Verbindung.zustand(ctx()) == Zustand.BOX_WEG && mal++ < 5)
            val v = Kacheln.of(a).single()
            val tile = a.getColor(R.color.gestaltung_card) // the screen's own theme, not the application's
            val now = v.backgroundTintList!!.defaultColor
            assertEquals("$state: tint ${Integer.toHexString(now)}, tile ${Integer.toHexString(tile)}", washed, now != tile)
            a.finish()
        }
    }

    /** A long press opens its sheet, not the browser: its name, and „lädt …“ until Homes answers. */
    @Test
    fun aLongPressOpensItsSheet() {
        val a = open(robert("docked", "lädt · 46 %", *docked))
        Kacheln.of(a).single().performLongClick()
        ShadowLooper.idleMainLooper()
        val d = ShadowDialog.getLatestDialog() as BottomSheetDialog
        assertTrue(d.isShowing)
        assertTrue(texts(d).contains("Robert"))
        assertNull("no page opened", shadowOf(a).nextStartedActivity)
    }

    /** A sheet whose reader answers as Homes does, and whose switch calls answer [ok]. */
    private fun sheet(
        g: Geraet?,
        ok: Boolean = true,
        sent: MutableList<String> = mutableListOf(),
        switched: MutableList<String> = mutableListOf(),
        gefahren: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf()),
        gefragt: MutableList<String> = mutableListOf(),
        wirft: Exception? = null,
        karte: (String, String) -> ApiClient.Karte = { _, _ -> ApiClient.Karte.Fehlt },
    ): BottomSheetDialog {
        val a = open(robert("docked", "lädt · 46 %", *docked))
        val card = ApiClient.parseFavorites(favorites(robert("docked", "lädt · 46 %", *docked)))!!.single()
        val read = CountDownLatch(1)
        var jetzt = g // what Homes says now: a switch done changes it, as Home Assistant would
        val b = GeraetBlatt(a, card, { sent += it }, {}, { jetzt.also { read.countDown() } }, { id, s ->
            switched += "$id $s"
            if (ok) {
                jetzt = jetzt?.let { x ->
                    x.copy(
                        automationen = x.automationen.map { if (it.entityId == id) it.copy(an = s.endsWith("turn_on")) else it },
                        einstellungen = x.einstellungen.map { if (it.entityId == id) it.nun(if (s.endsWith("turn_on")) "on" else "off") else it },
                    )
                }
            }
            ok
        }, { id, service, data ->
            gefahren += service + " " + data.toString()
            wirft?.let { throw it }
            if (ok) {
                val neu = data.optString("fan_speed", data.optString("option", data.opt("value")?.toString() ?: ""))
                jetzt = jetzt?.let { x -> x.copy(einstellungen = x.einstellungen.map { if (it.entityId == id && neu.isNotEmpty()) it.nun(neu) else it }) }
            }
            ok
        })
        b.karteHolen = karte
        b.fragen = { titel, frage, ja -> gefragt += "$titel: $frage"; ja() } // the dialog's yes
        b.show()
        assertTrue(read.await(5, TimeUnit.SECONDS))
        settle()
        return b.dialog
    }

    private fun settle() {
        repeat(20) {
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
        }
    }

    /** Jetzt, the four buttons, this run, the care bars with „bald tauschen“, the last run, the map on Homes, the automations. */
    @Test
    fun theSheetShowsWhatThePageShows() {
        val d = sheet(ApiClient.parseGeraet(blatt))
        val t = texts(d)
        for (w in listOf("Robert", "lädt · 46 %", "Saugen", "Pause", "Zur Station", "Finden", "12,5 m²", "Fläche dieser Reinigung", "23 min", "nicht angebracht", "Pflege",
            "Filter · 12 % · bald tauschen", "Hauptbürste · 63 %", "Letzte Reinigung", "Karte ansehen", "Automationen mit diesem Gerät",
            "Robert saugt werktags um 9", "Robert heim", "ausgeschaltet · noch nie gelaufen", "Urlaub", "nicht erreichbar", "Fertig")) {
            assertTrue("„$w“ in $t", t.contains(w))
        }
        val bars = all(d.window!!.decorView, LinearProgressIndicator::class.java)
        assertEquals(listOf(12, 63), bars.map { it.progress })
        assertEquals("Filter: 12 %", bars[0].contentDescription)
        val autos = all(d.window!!.decorView, SwitchCompat::class.java).map { it.contentDescription.toString() }.filter { it != "Teppich-Boost" } // that one is a setting
        assertEquals("the unreachable automation has no switch", listOf("Robert saugt werktags um 9", "Robert heim"), autos)
    }

    /** A button answers at once: its words say what runs, the others wait; one call. */
    @Test
    fun aButtonSaysWhatRunsAtOnce() {
        val sent = mutableListOf<String>()
        val d = sheet(ApiClient.parseGeraet(blatt), sent = sent)
        all(d.window!!.decorView, Button::class.java).single { it.text == "Finden" }.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("vacuum.locate"), sent)
        val buttons = all(d.window!!.decorView, Button::class.java)
        assertNotNull(buttons.singleOrNull { it.text == "piept …" && !it.isEnabled })
        assertFalse(buttons.single { it.text == "Saugen" }.isEnabled)
    }

    /** An automation's switch: „schaltet …“, then done (it stays); refused, it goes back and the sheet says why. */
    @Test
    fun anAutomationsSwitchAnswersAndGoesBackOnARefusal() {
        val switched = mutableListOf<String>()
        val d = sheet(ApiClient.parseGeraet(blatt), ok = true, switched = switched)
        all(d.window!!.decorView, SwitchCompat::class.java).single { it.contentDescription == "Robert heim" }.performClick()
        settle()
        assertEquals(listOf("automation.akku automation.turn_on"), switched)
        assertTrue(all(d.window!!.decorView, SwitchCompat::class.java).single { it.contentDescription == "Robert heim" }.isChecked)

        val nein = mutableListOf<String>()
        val d2 = sheet(ApiClient.parseGeraet(blatt), ok = false, switched = nein)
        all(d2.window!!.decorView, SwitchCompat::class.java).single { it.contentDescription == "Robert saugt werktags um 9" }.performClick()
        settle()
        assertEquals(listOf("automation.morgens automation.turn_off"), nein)
        assertTrue("back on", all(d2.window!!.decorView, SwitchCompat::class.java).single { it.contentDescription == "Robert saugt werktags um 9" }.isChecked)
        assertTrue(texts(d2).any { it.startsWith("„Robert saugt werktags um 9“ ließ sich nicht schalten.") })
    }

    /**
     * „Gewechselt“ (owner 2026-12-16): a part with a type has it, one without none; a tap asks Homes' question
     * once, its yes sends resetLifeSpan with the type through /napi/ha/call, „setzt zurück …“ meanwhile;
     * done, the part says it is set to 100 % shortly and has no button until Homes shows it so.
     */
    @Test
    fun aCarePartIsPutInNew() {
        val g = ApiClient.parseGeraet(blatt)!!
        assertEquals(listOf("heap", null), g.sauger!!.pflege.map { it.typ })
        assertEquals("Neuen Filter eingesetzt? Robert zählt dann wieder ab 100 %.", g.sauger!!.pflege[0].frage)
        val gefahren = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gefragt = mutableListOf<String>()
        val d = sheet(g, gefahren = gefahren, gefragt = gefragt)
        val knoepfe = all(d.window!!.decorView, Button::class.java).filter { it.text == "Gewechselt" }
        assertEquals("only the part with a type", listOf("Filter: Gewechselt"), knoepfe.map { it.contentDescription.toString() })
        knoepfe.single().performClick()
        assertEquals(listOf("Filter: Neuen Filter eingesetzt? Robert zählt dann wieder ab 100 %."), gefragt)
        assertNotNull(all(d.window!!.decorView, Button::class.java).singleOrNull { it.text == "setzt zurück …" && !it.isEnabled })
        settle()
        assertEquals(listOf("""vacuum.send_command {"command":"resetLifeSpan","params":{"type":"heap"}}"""), gefahren.toList())
        val t = texts(d)
        assertTrue(t.toString(), t.contains("Filter · gewechselt"))
        assertTrue(t.contains("Wird gleich auf 100 % gesetzt: Robert zeigt es an, sobald er seinen Stand das nächste Mal meldet."))
        assertFalse(t.contains("Filter · 12 % · bald tauschen"))
        assertTrue(all(d.window!!.decorView, Button::class.java).none { it.text == "Gewechselt" })
    }

    /** Refused, or Homes too slow: a sentence under the bars, the part as it was, its button again. */
    @Test
    fun aCarePartRefusedOrTooSlowIsSaid() {
        for ((ok, wirft, satz) in listOf(
            Triple(false, null, "Das hat nicht geklappt: Homes oder Home Assistant hat den Befehl nicht angenommen, Robert zählt weiter wie bisher."),
            Triple(true, java.net.SocketTimeoutException("timeout"), "Homes hat nicht rechtzeitig geantwortet. Ob Robert wieder ab 100 % zählt, ist nicht sicher"),
        )) {
            val d = sheet(ApiClient.parseGeraet(blatt), ok = ok, wirft = wirft)
            all(d.window!!.decorView, Button::class.java).single { it.text == "Gewechselt" }.performClick()
            settle()
            val t = texts(d)
            assertTrue(t.toString(), t.any { it.startsWith(satz) })
            assertTrue(t.contains("Filter · 12 % · bald tauschen"))
            assertTrue(all(d.window!!.decorView, Button::class.java).single { it.text == "Gewechselt" }.isEnabled)
        }
    }

    /** Out of reach: the bars, no „Gewechselt“. */
    @Test
    fun noCarePartResetOutOfReach() {
        val weg = ApiClient.parseGeraet(blatt.replace("\"erreichbar\":true", "\"erreichbar\":false"))!!
        val d = sheet(weg)
        assertTrue(texts(d).contains("Filter · 12 % · bald tauschen"))
        assertTrue(all(d.window!!.decorView, Button::class.java).none { it.text == "Gewechselt" })
    }

    /** Homes not answering: a sentence and the way to the page on Homes, never an empty sheet. */
    @Test
    fun homesNotAnsweringIsSaid() {
        val t = texts(sheet(null))
        assertTrue(t.toString(), t.contains("Homes antwortet gerade nicht. Die Seite des Geräts zeigt es dir auf Homes."))
        assertTrue(t.contains("Auf Homes öffnen"))
    }

    /** „Nur einen Raum saugen“: a button per mapped room, which says „startet …“ and sends clean_area with its area. */
    @Test
    fun oneRoomOnly() {
        val g = ApiClient.parseGeraet(blatt)!!
        assertEquals(listOf("kueche", "flur"), g.sauger!!.raeume.map { it.areaId })
        assertTrue(g.sauger!!.kannRaeume)
        assertEquals("/hauskarte", g.sauger!!.hauskarte)
        val sent = mutableListOf<String>()
        val d = sheet(g, sent = sent)
        assertTrue(texts(d).contains("Hauskarte"))
        val kueche = all(d.window!!.decorView, Button::class.java).single { it.text == "Nur Küche saugen" }
        kueche.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("vacuum.clean_area#kueche"), sent)
        assertTrue(texts(d).contains("startet …"))
        assertFalse(all(d.window!!.decorView, Button::class.java).single { it.text == "Nur Flur saugen" }.isEnabled)
    }

    /** No CLEAN_AREA: the sheet says he always cleans everything; none mapped yet: where to map them. */
    @Test
    fun noRoomsSaysWhy() {
        val ohne = ApiClient.parseGeraet(blatt.replace("\"kann_raeume\":true", "\"kann_raeume\":false"))!!
        assertTrue(texts(sheet(ohne)).contains("Einzelne Räume kann Home Assistant mit Robert nicht saugen lassen: er saugt immer die ganze Wohnung."))
        val leer = ApiClient.parseGeraet(blatt.replace(Regex("\"raeume\":\\[[^\\]]*\\]"), "\"raeume\":[]"))!!
        assertTrue(texts(sheet(leer)).any { it.startsWith("Die Räume, die Robert kennt, sind noch keinem Raum im Haus zugeordnet.") })
    }

    /** The joystick on the sheet: a finger down on ▲ drives forward at once; up, it stops. */
    @Test
    fun theSheetsJoystickDrives() {
        val gefahren = java.util.Collections.synchronizedList(mutableListOf<String>())
        val d = sheet(ApiClient.parseGeraet(blatt), gefahren = gefahren)
        val vor = all(d.window!!.decorView, Button::class.java).single { it.contentDescription == "Vorwärts" }
        val t0 = android.os.SystemClock.uptimeMillis()
        vor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, 1f, 1f, 0))
        assertTrue(texts(d).contains("fährt vorwärts …"))
        vor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 10, android.view.MotionEvent.ACTION_UP, 1f, 1f, 0))
        assertTrue(texts(d).contains("hält an …"))
        settle()
        val acts = gefahren.toList()
        assertTrue(acts.toString(), acts.first().startsWith("vacuum.send_command ") && acts.first().contains("\"act\":\"forward\"") && acts.first().contains("\"command\":\"move\""))
        assertTrue(acts.toString(), acts.last().contains("\"act\":\"stop\""))
    }

    private fun fahrer(ok: Boolean, gesagt: MutableList<String>, gerufen: MutableList<String>) = GeraetFahren(
        { _, data -> gerufen += data.getJSONObject("params").getString("act"); ok },
        { t, bad -> gesagt += (if (bad) "!" else "") + t },
        GeraetFahren.Worte(mapOf("forward" to "fährt vorwärts …"), "hält an …", "steht", "nimmt nichts an"),
    )

    private fun warte(gerufen: List<String>, n: Int) {
        val until = System.currentTimeMillis() + 5_000
        while (gerufen.size < n && System.currentTimeMillis() < until) Thread.sleep(10)
        ShadowLooper.idleMainLooper()
    }

    /** Held: the act at once and every 250 ms; let go: stop at once and again 300 ms later, „hält an …“ until it settled, then „steht“. */
    @Test
    fun heldItRepeatsLetGoItStopsTwice() {
        val gesagt = mutableListOf<String>()
        val gerufen = java.util.Collections.synchronizedList(mutableListOf<String>())
        val f = fahrer(true, gesagt, gerufen)
        f.druecken("forward")
        ShadowLooper.idleMainLooper(GeraetFahren.WIEDER_MS * 2, TimeUnit.MILLISECONDS)
        warte(gerufen, 3)
        assertEquals(listOf("forward", "forward", "forward"), gerufen.toList())
        f.loslassen()
        assertNull(f.act)
        warte(gerufen, 4)
        assertEquals("stop at once", "stop", gerufen.last())
        ShadowLooper.idleMainLooper(GeraetFahren.NOCHMAL_MS, TimeUnit.MILLISECONDS)
        warte(gerufen, 5)
        assertEquals(listOf("forward", "forward", "forward", "stop", "stop"), gerufen.toList())
        assertEquals(listOf("fährt vorwärts …", "hält an …"), gesagt)
        ShadowLooper.idleMainLooper(GeraetFahren.SETZT_MS, TimeUnit.MILLISECONDS)
        assertEquals("steht", gesagt.last())
        assertEquals("no more after stop", 5, gerufen.size)
    }

    /** A refusal ends the repeats and is said; letting go then still sends stop. */
    @Test
    fun aRefusalEndsTheRepeats() {
        val gesagt = mutableListOf<String>()
        val gerufen = java.util.Collections.synchronizedList(mutableListOf<String>())
        val f = fahrer(false, gesagt, gerufen)
        f.druecken("forward")
        warte(gerufen, 1)
        settleLooper()
        assertNull("no longer held", f.act)
        assertEquals("!nimmt nichts an", gesagt.last())
        ShadowLooper.idleMainLooper(GeraetFahren.WIEDER_MS * 3, TimeUnit.MILLISECONDS)
        Thread.sleep(100)
        assertEquals("no repeats after the refusal", listOf("forward"), gerufen.toList())
        f.loslassen(immer = true)
        warte(gerufen, 2)
        assertEquals("stop", gerufen.last())
    }

    private fun settleLooper() = repeat(10) {
        Thread.sleep(10)
        ShadowLooper.idleMainLooper()
    }

    /** „Einstellungen“ (owner 2026-12-16): read as Homes sends them; the current chip marked, one out of reach said. */
    @Test
    fun theSettingsAreShown() {
        val g = ApiClient.parseGeraet(blatt)!!
        assertEquals(listOf("saugkraft", "number", "switch", "select"), g.einstellungen.map { it.art })
        assertEquals(4.0, g.einstellungen[1].max, 0.0)
        val d = sheet(g)
        val t = texts(d)
        for (w in listOf("Einstellungen", "Saugkraft", "✓ Normal", "Leise", "Stark", "Reinigungsdurchgänge", "Setzen", "Teppich-Boost", "an", "Wasserdurchfluss", "nicht erreichbar")) {
            assertTrue("„$w“ in $t", t.contains(w))
        }
        assertFalse("out of reach: no chips", t.contains("Wenig"))
    }

    /** A chip sets it with its value, „stellt …“ meanwhile; the switch calls its service; done, the new one is marked. */
    @Test
    fun aChipAndASwitchSetIt() {
        val gefahren = java.util.Collections.synchronizedList(mutableListOf<String>())
        val switched = mutableListOf<String>()
        val d = sheet(ApiClient.parseGeraet(blatt), gefahren = gefahren, switched = switched)
        all(d.window!!.decorView, Button::class.java).single { it.text == "Stark" }.performClick()
        assertTrue(texts(d).contains("stellt …"))
        settle()
        assertTrue(gefahren.toString(), gefahren.any { it == "vacuum.set_fan_speed {\"fan_speed\":\"max\"}" })
        assertTrue(texts(d).toString(), texts(d).contains("✓ Stark"))
        all(d.window!!.decorView, SwitchCompat::class.java).single { it.contentDescription == "Teppich-Boost" }.performClick()
        settle()
        assertTrue(switched.toString(), switched.contains("switch.robert_boost switch.turn_off"))
    }

    /** A number outside its range is said and nothing is sent; Homes refusing is said and nothing moves. */
    @Test
    fun aWrongNumberOrARefusalIsSaid() {
        val gefahren = java.util.Collections.synchronizedList(mutableListOf<String>())
        val d = sheet(ApiClient.parseGeraet(blatt), gefahren = gefahren)
        all(d.window!!.decorView, android.widget.EditText::class.java).single { it.contentDescription == "Reinigungsdurchgänge" }.setText("9")
        all(d.window!!.decorView, Button::class.java).single { it.text == "Setzen" }.performClick()
        settle()
        assertTrue(texts(d).contains("„Reinigungsdurchgänge“: bitte eine Zahl von 1 bis 4."))
        assertTrue(gefahren.isEmpty())

        val d2 = sheet(ApiClient.parseGeraet(blatt), ok = false)
        all(d2.window!!.decorView, Button::class.java).single { it.text == "Leise" }.performClick()
        settle()
        assertTrue(texts(d2).contains("„Saugkraft“ ließ sich nicht einstellen. Home Assistant hat es nicht angenommen; versuch es gleich noch einmal."))
        assertTrue(texts(d2).contains("✓ Normal"))
    }

    // --- the map in the sheet (owner 2026-12-16: „In der App gibt es keine Karte? Also für Robert“) -------------

    private val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 80"><rect width="120" height="80" fill="#ccc"/></svg>"""

    private fun mitStand(stand: String, state: String = "docked") = ApiClient.parseGeraet(
        blatt.replace("karte?entity_id=vacuum.robert\"", "karte?entity_id=vacuum.robert&v=$stand\"").replace("\"state\":\"docked\"", "\"state\":\"$state\""),
    )!!

    private fun karteAnsicht(d: BottomSheetDialog): View? =
        all(d.window!!.decorView, View::class.java).firstOrNull { it.contentDescription == "Karte von Robert" }

    /** Homes' path carries the picture's v; an older Homes without it is "", a path that is not the map's none. */
    @Test
    fun theMapsStandIsReadFromHomesPath() {
        assertEquals("2026-12-16T09:12:00+00:00", ApiClient.kartenStand("/napi/geraet/karte?entity_id=vacuum.robert&v=2026-12-16T09%3A12%3A00%2B00%3A00"))
        assertEquals("", ApiClient.kartenStand("/napi/geraet/karte?entity_id=vacuum.robert"))
        assertNull(ApiClient.kartenStand("/napi/geraet?entity_id=vacuum.robert&v=x"))
        assertNull(ApiClient.kartenStand("https://elsewhere.example/napi/geraet/karte?v=x"))
        assertEquals("s1", mitStand("s1").sauger!!.karteStand)
        assertNull(ApiClient.parseGeraet(blatt.replace(Regex("\"karte\":\"[^\"]*\","), ""))!!.sauger!!.karteStand)
    }

    /** The SVG inline, full width, loaded once with its stand; no „Karte ansehen“ then; a tap opens it full-screen. */
    @Test
    fun theMapIsDrawnInTheSheet() {
        val geholt = java.util.Collections.synchronizedList(mutableListOf<String>())
        val d = sheet(mitStand("s1"), karte = { id, v -> geholt += "$id $v"; ApiClient.Karte.Bild(svg.toByteArray(), "image/svg+xml") })
        settle()
        assertEquals(listOf("vacuum.robert s1"), geholt)
        val k = karteAnsicht(d)
        assertNotNull("the map is in the sheet: ${texts(d)}", k)
        assertTrue("an SVG is drawn by the offline WebView", all(k!!, android.webkit.WebView::class.java).isNotEmpty())
        assertFalse(texts(d).contains("Karte ansehen"))
        assertFalse(texts(d).contains("Karte wird geladen …"))
        assertTrue("Hauskarte stays", texts(d).contains("Hauskarte"))
        k.performClick()
        ShadowLooper.idleMainLooper()
        assertTrue("full-screen to zoom", ShadowDialog.getLatestDialog() !== d && ShadowDialog.getLatestDialog().isShowing)
    }

    /** A PNG is a picture as well. */
    @Test
    fun aPngMapIsAPicture() {
        val bmp = android.graphics.Bitmap.createBitmap(40, 20, android.graphics.Bitmap.Config.ARGB_8888)
        val png = java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val d = sheet(mitStand("s1"), karte = { _, _ -> ApiClient.Karte.Bild(png, "image/png") })
        settle()
        assertTrue(karteAnsicht(d) is android.widget.ImageView)
    }

    /** While it loads it says so; failed, a sentence and the map on Homes; none at Homes, „noch keine Karte“. */
    @Test
    fun theMapsStatesAreSaid() {
        val los = CountDownLatch(1)
        val d = sheet(mitStand("s1"), karte = { _, _ -> los.await(5, TimeUnit.SECONDS); ApiClient.Karte.Fehlt })
        assertTrue(texts(d).contains("Karte wird geladen …"))
        los.countDown()
        settle()
        assertTrue(texts(d).toString(), texts(d).contains("Die Karte kam gerade nicht an; die App versucht es beim nächsten Mal wieder. Auf Homes kannst du sie dir jetzt ansehen."))
        assertTrue(texts(d).contains("Karte ansehen"))
        assertFalse(texts(d).contains("Karte wird geladen …"))
        val keine = texts(sheet(mitStand("s1"), karte = { _, _ -> ApiClient.Karte.Keine }).also { settle() })
        assertTrue(keine.toString(), keine.contains("Robert hat noch keine Karte: sie entsteht bei der ersten Reinigung."))
        var gefragt = false
        val ohne = texts(sheet(ApiClient.parseGeraet(blatt.replace(Regex("\"karte\":\"[^\"]*\","), "")), karte = { _, _ -> gefragt = true; ApiClient.Karte.Keine }))
        assertTrue(ohne.contains("Robert hat noch keine Karte: sie entsteht bei der ersten Reinigung."))
        assertFalse("no map, no request", gefragt)
    }

    /** A reader that says [stand] in turn, counted; the sheet open on it. */
    private fun fahrend(state: String, vararg stand: String, geholt: MutableList<String>, gelesen: java.util.concurrent.atomic.AtomicInteger): BottomSheetDialog {
        val a = open(robert(state, "saugt", *docked))
        val card = ApiClient.parseFavorites(favorites(robert(state, "saugt", *docked)))!!.single()
        val b = GeraetBlatt(a, card, {}, {}, { mitStand(stand[minOf(gelesen.getAndIncrement(), stand.size - 1)], state) }, { _, _ -> true }, { _, _, _ -> true })
        b.karteHolen = { id, v ->
            geholt += "$id $v"
            ApiClient.Karte.Bild(svg.toByteArray(), "image/svg+xml")
        }
        b.show()
        settle()
        return b.dialog
    }

    /** Cleaning: every 5 s the sheet asks Homes, and loads the map again only when its path changed. */
    @Test
    fun whileHeCleansTheMapFollows() {
        val geholt = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gelesen = java.util.concurrent.atomic.AtomicInteger()
        val d = fahrend("cleaning", "s1", "s1", "s2", geholt = geholt, gelesen = gelesen)
        assertEquals(listOf("vacuum.robert s1"), geholt)
        ShadowLooper.idleMainLooper(GeraetBlatt.KARTE_ALLE_MS, TimeUnit.MILLISECONDS)
        settle()
        assertEquals("read again after 5 s", 2, gelesen.get())
        assertEquals("the same path is not loaded again", listOf("vacuum.robert s1"), geholt)
        ShadowLooper.idleMainLooper(GeraetBlatt.KARTE_ALLE_MS, TimeUnit.MILLISECONDS)
        settle()
        assertEquals(listOf("vacuum.robert s1", "vacuum.robert s2"), geholt)
        assertNotNull(karteAnsicht(d))
        d.dismiss()
        val zu = gelesen.get()
        repeat(3) {
            ShadowLooper.idleMainLooper(GeraetBlatt.KARTE_ALLE_MS, TimeUnit.MILLISECONDS)
            settle()
        }
        assertTrue("closed, no more asking: ${gelesen.get()} after $zu", gelesen.get() <= zu + 1)
    }

    /** In the station nothing changes: the sheet does not keep asking. */
    @Test
    fun inTheStationTheSheetDoesNotPoll() {
        val geholt = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gelesen = java.util.concurrent.atomic.AtomicInteger()
        fahrend("docked", "s1", "s2", geholt = geholt, gelesen = gelesen)
        ShadowLooper.idleMainLooper(GeraetBlatt.KARTE_ALLE_MS * 3, TimeUnit.MILLISECONDS)
        settle()
        assertEquals(1, gelesen.get())
        assertEquals(listOf("vacuum.robert s1"), geholt)
    }

    /** Robert's card [vor] ms after his last report: Homes' `gemeldet_ms`, and `stumm_ab_ms` 15 minutes on. */
    private fun still(card: String, gemeldet: Long) =
        card.replace("\"flaeche_einheit\":\"m²\"}", "\"flaeche_einheit\":\"m²\",\"gemeldet_ms\":$gemeldet,\"stumm_ab_ms\":${gemeldet + 15 * 60_000L}}")

    /**
     * Owner 2026-12-17: Robert showed „lädt, 85 %“ while he stood in another room. Homes' card says when he last
     * reported and from when he counts as silent; silent — Homes said so, or that time passed on the phone's clock
     * for a card not read again — he has no button and says since when: the time today, the date before.
     */
    @Test
    fun aSilentRobotSaysSinceWhen() {
        val z = java.util.TimeZone.getTimeZone("Europe/Berlin")
        val now = 1765789200000L // 2025-12-15 10:00 in Berlin
        val antwortet = ApiClient.parseFavorites(favorites(still(robert("docked", "lädt · 85 %", *docked), now - 2 * 60_000L)))!!.single()
        assertEquals(now - 2 * 60_000L, antwortet.saugerGemeldetMs)
        assertEquals(now + 13 * 60_000L, antwortet.saugerStummAbMs)
        assertFalse(antwortet.saugerStumm)
        assertFalse(GeraetWorte.stumm(antwortet, now))
        assertEquals(docked.toList(), GeraetWorte.knoepfe(antwortet, now).map { it.service })
        assertEquals(13 * 60_000L, GeraetWorte.naechsteStille(listOf(antwortet), now))
        // not read again: at 10:13 the phone's clock turns him
        assertTrue(GeraetWorte.stumm(antwortet, now + 13 * 60_000L))
        assertTrue(GeraetWorte.knoepfe(antwortet, now + 13 * 60_000L).isEmpty())
        assertNull("silent already: nothing to wait for", GeraetWorte.naechsteStille(listOf(antwortet), now + 13 * 60_000L))
        assertEquals("keine Antwort seit 09:58", GeraetWorte.stummText(ctx(), antwortet, now + 13 * 60_000L, z))
        // Homes says so: no buttons, his words its own
        val stumm = ApiClient.parseFavorites(
            favorites("""{"entity_id":"vacuum.robert","name":"Robert","domain":"vacuum","state":"docked","text":"keine Antwort seit 09:20","wort":"keine Antwort seit 09:20","sauger":{"stumm":true,"gemeldet_ms":${now - 40 * 60_000L},"stumm_ab_ms":${now - 25 * 60_000L}}}"""),
        )!!.single()
        assertTrue(stumm.saugerStumm)
        assertTrue(GeraetWorte.stumm(stumm, now))
        assertEquals("keine Antwort seit 09:20", GeraetWorte.stummText(ctx(), stumm, now, z))
        assertEquals("since yesterday: the date", "keine Antwort seit 15.12.", GeraetWorte.stummText(ctx(), stumm, now + 24 * 3_600_000L, z))
        assertEquals("15.12.", GeraetWorte.seit(now, now + 3 * 24 * 3_600_000L, z))
        // docked and full: no time to turn, and a lamp never
        val voll = antwortet.copy(saugerStummAbMs = null)
        assertFalse(GeraetWorte.stumm(voll, now + 30 * 3_600_000L))
        assertNull(GeraetWorte.naechsteStille(listOf(voll), now))
        assertFalse(GeraetWorte.stumm(Card("light.x", "x", "light", null, "on", null, saugerStumm = true), now))
    }

    /** His tile, silent: his words since when, faint, no button; a tap still opens his sheet. */
    @Test
    fun aSilentTileHasNoButton() {
        val gemeldet = System.currentTimeMillis() - 40 * 60_000L
        val a = open(still(robert("docked", "lädt · 85 %", *docked), gemeldet))
        val tile = Kacheln.of(a).single()
        assertEquals("keine Antwort seit " + GeraetWorte.seit(gemeldet, System.currentTimeMillis()), words(tile))
        assertTrue(knoepfe(tile).isEmpty())
        a.finish()
        val b = open(still(robert("docked", "lädt · 85 %", *docked), System.currentTimeMillis()))
        assertEquals("answering: his state", "lädt · 85 %", words(Kacheln.of(b).single()))
        assertEquals(2, knoepfe(Kacheln.of(b).single()).size)
    }

    /** His sheet, silent: why, no button (not Finden), no joystick, no room, no setting, no stale area; his care parts stay. */
    @Test
    fun aSilentSheetSaysWhyAndHasNoButton() {
        val g = ApiClient.parseGeraet(blatt.replace(robert("docked", "lädt · 46 %", *docked), still(robert("docked", "lädt · 46 %", *docked), System.currentTimeMillis() - 40 * 60_000L)))!!
        assertTrue(GeraetWorte.stumm(g.card))
        val d = sheet(g)
        val t = texts(d)
        assertTrue(t.toString(), t.contains("Robert meldet sich nicht mehr: was hier steht, ist sein letzter Stand, nicht jetzt. Die Knöpfe gehen wieder, sobald er sich meldet."))
        assertTrue(t.toString(), t.any { it.startsWith("keine Antwort seit ") })
        assertTrue(t.contains("Filter · 12 % · bald tauschen"))
        for (w in listOf("Saugen", "Pause", "Zur Station", "Finden", "Gewechselt", "Saugkraft", "12,5 m²", "Nur Küche")) {
            assertFalse("„$w“ in $t", t.any { it == w || it.startsWith(w) })
        }
    }
}
