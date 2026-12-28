package cloud.dopp.homes.hoeren.player

import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.Bereiche
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.ReiheBlatt
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.realtime.RealtimeProtocol
import com.google.android.material.bottomsheet.BottomSheetDialog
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** What plays in every room, on every phone (owner 2026-12-28); the previews into `build/widget-preview/haus-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-w411dp-h891dp-night-xxhdpi")
class HausTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val gesagt: MutableList<String> = CopyOnWriteArrayList()

    private fun raum(id: String, name: String, art: String, titel: String, mehr: String) = """{"entity_id":"media_player.$id","name":"$name","google":true,"art":"$art","titel":"$titel",$mehr}"""
    private val wohnen = raum("wohnen", "Wohnzimmer", "musik", "Moosgarten", """"von":"Glasperlen","wer":"Anna","spielt":true,"springt":true,"sekunden":97,"dauer":245,"laut":0.4,"seit":1,"liste":true,"umzug":true""")
    private val kueche = raum("kueche", "Küche", "radio", "Radio Moos", """"spielt":true,"springt":false,"laut":0.3,"seit":2,"liste":false,"umzug":true""")
    private val fremd = raum("bad", "Bad", "andere", "Fremdes", """"spielt":true,"springt":false,"liste":false,"umzug":false""")

    @Volatile private var raeume = listOf(wohnen, kueche, fremd)

    @Volatile private var draussen = false
    private val lieder = (1..6).joinToString(",") { """{"id":"q$it","titel":"${listOf("Moosgarten", "Kiesel", "Nordlicht", "Fährmann", "Laternen", "Regenbogen")[it - 1]}","von":"Glasperlen","dauer":${180 + it * 7}${if (it % 2 == 0) ""","wer":"Ben"""" else ""}}""" }
    private val server = MockWebServer().also {
        it.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val was = "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                if (request.method == "POST") gesagt += was
                if (draussen) return MockResponse().setResponseCode(409).setBody("""{"fehler":"Nur zu Hause."}""")
                return when (request.path?.substringBefore('?')) {
                    "/napi/hoeren/laeuft" -> MockResponse().setBody(if (request.method == "GET") """{"raeume":[${raeume.joinToString()}]}""" else """{"ok":true}""")
                    "/napi/hoeren/laeuft/umziehen" -> MockResponse().setBody("""{"ok":true}""")
                    "/napi/hoeren/laeuft/liste" -> MockResponse().setBody("""{"stelle":0,"lieder":[$lieder]}""")
                    "/napi/hoeren/lautsprecher", "/napi/hoeren/musik/lautsprecher" -> MockResponse().setBody("""{"sprung":"ja","da":true,"spielt":true,"springt":true,"sekunden":1,"lautsprecher":[{"entity_id":"media_player.kueche","name":"Küche"},{"entity_id":"media_player.wohnen","name":"Wohnzimmer"},{"entity_id":"media_player.bad","name":"Bad"}]}""")
                    "/napi/hoeren/lautsprecher/steuern" -> MockResponse().setBody("""{"da":true,"spielt":true,"springt":true,"sekunden":700,"laut":0.3}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }
    private val folge = Stueck(Stueck.folgeId("https://f.example", "1"), "Waldfunk, Folge 12", "Waldfunk", 3600.0, 0, listOf(Teil("a", "https://f.example/1.mp3", 3600.0, 1)), feed = "https://f.example")
    private val andere = folge.copy(id = Stueck.folgeId("https://f.example", "2"), titel = "Waldfunk, Folge 13")
    private val w by lazy { Wiedergabe(app) {} }
    private val nm = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        TokenStore.backend = app.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(app, "homes_device_T")
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        Wiedergabe.abmelden()
        KannStore.neu(app, Bereiche.kann(null, mehr = "\"laeuft\""), "\"k\"")
        Ablage.von(app).run {
            podcastsVonHomes(Wissen(listOf(Podcast("https://f.example", "Waldfunk", emptyList())), emptyList(), emptyMap()))
            folgen(Podcast("https://f.example", "Waldfunk", listOf(folge, andere)))
        }
        val titel = listOf("Moosgarten", "Kiesel", "Nordlicht", "Fährmann", "Laternen", "Regenbogen")
        Sammlung.von(app).vonHomes("""{"lieder":[${titel.withIndex().joinToString(",") { (i, n) -> """{"id":"l$i","titel":"$n","von":"Glasperlen","band":"Glasperlen","album":"A$i","album_id":"a$i","dauer":245}""" }}],"playlists":[]}""".byteInputStream(), "x")
        listOf(0xff2f7a55, 0xff31478f, 0xffd9653b, 0xff7a4fa3, 0xff2e8a99, 0xffb9862f).forEachIndexed { i, f ->
            Bilder.behalten(app, Lieder.bild("a$i")!!, createBitmap(64, 64).apply { for (y in 0 until 64) for (x in 0 until 64) setPixel(x, y, androidx.core.graphics.ColorUtils.blendARGB(f.toInt(), Color.WHITE, (x + y) / 380f)) })
        }
        Haus.abmelden(app)
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @After
    fun tearDown() {
        Haus.abmelden(app)
        w.ende()
        Wiedergabe.abmelden()
        server.shutdown()
        KannStore.clear(app)
        TokenStore.clear(app)
        ServerStore.clear(app)
    }

    private fun bis(was: String, so: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) // a frame: a window that draws holds the rest back
            if (so()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gesagt; rooms ${Haus.raeume.map { it.titel }}")
    }

    private fun lesen(neu: List<String> = raeume) {
        raeume = neu
        Haus.lesen(app)
        bis("read") { Haus.raeume.size == neu.size && Haus.raeume.map { it.titel } == neu.map { JSONObject(it).getString("titel") } }
    }

    private fun meldungen() = nm.activeNotifications.map { it.tag }.toSet()
    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown || it.visibility == View.VISIBLE && it.text.isNotEmpty() }.map { it.text.toString() }.filter { it.isNotEmpty() }
    private fun blatt() = (ShadowDialog.getLatestDialog() as BottomSheetDialog).findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet)!!.getChildAt(0)
    private fun knopf(v: View, wort: String) = generateSequence(views(v).filterIsInstance<TextView>().first { it.text.toString() == wort } as View) { it.parent as? View }.first { it.hasOnClickListeners() }

    private fun malen(v: View, name: String, h: Int = app.resources.displayMetrics.heightPixels, grund: Int = Color.TRANSPARENT) {
        val b = app.resources.displayMetrics.widthPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(b, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, if (grund == Color.TRANSPARENT) View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST))
        v.layout(0, 0, b, v.measuredHeight)
        val bild = createBitmap(b, v.measuredHeight)
        Canvas(bild).run {
            drawColor(if (grund == Color.TRANSPARENT) app.getColor(R.color.gestaltung_bg) else grund)
            v.draw(this)
        }
        File("build/widget-preview").apply { mkdirs() }.resolve("$name.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** One notice per room that Homes can steer, on every phone; put away it stays away until something new is laid on. */
    @Test
    fun oneNoticePerRoom() {
        lesen()
        assertEquals("another app shows its own", setOf("media_player.wohnen", "media_player.kueche"), meldungen())
        Raumboxen.weg(app, "media_player.wohnen")
        lesen(listOf(wohnen.replace("Moosgarten", "Kiesel"), kueche))
        assertEquals("the next song does not bring it back", setOf("media_player.kueche"), meldungen())
        assertTrue("the speaker was told nothing", gesagt.isEmpty())
        lesen(listOf(wohnen.replace("\"seit\":1", "\"seit\":9"), kueche))
        assertEquals("something new does", setOf("media_player.wohnen", "media_player.kueche"), meldungen())
        lesen(listOf(kueche))
        assertEquals("quiet between two songs is no end", 2, meldungen().size)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(9))
        bis("it is over") { meldungen() == setOf("media_player.kueche") }
        draussen = true
        Haus.lesen(app)
        bis("outside the house nothing") { meldungen().isEmpty() && Haus.raeume.isEmpty() }
    }

    /** Android's own controls: words, orders, the speaker's volume, and the notice's buttons. */
    @Test
    fun aRoomIsSteeredFromAndroidsControls() {
        lesen()
        val p = Raumboxen.Raumspieler(app, Haus.raum("media_player.wohnen")!!)
        assertEquals("Moosgarten" to "Glasperlen · Wohnzimmer", p.mediaMetadata.run { title.toString() to artist.toString() })
        assertTrue(p.isPlaying)
        assertEquals(androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE, p.deviceInfo.playbackType)
        p.increaseDeviceVolume(0)
        bis("louder") { gesagt.any { "\"laut\"" in it } }
        p.seekToNext()
        bis("the next") { gesagt.any { "\"vor\"" in it } }
        p.pause()
        assertFalse("the tap shows at once", Haus.raum("media_player.wohnen")!!.spielt)
        bis("paused") { gesagt.any { "\"pause\"" in it } }
        val radio = Raumboxen.Raumspieler(app, Haus.raum("media_player.kueche")!!)
        assertFalse("a station has no neighbours", radio.isCommandAvailable(androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT))
        lesen()
        nm.activeNotifications.first { it.tag == "media_player.kueche" }.notification.actions.single().actionIntent.send()
        bis("by the notice's button") { gesagt.any { "kueche" in it && "\"pause\"" in it } }
    }

    /** The bar says what else plays; the sheet has each room with its own pause; a tap leads to that room's player. */
    @Test
    fun theBarAndTheSheet() {
        lesen()
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        bis("the line") { a.findViewById<View>(R.id.laeuft_haus).visibility == View.VISIBLE }
        assertEquals("Wohnzimmer, Küche, Bad", a.findViewById<TextView>(R.id.laeuft_raeume).text.toString())
        assertEquals(View.GONE, a.findViewById<View>(R.id.laeuft_hier).visibility)
        listOf(R.id.hoeren_stand, R.id.hoeren_nochmal).forEach { a.findViewById<View>(it).visibility = View.GONE } // this Homes serves only what plays
        malen(a.findViewById(android.R.id.content), "haus-1-hoeren")
        a.findViewById<View>(R.id.laeuft_haus).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(texte(blatt()).toString(), texte(blatt()).containsAll(listOf("Läuft gerade", "Wohnzimmer", "Moosgarten", "Glasperlen · von Anna", "Küche", "Radio Moos")))
        malen(blatt(), "haus-2-laeuft", grund = app.getColor(R.color.gestaltung_card))
        views(blatt()).first { it.id == R.id.raum_pause }.performClick()
        bis("its own pause") { gesagt.any { "wohnen" in it && "\"pause\"" in it } }
        knopf(blatt(), "Radio Moos").performClick()
        assertEquals(RaumActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
    }

    /** Apart from the sheet: under Robolectric a window left waiting for its frame holds back every later message. */
    @Test
    fun aQuietHouseHasNoBar() {
        lesen()
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        bis("the line") { a.findViewById<View>(R.id.laeuft_haus).visibility == View.VISIBLE }
        lesen(listOf())
        bis("quiet house, no bar") { a.findViewById<View>(R.id.laeuft).visibility == View.GONE }
    }

    @Test
    fun theKnownPlayerForOneRoom() {
        lesen()
        val a = Robolectric.buildActivity(RaumActivity::class.java, RaumActivity.intent(app, "media_player.wohnen")).setup().get()
        fun <T : View> v(id: Int): T = a.findViewById(id)
        assertEquals("Wohnzimmer · von Anna", v<TextView>(R.id.spieler_raum).text.toString())
        assertEquals("Moosgarten", v<TextView>(R.id.spieler_titel).text.toString())
        assertEquals("Anderer Raum", v<TextView>(R.id.spieler_lautsprecher).text.toString())
        malen(a.findViewById(android.R.id.content), "haus-3-raum")
        v<View>(R.id.spieler_lautsprecher).performClick()
        bis("what gives way is said") { "Küche · ersetzt Radio Moos" in texte(blatt()) && "Bad · ersetzt Fremdes" in texte(blatt()) }
        assertFalse("everybody's music does not go to one phone", "Dieses Handy" in texte(blatt()))
        malen(blatt(), "haus-5-anderer-raum", grund = app.getColor(R.color.gestaltung_card))
        knopf(blatt(), "Küche · ersetzt Radio Moos").performClick()
        bis("moved") { gesagt.any { "umziehen" in it && "\"nach\":\"media_player.kueche\"" in it } }
        lesen(listOf(kueche.replace("\"umzug\":true", "\"umzug\":false")))
        bis("it stays where it is") { v<View>(R.id.spieler_lautsprecher).visibility == View.GONE }
        assertEquals("a station has no list", View.GONE, v<View>(R.id.spieler_reihe).visibility)
        lesen(listOf(wohnen))
        bis("over there") { "läuft es nicht mehr" in v<TextView>(R.id.spieler_satz).text }
    }

    /** Everybody's list: who added what, taken out and moved as one order. */
    @Test
    fun oneListPerRoom() {
        lesen()
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        val r = ReiheBlatt(a, w, Haus.raum("media_player.wohnen")!!.box) {}
        r.zeigen()
        fun ansicht() = blatt().findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.reihe_liste).adapter as cloud.dopp.homes.hoeren.musik.Ansicht
        fun reihen() = ansicht().currentList.filterIsInstance<cloud.dopp.homes.hoeren.musik.MZeile.Reihe>()
        bis("the list") { reihen().size == 6 }
        assertEquals("Glasperlen · von Ben", reihen()[1].lied.von)
        malen(blatt(), "haus-4-liste", grund = app.getColor(R.color.gestaltung_card))
        r.geschoben(reihen()[1], 2)
        bis("moved here") { reihen()[2].lied.id == "q2" }
        assertTrue("not yet there", gesagt.isEmpty())
        r.geschoben(reihen()[2], 3)
        bis("further") { reihen()[3].lied.id == "q2" }
        r.abgelegt(reihen()[3])
        bis("one order") { gesagt.count { "schieben" in it } == 1 && "\"um\":2" in gesagt.first { "schieben" in it } }
        r.raus(reihen().last())
        bis("out") { gesagt.any { "\"weg\"" in it && "\"q6\"" in it } }
    }

    /** While a speaker plays, something new asks where; on the phone it plays beside that. */
    @Test
    fun somethingNewAsksWhere() {
        lesen()
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        w.auf(folge, Box("media_player.wohnen", "Wohnzimmer"), 0.0)
        bis("on the speaker") { w.laufendes() == folge.id && w.stand(folge).spielt }
        w.fragend(a)
        w.spielen(andere)
        bis("asked") { "Dieses Handy · Wohnzimmer spielt weiter" in texte(blatt()) && "Wohnzimmer · ersetzt Moosgarten" in texte(blatt()) }
        malen(blatt(), "haus-6-wo", grund = app.getColor(R.color.gestaltung_card))
        val vorher = gesagt.count { "steuern" in it || "holen" in it }
        knopf(blatt(), "Dieses Handy · Wohnzimmer spielt weiter").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("the phone let go of the speaker", w.laufendes())
        assertEquals("which was told nothing", vorher, gesagt.count { "steuern" in it && "stand" !in it || "holen" in it })
    }

    @Test
    fun theStreamSaysThatSomethingChanged() = assertEquals(RealtimeProtocol.LaeuftEvent, RealtimeProtocol.frame("laeuft", "{}"))
}
