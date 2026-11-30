package cloud.dopp.homes

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.PairLinks
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.StartDevices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast

/**
 * The first screen without a guide (onboarding 2026-11-30, the owner: „gerne eine Anleitung,
 * aber auch gerne so, dass sie keine braucht“). Homes' Willkommen page hands the app its
 * address with `cloud.dopp.homes://koppeln?server=…`: the field is filled and the one question
 * names the host; nothing is stored before „Koppeln“, an http address is refused, a paired
 * phone keeps its pairing. The setup QR is an admin's, a small link apart — never the main way.
 * The day-one empty favourites say what to do and lead to Räume.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KoppelnLinkTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private fun koppeln(server: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse("cloud.dopp.homes://koppeln?server=" + Uri.encode(server)))

    @Before
    fun clean() {
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.clear(ctx())
        ServerStore.clear(ctx())
        Pairing.cancel(ctx())
        StartDevices.clear(ctx())
    }

    private fun message(d: AlertDialog): String = d.findViewById<TextView>(R.id.ad_message)?.text.toString()

    @Test
    fun theLinkNamesAnHttpsAddressOnly() {
        assertEquals("https://www.dopp.cloud", PairLinks.koppelnServer(Uri.parse("cloud.dopp.homes://koppeln?server=https%3A%2F%2Fwww.dopp.cloud%2F")))
        assertEquals("https://www.dopp.cloud", PairLinks.koppelnServer(Uri.parse("cloud.dopp.homes://koppeln?server=www.dopp.cloud")))
        assertNull(PairLinks.koppelnServer(Uri.parse("cloud.dopp.homes://koppeln?server=http%3A%2F%2Fwww.dopp.cloud")))
        assertNull(PairLinks.koppelnServer(Uri.parse("cloud.dopp.homes://koppeln")))
        assertNull(PairLinks.koppelnServer(Uri.parse("cloud.dopp.homes://setup?server=https%3A%2F%2Fwww.dopp.cloud")))
        assertNull(PairLinks.koppelnServer(Uri.parse("homes://koppeln?server=https%3A%2F%2Fwww.dopp.cloud")))
        assertFalse(PairLinks.isPairLink(Uri.parse("cloud.dopp.homes://koppeln?server=www.dopp.cloud")))
    }

    /** Unpaired: the address is in the field and the app asks; only „Koppeln“ stores and opens /pair-device. */
    @Test
    fun theLinkFillsTheAddressAndAsksBeforeAnything() {
        val c = Robolectric.buildActivity(HomeActivity::class.java, koppeln("https://www.dopp.cloud")).setup()
        val a = c.get()
        assertEquals("https://www.dopp.cloud", a.findViewById<EditText>(R.id.server_url).text.toString())
        assertNull("nothing stored before the answer", ServerStore.baseUrl(ctx()))
        assertNull(shadowOf(a).nextStartedActivity)
        val d = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("no question", d)
        assertEquals(ctx().getString(R.string.pairing_confirm_server, "www.dopp.cloud"), message(d!!))
        d.findViewById<android.view.ViewGroup>(R.id.ad_items)!!.getChildAt(0).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("https://www.dopp.cloud", ServerStore.baseUrl(ctx()))
        assertEquals("https://www.dopp.cloud", Pairing.pending(ctx()))
        assertEquals("https://www.dopp.cloud/pair-device", shadowOf(a).nextStartedActivity?.data?.toString())
    }

    /** Abbrechen leaves the address in the field and stores nothing; a link again asks again. */
    @Test
    fun noKeepsNothingAndTheLinkAgainAsksAgain() {
        val c = Robolectric.buildActivity(HomeActivity::class.java, koppeln("www.dopp.cloud")).setup()
        ShadowAlertDialog.getLatestAlertDialog()!!.findViewById<View>(R.id.ad_cancel)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ServerStore.baseUrl(ctx()))
        assertNull(Pairing.pending(ctx()))
        c.newIntent(koppeln("https://www.dopp.cloud"))
        assertTrue(ShadowAlertDialog.getLatestAlertDialog()!!.isShowing)
    }

    @Test
    fun anHttpLinkIsSaidAndOpensNothing() {
        val a = Robolectric.buildActivity(HomeActivity::class.java, koppeln("http://www.dopp.cloud")).setup().get()
        assertEquals(ctx().getString(R.string.koppeln_ohne_adresse), ShadowToast.getTextOfLatestToast())
        assertEquals("", a.findViewById<EditText>(R.id.server_url).text.toString())
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
    }

    /** Paired: the link changes nothing and says with whom the phone is paired. */
    @Test
    fun aPairedPhoneKeepsItsPairing() {
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        Robolectric.buildActivity(HomeActivity::class.java, koppeln("https://andere.example")).setup()
        assertEquals("https://127.0.0.1:1", ServerStore.baseUrl(ctx()))
        assertEquals("homes_device_TESTTOKEN123", TokenStore.get(ctx()))
        assertEquals(ctx().getString(R.string.koppeln_schon, "127.0.0.1"), ShadowToast.getTextOfLatestToast())
    }

    /** The first screen: the address and „Koppeln“ the way; the QR code a small link for admins, no button. */
    @Test
    fun theQrCodeIsAnAdminsSmallLink() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val qr = a.findViewById<TextView>(R.id.qr_scan_btn)
        assertFalse("not a button", qr is Button)
        assertEquals("Für Admins: Telefon für jemand anderen einrichten (QR-Code)", qr.text.toString())
        assertTrue(a.findViewById<View>(R.id.connect_btn) is Button)
        assertTrue("big enough to tap", qr.minHeight >= (48 * a.resources.displayMetrics.density).toInt())
        assertTrue(qr.hasOnClickListeners())
    }

    /** Day one, no favourites: one line says what to do, its tap opens Homes' Räume. */
    @Test
    fun noFavouritesLeadToRaeume() {
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        StartDevices.save(ctx(), """{"ok":true,"favorites":[]}""")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val note = a.findViewById<android.view.ViewGroup>(R.id.devices_group).getChildAt(0) as TextView
        assertEquals(ctx().getString(R.string.home_devices_none), note.text.toString())
        assertTrue(note.text.toString().startsWith("Noch keine Favoriten. Tippe in Homes bei einem Licht auf ☆"))
        note.performClick()
        assertEquals("https://127.0.0.1:1/raeume", shadowOf(a).nextStartedActivity?.data?.toString()?.substringBefore("?"))
    }
}
