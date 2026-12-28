package cloud.dopp.homes

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** What stands on the sheet that is open, and a tap on one of its rows. */
object Blaetter {
    fun offen(): View = ShadowDialog.getLatestDialog().window!!.decorView

    private fun texte(v: View): List<TextView> = (v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { texte(g.getChildAt(it)) } } ?: listOfNotNull(v as? TextView)

    fun worte(): List<String> = texte(offen()).filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    fun tippen(wort: String) {
        var z: View? = texte(offen()).last { it.text.toString() == wort }
        while (z != null && !z.hasOnClickListeners()) z = z.parent as? View
        z!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
