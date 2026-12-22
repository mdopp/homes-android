package cloud.dopp.homes.e2e

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The pairing end to end (e2e/live_e2e.sh step 14; homes ADR 0011) against the real Homes'
 * pages (mdopp/homes cmd/homesdemo behind TLS): the address typed, „Koppeln“, the page confirmed,
 * the link through Android back into the app, its dialog, the token stored. The emulator has no
 * browser to rely on: this test takes the page's place, asks and confirms it as the browser does.
 * Before the app gets the link, „another app“ that caught it tries the code, and gets nothing.
 */
@RunWith(AndroidJUnit4::class)
class LiveE2EKoppeln {

    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instr.targetContext
    private val http = OkHttpClient.Builder().followRedirects(false).build()

    /** Keeps the browser from opening, and what it would have opened. */
    private class Browser : Instrumentation.ActivityMonitor() {
        @Volatile var seite: Uri? = null
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.data?.scheme != "https") return null
            seite = intent.data
            return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
        }
    }

    private fun <T : Any> warte(was: String, sekunden: Int = 20, lies: () -> T?): T {
        repeat(sekunden * 10) {
            lies()?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("not within $sekunden s: $was")
    }

    /** A view shown now, in whatever window (the dialog has its own). */
    private fun <T : View> view(id: Int): T? {
        var v: T? = null
        instr.runOnMainSync { v = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { it.findViewById<T>(id) } }
        return v
    }

    private fun einloesen(code: String, geheimnis: String): Pair<Int, String> {
        val body = """{"code":"$code","geheimnis":"$geheimnis"}""".toRequestBody()
        return http.newCall(Request.Builder().url("$HOMES/napi/koppeln").post(body).build()).execute().use { it.code to it.body!!.string() }
    }

    /** The page as the browser shows it, and the person's „Koppeln“ on it: the link Homes sends back. */
    private fun bestaetigen(seite: Uri): Uri {
        val html = http.newCall(Request.Builder().url(seite.toString()).build()).execute().use { it.body!!.string() }
        val action = Regex("<form method=post action=(\\S+) data-ganz>").find(html)?.groupValues?.get(1)
        assertNotNull("no form on the page: $html", action)
        val post = Request.Builder().url(HOMES + action).header("Sec-Fetch-Site", "same-origin")
            .post(FormBody.Builder().add("name", "Emulator").build()).build()
        return http.newCall(post).execute().use { Uri.parse(it.header("Location").orEmpty()) }
    }

    @Test
    fun koppeln() {
        TokenStore.clear(ctx)
        ServerStore.clear(ctx)
        Pairing.cancel(ctx)
        val browser = Browser()
        instr.addMonitor(browser)
        val app = instr.startActivitySync(Intent(ctx, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        instr.runOnMainSync {
            app.findViewById<EditText>(R.id.server_url).setText(HOMES)
            app.findViewById<View>(R.id.connect_btn).performClick()
        }
        val link = bestaetigen(warte("the pairing page") { browser.seite })
        assertTrue("the link: $link", link.toString().startsWith("cloud.dopp.homes://pair#code="))
        assertFalse("a token in the link", link.toString().contains("homes_device_"))
        val code = link.toString().substringAfter("#code=")
        assertEquals("another app with the code alone", 410, einloesen(code, "").first)
        assertEquals("another app with a secret of its own", 410, einloesen(code, "x".repeat(43)).first)

        ctx.startActivity(Intent(Intent.ACTION_VIEW, link).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val ja = warte("the app's question") { view<ViewGroup>(R.id.ad_items)?.takeIf { it.childCount > 0 } }
        assertEquals("stored before the person said yes", null, TokenStore.get(ctx))
        val geheimnis = Pairing.geheimnis(ctx)
        instr.runOnMainSync { ja.getChildAt(0).performClick() }
        val token = warte("the token") { TokenStore.get(ctx) }
        assertTrue(token.startsWith("homes_device_"))
        assertEquals(HOMES, ServerStore.baseUrl(ctx))
        val (status, antwort) = einloesen(code, geheimnis)
        assertEquals("the code a second time: $antwort", 410, status)
        val telefone = http.newCall(Request.Builder().url("$HOMES/pair-device").build()).execute().use { it.body!!.string() }
        assertTrue("Homes does not list the phone", telefone.contains("Emulator"))
        instr.removeMonitor(browser)
    }

    private companion object {
        const val HOMES = "https://10.0.2.2:8444"
    }
}
