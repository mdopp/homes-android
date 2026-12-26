package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ScrollView
import androidx.core.view.marginTop
import cloud.dopp.homes.R

/** The player's upper part: the picture is as large as leaves the name and who it is by in sight (owner 2026-12-26: the band was cut off). */
class SpielerRolle(ctx: Context, attrs: AttributeSet) : ScrollView(ctx, attrs) {
    override fun onMeasure(breit: Int, hoch: Int) {
        super.onMeasure(breit, hoch)
        val bild = findViewById<View>(R.id.spieler_bild)
        val kopf = findViewById<View>(R.id.spieler_kopf)
        val frei = measuredHeight - paddingTop - paddingBottom - kopf.marginTop - kopf.measuredHeight
        val seite = frei.coerceIn((KLEIN * resources.displayMetrics.density).toInt(), (GROSS * resources.displayMetrics.density).toInt())
        if (bild.layoutParams.height == seite) return
        bild.layoutParams = bild.layoutParams.apply {
            width = seite
            height = seite
        }
        super.onMeasure(breit, hoch)
    }

    private companion object {
        const val GROSS = 312
        const val KLEIN = 120
    }
}
