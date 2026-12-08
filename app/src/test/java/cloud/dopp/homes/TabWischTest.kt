package cloud.dopp.homes

import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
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
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The tabs switch by a sideways swipe (the owner, 2026-12-07: „Wenn man schon Tabs einbaut, dann sollte man per swipe
 * wechseln können.“), through the window as a finger does it: to the left to Skills, to the right back; a tap on a
 * head still switches; a vertical drag and a short swipe do not. A swipe that starts on a card that can be cleared
 * away is the card's („Wegräumen“, #346): the card goes, the tab stays.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TabWischTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/napi/auftraege" -> MockResponse().setBody(
                    """{"karten":[{"id":"t_1","titel":"Alte Prüfung","stand":"blockiert","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-07T10:00:00Z"}]}""",
                )
                "/napi/skills" -> MockResponse().setBody(SkillsTest.LISTE)
                else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"nicht hier"}""")
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun offen(): AuftraegeActivity {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, Intent(ctx, AuftraegeActivity::class.java)).setup().get()
        val http = OkHttpClient.Builder().readTimeout(2, TimeUnit.SECONDS).build()
        a.client = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
        a.laden()
        warte { zeile(a) != null }
        return a
    }

    private fun warte(bis: () -> Boolean) {
        repeat(150) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return
            Thread.sleep(20)
        }
    }

    private fun zeile(a: AuftraegeActivity): View? = a.findViewById<ViewGroup>(R.id.auftraege_liste).let { b ->
        // a row that can be cleared away sits on top of what its swipe uncovers
        (0 until b.childCount).map(b::getChildAt).map { if (it is FrameLayout) it.getChildAt(1) else it }.firstOrNull { it.contentDescription == "Alte Prüfung" }
    }

    /** A finger on [v]'s middle, moved by [dx] and [dy] in steps, through the window. */
    private fun finger(a: AuftraegeActivity, v: View, dx: Float, dy: Float = 0f) {
        val ort = IntArray(2)
        v.getLocationOnScreen(ort)
        val x = ort[0] + v.width / 2f
        val y = ort[1] + v.height / 2f
        val t = SystemClock.uptimeMillis()
        a.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        for (i in 1..SCHRITTE) {
            a.dispatchTouchEvent(MotionEvent.obtain(t, t + i * 16L, MotionEvent.ACTION_MOVE, x + dx * i / SCHRITTE, y + dy * i / SCHRITTE, 0))
        }
        a.dispatchTouchEvent(MotionEvent.obtain(t, t + 200, MotionEvent.ACTION_UP, x + dx, y + dy, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun breite(a: AuftraegeActivity) = a.findViewById<View>(R.id.auftraege_liste_pane).width.toFloat()

    @Test
    fun nachLinksZuDenSkillsUndNachRechtsZurueck() {
        val a = offen()
        assertTrue("the pane is laid out", breite(a) > 0)
        finger(a, a.findViewById(R.id.auftraege_tab_auftraege), -breite(a) * 0.6f)
        assertEquals(AuftraegeActivity.TAB_SKILLS, a.tab)
        warte { a.findViewById<View>(R.id.skills_pane).isShown }
        finger(a, a.findViewById(R.id.auftraege_tab_skills), breite(a) * 0.6f)
        assertEquals(AuftraegeActivity.TAB_AUFTRAEGE, a.tab)
        assertTrue("the list is the same, not drawn anew", zeile(a) != null)
    }

    @Test
    fun einTippAufDenKopfWechseltWeiterhin() {
        val a = offen()
        finger(a, a.findViewById(R.id.auftraege_tab_skills), 0f)
        assertEquals(AuftraegeActivity.TAB_SKILLS, a.tab)
    }

    @Test
    fun senkrechtOderZuKurzBleibtDerTab() {
        val a = offen()
        finger(a, a.findViewById(R.id.auftraege_tab_auftraege), -breite(a) * 0.1f, breite(a) * 0.5f)
        assertEquals("a vertical drag is the list's", AuftraegeActivity.TAB_AUFTRAEGE, a.tab)
        finger(a, a.findViewById(R.id.auftraege_tab_auftraege), -breite(a) * 0.12f)
        assertEquals("too short to switch", AuftraegeActivity.TAB_AUFTRAEGE, a.tab)
    }

    /** The card's swipe wins where it starts on the card: it is cleared away, and the tab stays the Aufträge. */
    @Test
    fun aufEinerKarteRaeumtDerWischSieWegStattZuWechseln() {
        val a = offen()
        val z = zeile(a)!!
        finger(a, z, -breite(a) * 0.6f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600)) // the row slides out and folds away
        assertEquals(AuftraegeActivity.TAB_AUFTRAEGE, a.tab)
        assertTrue("„Weggeräumt · Rückgängig“", a.findViewById<View>(R.id.auftraege_weg_leiste).visibility == View.VISIBLE)
        assertFalse("the card left the list", zeile(a) != null)
    }

    private companion object {
        const val SCHRITTE = 8
    }
}
