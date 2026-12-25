package cloud.dopp.homes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.SicherungActivity
import cloud.dopp.homes.widget.DeviceLook
import cloud.dopp.homes.widget.DeviceLook.Ton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The app's colours are mdopp/gestaltung's tokens (scripts/farben.py writes
 * them; it also fails CI when they drift from the tag Homes pins): dark
 * first, light when the phone is (Android 10 and later), the widgets and the
 * start screen dark on any phone, and a device's state in the token Homes'
 * tiles give it. One screen is drawn in both themes into
 * `build/widget-preview/farben-<theme>.png`, to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FarbenTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private val tokens = listOf(
        R.color.gestaltung_bg to R.color.gestaltung_dunkel_bg,
        R.color.gestaltung_ink to R.color.gestaltung_dunkel_ink,
        R.color.gestaltung_accent to R.color.gestaltung_dunkel_accent,
        R.color.gestaltung_warn to R.color.gestaltung_dunkel_warn,
        R.color.gestaltung_bad to R.color.gestaltung_dunkel_bad,
    )

    @Test
    @Config(sdk = [34], qualifiers = "notnight")
    fun aLightPhoneGetsGestaltungsLightValues() {
        for ((farbe, dunkel) in tokens) assertNotEquals(ctx().getColor(dunkel), ctx().getColor(farbe))
        assertTrue("dark icons in the light system bars", ctx().resources.getBoolean(R.bool.gestaltung_hell))
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun aDarkPhoneGetsTheDarkValues() {
        for ((farbe, dunkel) in tokens) assertEquals(ctx().getColor(dunkel), ctx().getColor(farbe))
        assertFalse(ctx().resources.getBoolean(R.bool.gestaltung_hell))
    }

    /** Dark first: Android 9 and older has no dark setting, and the app stays as it was. */
    @Test
    @Config(sdk = [28], qualifiers = "notnight")
    fun beforeAndroid10ItStaysDark() {
        for ((farbe, dunkel) in tokens) assertEquals(ctx().getColor(dunkel), ctx().getColor(farbe))
    }

    /** The start screen wears the assistant's fixed look (owner 2026-11-02): dark also on a light phone. */
    @Test
    @Config(sdk = [34], qualifiers = "notnight")
    fun theStartScreenStaysDarkOnALightPhone() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        assertEquals(a.getColor(R.color.gestaltung_dunkel_bg), a.getColor(R.color.gestaltung_bg))
        // That the other screens still follow the phone after it is not measured here: Robolectric shares one
        // Resources between the activities, so the start screen's night reaches them in the test. On a phone each
        // activity should have its own (AppCompat's setLocalNightMode); unverified: on a light phone, start, then Daten sichern.
    }

    /**
     * A device's state wears the token Homes' tiles give it (mdopp/homes
     * internal/pages/kacheln.go, `farben`): warn on, playing and open, ok shut
     * and locked, the accent a latch pulled, bad jammed, muted off and on its
     * way, faint nothing known.
     */
    @Test
    @Config(sdk = [34])
    fun theStatesWearHomesTokens() {
        fun ton(domain: String, state: String?, dc: String? = null) = DeviceLook.tint(domain, dc, Card("$domain.x", "X", domain, dc, state, null))
        assertEquals(Ton.OK, ton("lock", "locked"))
        assertEquals("the everyday state, no warning (owner 2026-12-25)", Ton.MUTED, ton("lock", "unlocked"))
        assertEquals(Ton.ACCENT, ton("lock", "open"))
        assertEquals(Ton.BAD, ton("lock", "jammed"))
        assertEquals(Ton.WARN, ton("cover", "open", "shutter"))
        assertEquals(Ton.MUTED, ton("cover", "closed", "shutter"))
        assertEquals(Ton.WARN, ton("cover", "open", "garage"))
        assertEquals(Ton.OK, ton("cover", "closed", "gate"))
        assertEquals(Ton.WARN, ton("light", "on"))
        assertEquals(Ton.MUTED, ton("light", "off"))
        assertEquals(Ton.WARN, ton("media_player", "playing"))
        assertEquals(Ton.WARN, ton("climate", "heat"))
        assertEquals(Ton.MUTED, ton("climate", "off"))
        for (s in listOf("opening", "closing", "locking", "unlocking")) assertEquals(s, Ton.MUTED, ton(if (s.endsWith("locking")) "lock" else "cover", s))
        for (s in listOf("unavailable", "unknown", null)) assertEquals("$s", Ton.FAINT, ton("light", s))
        assertEquals("nothing read yet", Ton.FAINT, DeviceLook.tint("light", null, null))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun drawAScreenLight() = draw("hell")

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun drawAScreenDark() = draw("dunkel")

    private fun draw(name: String) {
        if (runCatching { WorkManager.getInstance(ctx()) }.isFailure) {
            WorkManagerTestInitHelper.initializeTestWorkManager(ctx(), Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        }
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        ServerStore.setBaseUrl(ctx(), "https://homes.example.org")
        TokenStore.save(ctx(), "homes_device_T")
        val a = Robolectric.buildActivity(SicherungActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val root = a.findViewById<View>(R.id.sicherung_root)
        val w = (411 * a.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val bmp = Bitmap.createBitmap(root.measuredWidth, root.measuredHeight, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        root.draw(Canvas(bmp))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "farben-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        TokenStore.clear(ctx())
        ServerStore.clear(ctx())
    }
}
