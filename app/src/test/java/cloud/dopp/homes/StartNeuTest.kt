package cloud.dopp.homes

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.sicherung.SicherungStore
import cloud.dopp.homes.ui.EinstellungenActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.Jetzt
import cloud.dopp.homes.ui.LizenzenActivity
import cloud.dopp.homes.ui.SicherungActivity
import cloud.dopp.homes.ui.StartDevices
import cloud.dopp.homes.ui.Telefon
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

/**
 * The start screen as the owner approved it (2026-11-27: „Sonst ein gutes
 * Konzept. Bitte umsetzen“): „Jetzt“ only while something wants attention,
 * the favourites ordered by it, every area a tile with „neu“ for one never
 * opened, „Dieses Telefon“ in one line and on its page; the device widget
 * atop „Deine Geräte“ (owner 2026-11-28, HomeScreenTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartNeuTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private val tag = 24L * 60 * 60 * 1000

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
        listOf("start_jetzt", "start_bereiche").forEach { ctx().getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    private fun karte(id: String, name: String, state: String?, text: String? = null, achtung: String? = null) =
        Card(id, name, "sensor", null, state, null, page = "/raeume/$id", text = text, achtung = achtung)

    // --- a tile held -------------------------------------------------------------------------

    /** Owner, 2026-12-24: „jede Kachel kann zu einem Icon werden, indem man es lange drückt … Das einmal unten erklärt wird.“ */
    @Test
    fun aTileHeldBecomesAnIconThatDoesWhatItDoes() {
        val manager = ctx().getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        KannStore.neu(ctx(), Bereiche.kann(Bereiche.START), "\"h\"")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.ueberblick_halten).visibility)
        with(Bereiche) { kacheln(a).first { it.name() == "Einkauf" } }.performLongClick()
        val icon = manager.pinnedShortcuts.single()
        assertEquals("Einkauf", icon.shortLabel)
        fun auf(i: android.content.Intent) = Robolectric.buildActivity(cloud.dopp.homes.ui.KachelActivity::class.java, i).create().get().let { a -> generateSequence { shadowOf(a).nextStartedActivity?.component?.className }.toList().reversed() to a.isFinishing }
        val i = icon.intent!!
        assertEquals("back leads to the home screen it came from", listOf(cloud.dopp.homes.einkauf.EinkaufActivity::class.java.name) to true, auf(i))
        KannStore.neu(ctx(), Bereiche.kann(emptyList()), "\"i\"")
        assertEquals("gone from the box: the start screen", listOf(HomeActivity::class.java.name), auf(i).first)
    }

    /** Owner, 2026-12-25: „Farbe je Bereich“; an icon put there before takes its colour once, and still opens the same. */
    @Test
    fun iconsOnTheHomeScreenTakeTheirColour() {
        val manager = ctx().getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        fun icon() = cloud.dopp.homes.ui.KachelIcon
        assertEquals(1, listOf("hoeren", "weiterhoeren", "musik-fuer-dich", "album/x").map { icon().farbe(it) }.toSet().size)
        assertEquals(6, listOf("hoeren", "gesehen", "dokumente", "einkauf", "kontakte", "energie").map { icon().farbe(it) }.toSet().size)
        KannStore.neu(ctx(), Bereiche.kann(Bereiche.START), "\"h\"")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        with(Bereiche) { kacheln(a).first { it.name() == "Einkauf" } }.performLongClick()
        val vorher = manager.pinnedShortcuts.single()
        ctx().getSharedPreferences("kachel", Context.MODE_PRIVATE).edit().clear().commit()
        icon().faerben(a)
        val nachher = manager.pinnedShortcuts.single()
        assertEquals(vorher.id to vorher.intent!!.dataString, nachher.id to nachher.intent!!.dataString)
        assertEquals("Einkauf", nachher.shortLabel)
        assertEquals(true, ctx().getSharedPreferences("kachel", Context.MODE_PRIVATE).getBoolean("farbig4", false))
    }

    /** Owner, 2026-12-26: „immer die gleichen Icons und Namen“; what was put there as „Zuhause“ becomes its tile. */
    @Test
    fun dateienIsCalledAsItsTileOnTheHomeScreenToo() {
        val manager = ctx().getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        KannStore.neu(ctx(), Bereiche.kann(Bereiche.START), "\"z\"")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val alt = android.content.pm.ShortcutInfo.Builder(ctx(), "zuhause").setShortLabel("Zuhause").setIntent(android.content.Intent(android.content.Intent.ACTION_VIEW)).build()
        manager.requestPinShortcut(alt, null)
        cloud.dopp.homes.ui.KachelIcon.anbieten(a, "netzlaufwerk")
        assertEquals("not a second time", listOf("zuhause"), manager.pinnedShortcuts.map { it.id })
        ctx().getSharedPreferences("kachel", Context.MODE_PRIVATE).edit().clear().commit()
        cloud.dopp.homes.ui.KachelIcon.faerben(a)
        assertEquals(listOf("Dateien" to "kachel:netzlaufwerk"), manager.pinnedShortcuts.map { it.shortLabel to it.intent!!.dataString })
    }

    /** Owner, 2026-12-24: „Eines das direkt in die aktuellen Wiedergaben geht. Und ein generelles … beide anbieten“. */
    @Test
    fun hoerenHeldOffersWhatPlaysAndTheWhole() {
        val manager = ctx().getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        KannStore.neu(ctx(), Bereiche.kann(Bereiche.START + Bereiche.bereich("podcasts", "Podcasts", "hoeren") + Bereiche.bereich("musik-fuer-dich", "Musik für dich", "hoeren")), "\"h\"")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        fun waehlen(n: Int) {
            with(Bereiche) { kacheln(a).first { it.name() == "Hören" } }.performLongClick()
            val d = org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById<android.view.ViewGroup>(R.id.musik_zeilen)
            assertEquals(listOf("Weiterhören", "Musik", "Hören", "Player mit Knöpfen"), (0 until d.childCount).map { d.getChildAt(it).findViewById<android.widget.TextView>(R.id.musik_titel).text.toString() })
            d.getChildAt(n).performClick()
        }
        (0..3).forEach(::waehlen)
        assertEquals(setOf("Weiterhören", "Musik", "Hören"), manager.pinnedShortcuts.map { it.shortLabel.toString() }.toSet())
        val i = manager.pinnedShortcuts.first { it.shortLabel == "Weiterhören" }.intent!!
        val auf = Robolectric.buildActivity(cloud.dopp.homes.ui.KachelActivity::class.java, i).create().get()
        // owner 2026-12-25: „Ein zurück per Geste verlässt dann sofort wieder die App.“
        assertEquals("back: „Hören“, then the home screen (owner 2026-12-28)", listOf("hoeren.player.HoerenActivity", "hoeren.player.SpielerActivity"), generateSequence { shadowOf(auf).nextStartedActivity }.map { it.component!!.className.removePrefix("cloud.dopp.homes.") }.toList().reversed())
    }

    /** Owner, 2026-12-24: „Dateien brauchen wir dann nicht mehr ausblenden. Damit das pattern einheitlich bleibt.“ */
    @Test
    fun filesStayATileAndHeldGiveTheirIcon() {
        cloud.dopp.homes.teilen.Tresor.schluessel = { javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        val manager = ctx().getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        KannStore.neu(ctx(), Bereiche.kann(Bereiche.START), "\"h\"")
        cloud.dopp.homes.laufwerk.Laufwerk.merken(ctx(), cloud.dopp.homes.laufwerk.Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        fun dateien() = with(Bereiche) { kacheln(Robolectric.buildActivity(HomeActivity::class.java).setup().get()).first { it.name() == "Dateien" } }
        dateien().performLongClick()
        assertEquals("kachel:netzlaufwerk" to "Dateien", manager.pinnedShortcuts.single().let { it.id to it.shortLabel })
        dateien() // still there
        cloud.dopp.homes.laufwerk.Laufwerk.ausschalten(ctx())
    }

    // --- „Jetzt“ and the fixed order ---------------------------------------------------------------

    /** Owner, 2026-12-26: „diese Reihenfolge sollte fix sein. Sonst klickt man schnell das falsche“. */
    @Test
    fun theDevicesKeepTheirOrderWhateverIsOn() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        fun reihe(flur: String, kueche: String, keller: String): List<Any?> {
            fun karte(id: String, wie: String): String {
                val achtung = if (wie == "unavailable") ",\"achtung\":\"nicht erreichbar\"" else ""
                return """{"entity_id":"light.$id","name":"$id","domain":"light","state":"$wie"$achtung}"""
            }
            StartDevices.save(ctx(), """{"ok":true,"favorites":[${karte("flur", flur)},${karte("kueche", kueche)},${karte("keller", keller)}]}""")
            val g = Robolectric.buildActivity(HomeActivity::class.java).setup().get().findViewById<android.view.ViewGroup>(R.id.devices_group)
            fun alle(v: android.view.View): List<Any?> = listOf(v.tag) + ((v as? android.view.ViewGroup)?.let { x -> (0 until x.childCount).flatMap { alle(x.getChildAt(it)) } }.orEmpty())
            return alle(g).filter { (it as? String)?.startsWith("light.") == true }.distinct()
        }
        val fest = listOf<Any?>("light.flur", "light.kueche", "light.keller")
        assertEquals(fest, reihe("off", "on", "off"))
        assertEquals(fest, reihe("off", "off", "unavailable"))
    }

    @Test
    fun whatWantsAttentionIsAHint() {
        val an = karte("light.kueche", "Küche", "on")
        val drucker = karte("sensor.drucker", "Drucker", "idle", "bereit · Papier leer · Schwarz 40 %", achtung = "Papier leer")
        val weg = karte("light.keller", "Keller", "unavailable", achtung = "nicht erreichbar")
        assertEquals("Drucker: Papier leer", Jetzt.geraet(drucker)?.text)
        assertEquals("Keller: nicht erreichbar", Jetzt.geraet(weg)?.text)
        assertNull("a printer printing wants nothing", Jetzt.geraet(karte("sensor.drucker", "Drucker", "printing", "druckt · Schwarz 42 %")))
        assertNull(
            "Homes decides: words that sound bad are no hint without its achtung",
            Jetzt.geraet(karte("sensor.drucker", "Drucker", "idle", "bereit · Papier leer · Schwarz 40 %")),
        )
        assertNull(Jetzt.geraet(an))
    }

    @Test
    fun aBackupQuietForMoreThanTwoDaysIsAHint() {
        val jetzt = 100 * tag
        assertNull(Jetzt.sicherung(Quelle.WHATSAPP, "WhatsApp", jetzt - tag, jetzt))
        assertNull("never sent: no hint", Jetzt.sicherung(Quelle.WHATSAPP, "WhatsApp", null, jetzt))
        assertEquals("WhatsApp: zuletzt vor 3 Tagen gesichert", Jetzt.sicherung(Quelle.WHATSAPP, "WhatsApp", jetzt - 3 * tag, jetzt)?.text)
    }

    @Test
    fun atMostTwoAndADismissedOneComesBackOnlyWhenItChanges() {
        val a = Jetzt.Hinweis("a", "1", "A", Jetzt.Ziel.Sicherung)
        val b = Jetzt.Hinweis("b", "1", "B", Jetzt.Ziel.Sicherung)
        val c = Jetzt.Hinweis("c", "1", "C", Jetzt.Ziel.Sicherung)
        assertEquals(listOf(a, b), Jetzt.zeigen(listOf(a, b, c), emptyMap()))
        Jetzt.wegtun(ctx(), a)
        assertEquals(listOf(b, c), Jetzt.zeigen(listOf(a, b, c), Jetzt.weg(ctx())))
        assertEquals("it says something else: back", "a", Jetzt.zeigen(listOf(a.copy(stand = "2")), Jetzt.weg(ctx())).single().id)
    }

    private fun start(): HomeActivity {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        return a
    }

    private val drucker = """{"ok":true,"favorites":[
        {"entity_id":"light.kueche","name":"Küche","domain":"light","state":"on","brightness":153,"page":"/raeume/light.kueche","text":"an · 60 %","wort":"an"},
        {"entity_id":"sensor.drucker","name":"Drucker","domain":"sensor","state":"idle","text":"bereit · Papier leer · Schwarz 40 %","achtung":"Papier leer","page":"/raeume/sensor.drucker"}]}"""

    @Test
    fun noHintNoSection() {
        assertEquals(View.GONE, start().findViewById<View>(R.id.jetzt_section).visibility)
    }

    @Test
    fun aPrinterWithoutPaperIsAHintAndXPutsItAway() {
        StartDevices.save(ctx(), drucker)
        val a = start()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.jetzt_section).visibility)
        val group = a.findViewById<ViewGroup>(R.id.jetzt_group)
        assertEquals(1, group.childCount)
        val h = group.getChildAt(0)
        assertEquals("Drucker: Papier leer", h.findViewById<TextView>(R.id.hinweis_text).text.toString())
        assertTrue("the printer stays where it was pinned", Kacheln.of(a)[1].contentDescription.startsWith("Drucker"))
        h.performClick()
        assertEquals("its page", Uri.parse("https://homes.example/raeume/sensor.drucker").path, shadowOf(a).nextStartedActivity?.data?.path)
        h.findViewById<View>(R.id.hinweis_weg).performClick()
        assertEquals(View.GONE, a.findViewById<View>(R.id.jetzt_section).visibility)
        assertEquals("still away on the next open", View.GONE, start().findViewById<View>(R.id.jetzt_section).visibility)
    }

    @Test
    fun anOverdueBackupIsAHintAndItsRowTurnsOrange() {
        val s = SicherungStore(ctx())
        s.setzeOrdner(Quelle.WHATSAPP, Uri.parse("content://x/tree/primary%3AWhatsApp"))
        s.merkeUebertragen(Quelle.WHATSAPP, System.currentTimeMillis() - 3 * tag, 2)
        val a = start()
        val h = a.findViewById<ViewGroup>(R.id.jetzt_group).getChildAt(0)
        assertEquals("WhatsApp: zuletzt vor 3 Tagen gesichert", h.findViewById<TextView>(R.id.hinweis_text).text.toString())
        h.performClick()
        assertEquals(SicherungActivity::class.java.name, shadowOf(a).nextStartedActivity?.component?.className)
        assertTrue("the gear turns orange", a.findViewById<View>(R.id.zahnrad).isActivated)
        val stand = sichernZeile().findViewById<TextView>(R.id.einr_unter)
        assertTrue(stand.text.toString(), stand.text.startsWith("WhatsApp "))
        assertEquals(a.getColor(R.color.gestaltung_accent), stand.currentTextColor)
    }

    /** „Daten sichern“ behind the gear. */
    private fun sichernZeile(): View = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().get()
        .findViewById<ViewGroup>(R.id.zahnrad_sichert).getChildAt(0)

    // --- the tiles -------------------------------------------------------------------------------

    /** Homes' answers with these tiles, and what it says of them. */
    private fun kacheln(vararg ids: String, bereiche: String = "{}") {
        KannStore.neu(ctx(), Bereiche.kann(ids.map { Bereiche.bereich(it, it.replaceFirstChar(Char::uppercase)) }), "\"k\"")
        EinrichtungStore.neu(ctx(), """{"version":1,"offen":0,"module":[],"bereiche":$bereiche}""")
    }

    private fun kacheln(a: HomeActivity): List<View> {
        val g = a.findViewById<ViewGroup>(R.id.ueberblick_group)
        return (0 until g.childCount).flatMap { r -> (g.getChildAt(r) as ViewGroup).let { z -> (0 until z.childCount).map { z.getChildAt(it) } } }
            .filter { it.findViewById<TextView>(R.id.bereich_name) != null }
    }

    private fun View.name() = findViewById<TextView>(R.id.bereich_name).text.toString()
    private fun View.neu() = findViewById<View>(R.id.bereich_neu).visibility == View.VISIBLE

    @Test
    fun aNewAreaWearsTheDotUntilOpened() {
        kacheln("dokumente", "musik")
        val erst = start()
        assertTrue("the areas there at the first draw count as opened", kacheln(erst).none { it.neu() })
        kacheln("dokumente", "musik", "rezepte")
        val dann = start()
        val rezepte = kacheln(dann).single { it.name() == "Rezepte" }
        assertTrue(rezepte.neu())
        assertEquals("neu", rezepte.findViewById<TextView>(R.id.bereich_stand).text.toString())
        assertFalse(kacheln(dann).single { it.name() == "Musik" }.neu())
        rezepte.performClick()
        assertEquals("https://homes.example/rezepte", shadowOf(dann).nextStartedActivity?.dataString)
        assertFalse("opened: no dot", kacheln(start()).single { it.name() == "Rezepte" }.neu())
    }

    @Test
    fun aTileSaysHomesLineAndWhatIsNewOnceUntilOpened() {
        kacheln("dokumente", "rezepte", "energie")
        start() // the first draw: all seen
        kacheln(
            "dokumente", "rezepte", "energie",
            bereiche = """{"dokumente":{"stand":"3 diese Woche"},"rezepte":{"neu":"Rezepte an einem Ort"},
                "energie":{"stand":"Dach 3,4 kW","neu":"Der Speicher ist dabei"}}""",
        )
        val a = start()
        val dok = kacheln(a).single { it.name() == "Dokumente" }
        assertFalse(dok.neu())
        assertEquals("3 diese Woche", dok.findViewById<TextView>(R.id.bereich_stand).text.toString())
        val rezepte = kacheln(a).single { it.name() == "Rezepte" }
        assertTrue("seen before, but Homes says something is new in it", rezepte.neu())
        assertEquals("neu: Rezepte an einem Ort", rezepte.findViewById<TextView>(R.id.bereich_stand).text.toString())
        val energie = kacheln(a).single { it.name() == "Energie" }
        assertEquals("neu: Der Speicher ist dabei", energie.findViewById<TextView>(R.id.bereich_stand).text.toString())
        energie.performClick()
        val danach = kacheln(start()).single { it.name() == "Energie" }
        assertFalse("opened: what is new is seen", danach.neu())
        assertEquals("then its line", "Dach 3,4 kW", danach.findViewById<TextView>(R.id.bereich_stand).text.toString())
        assertTrue("the other still new", kacheln(start()).single { it.name() == "Rezepte" }.neu())
    }

    @Test
    fun threeTilesARowAndTheLastKeepsTheColumns() {
        kacheln("dokumente", "musik", "rezepte", "fotos", "notizen", "kalender", "einkauf")
        val g = start().findViewById<ViewGroup>(R.id.ueberblick_group)
        assertEquals(3, g.childCount)
        assertEquals("one tile, two spaces", 3, (g.getChildAt(2) as ViewGroup).childCount)
    }

    // --- behind the gear ------------------------------------------------------------------------

    @Test
    fun withNothingSetUpTheBackupSaysNothing() {
        val a = start()
        assertFalse("no backup overdue", a.findViewById<View>(R.id.zahnrad).isActivated)
        val z = sichernZeile()
        assertEquals("Daten sichern", z.findViewById<TextView>(R.id.einr_titel).text.toString())
        assertEquals("nothing set up: no line", View.GONE, z.findViewById<View>(R.id.einr_unter).visibility)
    }

    @Test
    fun theVersionIsTheStartScreensLastLine() {
        val v = start().findViewById<TextView>(R.id.home_version)
        assertTrue(v.text.toString(), v.text.startsWith("Version ") && v.text.endsWith(" · gekoppelt mit homes.example"))
        TokenStore.clear(ctx())
        ServerStore.clear(ctx())
        val los = start().findViewById<TextView>(R.id.home_version).text.toString()
        assertTrue(los, los.startsWith("Version ") && los.endsWith(" · nicht gekoppelt"))
    }

    @Test
    fun thePagePairsAndShowsTheVersion() {
        val t = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().get()
        assertEquals(Telefon.name(ctx()) + " ist gekoppelt mit homes.example", t.findViewById<TextView>(R.id.status).text.toString())
        assertTrue(t.findViewById<TextView>(R.id.app_version).text.startsWith("Version "))
        assertTrue("whose it is (NOTICE)", "Homes von Michael Dopp" in t.findViewById<TextView>(R.id.app_version).text)
    }

    @Test
    fun thePartsOfOthersAreNamed() {
        val a = Robolectric.buildActivity(LizenzenActivity::class.java).setup().visible().get()
        val t = a.findViewById<TextView>(R.id.lizenzen_text).text.toString()
        listOf("com.squareup.okhttp3:okhttp ", "org.bouncycastle:", "QOS.ch", "TERMS AND CONDITIONS FOR USE").forEach { assertTrue(it, it in t) }
        assertFalse("a part only the tests use", "robolectric" in t)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the page opens at its first sentence", 0, a.findViewById<View>(R.id.seite_inhalt).scrollY)
    }
}
