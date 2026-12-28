package cloud.dopp.homes

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.freund.FotosActivity
import cloud.dopp.homes.freund.Hochladen
import cloud.dopp.homes.freund.OrdnerActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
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

/** What a friend has from anywhere (homes ADR 0012, `internal/pages/freund.go`): folder and photos. Invented names only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class FreundTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var dateien = """{"name":"Zeltplatz.pdf","groesse":482000,"am":"2026-12-20T10:00:00Z"},{"name":"Wanderkarte Süd.jpg","groesse":3400000,"am":"2026-12-18T10:00:00Z"}"""

    @Volatile private var voll = false
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val weg = request.path!!.removePrefix(LINK)
                gefragt += "${request.method} $weg ${request.body.readUtf8()}".trim()
                return when {
                    request.getHeader("Authorization") != "Bearer eigen" -> MockResponse().setResponseCode(401)
                    weg == "/napi/fotos" -> MockResponse().setBody("""{"adresse":"$ADRESSE"}""")
                    request.method == "PUT" && voll -> MockResponse().setResponseCode(507).setBody("""{"fehler":"$VOLL"}""")
                    request.method == "DELETE" -> MockResponse().setBody("""{"ok":true}""").also { dateien = "" }
                    request.method == "PUT" -> MockResponse().setBody("""{"name":"x"}""")
                    else -> MockResponse().setBody("""{"dateien":[$dateien],"frei":19600000000}""")
                }
            }
        }
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "eigen")
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url(LINK).toString()).commit()
        Vorrat.leeren(ctx())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        Vorrat.leeren(ctx())
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt")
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

    private inline fun <reified A : Activity> auf(wort: String): A = Robolectric.buildActivity(A::class.java).setup().visible().get().also { a -> bis("drawn") { wort in worte(a.window.decorView) } }

    @Test
    fun theFolderShowsTakesAndDeletes() {
        val a = auf<OrdnerActivity>("Zeltplatz.pdf")
        malen(a, "ordner")
        assertTrue(worte(a.window.decorView).containsAll(listOf("Mein Ordner", "19,6 GB sind noch frei.", "482 KB", "Datei ablegen")))
        tippen(a.window.decorView, "Wanderkarte Süd.jpg")
        assertTrue(worte(blatt()).containsAll(listOf("Auf dem Handy speichern", "Löschen")))
        tippen(blatt(), "Löschen")
        assertTrue("asks first", gefragt.none { it.startsWith("DELETE") })
        tippen(blatt(), "Löschen")
        bis("deleted") { "Hier liegt noch nichts. 19,6 GB sind noch frei." in worte(a.window.decorView) }
        assertEquals("DELETE /napi/dateien/Wanderkarte%20S%C3%BCd.jpg", gefragt.single { it.startsWith("DELETE") })
    }

    @Test
    fun aFileGoesInPiecesUnderANameEverybodyTakes() {
        val uri = Uri.parse("content://probe/1")
        val was = ByteArray(200_000) { it.toByte() }
        shadowOf(ctx().contentResolver).registerInputStream(uri, was.inputStream())
        val stand = mutableListOf<Int>()
        val b = Buffer()
        Hochladen(ctx().contentResolver, uri, was.size.toLong(), stand::add).writeTo(b)
        assertTrue(was.contentEquals(b.readByteArray()))
        assertEquals(listOf(32, 65, 98, 100), stand)
        assertEquals(
            listOf("a-b.pdf", "Datei", "Bild 1.jpg", "x".repeat(120) + ".jpeg", "ohne"),
            listOf("a/b.pdf", null, "..Bild 1.jpg", "x".repeat(300) + ".jpeg", " .ohne ").map(Hochladen::name),
        )
    }

    /** The address is the friend's key: copied, never drawn, never kept. */
    @Test
    fun thePhotosAreThreeStepsAndTheAddressStaysSecret() {
        val a = auf<FotosActivity>("2. Deine Adresse kopieren")
        malen(a, "fotos")
        assertFalse(worte(a.window.decorView).any { "/fotos/" in it })
        tippen(a.window.decorView, "2. Deine Adresse kopieren")
        val clip = ctx().getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(ADRESSE, clip.getItemAt(0).text)
        assertTrue(clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE"))
        assertEquals(null, Vorrat.lies(ctx(), "freund-fotos"))
        tippen(a.window.decorView, "1. Immich installieren")
        assertEquals("market://details?id=app.alextran.immich", shadowOf(a).nextStartedActivity.dataString)
    }

    private fun malen(a: Activity, name: String) {
        val v = a.window.decorView
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "freund-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val LINK = "/napi/gast/TOKENTOKENTOKENTOKEN1234"
        const val ADRESSE = "https://homes.example.org/napi/fotos/KEYKEY"
        const val VOLL = "In deinem Ordner ist kein Platz mehr. Lösch erst etwas."
    }
}
