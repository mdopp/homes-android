package cloud.dopp.homes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.PairLinks
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.RaeumeActivity
import cloud.dopp.homes.ui.StartDevices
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Somebody new (gestaltung ADR 0003): one code, a greeting, the first lights. Drawn into `build/widget-preview/erst-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class ErsterTagTest {
    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun leer() {
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
        Assistent.clear(ctx())
        StartDevices.clear(ctx())
        ctx().getSharedPreferences("homes_asked", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun gekoppelt(favoriten: String) {
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        StartDevices.save(ctx(), favoriten)
    }

    private fun offen(): HomeActivity = Robolectric.buildActivity(HomeActivity::class.java).setup().get().also { ShadowLooper.idleMainLooper() }

    private fun malen(a: HomeActivity, name: String) {
        val v = a.findViewById<ViewGroup>(R.id.home_root).getChildAt(0)
        v.measure(View.MeasureSpec.makeMeasureSpec((411 * a.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        b.eraseColor(a.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(b))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "erst-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theCodeFirstTheAddressOnATap() {
        val a = offen()
        val adresse = a.findViewById<View>(R.id.adresse_section)
        assertTrue(a.findViewById<View>(R.id.qr_scan_btn).isVisible)
        assertFalse(adresse.isVisible)
        malen(a, "1-code")
        a.findViewById<View>(R.id.ohne_code).performClick()
        assertTrue(adresse.isVisible)
        assertFalse(a.findViewById<View>(R.id.ohne_code).isVisible)
        malen(a, "1-adresse")
    }

    @Test
    fun anInvitationSaysWhomItIsFor() {
        val s = PairLinks.parseSetup("cloud.dopp.homes://setup?server=https%3A%2F%2Fwww.box.test&code=ABC&name=Mia")!!
        assertEquals("ABC", s.code)
        assertEquals("Mia", s.name)
        assertNull("one's own next phone", PairLinks.parseSetup("cloud.dopp.homes://setup?server=https%3A%2F%2Fwww.box.test&code=ABC")!!.name)
        assertEquals(40, PairLinks.parseSetup("cloud.dopp.homes://setup?server=x&code=A&name=" + "m".repeat(500))!!.name!!.length)
    }

    @Test
    fun withoutADeviceTheFirstStepAndItsButton() {
        gekoppelt("""{"ok":true,"favorites":[]}""")
        val a = offen()
        malen(a, "3-aussuchen")
        a.findViewById<View>(R.id.aussuchen).performClick()
        assertEquals(RaeumeActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        a.findViewById<View>(R.id.aussuchen_spaeter).performClick()
        assertNull(a.findViewById<View>(R.id.aussuchen))
        val hinweis = a.findViewById<ViewGroup>(R.id.devices_group).getChildAt(0) as TextView
        assertEquals("the hint stays", ctx().getString(R.string.home_devices_none), hinweis.text.toString())
        malen(a, "3-spaeter")
    }
}
