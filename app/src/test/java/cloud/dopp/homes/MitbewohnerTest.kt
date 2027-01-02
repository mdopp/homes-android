package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.kontakte.MitbewohnerActivity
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

/** Who lives here and the end of an access (owner 2026-12-29) against Homes' answers; invented people only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class MitbewohnerTest {
    private val gebeten = CopyOnWriteArrayList<JSONObject>()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "POST") gebeten += JSONObject(request.body.readUtf8())
                val kind = gebeten.lastOrNull()?.optJSONObject("kind") ?: JSONObject("""{"kind":false,"raeume":[]}""")
                return MockResponse().setBody(ANTWORT.replace("WAHL", kind.toString()).replace("WER", if (kind.optBoolean("kind")) "Kind" else "Familie").replace("BEN", if (gebeten.all { it.has("kind") }) BEENDEN else """"wartet":"Wartet auf deine Freigabe in der Inbox. Bis dahin ändert sich nichts.""""))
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

    private fun auf(i: Intent, wort: String): Activity =
        Robolectric.buildActivity(MitbewohnerActivity::class.java, i).setup().visible().get().also { a -> warte(wort) { wort in worte(a.window.decorView) } }

    @Test
    fun anAccessEndsOnlyAfterTheQuestionAndThenItWaits() {
        val liste = auf(MitbewohnerActivity.intent(ctx), "Ben")
        assertTrue(worte(liste.window.decorView).containsAll(listOf("Anna", "Admin", "Familie", "Jemanden einladen")))
        malen(liste.window.decorView, "liste")
        tippen(liste.window.decorView, "Ben")
        val a = auf(shadowOf(liste).nextStartedActivity, "Zugang beenden")
        assertTrue(worte(a.window.decorView).containsAll(listOf("Familie", "Bens Handy", "Zuletzt benutzt: heute", "Netzlaufwerk")))
        malen(a.window.decorView, "person")
        tippen(a.window.decorView, "Zugang beenden")
        assertTrue("asks first", gebeten.isEmpty())
        val frage = worte(blatt()).joinToString()
        assertTrue(frage, "Zugang von Ben beenden?" in frage && "✕  Handys und Browser werden abgemeldet" in frage && "✓  Fotos bleiben" in frage && "Passwort-Tresor" in frage)
        malen(blatt(), "frage")
        tippen(blatt(), "Zugang beenden")
        warte("the card waits") { "Zugang endet nach deiner Freigabe" in worte(a.window.decorView) }
        assertEquals("""{"login":"ben"}""", gebeten.single().toString())
        assertFalse("Zugang beenden" in worte(a.window.decorView))
        malen(a.window.decorView, "wartet")
        tippen(a.window.decorView, "Zugang endet nach deiner Freigabe")
        assertEquals("https://laib.example.org/inbox", shadowOf(a).nextStartedActivity.dataString)
    }

    /** Familie or Kind (homes ADR 0015): a tap holds at once, the rooms come with the child, and go again with it. */
    @Test
    fun anAdminSaysWhoIsAChildAndWhichRooms() {
        val liste = auf(MitbewohnerActivity.intent(ctx), "Ben")
        tippen(liste.window.decorView, "Ben")
        val a = auf(shadowOf(liste).nextStartedActivity, "Darf hier")
        val v = a.window.decorView
        assertFalse("no rooms for the family", "Kinderzimmer" in worte(v))
        druecken(v, "Kind: eigene Räume, Einkauf und Hören")
        warte("its rooms") { "Kinderzimmer" in worte(v) }
        druecken(v, "Kinderzimmer")
        warte("the room is kept") { gebeten.size == 2 && texte(v).any { it.text.toString() == "Kinderzimmer" && (it as CompoundButton).isChecked } }
        assertEquals("""{"login":"ben","kind":{"kind":true,"raeume":["Kinderzimmer"]}}""", gebeten.last().toString())
        malen(v, "kind")
        druecken(v, "Familie: alles im Haus")
        warte("the family's again") { gebeten.size == 3 && "Kinderzimmer" !in worte(v) }
        assertFalse(gebeten.last().getJSONObject("kind").getBoolean("kind"))
    }

    private fun druecken(v: View, wort: String) {
        warte("quiet") { "Einen Moment …" !in worte(v) }
        (texte(v).last { it.text.toString() == wort } as CompoundButton).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun oneselfHasNoSuchButton() {
        val liste = auf(MitbewohnerActivity.intent(ctx), "Anna")
        tippen(liste.window.decorView, "Anna")
        val a = auf(shadowOf(liste).nextStartedActivity, "Das bist du. Deinen Zugang kann nur ein anderer Admin beenden.")
        assertFalse("Zugang beenden" in worte(a.window.decorView))
        assertFalse("an admin is no child", "Darf hier" in worte(a.window.decorView))
        assertTrue("Kein Handy ist angemeldet." in worte(a.window.decorView))
    }

    private fun malen(v: View, name: String) {
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "mitbewohner-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val BEENDEN = """"beenden":{"wort":"Zugang beenden","frage":"Zugang von Ben beenden?","weg":["Handys und Browser werden abgemeldet","Das Netzlaufwerk ist gesperrt","Neu anmelden geht nicht mehr"],"bleibt":["Dateien bleiben auf der Box","Fotos bleiben","Kalender bleibt"],"dazu":"Der Passwort-Tresor hat ein eigenes Passwort und bleibt offen."}"""
        const val ANTWORT = """{"leute":[{"login":"anna","name":"Anna","text":"Admin","zeilen":[],"warum":"Das bist du. Deinen Zugang kann nur ein anderer Admin beenden."},{"login":"ben","name":"Ben","text":"WER","kind":WAHL,"zeilen":[{"titel":"Bens Handy","text":"Zuletzt benutzt: heute"},{"titel":"Netzlaufwerk","text":"Eingerichtet"}],BEN}],"raeume":["Kinderzimmer","Küche"],"inbox":"https://laib.example.org"}"""
    }
}
