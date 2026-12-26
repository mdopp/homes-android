package cloud.dopp.homes

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.widget.HomesPages
import cloud.dopp.homes.widget.Unterwegs
import cloud.dopp.homes.widget.WidgetActionActivity
import cloud.dopp.homes.widget.WidgetActionReceiver
import com.google.android.material.bottomsheet.BottomSheetDialog
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * A switch while the phone is not at home (homes ADR 0009, owner 2026-12-22): Homes answers 409 with
 * `grund` „draussen“, and every way to switch ends in the one question with Homes' own sentence and
 * „Im Browser schalten“, the device's page. Any other refusal stays what it was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnterwegsTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(ctx as Application)
    private val server = MockWebServer()
    private val base get() = server.url("/").toString().trimEnd('/')

    @Before
    fun an() {
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", base).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        ShadowDialog.reset()
        ShadowToast.reset()
    }

    @After
    fun zu() {
        (ShadowDialog.getLatestDialog() as? BottomSheetDialog)?.dismiss()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
        TokenStore.clear(ctx)
        server.shutdown()
    }

    private fun draussen() = server.enqueue(MockResponse().setResponseCode(409).setBody(ANTWORT))

    /** The call runs on its own thread: its answer comes to the main one. */
    private fun bis(was: String, da: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!da()) {
            assertTrue("never: $was", System.currentTimeMillis() < ende)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun frage(): BottomSheetDialog = ShadowDialog.getLatestDialog() as BottomSheetDialog

    private fun satz() = frage().findViewById<TextView>(R.id.ad_message)!!.text.toString()

    private fun browser() {
        val stack = frage().findViewById<LinearLayout>(R.id.ad_items)!!
        assertEquals("one way out beside Abbrechen", 1, stack.childCount)
        assertEquals("Im Browser schalten", stack.getChildAt(0).findViewById<TextView>(R.id.ar_label).text.toString())
        stack.getChildAt(0).performClick()
    }

    @Test
    fun onlyThisConflictIsNotAtHome() {
        assertEquals(SATZ, ApiClient.unterwegs(ANTWORT)?.satz)
        for (other in listOf(null, "", "kaputt", """{"ok":false}""", """{"ok":false,"grund":"beschaeftigt","error":"x"}""")) {
            assertNull("$other", ApiClient.unterwegs(other))
        }
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"ok":false,"error":"x"}"""))
        assertFalse("another conflict is a plain refusal", ApiClient(ctx).call("light.kueche", "light.toggle"))
    }

    /** A tap on a widget or the start screen: the question instead of „Homes antwortet nicht“. */
    @Test
    fun aTapOffersTheBrowser() {
        draussen()
        WidgetActionReceiver().onReceive(ctx, WidgetActionReceiver.tap(ctx, "light.kueche", "Küche", null))
        var start: Intent? = null
        bis("the question's screen") { app.nextStartedActivity?.also { start = it } != null }
        assertEquals(WidgetActionActivity::class.java.name, start!!.component?.className)
        assertEquals("no toast beside it", 0, ShadowToast.shownToastCount())

        val screen = Robolectric.buildActivity(WidgetActionActivity::class.java, start).setup().get()
        assertEquals(SATZ, satz())
        browser()
        val view = app.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals("$base/raeume/light.kueche", view.dataString)
        assertTrue("the screen goes with the answer", screen.isFinishing)
    }

    /** A start-screen control with data (a brightness), which never asks to confirm, is asked here too. */
    @Test
    fun aLevelOffersTheBrowser() {
        draussen()
        WidgetActionReceiver().onReceive(ctx, WidgetActionReceiver.call(ctx, "light.kueche", "Küche", "light.turn_on", mapOf("brightness_pct" to 40)))
        var start: Intent? = null
        bis("the question's screen") { app.nextStartedActivity?.also { start = it } != null }
        assertEquals(SATZ, start!!.getStringExtra(WidgetActionActivity.EXTRA_UNTERWEGS))
    }

    /** A lock's choice, sent confirmed: refused all the same, and said in the same dialog. */
    @Test
    fun aLocksChoiceOffersTheBrowser() {
        draussen() // the sheet reads how the lock is
        draussen()
        val i = Intent(ctx, WidgetActionActivity::class.java)
            .putExtra(WidgetActionReceiver.EXTRA_ENTITY, "lock.haustuer")
            .putExtra(WidgetActionActivity.EXTRA_LOCK_CHOOSE, true)
        val screen = Robolectric.buildActivity(WidgetActionActivity::class.java, i).setup().get()
        val wahl = frage()
        (wahl.findViewById<LinearLayout>(R.id.ad_items)!!.getChildAt(0) as LinearLayout).getChildAt(0).performClick()
        bis("the question") { frage() !== wahl }
        assertEquals(SATZ, satz())
        assertFalse("the screen waits for the answer", screen.isFinishing)
        frage().cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(screen.isFinishing)
        assertNull("swiped away opens nothing", app.nextStartedActivity)
    }

    /** The vacuum's sheet drives in steps of 250 ms: one question, however many of them are refused. */
    @Test
    fun aSheetAsksOnce() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        repeat(3) { assertFalse(Unterwegs.gerufen(a, "vacuum.robert") { throw ApiClient.UnterwegsException(SATZ) }) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, ShadowDialog.getShownDialogs().size)
        frage().dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        Unterwegs.gerufen(a, "vacuum.robert") { throw ApiClient.UnterwegsException("") }
        assertEquals("asked again later", 2, ShadowDialog.getShownDialogs().size)
        assertEquals("without Homes' sentence the app's own", ctx.getString(R.string.unterwegs_satz), satz())
        assertTrue(Unterwegs.gerufen(a, "vacuum.robert") { true })
    }

    /** A question whose screen Android took away unanswered never silences the next one. */
    @Test
    fun aLostScreenIsAskedAgain() {
        val weg = Robolectric.buildActivity(Activity::class.java).setup()
        Unterwegs.gerufen(weg.get(), "light.kueche") { throw ApiClient.UnterwegsException(SATZ) }
        weg.pause().stop().destroy()
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        Unterwegs.gerufen(a, "light.kueche") { throw ApiClient.UnterwegsException(SATZ) }
        assertEquals(2, ShadowDialog.getShownDialogs().size)
    }

    @Test
    fun aDevicesPageStaysOnHomes() {
        assertEquals("/raeume/light.kueche", HomesPages.geraet("light.kueche"))
        for (bad in listOf("../box", "a b", "x\\y")) assertEquals(bad, "/raeume", HomesPages.geraet(bad))
    }

    private companion object {
        const val SATZ = "Unterwegs geht Schalten nur mit VPN oder im Browser, mit dem zweiten Faktor."
        const val ANTWORT = """{"ok":false,"grund":"draussen","error":"$SATZ","fehler":"$SATZ","seite":"/raeume"}"""
    }
}
