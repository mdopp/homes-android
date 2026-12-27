package cloud.dopp.homes.ui

import android.content.res.ColorStateList
import android.widget.ImageView
import cloud.dopp.homes.R

/** The one sign of a favourite, a device's as a song's (owner 2026-12-27: „überall gleich“; gestaltung ADR 0002 §13). */
object Stern {
    fun zeigen(v: ImageView, an: Boolean) {
        v.setImageResource(if (an) R.drawable.ic_stern_voll else R.drawable.ic_stern)
        v.imageTintList = ColorStateList.valueOf(v.context.getColor(if (an) R.color.gestaltung_accent else R.color.gestaltung_ink))
        v.contentDescription = v.context.getString(if (an) R.string.favorit_weg else R.string.favorit)
    }
}
