package cloud.dopp.homes.laufwerk

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.RepoFiles
import cloud.dopp.homes.teilen.Tresor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertFalse(a.findViewById<View>(R.id.laufwerk_oeffnen).isShown || a.findViewById<View>(R.id.laufwerk_widget).isShown)
        malen(a.findViewById(R.id.laufwerk_root), "laufwerk-nein")
    }

    @Test
    fun switchedOnItLeadsToTheFilesAndOffersTheWidget() {
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        shadowOf(AppWidgetManager.getInstance(ctx)).setRequestPinAppWidgetSupported(true)
        Laufwerk.merken(ctx, Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        val a = Robolectric.buildActivity(LaufwerkActivity::class.java).setup().get()
        malen(a.findViewById(R.id.laufwerk_root), "laufwerk-an")
        a.findViewById<View>(R.id.laufwerk_oeffnen).performClick()
        assertEquals(ZuhauseActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        assertTrue(a.findViewById<View>(R.id.laufwerk_widget).isShown)
        Laufwerk.ausschalten(ctx)
    }

    /** The widget: the person's folders, each with its own tap; off, the one line. */
    @Test
    fun theWidgetShowsTheFoldersAtHome() {
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        fun zeigen(name: String) = ZuhauseWidget.bauen(ctx).apply(ctx, FrameLayout(ctx)).also {
            val dichte = ctx.resources.displayMetrics.density
            it.measure(View.MeasureSpec.makeMeasureSpec((220 * dichte).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((130 * dichte).toInt(), View.MeasureSpec.EXACTLY))
            it.layout(0, 0, it.measuredWidth, it.measuredHeight)
            val b = Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888)
            it.draw(Canvas(b))
            schreiben(b, name)
        }
        fun namen(v: View) = listOf(R.id.z_1, R.id.z_2, R.id.z_3, R.id.z_4, R.id.z_aus).map { v.findViewById<TextView>(it) }.filter { it.isVisible }.map { it.text.toString() }
        assertEquals(listOf(ctx.getString(R.string.laufwerk_widget_aus)), namen(zeigen("widget-zuhause-aus")))
        Laufwerk.merken(ctx, Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        assertEquals("before the first look", listOf("Meine Dateien", "Gemeinsam"), namen(zeigen("widget-zuhause-2")))
        Laufwerk.ordner(ctx, Pfad.SHARES)
        val v = zeigen("widget-zuhause")
        assertEquals(listOf("Meine Dateien", "Gemeinsam", "Meine Fotos", "Bisheriger Ordner"), namen(v))
        v.findViewById<View>(R.id.z_2).performClick()
        val i = shadowOf(ctx as Application).nextStartedActivity
        assertEquals(ZuhauseActivity::class.java.name to "Gemeinsam", i.component?.className to i.getStringExtra("ordner"))
        Laufwerk.vergessen(ctx)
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
