package cloud.dopp.homes

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.ui.EinstellungenActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** Homes' pages as the app opens them (owner 2026-12-24): with no net the app says so, and the second try goes on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeitenfensterTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()
    private val netz get() = shadowOf(ctx().getSystemService(ConnectivityManager::class.java))
    private val seite = Uri.parse("https://homes.example/meine-daten")

    @Before
    fun auf() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    @After
    fun zu() {
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
    }

    private fun schirm() = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().get()

    @Test
    fun withANetThePageOpens() {
        val a = schirm()
        Abschnitte.oeffnen(a, seite)
        assertNull(ShadowDialog.getLatestDialog())
        assertEquals(seite, shadowOf(a).nextStartedActivity.data)
    }

    @Test
    fun withoutANetTheAppSaysSoAndTriesAgain() {
        val a = schirm()
        netz.setDefaultNetworkActive(false)
        netz.setActiveNetworkInfo(null)
        Abschnitte.oeffnen(a, seite)
        ShadowLooper.idleMainLooper()
        val d = ShadowDialog.getLatestDialog()
        assertNotNull(d)
        assertEquals("Kein Netz", d.findViewById<android.widget.TextView>(R.id.ad_title).text.toString())
        assertNull("the browser's error page is not shown", shadowOf(a).nextStartedActivity)

        netz.setDefaultNetworkActive(true)
        netz.setActiveNetworkInfo(org.robolectric.shadows.ShadowNetworkInfo.newInstance(null, ConnectivityManager.TYPE_WIFI, 0, true, android.net.NetworkInfo.State.CONNECTED))
        d.findViewById<android.view.View>(R.id.ar_knopf).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(seite, shadowOf(a).nextStartedActivity.data)
    }
}
