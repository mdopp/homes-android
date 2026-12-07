package cloud.dopp.homes

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Card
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
 * The permanent notification says what matters now (the owner, 2026-12-07: „Die Zeile sieht aber noch immer so einfach
 * aus. Das kann mehr oder? Und auch badges am Icon könnten nutzbar sein.“), from Homes' `GET /napi/jetzt`: each state —
 * something broken, something waiting, all calm — for the owner (an admin) and a family member, the badge at 0 and at
 * n, and the locked phone's line, which names nothing private. It never says „Widgets live“ again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZeileTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val lesenBefore = LageLeser.lesen

    @Before
    fun keinNetz() {
        LageLeser.lesen = { null }
    }

    @After
    fun seamBack() {
        LageLeser.lesen = lesenBefore
    }

    private val fakten = """[{"art":"muell","text":"Morgen: Gelbe Tonne","seite":"/kalender"},
        {"art":"kalender","text":"Heute 14:00: Zahnarzt","seite":"/kalender"},
        {"art":"auftrag","text":"Qwen 4 arbeitet: liest die Logs","id":"t_ecb2a712"},
        {"art":"energie","text":"Haus 260 W · heute 5,3 kWh erzeugt","seite":"/energie"}]"""
    private val wartet = """{"entscheidungen":2,"fragen":1,"inbox":"https://laib.example/inbox"}"""
    private val kueche = """{"entity_id":"light.kueche","name":"Küche","an":true}"""

    /** The owner's: his printer gone, two decisions and a card asking, the day's facts. */
    private val kaputt = """{"gut":false,"kaputt":[{"art":"geraet","text":"Drucker: nicht erreichbar","seite":"/raeume/sensor.drucker"}],
        "wartet":$wartet,"fakten":$fakten,"schalter":$kueche}"""

    /** The owner's, nothing broken, three waiting. */
    private val warten = """{"gut":true,"kaputt":[],"wartet":$wartet,"fakten":$fakten,"schalter":$kueche}"""

    /** The owner's, all calm: nothing waits. */
    private val ruhig = """{"gut":true,"kaputt":[],"wartet":{"entscheidungen":0,"fragen":0,"inbox":"https://laib.example/inbox"},
        "fakten":[{"art":"muell","text":"Morgen: Gelbe Tonne"}],"schalter":$kueche}"""

    /** Anna's, a family member: no wartet at all (Homes sends it to admins only), her lamp off. */
    private val anna = """{"gut":true,"kaputt":[],"fakten":[{"art":"kalender","text":"Heute 14:00: Zahnarzt"}],
        "schalter":{"entity_id":"light.flur","name":"Flur","an":false}}"""

    private fun was(json: String, zustand: Zustand? = Zustand.LIVE, sprechen: Boolean = true) =
        Was(ctx, requireNotNull(Lage.aus(json)) { json }, zustand, sprechen)

    @Test
    fun somethingBrokenIsTheTitleAndWhatWaitsTheFirstLine() {
        val w = was(kaputt)
        assertEquals("Drucker: nicht erreichbar", w.titel)
        assertEquals(
            listOf("2 Entscheidungen · 1 Auftrag fragt dich", "Morgen: Gelbe Tonne", "Heute 14:00: Zahnarzt", "Qwen 4 arbeitet: liest die Logs"),
            w.zeilen,
        )
        assertEquals("2 Entscheidungen · 1 Auftrag fragt dich · Morgen: Gelbe Tonne", w.text)
        assertEquals(Was.Ziel.Seite("/raeume/sensor.drucker"), w.ziel)
        assertEquals(listOf(Was.Knopf.Sprechen, Was.Knopf.Inbox("https://laib.example/inbox"), Was.Knopf.Auftraege), w.knoepfe)
        assertEquals(3, w.zahl)
    }

    @Test
    fun whatWaitsIsTheTitleWhenNothingIsBroken() {
        val w = was(warten)
        assertEquals("2 Entscheidungen · 1 Auftrag fragt dich", w.titel)
        assertEquals("Morgen: Gelbe Tonne · Heute 14:00: Zahnarzt", w.text)
        assertEquals(4, w.zeilen.size)
        assertEquals(Was.Ziel.Inbox("https://laib.example/inbox"), w.ziel)
        assertTrue("no lamp while something waits", w.knoepfe.none { it is Was.Knopf.Schalten })
        val eine = was("""{"gut":true,"kaputt":[],"wartet":{"entscheidungen":0,"fragen":2},"fakten":[]}""")
        assertEquals("2 Aufträge fragen dich", eine.titel)
        assertEquals("only cards ask: the Aufträge", Was.Ziel.Auftraege(null), eine.ziel)
    }

    @Test
    fun calmSaysTheHouseIsWellOnlyWhileHomesSaysSo() {
        val w = was(ruhig)
        assertEquals("Deinem Zuhause geht es gut.", w.titel)
        assertEquals("Morgen: Gelbe Tonne", w.text)
        assertEquals(Was.Ziel.App, w.ziel)
        assertEquals(0, w.zahl)
        val lampe = w.knoepfe.filterIsInstance<Was.Knopf.Schalten>().single()
        assertEquals("Küche aus", w.schaltenWort(lampe.s))
        assertEquals(listOf(Was.Knopf.Sprechen, lampe), w.knoepfe)
        assertEquals("never a lie: a box not well", ctx.getString(R.string.home_claim), was(ruhig.replace("\"gut\":true", "\"gut\":false")).titel)
        assertEquals("before Homes answered once", ctx.getString(R.string.home_claim), Was(ctx, Lage.LEER, Zustand.LIVE, false).titel)
        assertNull("live and nothing known: no text", Was(ctx, Lage.LEER, Zustand.LIVE, false).text)
    }

    @Test
    fun aFamilyMemberSeesHerOwnThingsOnlyNoInboxNoAuftraege() {
        val w = was(anna)
        assertEquals("Deinem Zuhause geht es gut.", w.titel)
        assertEquals("Heute 14:00: Zahnarzt", w.text)
        assertEquals(0, w.zahl)
        assertTrue(w.knoepfe.none { it is Was.Knopf.Inbox || it is Was.Knopf.Auftraege })
        val lampe = w.knoepfe.filterIsInstance<Was.Knopf.Schalten>().single()
        assertEquals("Flur an", w.schaltenWort(lampe.s))
        assertEquals(listOf(Was.Knopf.Schalten(lampe.s)), was(anna, sprechen = false).knoepfe)
    }

    @Test
    fun theLineToHomesBrokenOutranksEverything() {
        val w = was(kaputt, Zustand.BOX_WEG)
        assertEquals(ctx.getString(Zustand.BOX_WEG.text), w.titel)
        assertEquals("Drucker: nicht erreichbar", w.zeilen.first())
        assertEquals(Was.Ziel.App, w.ziel)
        assertEquals("paused, nothing known: the pause says itself", ctx.getString(Zustand.PAUSE_BILDSCHIRM.text), Was(ctx, Lage.LEER, Zustand.PAUSE_BILDSCHIRM, false).text)
    }

    @Test
    fun aLampsButtonIsNoneForALockAndAtMostThreeButtons() {
        val schloss = was(ruhig.replace("light.kueche", "lock.haustuer"))
        assertTrue(schloss.knoepfe.none { it is Was.Knopf.Schalten })
        assertTrue(listOf(kaputt, warten, ruhig, anna).all { was(it).knoepfe.size <= 3 })
    }

    // --- the notifications --------------------------------------------------------------------------------------

    private fun nm() = shadowOf(ctx.getSystemService(NotificationManager::class.java))

    private fun badge(): Notification? = nm().allNotifications.singleOrNull { it.channelId == "wartet" }

    @Test
    fun theBadgeCountsWhatWaitsAndIsGoneAtZero() {
        LageLeser.neu(ctx, warten, 1L)
        val n = assertNotNullAnd(badge())
        assertEquals(3, n.number)
        val channel = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel("wartet")
        assertTrue("the badge channel shows a badge", channel.canShowBadge())
        assertTrue("quiet", channel.importance <= NotificationManager.IMPORTANCE_LOW && channel.sound == null)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("3 warten auf dich", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("its tap: the Inbox", "https://laib.example/inbox", shadowOf(n.contentIntent).savedIntent.dataString)

        LageLeser.neu(ctx, ruhig, 2L)
        assertNull("0: no badge", badge())
        LageLeser.neu(ctx, anna, 3L)
        assertNull("a family member: never a badge", badge())
        LageLeser.neu(ctx, warten, 4L)
        LageLeser.vergessen(ctx)
        assertNull("unpaired: gone", badge())
    }

    private fun assertNotNullAnd(n: Notification?): Notification {
        assertNotNull("no badge notification", n)
        return requireNotNull(n)
    }

    @Test
    fun theLiveNotificationIsQuietPrivateAndSaysWhatMatters() {
        LageLeser.neu(ctx, kaputt, 1_765_000_000_000L)
        val n = Zeile.live(ctx, Zustand.LIVE)
        val e = n.extras
        assertEquals("Drucker: nicht erreichbar", e.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("2 Entscheidungen · 1 Auftrag fragt dich · Morgen: Gelbe Tonne", e.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(4, e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.size)
        assertEquals(listOf("Inbox", "Aufträge"), n.actions.map { it.title.toString() }) // no Sprechen: this Homes does not offer it
        assertTrue("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue("alerts once", n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(1_765_000_000_000L, n.`when`)
        val channel = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(n.channelId)
        assertTrue(channel.importance <= NotificationManager.IMPORTANCE_LOW)
        assertFalse("the live line never badges", channel.canShowBadge())
        val alles = listOfNotNull(e.getCharSequence(Notification.EXTRA_TITLE), e.getCharSequence(Notification.EXTRA_TEXT)).joinToString()
        assertFalse(alles.contains("Widgets live"))
    }

    @Test
    fun theLockedPhoneSeesNothingPrivate() {
        for ((json, sagt) in listOf(kaputt to "3 warten auf dich", warten to "3 warten auf dich", anna to "Deinem Zuhause geht es gut.")) {
            LageLeser.neu(ctx, json, 1L)
            val n = Zeile.live(ctx, Zustand.LIVE)
            assertEquals(NotificationCompat.VISIBILITY_PRIVATE, n.visibility)
            val p = n.publicVersion.extras
            assertEquals("Homes", p.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertEquals(sagt, p.getCharSequence(Notification.EXTRA_TEXT).toString())
            val offen = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT)
                .joinToString { p.getCharSequence(it).toString() } + p.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().joinToString()
            listOf("Drucker", "Zahnarzt", "Tonne", "Qwen", "Küche", "Flur").forEach { assertFalse("$it on the lock screen", offen.contains(it)) }
        }
        LageLeser.neu(ctx, """{"gut":true,"kaputt":[{"art":"geraet","text":"Drucker: nicht erreichbar"}],"fakten":[]}""", 1L)
        assertEquals("Etwas braucht deinen Blick", Zeile.live(ctx, Zustand.LIVE).publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun hisLampsFrameTurnsItsButtonWithoutARequest() {
        LageLeser.neu(ctx, ruhig, 1L)
        assertEquals(listOf("Küche aus"), Zeile.live(ctx, Zustand.LIVE).actions.map { it.title.toString() })
        LageLeser.karte(ctx, "light.kueche", Card("light.kueche", "Küche", "light", null, "off", null))
        assertEquals(listOf("Küche an"), Zeile.live(ctx, Zustand.LIVE).actions.map { it.title.toString() })
        val tap = shadowOf(Zeile.live(ctx, Zustand.LIVE).actions.single().actionIntent).savedIntent
        assertEquals("the shortcut's own way, behind the device lock", "cloud.dopp.homes.widget.WidgetActionActivity", tap.component?.className)
    }

    @Test
    fun aTapOpensTheMatchingPlace() {
        LageLeser.neu(ctx, warten, 1L)
        assertEquals("https://laib.example/inbox", shadowOf(Zeile.live(ctx, Zustand.LIVE).contentIntent).savedIntent.dataString)
        assertEquals(HomeActivity::class.java.name, Zeile.intent(ctx, Was.Ziel.App).component?.className)
        assertEquals("cloud.dopp.homes://auftrag/t_1", Zeile.intent(ctx, Was.Ziel.Auftraege("t_1")).dataString)
        assertEquals("only https leaves for Laib", HomeActivity::class.java.name, Zeile.intent(ctx, Was.Ziel.Inbox("javascript:x")).component?.className)
        assertEquals(HomeActivity::class.java.name, Zeile.intent(ctx, Was.Ziel.Seite("//elsewhere.example/x")).component?.className)
        val sprechen = HomeActivity.sprechen(ctx)
        assertEquals(HomeActivity::class.java.name, sprechen.component?.className)
    }
}
