package cloud.dopp.homes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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
import java.util.concurrent.TimeUnit

/**
 * The Skills tab drawn whole, to be looked at (the owner's sketch 2026-12-06): the list and a skill's detail on a
 * phone, both side by side on an unfolded screen, and a trial's card with its chip. Drawn into
 * `build/widget-preview/skills-<name>.png` (and `$WIDGET_PREVIEW_DIR`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SkillsPreviewTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    p == "/napi/skills" -> MockResponse().setBody(SkillsTest.LISTE)
                    p == "/napi/auftraege" -> MockResponse().setBody("""{"karten":[]}""")
                    p.startsWith("/napi/auftraege/") -> MockResponse().setBody(SkillsTest.PROBE_KARTE)
                    else -> MockResponse().setBody("""{"id":"t_8"}""")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun offen(): AuftraegeActivity {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        a.client = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        warte { a.skills.skills != null }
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

    private fun zeichne(a: AuftraegeActivity, name: String) {
        val root = a.findViewById<View>(R.id.auftraege_root)
        val dm = a.resources.displayMetrics
        val w = (a.resources.configuration.screenWidthDp * dm.density).toInt()
        val h = (a.resources.configuration.screenHeightDp * dm.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        root.draw(Canvas(bmp))
        assertTrue(root.measuredHeight > 0)
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "skills-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun telefon() {
        val a = offen()
        zeichne(a, "telefon-liste")
        a.waehleSkill("versionen")
        zeichne(a, "telefon-detail")
        a.oeffne("t_8")
        warte { a.findViewById<View>(R.id.auftraege_probe).visibility == View.VISIBLE }
        zeichne(a, "telefon-probe")
    }

    @Test
    @Config(qualifiers = "w900dp-h700dp-xhdpi")
    fun tablet() {
        val a = offen()
        a.waehleSkill("versionen")
        zeichne(a, "tablet-detail")
    }
}
