package cloud.dopp.homes

import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.Wegraeumen
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPopupMenu
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * „Wegräumen“ (the owner's field report 2026-12-07: „Wie werde ich alte wieder los?“; Homes' `DELETE
 * /napi/auftraege/{id}`, laib Ablauf L-154; how it shows, his report of 2026-12-08): a row swiped aside — „Wegräumen“
 * behind it, strong past the threshold with one tick, springing back short of it —, long pressed, TalkBack's action,
 * or the card's archive button; the row folds away with „‚…‘ weggeräumt · Rückgängig“, which stays through polls for
 * ten seconds, several at once as „2 weggeräumt“; only then is it sent, and it comes back with the reason when Homes
 * refuses or does not answer. The states: idle, held below and past the threshold, waiting (undo), polled while
 * waiting, sending, done, refused, timed out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuftraegeWegraeumenTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var server: MockWebServer
    private val weg = mutableListOf<String>()
    @Volatile private var listen = 0
    @Volatile private var archiviert = false
    @Volatile private var antwort: MockResponse = MockResponse().setBody("""{"id":"t_1","stand":"archiviert"}""")

    private fun karte(id: String, titel: String, stand: String) =
        """{"id":"$id","titel":"$titel","stand":"$stand","art":"auftrag","arbeiter":"claude","aktualisiert":"2026-12-07T10:00:00Z","kontext":null}"""

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.method == "DELETE" -> {
                    synchronized(weg) { weg += request.path.orEmpty() }
                    antwort.also { if (it.status.contains("200")) archiviert = true }
                }
                request.path == "/napi/auftraege" -> MockResponse().also { listen++ }.setBody(
                    """{"karten":[${karte("t_1", "Laib-Prüfung: Release v2.58.0", if (archiviert) "archiviert" else "blockiert")},""" +
                        """${karte("t_2", "Besprechen: #777", "blockiert")}]}""",
                )
                else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"nicht hier"}""")
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private var controller: org.robolectric.android.controller.ActivityController<AuftraegeActivity>? = null

    private fun liste(): AuftraegeActivity {
        val c = Robolectric.buildActivity(AuftraegeActivity::class.java, Intent(ctx, AuftraegeActivity::class.java)).setup()
        controller = c
        val a = c.get()
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        a.client = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
        a.laden()
        warte { titel(a).contains("Besprechen: #777") }
        return a
    }

    private fun warte(bis: () -> Boolean) {
        repeat(150) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The list's rows; a row that can be cleared away sits on top of what a swipe uncovers. */
    private fun zeilen(a: AuftraegeActivity): List<View> = a.findViewById<ViewGroup>(R.id.auftraege_liste).let { b ->
        (0 until b.childCount).map(b::getChildAt).map { if (it is FrameLayout) it.getChildAt(1) else it }
    }
    private fun hinter(row: View): View = (row.parent as View).findViewById(R.id.weg_hinter)
    private fun titel(a: AuftraegeActivity): List<String> = zeilen(a).mapNotNull { it.contentDescription?.toString() }
    private fun zeile(a: AuftraegeActivity, t: String) = zeilen(a).first { it.contentDescription == t }
    private fun leiste(a: AuftraegeActivity) = a.findViewById<View>(R.id.auftraege_weg_leiste)
    private fun leisteText(a: AuftraegeActivity) = a.findViewById<TextView>(R.id.auftraege_weg_text).text.toString()
    private fun rueck(a: AuftraegeActivity) = a.findViewById<View>(R.id.auftraege_weg_rueck)
    private fun fuenfSekunden() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Wegraeumen.RUECK_MS + 100))

    /** The row's slide and fold played out (well inside the undo time). */
    private fun ablaufen() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
    private fun gesendet() = synchronized(weg) { weg.toList() }

    private fun wischen(v: View, dx: Float) {
        halten(v, dx)
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 150, MotionEvent.ACTION_UP, 10f + dx, 12f, 0))
        ablaufen()
    }

    /** The finger down on [v] and moved [dx] sideways, still on the glass. */
    private fun halten(v: View, dx: Float) {
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_MOVE, 10f + dx / 2, 12f, 0))
        ziehen(v, dx)
    }

    private fun ziehen(v: View, dx: Float) {
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 100, MotionEvent.ACTION_MOVE, 10f + dx, 12f, 0))
    }

    @Test
    fun nurEineKarteDesBrettsDieNochDaIst() {
        fun k(stand: String, art: String = "auftrag") = Karte("x", "x", stand, art, "qwen", "2026-12-07T10:00:00Z", null)
        listOf("besprechung", "bereit", "laeuft", "rueckfrage", "pruefung", "fertig", "blockiert").forEach { assertTrue(it, Ansicht.wegraeumbar(k(it))) }
        assertFalse("away already", Ansicht.wegraeumbar(k("archiviert")))
        assertFalse("not a card of the board", Ansicht.wegraeumbar(k("blockiert", "andere")))
        assertFalse(Ansicht.wegraeumbar(null))
    }

    /** Swiped aside: folded away, „‚…‘ weggeräumt · Rückgängig“; after the undo time sent, then under „Erledigt“. */
    @Test
    fun weggewischtGehtNachFuenfSekundenUndStehtUnterErledigt() {
        val a = liste()
        wischen(zeile(a, "Laib-Prüfung: Release v2.58.0"), 400f)
        assertFalse("still in the list", titel(a).contains("Laib-Prüfung: Release v2.58.0"))
        assertEquals(View.VISIBLE, leiste(a).visibility)
        assertEquals("‚Laib-Prüfung: Release v2.58.0‘ weggeräumt", leisteText(a))
        assertEquals(View.VISIBLE, rueck(a).visibility)
        Thread.sleep(200)
        assertTrue("sent before the undo window ended", gesendet().isEmpty())
        fuenfSekunden()
        warte { gesendet().isNotEmpty() && leiste(a).visibility == View.GONE }
        assertEquals(listOf("/napi/auftraege/t_1"), gesendet())
        assertEquals(View.GONE, leiste(a).visibility)
        warte { titel(a).isNotEmpty() }
        assertFalse("back among the open cards", titel(a).contains("Laib-Prüfung: Release v2.58.0"))
        assertTrue("the other card went too", titel(a).contains("Besprechen: #777"))
    }

    /** „Rückgängig“ within the undo time: the card back where it was, Homes never asked. */
    @Test
    fun rueckgaengigFragtNichts() {
        val a = liste()
        zeile(a, "Besprechen: #777").performLongClick()
        val m = ShadowPopupMenu.getLatestPopupMenu()
        assertEquals("Wegräumen", m.menu.getItem(0).title.toString())
        shadowOf(m).onMenuItemClickListener.onMenuItemClick(m.menu.getItem(0))
        ablaufen()
        assertFalse(titel(a).contains("Besprechen: #777"))
        rueck(a).performClick()
        assertTrue(titel(a).contains("Besprechen: #777"))
        assertEquals(View.GONE, leiste(a).visibility)
        fuenfSekunden()
        Thread.sleep(200)
        assertTrue("undone, yet sent: ${gesendet()}", gesendet().isEmpty())
    }

    /** A short drag is no swipe: the row slides back, nothing happens. */
    @Test
    fun einKurzerZugIstKeinWisch() {
        val a = liste()
        val z = zeile(a, "Besprechen: #777")
        val t = SystemClock.uptimeMillis()
        z.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        z.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_MOVE, 11f, 30f, 0))
        z.dispatchTouchEvent(MotionEvent.obtain(t, t + 100, MotionEvent.ACTION_UP, 11f, 30f, 0))
        assertTrue(titel(a).contains("Besprechen: #777"))
        assertEquals(View.GONE, leiste(a).visibility)
    }

    /** Refused (a running card: Homes says to stop it first): the card comes back, the line says why. */
    @Test
    fun abgelehntKommtSieZurueckMitDemGrund() {
        antwort = MockResponse().setResponseCode(409).setBody("""{"fehler":"Dieser Auftrag läuft gerade. Halte ihn erst an, dann kannst du ihn wegräumen."}""")
        val a = liste()
        wischen(zeile(a, "Laib-Prüfung: Release v2.58.0"), -400f)
        fuenfSekunden()
        warte { titel(a).contains("Laib-Prüfung: Release v2.58.0") }
        assertTrue(titel(a).contains("Laib-Prüfung: Release v2.58.0"))
        assertEquals("Nicht weggeräumt: Dieser Auftrag läuft gerade. Halte ihn erst an, dann kannst du ihn wegräumen.", leisteText(a))
        assertEquals("no undo for a refusal", View.GONE, rueck(a).visibility)
    }

    /** Homes too slow: an honest sentence, the card back. */
    @Test
    fun zeitUeberschrittenSagtEs() {
        antwort = MockResponse().setBody("""{"id":"t_1","stand":"archiviert"}""").setHeadersDelay(3, TimeUnit.SECONDS)
        val a = liste()
        wischen(zeile(a, "Laib-Prüfung: Release v2.58.0"), 400f)
        fuenfSekunden()
        assertEquals("Räumt weg …", leisteText(a))
        warte { leisteText(a).startsWith("Nicht weggeräumt") }
        assertEquals("Nicht weggeräumt: " + AuftraegeActivity.satz(ctx, AuftraegeClient.Antwort.Zeit), leisteText(a))
        assertTrue(titel(a).contains("Laib-Prüfung: Release v2.58.0"))
    }

    /** The open card's archive button: the card closes, the list says „Weggeräumt“; leaving the screen sends it at once. */
    @Test
    fun derKnopfDerKarteUndVerlassenSendetSofort() {
        val a = liste()
        a.oeffne("t_2")
        val knopf = a.findViewById<View>(R.id.auftraege_wegraeumen)
        // the card's own view is 404 here: the button shows once the card is drawn, so draw it from the list's
        a.karte.zeigen(AuftraegeClient.Antwort.Ok(cloud.dopp.homes.auftraege.Verlauf(Karte("t_2", "Besprechen: #777", "blockiert", "auftrag", "claude", "2026-12-07T10:00:00Z", null), emptyList())))
        assertEquals(View.VISIBLE, knopf.visibility)
        knopf.performClick()
        assertEquals(null, a.offen)
        assertFalse(titel(a).contains("Besprechen: #777"))
        assertEquals(View.VISIBLE, leiste(a).visibility)
        controller!!.pause()
        warte { gesendet().isNotEmpty() }
        assertEquals(listOf("/napi/auftraege/t_2"), gesendet())
    }

    /** Held short of the threshold: „Wegräumen“ behind it, soft, on the side it uncovers; let go, the row springs back. */
    @Test
    fun unterDerSchwelleSpringtSieZurueck() {
        val a = liste()
        val z = zeile(a, "Besprechen: #777")
        assertEquals("nothing behind a row at rest", View.INVISIBLE, hinter(z).visibility)
        halten(z, 60f)
        val h = hinter(z)
        assertEquals(View.VISIBLE, h.visibility)
        assertEquals(60f, z.translationX)
        assertEquals("Wegräumen", h.findViewById<TextView>(R.id.weg_wort).text.toString())
        assertFalse("not yet strong", h.isActivated)
        assertEquals("on the left, where the row uncovers it", View.LAYOUT_DIRECTION_LTR, h.layoutDirection)
        assertEquals(60, h.clipBounds!!.right)
        assertEquals("no tick short of the threshold", -1, shadowOf(z).lastHapticFeedbackPerformed())
        val t = SystemClock.uptimeMillis()
        z.dispatchTouchEvent(MotionEvent.obtain(t, t + 150, MotionEvent.ACTION_UP, 70f, 12f, 0))
        ablaufen()
        assertEquals(0f, z.translationX)
        assertEquals(View.INVISIBLE, h.visibility)
        assertTrue(titel(a).contains("Besprechen: #777"))
        assertEquals(View.GONE, leiste(a).visibility)
    }

    /** Past the threshold it turns strong with one tick, and back under it soft again; a swipe left shows it on the right. */
    @Test
    fun ueberDerSchwelleWirdEsStarkMitEinemTick() {
        val a = liste()
        val z = zeile(a, "Besprechen: #777")
        assertTrue("the row is laid out", z.width > 200)
        halten(z, -(z.width / 2f))
        val h = hinter(z)
        assertTrue("strong past a third", h.isActivated)
        assertEquals(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE, shadowOf(z).lastHapticFeedbackPerformed())
        assertEquals("on the right, where the row uncovers it", View.LAYOUT_DIRECTION_RTL, h.layoutDirection)
        assertEquals(h.width - z.width / 2, h.clipBounds!!.left)
        ziehen(z, -40f)
        assertFalse("soft again under it", h.isActivated)
        assertEquals(HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE, shadowOf(z).lastHapticFeedbackPerformed())
        ziehen(z, -(z.width / 2f))
        val t = SystemClock.uptimeMillis()
        z.dispatchTouchEvent(MotionEvent.obtain(t, t + 150, MotionEvent.ACTION_UP, 10f - z.width / 2f, 12f, 0))
        ablaufen()
        assertFalse(titel(a).contains("Besprechen: #777"))
        assertEquals("‚Besprechen: #777‘ weggeräumt", leisteText(a))
    }

    /** The undo stays at least eight seconds, and a poll meanwhile neither shows the card nor takes the undo away. */
    @Test
    fun einPollImRueckgaengigFensterLaesstAllesStehen() {
        val a = liste()
        wischen(zeile(a, "Laib-Prüfung: Release v2.58.0"), 400f)
        val vorher = listen
        a.laden()
        warte { listen > vorher }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8_000))
        warte { false }
        assertTrue("polled", listen > vorher)
        assertFalse("shown again by the poll", titel(a).contains("Laib-Prüfung: Release v2.58.0"))
        assertEquals(View.VISIBLE, leiste(a).visibility)
        assertEquals("‚Laib-Prüfung: Release v2.58.0‘ weggeräumt", leisteText(a))
        assertEquals(View.VISIBLE, rueck(a).visibility)
        assertTrue("sent within eight seconds: ${gesendet()}", gesendet().isEmpty())
        rueck(a).performClick()
        assertTrue("undo after a poll brings it back", titel(a).contains("Laib-Prüfung: Release v2.58.0"))
    }

    /** Two cleared in a row: „2 weggeräumt“, and „Rückgängig“ brings both back. */
    @Test
    fun zweiNacheinanderEinRueckgaengigFuerBeide() {
        val a = liste()
        wischen(zeile(a, "Laib-Prüfung: Release v2.58.0"), 400f)
        wischen(zeile(a, "Besprechen: #777"), -400f)
        assertEquals("2 weggeräumt", leisteText(a))
        assertTrue(titel(a).isEmpty())
        rueck(a).performClick()
        assertTrue(titel(a).containsAll(listOf("Laib-Prüfung: Release v2.58.0", "Besprechen: #777")))
        fuenfSekunden()
        Thread.sleep(200)
        assertTrue("undone, yet sent: ${gesendet()}", gesendet().isEmpty())
    }

    /** Two cleared in a row and left alone: both sent when the time is over, not the first at the second's swipe. */
    @Test
    fun zweiNacheinanderGehenZusammen() {
        val a = liste()
        wischen(zeile(a, "Laib-Prüfung: Release v2.58.0"), 400f)
        wischen(zeile(a, "Besprechen: #777"), 400f)
        Thread.sleep(200)
        assertTrue("the first sent at the second's swipe", gesendet().isEmpty())
        fuenfSekunden()
        warte { gesendet().size == 2 }
        assertEquals(listOf("/napi/auftraege/t_1", "/napi/auftraege/t_2"), gesendet())
    }

    /** TalkBack: the row's action „Wegräumen“ clears it away like the swipe. */
    @Test
    fun talkBackHatDieAktion() {
        val a = liste()
        val z = zeile(a, "Besprechen: #777")
        val info = AccessibilityNodeInfoCompat.wrap(z.createAccessibilityNodeInfo())
        val aktion = info.actionList.first { it.label == "Wegräumen" }
        assertTrue(z.performAccessibilityAction(aktion.id, null))
        ablaufen()
        assertFalse(titel(a).contains("Besprechen: #777"))
        assertEquals("‚Besprechen: #777‘ weggeräumt", leisteText(a))
    }

    @Test
    fun einLangerTitelWirdGekuerzt() {
        assertEquals("Elektroauto bewerten", Wegraeumen.kurz(" Elektroauto bewerten "))
        val k = Wegraeumen.kurz("Laib-Prüfung: Release v2.58.0 mit allen Templates und dem Kernel")
        assertTrue(k, k.endsWith("…") && k.length <= 33)
        assertEquals("Laib-Prüfung: Release v2.58.0…", k)
    }
}
