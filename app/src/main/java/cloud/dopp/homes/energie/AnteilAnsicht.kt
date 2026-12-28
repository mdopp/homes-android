package cloud.dopp.homes.energie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.withClip
import cloud.dopp.homes.R

/** The share without the grid, from 0 to 100: its own part in the sun's colour, the rest in the grid's. */
class AnteilAnsicht @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val stift = Stift(ctx)
    private val rund = Path()

    var anteil = 0f
        set(a) {
            field = a
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val b = width.toFloat()
        val h = height.toFloat()
        val bis = b * anteil / 100
        val luft = if (bis > 0 && bis < b) stift.dp else 0f
        rund.rewind()
        rund.addRoundRect(0f, 0f, b, h, h / 2, h / 2, Path.Direction.CW)
        canvas.withClip(rund) {
            drawRect(0f, 0f, bis - luft, h, stift.flaeche(stift.farbe(R.color.energie_solar)))
            drawRect(bis + luft, 0f, b, h, stift.flaeche(stift.farbe(R.color.energie_netz)))
        }
    }
}
