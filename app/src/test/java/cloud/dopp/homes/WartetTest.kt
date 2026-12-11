package cloud.dopp.homes

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.zeile.Lage
import cloud.dopp.homes.zeile.LageLeser
import cloud.dopp.homes.zeile.Was
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The owner, 2026-12-11: „Die App sagt mir in der Übersicht, dass 3 Dinge auf mich warten … aber wo und welche …
 * finde ich nirgends. … Ein Frontend muss immer konsistent sein!“ Homes counts what waits once (homes
 * internal/warten) and sends it in `GET /napi/jetzt`'s `wartet`: the badge, its notification, Start's row „Wartet auf
 * dich“ and the notification's line all say that number and its parts, and every tap opens Homes' list `/wartet`,
 * which shows exactly those items. At 0 nothing shows, no „0“. Per viewer: the owner, an admin who is not the owner
 * (the same answer), a family member (no `wartet` at all).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WartetTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val lesenBefore = LageLeser.lesen

    private val satz = "1 Entscheidung in der Inbox · 1 Frage auf dem Auftragsbrett · 1 gescheiterter Auftrag"

    /** The owner's and petra's: Homes' one count, 3. */
    private val admin = """{"gut":true,"zeilen":[{"art":"wartet","text":"Wartet auf dich: $satz","seite":"/wartet"}],
        "wartet":{"anzahl":3,"satz":"$satz","liste":"/wartet","entscheidungen":1,"fragen":2,"inbox":"https://laib.example/inbox"}}"""

    /** Anna's, a family member: Homes sends her no wartet. */
    private val anna = """{"gut":true,"zeilen":[{"art":"an","text":"An: Küche"}]}"""

    /** Nothing waits. */
    private val nichts = """{"gut":true,"zeilen":[],"wartet":{"anzahl":0,"liste":"/wartet","entscheidungen":0,"fragen":0}}"""

    @Before
    fun gekoppelt() {
        LageLeser.lesen = { null }
        ServerStore.setBaseUrl(ctx, "https://homes.example")
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
    }

    @After
    fun zu() {
        LageLeser.lesen = lesenBefore
        LageLeser.vergessen(ctx)
        ServerStore.clear(ctx)
        TokenStore.clear(ctx)
        EinrichtungStore.clear(ctx)
    }

    private fun badge(): Notification? = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications
        .singleOrNull { it.channelId == "wartet" }

    private fun start(): HomeActivity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()

    @Test
    fun theBadgeTheNotificationAndStartSayTheOneCountAndOpenItsList() {
        for (wer in listOf("michael", "petra")) { // the owner and an admin who is not the owner get the same answer
            LageLeser.neu(ctx, admin, 1L)
            val n = requireNotNull(badge()) { "$wer: no badge" }
            assertEquals(wer, 3, n.number)
            assertEquals(wer, "3 warten auf dich: $satz", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            assertEquals(wer, "3 warten auf dich", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            assertEquals("$wer: the badge opens the list", "https://homes.example/wartet", shadowOf(n.contentIntent).savedIntent.dataString)

            val a = start()
            assertEquals(wer, View.VISIBLE, a.findViewById<View>(R.id.wartet_section).visibility)
            assertEquals("$wer: Start says the badge's number", n.number.toString(), a.findViewById<TextView>(R.id.wartet_zahl).text.toString())
            assertEquals(wer, satz, a.findViewById<TextView>(R.id.wartet_satz).text.toString())
            a.findViewById<View>(R.id.wartet_section).performClick()
            assertEquals("$wer: Start's row opens the list", "https://homes.example/wartet", shadowOf(a).nextStartedActivity?.dataString)

            val was = Was(ctx, requireNotNull(Lage.aus(admin)), null)
            assertEquals(Was.Ziel.Seite("/wartet"), was.ziel)
            assertEquals(Was.Ziel.Seite("/wartet"), was.zahlZiel)
        }
    }

    @Test
    fun atZeroAndForTheFamilyNothingShows() {
        for (json in listOf(nichts, anna)) {
            LageLeser.neu(ctx, json, 1L)
            assertNull("no badge", badge())
            val a = start()
            assertEquals("no row", View.GONE, a.findViewById<View>(R.id.wartet_section).visibility)
            assertEquals(0, Was(ctx, requireNotNull(Lage.aus(json)), null).zahl)
        }
    }

    /** A Homes before the one count sends only entscheidungen and fragen: the sum, the old taps. */
    @Test
    fun anOlderHomesStillSums() {
        val alt = requireNotNull(Lage.aus("""{"gut":true,"zeilen":[],"wartet":{"entscheidungen":2,"fragen":1,"inbox":"https://laib.example/inbox"}}"""))
        val was = Was(ctx, alt, null)
        assertEquals(3, was.zahl)
        assertEquals(Was.Ziel.Inbox("https://laib.example/inbox"), was.zahlZiel)
    }
}
