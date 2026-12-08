package cloud.dopp.homes

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * A row of the Aufträge swiped aside, drawn to be looked at (the owner's field report 2026-12-08: „Wenn ich einen
 * Auftrag zur Seite swipe, wird mir nicht angezeigt, dass dieser jetzt gelöscht wird“): short of the threshold, past
 * it, and the undo bar after letting go — dark, on a 360 and a 411 dp phone. Drawn into
 * `build/widget-preview/wischen-<state>-<width>.png` (and `$WIDGET_PREVIEW_DIR`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class WischPreviewTest {

    private lateinit var server: MockWebServer

    private fun karte(id: String, titel: String, stand: String, zeit: String) =
        """{"id":"$id","titel":"$titel","stand":"$stand","art":"auftrag","arbeiter":"claude","aktualisiert":"$zeit","kontext":null}"""

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/napi/auftraege" -> MockResponse().setBody(
                    """{"karten":[${karte("t_1", "Elektroauto bewerten", "rueckfrage", "2026-12-08T09:00:00Z")},""" +
                        """${karte("t_2", "Laib-Prüfung: Release v2.58.0", "blockiert", "2026-12-08T08:00:00Z")},""" +
                        """${karte("t_3", "Drucker im Büro findet das Telefon nicht", "besprechung", "2026-12-07T18:00:00Z")},""" +
                        """${karte("t_4", "Modelltest Qwen 4 gegen Gemma", "fertig", "2026-12-07T10:00:00Z")}]}""",
                )
                else -> MockResponse().setBody("""{"skills":[]}""")
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun liste(): AuftraegeActivity {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java, Intent(ctx, AuftraegeActivity::class.java)).setup().get()
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        a.client = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
        a.laden()
        warte { zeile(a, "Laib-Prüfung: Release v2.58.0") != null }
        return a
    }

    private fun warte(bis: () -> Boolean) {
        repeat(150) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return
            Thread.sleep(20)
        }
    }

    private fun zeile(a: AuftraegeActivity, titel: String): View? = a.findViewById<ViewGroup>(R.id.auftraege_liste).let { b ->
        (0 until b.childCount).map(b::getChildAt).map { if (it is FrameLayout) it.getChildAt(1) else it }.firstOrNull { it.contentDescription == titel }
    }

    private fun halten(v: View, dx: Float) {
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_MOVE, 10f + dx / 2, 12f, 0))
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 100, MotionEvent.ACTION_MOVE, 10f + dx, 12f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) // the box's growing played out
    }

    private fun loslassen(v: View, dx: Float) {
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(MotionEvent.obtain(t, t + 150, MotionEvent.ACTION_UP, 10f + dx, 12f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
    }

    /** The screen measured and laid out at the phone's size. */
    private fun auslegen(a: AuftraegeActivity): View {
        val root = a.findViewById<View>(R.id.auftraege_root)
        val dm = a.resources.displayMetrics
        val w = (a.resources.configuration.screenWidthDp * dm.density).toInt()
        val h = (a.resources.configuration.screenHeightDp * dm.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        return root
    }

    private fun zeichne(a: AuftraegeActivity, name: String) {
        val root = auslegen(a)
        val w = root.width
        val h = root.height
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        root.draw(Canvas(bmp))
        val breite = a.resources.configuration.screenWidthDp
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "wischen-$name-$breite.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun alle() {
        val a = liste()
        auslegen(a)
        val z = zeile(a, "Laib-Prüfung: Release v2.58.0")!!
        halten(z, z.width * 0.22f)
        assertTrue(z.translationX > 0)
        zeichne(a, "1-kurz")
        halten(z, -z.width * 0.4f)
        zeichne(a, "2-weit")
        loslassen(z, -z.width * 0.4f)
        zeile(a, "Elektroauto bewerten")!!.let { e -> halten(e, e.width * 0.7f); loslassen(e, e.width * 0.7f) }
        zeichne(a, "3-zwei-weggeraeumt")
        a.weg.rueckgaengig()
        auslegen(a) // the rows drawn anew by the undo laid out, as the next frame would
        zeile(a, "Elektroauto bewerten")!!.let { e -> halten(e, e.width * 0.7f); loslassen(e, e.width * 0.7f) }
        assertTrue("cleared, not opened", a.offen == null)
        zeichne(a, "4-weggeraeumt")
    }

    @Test
    fun telefon411() = alle()

    @Test
    @Config(qualifiers = "w360dp-h780dp-night-xxhdpi")
    fun telefon360() = alle()
}
