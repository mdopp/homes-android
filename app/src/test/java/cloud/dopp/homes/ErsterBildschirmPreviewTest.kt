package cloud.dopp.homes

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * The app's first screen, unpaired (onboarding 2026-11-30), drawn at 411 dp into
 * `build/widget-preview/erster-bildschirm*.png` (and `$WIDGET_PREVIEW_DIR`) to be looked at:
 * as opened from the launcher, and as Homes' Willkommen link opens it, the address filled in.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ErsterBildschirmPreviewTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun clean() {
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.clear(ctx())
        ServerStore.clear(ctx())
        Pairing.cancel(ctx())
    }

    @Test
    fun drawTheFirstScreen() = draw(null, "erster-bildschirm")

    @Test
    fun drawTheFirstScreenOpenedByWillkommen() =
        draw(Intent(Intent.ACTION_VIEW, Uri.parse("cloud.dopp.homes://koppeln?server=https%3A%2F%2Fwww.dopp.cloud")), "erster-bildschirm-mit-link")

    private fun draw(intent: Intent?, name: String) {
        val a = Robolectric.buildActivity(HomeActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.connect_section).visibility)
        if (intent != null) assertEquals("https://www.dopp.cloud", a.findViewById<EditText>(R.id.server_url).text.toString())
        val content = (a.findViewById<ViewGroup>(R.id.home_root)).getChildAt(0)
        val w = (411 * a.resources.displayMetrics.density).toInt()
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        assertTrue(content.measuredHeight > 0)
        val bmp = Bitmap.createBitmap(content.measuredWidth, content.measuredHeight, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(ctx().getColor(R.color.terminal_ground))
        content.draw(Canvas(bmp))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
