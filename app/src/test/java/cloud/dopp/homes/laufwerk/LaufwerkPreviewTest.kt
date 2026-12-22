package cloud.dopp.homes.laufwerk

import android.content.Context
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.RepoFiles
import cloud.dopp.homes.teilen.Tresor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import javax.crypto.spec.SecretKeySpec

/** „Meine Dateien zu Hause“, drawn: off, connecting, and back off with the sentence why (`build/widget-preview/`). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h700dp-xxhdpi")
class LaufwerkPreviewTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun theSwitchSaysWhereItStands() {
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        val a = Robolectric.buildActivity(LaufwerkActivity::class.java).setup().get()
        val schalter = a.findViewById<SwitchCompat>(R.id.laufwerk_an)
        val stand = a.findViewById<TextView>(R.id.laufwerk_stand)
        assertEquals(ctx.getString(R.string.laufwerk_aus), stand.text)
        malen(a.findViewById(R.id.laufwerk_root), "laufwerk-aus")
        schalter.performClick() // not paired in this test
        assertEquals("answered at once", ctx.getString(R.string.laufwerk_verbindet), stand.text)
        assertFalse(schalter.isEnabled)
        repeat(50) {
            if (!schalter.isEnabled) Thread.sleep(50)
            ShadowLooper.idleMainLooper()
        }
        assertEquals(ctx.getString(R.string.laufwerk_entkoppelt), stand.text)
        assertFalse("off again", schalter.isChecked)
        assertFalse(a.findViewById<View>(R.id.laufwerk_oeffnen).isShown || a.findViewById<View>(R.id.laufwerk_anheften).isShown)
        malen(a.findViewById(R.id.laufwerk_root), "laufwerk-nein")
    }

    @Test
    fun switchedOnItLeadsToTheFilesAndOffersTheIcon() {
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        shadowOf(ctx.getSystemService(ShortcutManager::class.java)).setIsRequestPinShortcutSupported(true)
        Laufwerk.merken(ctx, Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        val a = Robolectric.buildActivity(LaufwerkActivity::class.java).setup().get()
        malen(a.findViewById(R.id.laufwerk_root), "laufwerk-an")
        a.findViewById<View>(R.id.laufwerk_oeffnen).performClick()
        assertEquals(ZuhauseActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        val anheften = a.findViewById<View>(R.id.laufwerk_anheften)
        assertTrue(anheften.isShown)
        anheften.performClick()
        assertFalse("there now", ZuhauseIcon.fehlt(ctx))
        Laufwerk.ausschalten(ctx)
    }

    /** The icon, drawn as a launcher masks it, and as a themed one. */
    @Test
    fun theIcon() {
        val i = ctx.getDrawable(R.drawable.ic_zuhause) as AdaptiveIconDrawable
        val b = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        i.setBounds(0, 0, 432, 432)
        i.draw(Canvas(b))
        schreiben(b, "icon-zuhause")
        assertNotNull("themed", i.monochrome)
    }

    private fun malen(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.rootView.draw(Canvas(b))
        schreiben(b, name)
    }

    private fun schreiben(b: Bitmap, name: String) {
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
