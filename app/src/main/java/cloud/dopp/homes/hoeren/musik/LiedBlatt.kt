package cloud.dopp.homes.hoeren.musik

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.LayoutRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.ui.Stern
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** A sheet: what it is about on top, a song with cover and heart, and what can be done (owner's sketch 2026-12-25). */
class LiedBlatt(private val a: Activity, titel: String, unten: String, bild: String? = null, herz: Boolean? = null, umHerz: () -> Unit = {}) {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val v = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.sheet_lied, FrameLayout(dialog.context), false)

    init {
        v.findViewById<ImageView>(R.id.musik_bild).apply {
            isVisible = bild != null
            Bilder.zeigen(this, listOfNotNull(bild), R.drawable.ic_modul_musik)
        }
        v.findViewById<TextView>(R.id.musik_titel).text = titel
        sagen(unten)
        var an = herz == true
        v.findViewById<ImageView>(R.id.musik_herz).apply {
            isVisible = herz != null
            Stern.zeigen(this, an)
            setOnClickListener {
                umHerz()
                an = !an
                Stern.zeigen(this, an)
            }
        }
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    private val zeilen = v.findViewById<LinearLayout>(R.id.musik_zeilen)

    fun sagen(unten: String) {
        v.findViewById<TextView>(R.id.musik_unten).apply {
            text = unten
            isVisible = unten.isNotEmpty()
        }
    }

    fun leeren() = zeilen.removeAllViews()

    /** A row of its own, filled by [malen]. */
    fun mit(@LayoutRes was: Int, tun: () -> Unit, malen: (View) -> Unit = {}) = apply {
        val z = a.layoutInflater.cloneInContext(dialog.context).inflate(was, zeilen, false)
        malen(z)
        z.setOnClickListener {
            dialog.dismiss()
            tun()
        }
        zeilen.addView(z)
    }

    /** [ende] says at its end that it is this one. */
    fun mit(@DrawableRes bild: Int, was: String, ende: String? = null, tun: () -> Unit) = apply {
        val z = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.item_musik_punkt, zeilen, false)
        Ansicht.punkt(z, bild, was, null) {
            dialog.dismiss()
            tun()
        }
        ende?.let {
            z.isSelected = true
            z.findViewById<TextView>(R.id.musik_ende).apply {
                text = it
                setTextColor(context.getColor(R.color.gestaltung_accent))
            }
        }
        zeilen.addView(z)
    }
}
