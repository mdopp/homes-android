package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import cloud.dopp.homes.Bereiche.name
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.hoeren.musik.Art
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MusikActivity
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Schlange
import cloud.dopp.homes.hoeren.player.Abgleich
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Feed
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.HoerenDienst
import cloud.dopp.homes.hoeren.player.Laden
import cloud.dopp.homes.hoeren.player.Reiter
import cloud.dopp.homes.hoeren.player.SpielerActivity
import cloud.dopp.homes.hoeren.player.Stelle
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.ui.Abmelden
import cloud.dopp.homes.ui.Gast
import cloud.dopp.homes.ui.GastActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.RaeumeActivity
import cloud.dopp.homes.ui.StartDevices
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
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec

/**
 * „Zu Gast“ against Homes' answers (homes `internal/pages/gast_app.go` and `gast_napi.go`): the door, then the app's own
 * screens with less in them, beside the household's from the same things. Invented names only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class GastTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var stand = "name"

    @Volatile private var licht = false

    /** A guest's own playlist, once made. */
    @Volatile private var eigene = ""

    /** The invitation has the tick „Podcasts“. */
    @Volatile private var mitPodcasts = false

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val pfad = request.requestUrl!!.encodedPath
                val gast = pfad.startsWith("/gast/")
                val body = request.body.readUtf8()
                gefragt += "${request.method} ${pfad.removePrefix("/gast/$TOKEN")} ${request.getHeader("Cookie") ?: request.getHeader("Authorization")} $body".trim()
                val r = MockResponse().setHeader("Content-Type", "application/json")
                if ("/napi/" in pfad) {
                    if (gast && stand != "drin") return r.setResponseCode(401).setBody("""{"fehler":"Du bist hier nicht mehr angemeldet."}""")
                    val a = napi(pfad.substringAfter("/napi/"), gast, body) ?: return r.setResponseCode(404).setBody("""{"ok":false,"reason":"not_found"}""")
                    return r.setBody(a)
                }
                if (stand == "draussen") return MockResponse().setResponseCode(302).setHeader("Location", "https://auth.example.org/")
                if (body.startsWith("name=")) {
                    if (body == "name=") return r.setBody(seite("Trag bitte deinen Namen ein.")) // as on a name too long
                    stand = "wartet"
                    r.setHeader("Set-Cookie", "homes_gast_1=eigen; Path=/gast/; HttpOnly; Secure")
                }
                return r.setBody(seite(""))
            }
        }
    }

    private fun seite(fehler: String) = when (stand) {
        "name" -> """{"stand":"name","titel":"Willkommen","text":"Sag kurz, wer du bist.","karten":[],"fehler":"$fehler"}"""
        "wartet" -> """{"stand":"wartet","titel":"Hallo Mia","text":"Deine Gastgeber lassen dich gleich rein.","karten":[],"fehler":""}"""
        "zu" -> """{"stand":"zu","titel":"Du hast hier keinen Zugang.","text":"Frag deine Gastgeber.","karten":[],"fehler":""}"""
        else -> """{"stand":"drin","titel":"Hallo Mia","text":"Du bist zu Gast.","fehler":"","karten":[],"raeume":[]}"""
    }

    /** What Homes says to the household and, with less in it, to a guest. */
    private fun napi(weg: String, gast: Boolean, body: String): String? {
        val lampe = """{"entity_id":"light.kueche","name":"Küchenlicht","domain":"light","state":"${if (licht) "on" else "off"}","text":"${if (licht) "an" else "aus"}","wort":"${if (licht) "an" else "aus"}"${if (licht) ""","brightness":77,"color_mode":"rgb","rgb_color":[255,0,0]""" else ""},"supported_color_modes":["color_temp","rgb"],"stern":true}"""
        val rollo = """{"entity_id":"cover.kueche","name":"Küchenrollo","domain":"cover","device_class":"shutter","state":"open","text":"offen","wort":"offen","supported_features":15,"current_position":60,"stern":true}"""
        val box = """{"entity_id":"media_player.kueche","name":"Küchenbox","domain":"media_player","state":"idle","text":"bereit","wort":"bereit","supported_features":4609}"""
        val tuer = """{"entity_id":"lock.haus","name":"Haustür","domain":"lock","state":"locked","text":"zu","wort":"zu"}"""
        val karten = listOfNotNull(lampe, tuer.takeUnless { gast }, rollo, box)
        val lieder = listOf("Leinen los" to "Hafenjahre", "Lichter am Kai" to "Hafenjahre", "Moosgrün" to "Wald").mapIndexed { i, (t, a) ->
            """{"id":"l$i","titel":"$t","von":"${if (a == "Wald") "Moos" else "Nordlicht"}","band":"${if (a == "Wald") "Moos" else "Nordlicht"}","album":"$a","album_id":"$a","dauer":${200 + i}}"""
        }
        return when (weg) {
            "assistent" -> """{"name":"Homes"}"""
            "start" -> """{"abschnitte":["jetzt","aufgaben","geraete","bereiche"]}"""
            "kann" -> if (gast) KANN_GAST.replace("PODCASTS", if (mitPodcasts) PODCASTS else "") else Bereiche.kann(Bereiche.START + listOf("musik" to "Musik", "podcasts" to "Podcasts").map { (id, n) -> Bereiche.bereich(id, n, "hoeren") })
            "box/home" -> """{"gut":${!gast}}"""
            "jetzt" -> """{"gut":true,"zeilen":[]}"""
            "portal/favorites" -> """{"ok":true,"favorites":[${karten.joinToString(",")}]}"""
            "ha/call" -> """{"ok":true}""".also { licht = "turn_on" in body || "toggle" in body && !licht }
            "geraete" -> if (body.isNotEmpty()) """{"ok":true}""" else """{"ok":true,"lichter":${if (licht && !gast) 1 else 0},"raeume":[{"room":"Küche","cards":[${(listOf(lampe, rollo, box) + listOfNotNull(tuer.takeUnless { gast })).joinToString(",")}]}]}"""
            "hoeren/radio" -> """{"sender":[{"url":"https://radio.example.org/a","name":"Hafenradio","text":"Lieder und Wetter"},{"url":"https://radio.example.org/n","name":"Radio Nord"}]}"""
            "hoeren/musik" -> """{"lieder":[${lieder.joinToString(",")}],"herz_alben":[],"playlists":[{"id":"p1","name":"Küchenparty","lieder":["l0","l1","l2"],"eigen":${!gast}}$eigene]}"""
            "hoeren/musik/playlist" -> """{"id":"gast-1"}""".also { eigene = """,{"id":"gast-1","name":"${JSONObject(body).getString("name")}","lieder":["l1"],"eigen":true}""" }
            "hoeren/musik/lautsprecher", "hoeren/lautsprecher" -> """{"lautsprecher":[{"entity_id":"media_player.kueche","name":"Küchenbox","raum":"Küche"}]}"""
            "hoeren/podcasts" -> if (gast && !mitPodcasts) null else """{"podcasts":[{"feed":"$ADRESSE","titel":"Waldfunk"}],"stellen":[]}"""
            "hoeren/buecher" -> if (gast) null else """{"buecher":[]}"""
            else -> null
        }
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        if (runCatching { WorkManager.getInstance(ctx()) }.isFailure) WorkManagerTestInitHelper.initializeTestWorkManager(ctx())
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        leer()
        Gast.merken(ctx(), server.url("/gast/$TOKEN").toString())
        shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.SECONDS) // the last showing out is long ago
    }

    private fun leer() {
        Abmelden.alles(ctx())
    }

    @After
    fun zu() {
        leer()
        runCatching { server.shutdown() }
        ctx().getSharedPreferences("tresor", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Lets [drin] ask the test's server: the app itself takes https only, so the address is laid down by hand. */
    private fun drin(gast: Boolean) {
        if (gast) stand = "drin" else Gast.vergessen(ctx())
        TokenStore.save(ctx(), if (gast) "eigen" else "homes_device_TESTTOKEN123")
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url(if (gast) "/gast/$TOKEN" else "/").toString().trimEnd('/')).commit()
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt")
    }

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun worte(a: Activity) = views(a.window.decorView).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun tuer(wort: String): Activity = Robolectric.buildActivity(GastActivity::class.java).setup().visible().get().also { a -> bis("drawn $wort") { worte(a).any { wort in it } } }

    private fun start(): HomeActivity = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get().also { a -> bis("the start page") { "Küchenbox" in worte(a) && Bereiche.kacheln(a).isNotEmpty() } }

    private fun hoeren(r: Reiter, wort: String): Activity =
        Robolectric.buildActivity(HoerenActivity::class.java, HoerenActivity.intent(ctx(), r)).setup().visible().get().also { a ->
            bis("Hören with $wort") {
                malen(a, "gerollt")
                wort in worte(a)
            }
        }

    @Test
    fun aNameThenAYesThenTheAppsOwnStartPage() {
        val a = tuer("Willkommen")
        val los = a.findViewById<Button>(R.id.gast_los)
        los.performClick()
        bis("said") { "Trag bitte deinen Namen ein." in worte(a) }
        a.findViewById<EditText>(R.id.gast_name).setText(" Mia ")
        malen(a, "gast-name")
        a.findViewById<Button>(R.id.gast_los).performClick()
        bis("waits") { worte(a).any { "Deine Gastgeber lassen dich gleich rein." in it } }
        assertEquals("POST  null name=Mia", gefragt.last { it.startsWith("POST") })
        malen(a, "gast-wartet")
        assertFalse("nothing before the yes", TokenStore.drin(ctx()))
        assertTrue(Gast.link(LINK) == LINK)
        // the yes: the link and what Homes gave stand where the household has address and token
        stand = "drin"
        Tresor.schreiben(ctx(), "gast_link", LINK)
        assertTrue(Gast.rein(ctx()))
        assertEquals(LINK to "eigen", ServerStore.baseUrl(ctx()) to TokenStore.get(ctx()))
        assertTrue(ServerStore.zuGast(ctx()) && TokenStore.drin(ctx()))
        assertFalse("nothing of the household's runs for a guest", TokenStore.isPaired(ctx()))
    }

    /** A friend's link opens from anywhere (homes ADR 0012) and is a guest's in everything else, being shown out too. */
    @Test
    fun aFriendsLinkIsAGuests() {
        val freund = LINK.replace("/gast/", "/napi/gast/")
        assertEquals(freund, Gast.link(freund))
        ServerStore.setBaseUrl(ctx(), freund)
        assertTrue(ServerStore.zuGast(ctx()))
        var raus = ""
        val vorher = HomesHttp.raus
        HomesHttp.raus = { raus = it }
        try {
            for ((pfad, wer) in listOf("/napi/gaeste" to "", "/napi/gast/$TOKEN/napi/kann" to "Bearer eigen")) {
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(401)
                }
                HomesHttp.client().newCall(okhttp3.Request.Builder().url(server.url(pfad)).header("Authorization", "Bearer eigen").build()).execute().close()
                assertEquals(pfad, wer, raus)
            }
        } finally {
            HomesHttp.raus = vorher
        }
    }

    @Test
    fun theStartPageIsTheHouseholdsWithLessInIt() {
        drin(gast = false)
        val haus = start()
        malen(haus, "gleich-start-haus")
        assertTrue(haus.findViewById<View>(R.id.zahnrad).isVisible)
        leer()
        Gast.merken(ctx(), server.url("/gast/$TOKEN").toString())
        gefragt.clear()
        drin(gast = true)
        val a = start()
        malen(a, "gleich-start-gast")
        assertEquals(listOf("Hören"), with(Bereiche) { kacheln(a).map { it.name() } })
        assertTrue(worte(a).containsAll(listOf("Homes", "Küchenlicht", "Küchenrollo", "Küchenbox")))
        assertFalse("Haustür" in worte(a))
        listOf(R.id.zahnrad, R.id.gast_btn).forEach { assertFalse(a.resources.getResourceEntryName(it), a.findViewById<View>(it).isShown) }
        a.findViewById<View>(R.id.home_root).findViewWithTag<View>("light.kueche").performClick()
        bis("switched") { licht }
        val fremd = gefragt.filterNot { it.contains("Bearer eigen") }
        assertTrue("all with the guest's access: $fremd", fremd.isEmpty())
        val erlaubt = listOf("assistent", "start", "kann", "box/home", "jetzt", "portal/favorites", "ha/call", "hoeren/radio", "hoeren/musik").map { "/napi/$it" }
        assertEquals("nothing else is asked", emptyList<String>(), gefragt.map { it.split(' ')[1] }.distinct() - erlaubt.toSet())
    }

    /** „Alle Geräte“: levels and colours on the tile and in its sheet, and favourites of the guest's own (owner 2026-12-27). */
    @Test
    fun allDevicesDimColourAndPinAsTheHouseholds() {
        licht = true
        for (gast in listOf(false, true)) {
            leer()
            Gast.merken(ctx(), server.url("/gast/$TOKEN").toString())
            drin(gast)
            val wer = if (gast) "gast" else "haus"
            val a = Robolectric.buildActivity(RaeumeActivity::class.java).setup().visible().get()
            bis("the devices") { "Küchenlicht" in worte(a) }
            malen(a, "gleich-geraete-$wer")
            assertTrue("${worte(a)}", worte(a).containsAll(listOf("30 %", "60 %")))
            fun blatt() = views(ShadowDialog.getLatestDialog().window!!.decorView)
            fun tippen(v: View) = generateSequence(v) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick().also { shadowOf(Looper.getMainLooper()).idle() }
            fun gesagt() = blatt().filterIsInstance<TextView>().map { it.text.toString() }
            tippen(views(a.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "30 %" })
            assertTrue("${gesagt()}", gesagt().containsAll(listOf("25 %", "100 %", "Rot")))
            gefragt.clear()
            tippen(blatt().filterIsInstance<TextView>().first { it.text.toString() == "50 %" })
            bis("dimmed") { gefragt.any { "/ha/call" in it && "\"brightness_pct\":50" in it } }
            views(a.window.decorView).first { it.tag == "light.kueche" }.performLongClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("a device's page is the hosts'", !gast, a.getString(R.string.raeume_alles) in gesagt())
            tippen(blatt().filterIsInstance<TextView>().first { it.text.toString() == a.getString(R.string.favorit_weg) })
            bis("taken off") { gefragt.any { it.startsWith("POST /napi/geraete ") && it.endsWith("""{"tun":"stern","entity_id":"light.kueche","an":false}""") } }
        }
    }

    @Test
    fun hoerenAndThePlayerAreTheHouseholds() {
        shadowOf(ctx() as android.app.Application).declareComponentUnbindable(android.content.ComponentName(ctx(), HoerenDienst::class.java)) // no player here, only its screen
        for (gast in listOf(false, true)) {
            leer()
            Gast.merken(ctx(), server.url("/gast/$TOKEN").toString())
            drin(gast)
            start()
            val wer = if (gast) "gast" else "haus"
            val a = hoeren(Reiter.MUSIK, "Küchenparty")
            malen(a, "gleich-hoeren-$wer")
            assertEquals(gast, "Entdecken" !in worte(a) && !a.findViewById<View>(R.id.such_dazu).isShown)
            val r = hoeren(Reiter.RADIO, "Hafenradio")
            malen(r, "gleich-radio-$wer")
            Sammlung.von(ctx()).mitSchlange(Schlange(listOf("l1", "l2"), 0, 0))
            val p = Robolectric.buildActivity(SpielerActivity::class.java, SpielerActivity.intent(ctx(), Stueck.musikId("l1"))).setup().visible().get()
            bis("the player") { "Lichter am Kai" in worte(p) }
            malen(p, "gleich-player-$wer")
            assertEquals("a heart is the hosts'", !gast, p.findViewById<View>(R.id.spieler_herz).isShown)
            assertTrue(listOf("Nordlicht", "Lautsprecher").all { w -> worte(p).any { w in it } })
        }
    }

    /** A guest makes playlists as the household does; what needs an account of theirs is not offered. */
    @Test
    fun aGuestMakesAPlaylist() {
        drin(gast = true)
        start()
        hoeren(Reiter.MUSIK, "Küchenparty")
        val a = Robolectric.buildActivity(MusikActivity::class.java, MusikActivity.intent(ctx(), MOrt(Art.PLAYLISTS))).setup().visible().get()
        bis("a new one is offered") {
            malen(a, "gerollt")
            "Neue Playlist" in worte(a)
        }
        fun dialog() = views(ShadowDialog.getLatestDialog().window!!.decorView)
        a.halten(Sammlung.von(ctx()).lieder.first { it.id == "l1" })
        shadowOf(Looper.getMainLooper()).idle()
        val worte = dialog().filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("$worte", a.getString(R.string.musik_zu_playlist) in worte)
        listOf(R.string.musik_aus_lied, R.string.musik_aufs_handy, R.string.musik_nicht_mix).forEach { assertFalse(a.getString(it) in worte) }
        a.neuePlaylist()
        shadowOf(Looper.getMainLooper()).idle()
        dialog().filterIsInstance<EditText>().single().setText("Zum Tanzen")
        ShadowDialog.getLatestDialog().findViewById<android.view.View>(R.id.ar_knopf).performClick()
        bis("it is there") {
            malen(a, "gerollt")
            "Zum Tanzen" in worte(a)
        }
        malen(a, "gast-playlists")
        assertTrue("$gefragt", gefragt.any { it.startsWith("POST /napi/hoeren/musik/playlist Bearer eigen") && "\"was\":\"neu\"" in it })
        assertTrue(Sammlung.von(ctx()).playlist("gast-1")!!.meine)
    }

    /** The inviter's podcasts in the household's screens: heard and left where one likes, nothing changed, told or taken along. */
    @Test
    fun podcastsAreTheHouseholdsWithTheTick() {
        mitPodcasts = true
        for (gast in listOf(false, true)) {
            leer()
            Gast.merken(ctx(), server.url("/gast/$TOKEN").toString())
            gefragt.clear()
            drin(gast)
            start()
            val wer = if (gast) "gast" else "haus"
            val a = hoeren(Reiter.PODCASTS, "Waldfunk")
            val ablage = Ablage.von(ctx())
            bis("the publisher was asked") { a.findViewById<TextView>(R.id.hoeren_stand).let { it.isShown && "Waldfunk" in it.text } } // https only: silent here, so its feed is laid down by hand
            ablage.folgen(Feed.lesen(FEED.byteInputStream(), ADRESSE, "Waldfunk"))
            fun ruhig(x: Activity) = listOf(R.id.hoeren_stand, R.id.hoeren_nochmal).forEach { x.findViewById<View>(it).isVisible = false }
            bis("the newest episode") {
                ruhig(a)
                malen(a, "gleich-podcasts-$wer")
                "Der Specht" in worte(a)
            }
            assertEquals("the books are the hosts'", !gast, a.findViewById<View>(R.id.hoeren_reiter_buecher).isShown)
            assertEquals("subscribing too", !gast, a.findViewById<View>(R.id.such_dazu).isShown)
            val seite = Robolectric.buildActivity(HoerenActivity::class.java, HoerenActivity.intent(ctx()).putExtra("feed", ADRESSE)).setup().visible().get()
            bis("its episodes") {
                ruhig(seite)
                malen(seite, "gleich-podcast-$wer")
                "Pilze im Herbst" in worte(seite)
            }
            fun da(id: Int) = views(seite.window.decorView).any { it.id == id && it.isShown }
            listOf(R.id.hoeren_immer, R.id.hoeren_immer_was, R.id.hoeren_beenden).forEach { assertEquals("the hosts' alone", !gast, da(it)) }
            if (gast) assertFalse("no icon", da(R.id.hoeren_icon))
            assertTrue("its website is for both", da(R.id.hoeren_web))
            val folge = ablage.podcasts.single().folgen.first()
            Laden.holen(ctx(), folge)
            assertEquals("nothing is taken along", gast, ablage.gewuenscht(folge.id) == null)
            ablage.nichtMehr(folge.id)
            ablage.merken(folge.id, Stelle(60.0, 600.0, false, 5, offen = true))
            Abgleich.senden(ctx(), folge.id)
            assertEquals("how far one was: $gefragt", !gast, gefragt.any { "/napi/hoeren/stelle" in it })
            if (gast) assertFalse("$gefragt", gefragt.any { "/hoeren/buecher" in it || it.startsWith("POST") })
        }
        assertEquals("the guest's own place", 60.0, Ablage.von(ctx()).begonnen().single().let { Ablage.von(ctx()).beginn(it.id) }, 0.0)
        Abmelden.alles(ctx())
        assertTrue("gone with the access", Ablage.von(ctx()).run { podcasts.isEmpty() && gehoert().isEmpty() })
    }

    @Test
    fun withoutTheTickThereAreNoPodcasts() {
        drin(gast = true)
        start()
        val a = hoeren(Reiter.MUSIK, "Küchenparty")
        assertFalse(a.findViewById<View>(R.id.hoeren_reiter_podcasts).isShown)
        assertFalse("$gefragt", gefragt.any { "/hoeren/podcasts" in it })
    }

    /** Shown out while the app is open: nothing stays, and the door says why. */
    @Test
    fun whoIsShownOutKeepsNothing() {
        drin(gast = true)
        start()
        bis("the music is here") { !KannStore.kann(ctx())?.bereiche.isNullOrEmpty() }
        stand = "zu"
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        bis("gone") { !TokenStore.drin(ctx()) }
        assertNull(ServerStore.baseUrl(ctx()))
        assertTrue(StartDevices.load(ctx()).isNullOrEmpty())
        assertFalse("not in again at once", Gast.rein(ctx()))
        bis("the door") { generateSequence { shadowOf(ctx() as android.app.Application).nextStartedActivity ?: shadowOf(a).nextStartedActivity }.any { it.component?.className == GastActivity::class.java.name } }
        tuer("Du hast hier keinen Zugang.")
        // another access refused later is not this phone's
        drin(gast = true)
        HomesHttp.raus("Bearer fremd")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(TokenStore.drin(ctx()))
    }

    @Test
    fun theWayOutIsBelowTheTiles() {
        drin(gast = true)
        val a = start()
        val zeile = a.findViewById<TextView>(R.id.home_version)
        assertTrue(zeile.text.toString(), "zu Gast bei" in zeile.text)
        zeile.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        fun worte() = views(ShadowDialog.getLatestDialog().window!!.decorView).filterIsInstance<TextView>()
        assertTrue("or this device becomes a display", worte().any { it.text.toString() == a.getString(R.string.anzeige_werden) })
        repeat(2) { // the way, then its question
            val ja = worte().last { it.text.toString() == a.getString(R.string.gast_ende_ja) }
            generateSequence<View>(ja) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertFalse(TokenStore.drin(ctx()))
        assertNull("nobody's guest", Gast.bei(ctx()))
    }

    @Test
    fun notInTheWifiIsSaid() {
        stand = "draussen"
        tuer(ctx().getString(R.string.gast_stumm))
    }

    @Test
    fun aGuestsPhoneStartsAtTheDoorAndOnlyARealLinkMakesOne() {
        val h = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        assertEquals(GastActivity::class.java.name, shadowOf(h).nextStartedActivity.component?.className)
        assertTrue(h.findViewById<Button>(R.id.gast_btn).isVisible)
        assertEquals(LINK, Gast.link(" $LINK\n"))
        listOf("http://homes.example.org/gast/$TOKEN", "$LINK/x", "$LINK?a=b", "https://a@homes.example.org/gast/$TOKEN", "https://homes.example.org/gast/kurz", "https://homes.example.org").forEach {
            assertNull(it, Gast.link(it))
        }
        Tresor.schreiben(ctx(), "gast_keks", "homes_gast_1=eigen")
        Gast.merken(ctx(), LINK)
        assertNull("nobody yet elsewhere", Tresor.lesen(ctx(), "gast_keks"))
        assertEquals("homes.example.org", Gast.bei(ctx()))
    }

    private fun malen(a: Activity, name: String) {
        val v = a.window.decorView
        val w = (411 * v.resources.displayMetrics.density).toInt()
        val h = (891 * v.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        views(v).forEach(View::jumpDrawablesToCurrentState)
        if (name == "gerollt") return
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789_-ABCDE"
        const val LINK = "https://homes.example.org/gast/$TOKEN"
        const val PODCASTS = """{"id":"podcasts","name":"Podcasts","icon":"podcasts","ort":"hoeren","app":false,"nur_telefon":false},"""
        const val ADRESSE = "https://localhost:1/feed.xml"
        const val FEED = """<?xml version="1.0"?><rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>Waldfunk</title><link>https://waldfunk.example.org</link>
            <item><title>Der Specht</title><guid>f2</guid><pubDate>Sat, 19 Dec 2026 06:00:00 +0000</pubDate><itunes:duration>1800</itunes:duration><description>Wer klopft da?</description><enclosure url="https://waldfunk.example.org/2.mp3" type="audio/mpeg" length="1000"/></item>
            <item><title>Pilze im Herbst</title><guid>f1</guid><pubDate>Sat, 05 Dec 2026 06:00:00 +0000</pubDate><itunes:duration>2400</itunes:duration><description>Was im Korb landet.</description><enclosure url="https://waldfunk.example.org/1.mp3" type="audio/mpeg" length="1000"/></item></channel></rss>"""
        const val KANN_GAST = """{"version":1,"module":[],"app":{"widgets":[],"teilen":[],"konto":[],"sicherung":[],"mehr":[]},"bereiche":[
            {"id":"hoeren","name":"Hören","icon":"hoeren","ort":"kachel","app":false,"nur_telefon":false},
            {"id":"musik","name":"Musik","icon":"musik","ort":"hoeren","app":false,"nur_telefon":false},PODCASTS
            {"id":"radio","name":"Radio","icon":"podcasts","ort":"hoeren","app":false,"nur_telefon":false}]}"""
    }
}
