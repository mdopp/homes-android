package cloud.dopp.homes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionSheets
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.ConfirmVerb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Every confirmation of the app looks alike (owner, 2026-11-03: „sehr
 * unterschiedlich optisch aufgebaut“): the pairing, the battery question,
 * Share → Homes, a garage's confirm, a lock's chooser — one sheet from below,
 * the fitting action filled, a sign on every button, no capitals.
 * Drawn into `build/widget-preview/` (and `$WIDGET_PREVIEW_DIR`) to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class DialogPreviewTest {

    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }

    private fun shown(name: String): View {
        ShadowLooper.idleMainLooper()
        val v = ShadowDialog.getLatestDialog().window!!.decorView
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF070709.toInt())
        v.draw(Canvas(bmp))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return v
    }

    /** One shape: a title, the question, the actions with their signs; a footer only where its word says more. */
    private fun sameShape(v: View, footer: String?) {
        assertEquals(footer, v.findViewById<Button>(R.id.ad_cancel).takeIf { it.isVisible }?.text?.toString())
        fun texts(x: View): List<TextView> = if (x is ViewGroup) (0 until x.childCount).flatMap { texts(x.getChildAt(it)) } else listOfNotNull(x as? TextView)
        texts(v).forEach { assertFalse("capitals on „${it.text}“", it.isAllCaps) }
    }

    private fun geraet(name: String, id: String, klasse: String?, state: String, wort: String, sheet: ActionSheet) {
        val d = ActionDialog.show(activity, name, null, sheet, {}, {})
        ActionDialog.geraet(d, id, Card(id, name, id.substringBefore('.'), klasse, state, null, wort = wort))
    }

    private fun alle(art: String) {
        val c = activity
        ActionDialog.show(c, c.getString(R.string.pairing_confirm_title), c.getString(R.string.pairing_confirm_link, "homes.example"),
            ActionSheet(listOf(ActionItem(R.string.pairing_confirm_yes, ActionTone.PRIMARY))), {}, {}, paintScrim = false)
        sameShape(shown("dialog-$art-koppeln"), null)
        ActionDialog.show(c, c.getString(R.string.pairing_neu_titel, "Mia"), c.getString(R.string.pairing_neu, "homes.example"),
            ActionSheet(listOf(ActionItem(R.string.pairing_neu_ja, ActionTone.PRIMARY))), {}, {}, paintScrim = false)
        sameShape(shown("dialog-$art-neu"), null)
        geraet("Garagentor", "cover.garage", "garage", "closed", "zu", ActionSheets.confirm(ConfirmVerb.of("cover.open_cover")))
        sameShape(shown("dialog-$art-garage"), null)
        geraet("Haustür", "lock.haustuer", null, "locked", "abgeschlossen", ActionSheets.lock(1, "locked"))
        sameShape(shown("dialog-$art-schloss"), null)
        ActionDialog.show(c, c.getString(R.string.behalten_weg_titel, "Bürotür"), null,
            ActionSheet(listOf(ActionItem(R.string.ausloeser_entfernen, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht)), R.string.behalten_weg_hinweis), {}, {})
        sameShape(shown("dialog-$art-entfernen"), null)
        ActionDialog.show(c, c.getString(R.string.share_kept), "Rezept gemerkt: Kürbissuppe, 2 Zutaten, 1 Schritt.",
            ActionSheet(listOf(ActionItem(R.string.share_open, ActionTone.PRIMARY, icon = R.drawable.ic_weiter_pfeil))), {}, {}, footer = c.getString(R.string.share_done))
        sameShape(shown("dialog-$art-teilen"), "Fertig")
        ActionDialog.show(c, c.getString(R.string.export_gefunden), listOf(R.string.export_musik, R.string.export_standort, R.string.archiv_facebook, R.string.archiv_facebook_post)
            .joinToString("\n") { "• ${c.getString(it)}" }, ActionSheet(listOf(ActionItem(R.string.export_alles, ActionTone.PRIMARY, icon = R.drawable.ic_ctl_up))), {}, {})
        sameShape(shown("dialog-$art-export"), null)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun theDialogsLookAlike() = alle("nachher")

    @Test
    fun andInTheLightTheme() = alle("hell")
}
