package cloud.dopp.homes

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.GemeinsamClient
import cloud.dopp.homes.data.ScreenGate
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.EinstellungenActivity
import cloud.dopp.homes.verbindung.BoxWeg
import cloud.dopp.homes.verbindung.BoxWegActivity
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.zeile.LageLeser
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.IOException
import java.net.ConnectException
import java.net.ServerSocket
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The owner, 2026-12-22: his phone notices when the box is down. Rule by rule, with a clock of the test's own and the
 * contacts the app has anyway ([Verbindung]): one quiet notification per outage, longer than a planned restart, gone by
 * itself; nothing while the phone's own internet is the problem, for the family, or switched off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoxWegTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val uhrVorher = BoxWeg.uhr
    private val internetVorher = BoxWeg.internet
    private val lesenVorher = LageLeser.lesen
    private var jetzt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.GERMANY).parse("2026-12-22 14:10")!!.time

    @Before
    fun einAdmin() {
        BoxWeg.uhr = { jetzt }
        BoxWeg.internet = { true }
        LageLeser.lesen = { null }
        ServerStore.setBaseUrl(ctx, "https://homes.example")
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_T1")
        LageLeser.neu(ctx, ADMIN, 1L)
    }

    @After
    fun zurueck() {
        BoxWeg.uhr = uhrVorher
        BoxWeg.internet = internetVorher
        LageLeser.lesen = lesenVorher
        BoxWeg.vergessen(ctx)
        LageLeser.vergessen(ctx)
    }

    private fun gemeldet(): Notification? = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications
        .singleOrNull { it.channelId == "box" }

    private fun titel(): String? = gemeldet()?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    /** Tries nobody answers, [minuten] after the one before. */
    private fun verpasst(vararg minuten: Double) = minuten.forEach {
        jetzt += (it * 60_000).toLong()
        Verbindung.ergebnis(ctx, ConnectException("Connection refused"), null)
    }

    @Test
    fun saysItOnceWithTheTimeAndWhatToCheck() {
        verpasst(0.0, 0.5, 1.0, 2.0, 4.0) // 14:17:30
        assertNull("not yet: it may be a restart", gemeldet())
        verpasst(8.0) // 14:25:30
        assertEquals("Die Box ist seit 14:10 nicht erreichbar.", titel())
        val n = gemeldet()!!
        assertTrue(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString().startsWith("Prüf zu Hause Strom und Internet."))
        assertEquals("quiet", NotificationManager.IMPORTANCE_LOW, ctx.getSystemService(NotificationManager::class.java).getNotificationChannel("box").importance)
        ctx.getSystemService(NotificationManager::class.java).cancelAll() // swiped away
        verpasst(8.0, 16.0, 32.0, 60.0, 180.0)
        assertNull("no repeat for the same outage", gemeldet())
    }

    @Test
    fun goesByItselfOnceTheBoxAnswersAndTheNextOutageIsANewOne() {
        verpasst(0.0, 8.0, 8.0)
        assertNotNull(gemeldet())
        Verbindung.live(ctx, true) // the live stream opened
        assertNull(gemeldet())
        verpasst(60.0, 8.0)
        assertNull("the clock starts anew", gemeldet())
        verpasst(8.0)
        assertEquals("Die Box ist seit 15:26 nicht erreichbar.", titel())
    }

    @Test
    fun aPlannedRestartIsNoOutage() {
        verpasst(0.0, 1.0, 5.0, 8.0) // fourteen minutes
        Verbindung.ergebnis(ctx, null, 200)
        verpasst(5.0, 1.0)
        assertNull(gemeldet())
    }

    @Test
    fun anyAnswerIsASignOfLife() {
        for (code in listOf(200, 304, 401, 403, 500, 502)) { // the proxy's 502: the box is there, Homes is not
            verpasst(1.0, 8.0, 6.0)
            Verbindung.ergebnis(ctx, null, code)
            verpasst(1.0, 1.0)
            assertNull("$code", gemeldet())
            Verbindung.ergebnis(ctx, null, code)
        }
    }

    @Test
    fun thePhonesOwnNetworkIsNoOutage() {
        BoxWeg.internet = { false }
        verpasst(0.0, 8.0, 8.0, 8.0)
        assertNull(gemeldet())
        BoxWeg.internet = { true }
        verpasst(1.0, 1.0) // counted from here
        assertNull(gemeldet())
        verpasst(14.0)
        assertEquals("Die Box ist seit 14:35 nicht erreichbar.", titel())
    }

    /** Only what Android confirmed as internet counts: a café's login page, a WLAN without a line are the phone's problem. */
    @Test
    fun internetIsWhatAndroidConfirmed() {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        assertEquals(false, internetVorher(ctx))
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        assertEquals(true, internetVorher(ctx))
    }

    /** The pocket: a miss at 14:10, nothing tried until 14:50 — one unlucky try there is not said, a run of them is. */
    @Test
    fun afterAGapTheNewTriesHaveToShowIt() {
        verpasst(0.0, 40.0, 0.03)
        assertNull("two tries within seconds", gemeldet())
        verpasst(1.0)
        assertEquals("Die Box ist seit 14:10 nicht erreichbar.", titel())
    }

    @Test
    fun aMissOfYesterdaySaysNothingAboutToday() {
        verpasst(0.0, 24 * 60.0, 1.0, 1.0)
        assertNull(gemeldet())
    }

    @Test
    fun whatTheAppItselfHeldBackOrGaveUpIsNoMiss() {
        repeat(4) {
            jetzt += 8 * 60_000L
            Verbindung.ergebnis(ctx, ScreenGate.ScreenOffException(), null)
            Verbindung.ergebnis(ctx, IOException("Canceled"), null)
        }
        assertNull(gemeldet())
    }

    @Test
    fun theFamilyIsNotAsked() {
        LageLeser.neu(ctx, """{"gut":true,"zeilen":[]}""", 2L)
        verpasst(0.0, 8.0, 8.0)
        assertNull(gemeldet())
        assertTrue("no switch either", schalter(Robolectric.buildActivity(EinstellungenActivity::class.java).setup().get()) == null)
    }

    @Test
    fun onByDefaultAndSwitchedBehindTheGear() {
        verpasst(0.0, 8.0, 8.0)
        assertNotNull(gemeldet())
        val telefon = Robolectric.buildActivity(EinstellungenActivity::class.java).setup()
        val a = telefon.get()
        fun stand() = schalter(a)!!.findViewById<TextView>(R.id.einr_unter).text.toString()
        assertEquals("an", stand())
        schalter(a)!!.performClick()
        assertEquals("the row opens a screen, as its neighbours do", BoxWegActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        assertTrue("the tap alone switches nothing", BoxWeg.an(ctx))
        assertNotNull(gemeldet())
        val seite = Robolectric.buildActivity(BoxWegActivity::class.java).setup().get()
        val an = seite.findViewById<SwitchCompat>(R.id.box_weg_an)
        assertTrue(an.isChecked)
        an.performClick()
        assertTrue(seite.findViewById<TextView>(R.id.box_weg_stand).text.startsWith("Aus."))
        assertNull("off takes it away", gemeldet())
        telefon.pause().resume()
        assertEquals("aus", stand())
        verpasst(8.0, 8.0, 8.0)
        assertNull(gemeldet())
        an.performClick()
        assertTrue(seite.findViewById<TextView>(R.id.box_weg_stand).text.startsWith("An."))
        telefon.pause().resume()
        assertEquals("an", stand())
    }

    private fun schalter(a: EinstellungenActivity): ViewGroup? = a.findViewById<ViewGroup>(R.id.zahnrad_haus).let { g ->
        (0 until g.childCount).map { g.getChildAt(it) as ViewGroup }
            .singleOrNull { it.findViewById<TextView>(R.id.einr_titel).text.toString() == "Melden, wenn die Box nicht erreichbar ist" }
    }

    /** The account's hourly sync, with the screen off, is one of the contacts: its client reports as the widgets' does. */
    @Test
    fun theHourlySyncIsASignOfLife() {
        val tot = ServerSocket(0).use { it.localPort }
        val sync = GemeinsamClient("http://127.0.0.1:$tot", "homes_device_T1", Verbindung.gemeldet(ctx, GemeinsamClient.HTTP))
        for (minuten in listOf(0L, 8L, 8L)) {
            jetzt += minuten * 60_000L
            assertEquals(GemeinsamClient.Antwort.Unerreichbar, sync.kalender(null))
        }
        assertEquals("Die Box ist seit 14:10 nicht erreichbar.", titel())
        val dienste = RepoFiles.root.resolve("app/src/main/java/cloud/dopp/homes/konto/KontoDienste.kt").readText()
        assertTrue("the adapters use it", "Verbindung.gemeldet(context, GemeinsamClient.HTTP)" in dienste)
    }

    private companion object {
        const val ADMIN = """{"gut":true,"zeilen":[],"wartet":{"anzahl":0,"liste":"/fuer-dich","entscheidungen":0,"fragen":0}}"""
    }
}
