package cloud.dopp.homes.hoeren.musik

import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import cloud.dopp.homes.R

/** Songs moved by their handle and swiped out of a list of [ansicht]; only rows with a handle. */
class Griff(private val ansicht: Ansicht, private val auf: Auf) : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, ItemTouchHelper.START) {
    interface Auf {
        fun geschoben(z: MZeile.Reihe, nach: Int)
        fun abgelegt(z: MZeile.Reihe) = Unit
        fun raus(z: MZeile.Reihe)
    }

    private var gezogen: MZeile.Reihe? = null

    /** The list a move was made on: until the next one stands, the same move is not made twice. */
    private var gesehen: List<MZeile>? = null
    private val stift = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun reihe(v: RecyclerView.ViewHolder) = (ansicht.currentList.getOrNull(v.adapterPosition) as? MZeile.Reihe)?.takeIf { it.griff }

    override fun isLongPressDragEnabled() = false

    override fun getSwipeDirs(r: RecyclerView, v: RecyclerView.ViewHolder) = if (reihe(v) != null) super.getSwipeDirs(r, v) else 0

    override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, ziel: RecyclerView.ViewHolder): Boolean {
        val von = reihe(v) ?: return false
        val nach = reihe(ziel) ?: return false
        if (ansicht.currentList === gesehen) return false
        gesehen = ansicht.currentList
        gezogen = von
        auf.geschoben(von, nach.index)
        v.itemView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        return true
    }

    override fun clearView(r: RecyclerView, v: RecyclerView.ViewHolder) {
        super.clearView(r, v)
        gesehen = null
        gezogen?.let(auf::abgelegt)
        gezogen = null
    }

    override fun onSwiped(v: RecyclerView.ViewHolder, wohin: Int) {
        reihe(v)?.let(auf::raus)
    }

    /** Behind the row on its way out stands what will happen. */
    override fun onChildDraw(c: Canvas, r: RecyclerView, v: RecyclerView.ViewHolder, dx: Float, dy: Float, was: Int, aktiv: Boolean) {
        if (dx < 0) {
            val z = v.itemView
            stift.color = r.context.getColor(R.color.gestaltung_bad)
            c.drawRect(z.right + dx, z.top.toFloat(), z.right.toFloat(), z.bottom.toFloat(), stift)
            stift.color = r.context.getColor(R.color.gestaltung_ink)
            stift.textSize = r.resources.getDimension(R.dimen.text_body)
            stift.textAlign = Paint.Align.RIGHT
            c.drawText(r.context.getString(R.string.musik_raus_wort), z.right - stift.textSize, (z.top + z.bottom + stift.textSize) / 2, stift)
        }
        super.onChildDraw(c, r, v, dx, dy, was, aktiv)
    }
}
