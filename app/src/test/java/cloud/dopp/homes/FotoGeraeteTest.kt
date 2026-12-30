package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.fotos.GeraeteActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The devices for the photos from anywhere (homes ADR 0013) against Homes' answers; invented names only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class FotoGeraeteTest {
    private val gebeten = CopyOnWriteArrayList<JSONObject>()

    @Volatile private var geraete = ""

    /** Homes says nothing more after the answer with the password: nothing overwrites what the page kept. */
    @Volatile private var stumm = false

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                var mehr = ""
                if (stumm) return MockResponse().setResponseCode(502)
                if (request.method == "POST") {
                    val o = JSONObject(request.body.readUtf8()).also(gebeten::add)
                    if (o.getString("tun") == "neu") mehr = ""","link":"$LINK","passwort":"$PASSWORT"""".also { stumm = true } else geraete = ""
                }
                return MockResponse().setBody("""{"geraete":[$geraete],"adresse":"https://immich.example.org"$mehr}""")
            }
        }
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun auf() {
        server.start()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx)
    }

    @After fun zu() = server.shutdown()

    private fun warte(was: String, b: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gebeten")
    }

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }

    private fun worte(v: View) = texte(v).map { it.text.toString() }

    private fun tippen(v: View, wort: String) {
        var ziel: View? = texte(v).last { it.text.toString() == wort }
        while (ziel != null && !ziel.hasOnClickListeners()) ziel = ziel.parent as? View
        ziel!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    private fun seite(wort: String): Activity = Robolectric.buildActivity(GeraeteActivity::class.java).setup().visible().get().also { a -> warte(wort) { wort in worte(a.window.decorView) } }

    @Test
    fun aNewDeviceGetsItsCodeAndThePasswordIsNeverKept() {
        val a = seite("Noch kein Gerät")
        tippen(a.window.decorView, "Neues Gerät")
        views(blatt()).filterIsInstance<EditText>().single().setText(" PC von Kim ")
        tippen(blatt(), "Zertifikat erstellen")
        warte("the code") { "Passwort: $PASSWORT" in worte(blatt()) }
        assertEquals("""{"tun":"neu","name":"PC von Kim"}""", gebeten.single().toString())
        malen(blatt(), "code")
        assertFalse("the link has no camera to be read from but the code", worte(blatt()).any { LINK in it })
        assertFalse("kept on the phone", Vorrat.lies(ctx, "zertifikate").orEmpty().let { PASSWORT in it || LINK in it })
        tippen(blatt(), "Link schicken")
        val geschickt = shadowOf(a).nextStartedActivity.extras.toString() + shadowOf(a).nextStartedActivity
        assertFalse("the password does not go along", PASSWORT in geschickt)
    }

    @Test
    fun theListSaysWhenEachCameAndLocksOneOut() {
        geraete = """{"id":"a","name":"Handy Kim","seit":1798000000000,"bis":1955680000000,"gesehen":1798400000000},{"id":"b","name":"PC von Kim","seit":1798000000000,"bis":1955680000000,"wartet":true}"""
        val a = seite("Handy Kim")
        assertTrue(worte(a.window.decorView).containsAll(listOf("Noch nicht heruntergeladen", "https://immich.example.org")))
        malen(a.window.decorView, "liste")
        tippen(a.window.decorView, "Handy Kim")
        tippen(blatt(), "Sperren")
        assertTrue("asks first", gebeten.isEmpty())
        tippen(blatt(), "Sperren")
        warte("locked out") { "Noch kein Gerät" in worte(a.window.decorView) }
        assertEquals("""{"tun":"sperren","id":"a"}""", gebeten.single().toString())
    }

    private fun malen(v: View, name: String) {
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "foto-geraete-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val LINK = "https://www.example.org/napi/zertifikat/GEHEIM"
        const val PASSWORT = "abcd-efgh-jkmn"
    }
}
