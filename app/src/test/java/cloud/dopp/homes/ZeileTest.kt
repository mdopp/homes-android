package cloud.dopp.homes

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.realtime.RealtimeProtocol
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.verbindung.Zustand
import cloud.dopp.homes.zeile.Lage
import cloud.dopp.homes.zeile.LageLeser
import cloud.dopp.homes.zeile.Was
import cloud.dopp.homes.zeile.Zeile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The permanent notification says what matters now (the owner, 2026-12-10: „Da sollte doch auch schon lange … etwas
 * anderes stehen.“ — das Wichtigste, was die Werkstatt tut, Stand des Hauses; „es ist kein Kalender!“), from Homes'
 * `GET /napi/jetzt`, whose three lines Homes ranks: the first is the title, the others the text, „Alles ruhig“ while
 * nothing matters. Per viewer — the owner (an admin), an admin who is not the owner, a family member — as Homes sends
 * each; the badge at 0 and at n; the locked phone's line names nothing private; a tap opens the first line's place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZeileTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val lesenBefore = LageLeser.lesen
    private val spaeterBefore = LageLeser.spaeter

    @Before
    fun keinNetz() {
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE) // no key store in a test
        LageLeser.lesen = { null }
    }

    @After
    fun seamBack() {
        LageLeser.lesen = lesenBefore
        LageLeser.spaeter = spaeterBefore
    }

    private val wartet = """{"anzahl":3,"liste":"/fuer-dich","entscheidungen":2,"fragen":1,"inbox":"https://laib.example/inbox"}"""

    /** The owner's: his printer gone, two decisions and a card asking, the kitchen lamp on (Homes' three). */
    private val owner = """{"gut":false,"zeilen":[
        {"art":"geraet","text":"Drucker: nicht erreichbar","seite":"/raeume/sensor.drucker"},
        {"art":"wartet","text":"Wartet auf dich: 2 Entscheidungen · 1 Frage","seite":"https://laib.example/inbox"},
        {"art":"an","text":"An: Küche, Wohnzimmer","seite":"/raeume"}],"wartet":$wartet}"""

    /** Petra's, an admin who is not the owner, no favourites: the Werkstatt first, a card running. */
    private val petra = """{"gut":true,"zeilen":[
        {"art":"wartet","text":"Wartet auf dich: 2 Entscheidungen · 1 Frage","seite":"https://laib.example/inbox"},
        {"art":"auftrag","text":"Qwen 4 arbeitet: liest die Logs","id":"t_ecb2a712"}],"wartet":$wartet}"""

    /** Anna's, a family member: no wartet at all (Homes sends it to admins only), the window open, the lamp on. */
    private val anna = """{"gut":true,"zeilen":[
        {"art":"offen","text":"Offen: Fenster Bad","seite":"/raeume/binary_sensor.fenster_bad"},
        {"art":"an","text":"An: Küche"}]}"""

    /** Nothing matters. */
    private val ruhig = """{"gut":true,"zeilen":[],"wartet":{"anzahl":0,"entscheidungen":0,"fragen":0}}"""

    private fun was(json: String, zustand: Zustand? = Zustand.LIVE) = Was(ctx, requireNotNull(Lage.aus(json)) { json }, zustand)

    @Test
    fun theFirstLineIsTheTitleTheOthersTheText() {
        val w = was(owner)
        assertEquals("Drucker: nicht erreichbar", w.titel)
        assertEquals(listOf("Wartet auf dich: 2 Entscheidungen · 1 Frage", "An: Küche, Wohnzimmer"), w.zeilen)
        assertEquals("Wartet auf dich: 2 Entscheidungen · 1 Frage · An: Küche, Wohnzimmer", w.text)
        assertEquals(Was.Ziel.Seite("/raeume/sensor.drucker"), w.ziel)
        assertEquals(3, w.zahl)
    }

    @Test
    fun anAdminWhoIsNotTheOwnerSeesTheWerkstatt() {
        val w = was(petra)
        assertEquals("Wartet auf dich: 2 Entscheidungen · 1 Frage", w.titel)
        assertEquals("Qwen 4 arbeitet: liest die Logs", w.text)
        assertEquals(Was.Ziel.Inbox("https://laib.example/inbox"), w.ziel)
        val karte = was(petra.replaceFirst(Regex("""\{"art":"wartet"[^}]*\},"""), ""))
        assertEquals("a running card first: its card", Was.Ziel.Auftraege("t_ecb2a712"), karte.ziel)
        val fragen = was("""{"gut":true,"zeilen":[{"art":"wartet","text":"Wartet auf dich: 2 Fragen"}],"wartet":{"anzahl":2,"entscheidungen":0,"fragen":2}}""")
        assertEquals("only cards ask: the Aufträge", Was.Ziel.Auftraege(null), fragen.ziel)
    }

    @Test
    fun aFamilyMemberSeesWhatHomesSendsHerNoBadge() {
        val w = was(anna)
        assertEquals("Offen: Fenster Bad", w.titel)
        assertEquals("An: Küche", w.text)
        assertEquals(Was.Ziel.Seite("/raeume/binary_sensor.fenster_bad"), w.ziel)
        assertEquals(0, w.zahl)
    }

    @Test
    fun nothingMattersSaysAllesRuhigAndNothingMore() {
        val w = was(ruhig)
        assertEquals("Alles ruhig", w.titel)
        assertNull(w.text)
        assertEquals(Was.Ziel.App, w.ziel)
        assertEquals("before Homes answered once: no claim of calm", ctx.getString(R.string.home_claim), Was(ctx, Lage.LEER, Zustand.LIVE).titel)
        assertNull("another shape is no answer", Lage.aus("""{"gut":true,"kaputt":[],"fakten":[]}"""))
        val vier = was("""{"gut":true,"zeilen":[{"text":"a"},{"text":"b"},{"text":"c"},{"text":"d"}]}""")
        assertEquals("at most three lines", listOf("b", "c"), vier.zeilen)
    }

    @Test
    fun theLineToHomesBrokenOutranksEverything() {
        val w = was(owner, Zustand.BOX_WEG)
        assertEquals(ctx.getString(Zustand.BOX_WEG.text), w.titel)
        assertEquals("Drucker: nicht erreichbar", w.zeilen.first())
        assertEquals(Was.Ziel.App, w.ziel)
        assertEquals(ctx.getString(Zustand.PAUSE_BILDSCHIRM.text), Was(ctx, Lage.LEER, Zustand.PAUSE_BILDSCHIRM).text)
    }

    /** Owner, 2026-12-24: „Schwarz ist fast leer“ wegdrücken, for the hint and the notification at once, and nothing in between brings it back. */
    @Test
    fun aDevicesMessageCanBePutAway() {
        val leer = """{"gut":true,"zeilen":[{"art":"geraet","text":"Drucker: Schwarz fast leer"},{"art":"an","text":"An: Küche"}]}"""
        LageLeser.neu(ctx, leer, 1L)
        val knopf = Zeile.live(ctx, Zustand.LIVE).actions.single()
        assertEquals("Ausblenden", knopf.title.toString())
        cloud.dopp.homes.zeile.Weg().onReceive(ctx, shadowOf(knopf.actionIntent).savedIntent)
        assertEquals("An: Küche", Was(ctx, LageLeser.lage(ctx), Zustand.LIVE).titel)
        assertNull("a lamp is no message to put away", Zeile.live(ctx, Zustand.LIVE).actions)
        LageLeser.neu(ctx, leer.replace("Schwarz fast leer", "nicht erreichbar"), 2L)
        assertEquals("another message is said", "Drucker: nicht erreichbar", LageLeser.lage(ctx).zeilen.first().text)
        LageLeser.neu(ctx, leer, 3L)
        assertEquals("and the first stays away", listOf("An: Küche"), LageLeser.lage(ctx).zeilen.map { it.text })
        val tag = 24 * 60 * 60 * 1000L
        val jetzt = System.currentTimeMillis()
        assertTrue("a month", "Drucker: Schwarz fast leer" in cloud.dopp.homes.zeile.Weg.texte(ctx, jetzt + 29 * tag))
        assertFalse("then again", "Drucker: Schwarz fast leer" in cloud.dopp.homes.zeile.Weg.texte(ctx, jetzt + 31 * tag))
        ctx.getSharedPreferences("weggedrueckt", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // --- the notifications --------------------------------------------------------------------------------------

    private fun nm() = shadowOf(ctx.getSystemService(NotificationManager::class.java))

    private fun badge(): Notification? = nm().allNotifications.singleOrNull { it.channelId == "wartet" }

    @Test
    fun theBadgeCountsWhatWaitsAndIsGoneAtZero() {
        ServerStore.setBaseUrl(ctx, "https://homes.example")
        LageLeser.neu(ctx, owner, 1L)
        val n = requireNotNull(badge()) { "no badge notification" }
        assertEquals(3, n.number)
        val channel = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel("wartet")
        assertTrue("the badge channel shows a badge", channel.canShowBadge())
        assertTrue("quiet", channel.importance <= NotificationManager.IMPORTANCE_LOW && channel.sound == null)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("3 warten auf dich", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("its tap: Homes' list of what it counts", "/fuer-dich", shadowOf(n.contentIntent).savedIntent.data?.path)

        LageLeser.neu(ctx, ruhig, 2L)
        assertNull("0: no badge", badge())
        LageLeser.neu(ctx, anna, 3L)
        assertNull("a family member: never a badge", badge())
        LageLeser.neu(ctx, petra, 4L)
        assertNotNull(badge())
        LageLeser.vergessen(ctx)
        assertNull("unpaired: gone", badge())
    }

    @Test
    fun theLiveNotificationIsQuietPrivateAndSaysWhatMatters() {
        ServerStore.setBaseUrl(ctx, "https://homes.example") // a page's tap opens it on this Homes
        LageLeser.neu(ctx, owner, 1_765_000_000_000L)
        val n = Zeile.live(ctx, Zustand.LIVE)
        val e = n.extras
        assertEquals("Drucker: nicht erreichbar", e.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Wartet auf dich: 2 Entscheidungen · 1 Frage · An: Küche, Wohnzimmer", e.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("expanded: one under the other", 2, e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.size)
        assertEquals("one button, for the device's message (owner 2026-12-24)", listOf("Ausblenden"), n.actions.map { it.title.toString() })
        assertTrue("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue("alerts once", n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        val channel = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(n.channelId)
        assertTrue(channel.importance <= NotificationManager.IMPORTANCE_LOW)
        assertFalse("the live line never badges", channel.canShowBadge())
        assertEquals("/raeume/sensor.drucker", android.net.Uri.parse(shadowOf(n.contentIntent).savedIntent.dataString).path)

        LageLeser.neu(ctx, ruhig, 2L)
        val still = Zeile.live(ctx, Zustand.LIVE).extras
        assertEquals("Alles ruhig", still.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(still.getCharSequence(Notification.EXTRA_TEXT))
        val alles = listOfNotNull(e.getCharSequence(Notification.EXTRA_TITLE), e.getCharSequence(Notification.EXTRA_TEXT)).joinToString()
        assertFalse(alles.contains("Widgets live"))
    }

    @Test
    fun theLockedPhoneSeesNothingPrivate() {
        for ((json, sagt) in listOf(owner to "Etwas braucht deinen Blick", petra to "3 warten auf dich", anna to "Etwas braucht deinen Blick", ruhig to "Alles ruhig")) {
            LageLeser.neu(ctx, json, 1L)
            val n = Zeile.live(ctx, Zustand.LIVE)
            assertEquals(NotificationCompat.VISIBILITY_PRIVATE, n.visibility)
            val p = n.publicVersion.extras
            assertEquals("Homes", p.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertEquals(sagt, p.getCharSequence(Notification.EXTRA_TEXT).toString())
            val offen = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT)
                .joinToString { p.getCharSequence(it).toString() } + p.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().joinToString()
            listOf("Drucker", "Fenster", "Qwen", "Küche").forEach { assertFalse("$it on the lock screen", offen.contains(it)) }
        }
    }

    @Test
    fun aTapOpensTheMatchingPlace() {
        assertEquals(HomeActivity::class.java.name, Zeile.intent(ctx, Was.Ziel.App).component?.className)
        assertEquals("cloud.dopp.homes://auftrag/t_1", Zeile.intent(ctx, Was.Ziel.Auftraege("t_1")).dataString)
        assertEquals("only https leaves for Laib", HomeActivity::class.java.name, Zeile.intent(ctx, Was.Ziel.Inbox("javascript:x")).component?.className)
        assertEquals(HomeActivity::class.java.name, Zeile.intent(ctx, Was.Ziel.Seite("//elsewhere.example/x")).component?.className)
    }

    /** A jetzt frame asks Homes; a second within the minute waits for the minute's end, never lost, never twice. */
    @Test
    fun aJetztFrameAsksAndTheLastAskWithinTheMinuteWaits() {
        assertEquals(RealtimeProtocol.JetztEvent, RealtimeProtocol.frame("jetzt", "{}"))
        ServerStore.setBaseUrl(ctx, "https://homes.example")
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        LageLeser.vergessen(ctx) // nothing kept from another test's ask
        var asked = 0
        val waiting = mutableListOf<() -> Unit>()
        LageLeser.lesen = { asked++; null }
        LageLeser.spaeter = { _, f -> waiting += f }
        LageLeser.holen(ctx, immer = true)
        Thread.sleep(200)
        LageLeser.holen(ctx)
        LageLeser.holen(ctx)
        assertEquals(1, asked)
        assertEquals("one waits for the minute's end", 1, waiting.size)
    }

    /** Owner, 2026-12-24: „So etwas bleibt übrigens zu lange stehen.“: an ask that must be now is not lost behind one that hangs. */
    @Test
    fun anAskThatMustBeNowComesAfterOneThatHangs() {
        ServerStore.setBaseUrl(ctx, "https://homes.example")
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        LageLeser.neu(ctx, petra, 1L)
        val haengt = java.util.concurrent.CountDownLatch(1)
        val gefragt = java.util.concurrent.atomic.AtomicInteger()
        val spaeter = mutableListOf<Pair<Long, () -> Unit>>()
        LageLeser.lesen = { if (gefragt.incrementAndGet() == 1) null.also { haengt.await() } else ruhig }
        LageLeser.spaeter = { ms, f -> spaeter += ms to f }
        fun bis(was: String, b: () -> Boolean) { repeat(200) { if (!b()) Thread.sleep(10) }; assertTrue(was, b()) }
        LageLeser.holen(ctx, immer = true)
        bis("the first hangs") { gefragt.get() == 1 }
        LageLeser.holen(ctx, immer = true)
        assertEquals("kept for shortly", 3_000L, spaeter.single().first)
        haengt.countDown()
        Thread.sleep(100)
        spaeter.removeAt(0).second()
        bis("gone") { Was(ctx, LageLeser.lage(ctx), null).zahl == 0 }
    }
}
