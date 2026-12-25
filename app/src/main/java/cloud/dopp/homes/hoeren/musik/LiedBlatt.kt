package cloud.dopp.homes.hoeren.musik

import android.app.Activity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.player.Bilder
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** A sheet with the song on top and what can be done with it, the same wherever a song is held (owner's sketch 2026-12-25). */
class LiedBlatt(private val a: Activity, l: Lied, herz: Boolean, umHerz: () -> Unit) {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val v = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.sheet_lied, FrameLayout(dialog.context), false)

    init {
        Bilder.zeigen(v.findViewById(R.id.musik_bild), listOf(Lieder.bild(l.albumId)), R.drawable.ic_modul_musik)
        v.findViewById<TextView>(R.id.musik_titel).text = l.titel
        v.findViewById<TextView>(R.id.musik_unten).text = listOf(l.von, l.album).filter { it.isNotEmpty() }.joinToString(" · ")
        var an = herz
        v.findViewById<ImageView>(R.id.musik_herz).apply {
            Ansicht.herz(this, an)
            setOnClickListener {
                umHerz()
                an = !an
                Ansicht.herz(this, an)
            }
        }
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    fun mit(@DrawableRes bild: Int, @StringRes was: Int, tun: () -> Unit) = apply {
        val box = v.findViewById<LinearLayout>(R.id.musik_zeilen)
        val z = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.item_musik_punkt, box, false)
        Ansicht.punkt(z, bild, a.getString(was), null) {
            dialog.dismiss()
            tun()
        }
        box.addView(z)
    }
}
