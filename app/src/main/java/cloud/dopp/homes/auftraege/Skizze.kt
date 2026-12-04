package cloud.dopp.homes.auftraege

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import androidx.annotation.WorkerThread
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream

/**
 * A sketch drawn with a finger or the S Pen (laib ADR 0038 §4), sent to the card as a PNG: black ink on white, so
 * the worker's eyes read it as a drawing. The pen draws finer than a finger and by its pressure; its eraser end
 * and the side button draw nothing. Held in memory only.
 */
class SkizzeView(ctx: Context) : View(ctx) {

    private class Strich(val path: Path, val paint: Paint)

    private val striche = ArrayList<Strich>()
    private var aktuell: Strich? = null
    private val dichte = ctx.resources.displayMetrics.density

    /** Called whenever a stroke is added or taken back. */
    var geaendert: () -> Unit = {}

    val leer: Boolean get() = striche.isEmpty()

    init {
        isFocusable = true
        contentDescription = ctx.getString(cloud.dopp.homes.R.string.auftrag_skizze_flaeche)
    }

    private fun stift(e: MotionEvent): Paint? {
        val typ = e.getToolType(0)
        if (typ == MotionEvent.TOOL_TYPE_ERASER) return null
        val breite = if (typ == MotionEvent.TOOL_TYPE_STYLUS) STIFT_DP * (HALB + e.pressure.coerceIn(0f, 1f)) else FINGER_DP
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeWidth = breite * dichte
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val paint = stift(e) ?: return false
                aktuell = Strich(Path().apply { moveTo(e.x, e.y) }, paint)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> aktuell?.path?.let { p ->
                for (i in 0 until e.historySize) p.lineTo(e.getHistoricalX(i), e.getHistoricalY(i))
                p.lineTo(e.x, e.y)
            }
            MotionEvent.ACTION_UP -> aktuell?.let { s ->
                s.path.lineTo(e.x + PUNKT, e.y)
                striche.add(s)
                aktuell = null
                geaendert()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> aktuell = null
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.WHITE)
        striche.forEach { canvas.drawPath(it.path, it.paint) }
        aktuell?.let { canvas.drawPath(it.path, it.paint) }
    }

    /** The last stroke taken back. */
    fun zurueck() {
        if (striche.isNotEmpty()) striche.removeAt(striche.lastIndex)
        invalidate()
        geaendert()
    }

    /** The drawing, the size it was drawn at; [png] turns it into the attachment off the main thread. */
    fun bild(): Bitmap {
        val bmp = createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        striche.forEach { c.drawPath(it.path, it.paint) }
        return bmp
    }

    companion object {
        /** [bmp] as a PNG, and gone. */
        @WorkerThread
        fun png(bmp: Bitmap): ByteArray {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            return out.toByteArray()
        }

        private const val FINGER_DP = 4f
        private const val STIFT_DP = 2.5f
        private const val HALB = 0.5f
        private const val PUNKT = 0.1f
    }
}
