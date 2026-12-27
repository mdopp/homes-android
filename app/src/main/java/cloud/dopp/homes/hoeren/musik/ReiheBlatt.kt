package cloud.dopp.homes.hoeren.musik

import android.app.Activity
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.media3.common.Player
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.player.HoerenDienst
import cloud.dopp.homes.hoeren.player.Wiedergabe
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** „Als Nächstes“: the song that plays and what comes after it, to move, to swipe out and to jump to. */
class ReiheBlatt(a: Activity, private val wiedergabe: Wiedergabe, zu: () -> Unit) : MTaten, Griff.Auf {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val sammlung = Sammlung.von(a)
    private val ansicht = Ansicht(this)
    private val griff = ItemTouchHelper(Griff(ansicht, this))
    private val v = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.sheet_reihe, FrameLayout(dialog.context), false)

    init {
        v.findViewById<RecyclerView>(R.id.reihe_liste).apply {
            layoutManager = LinearLayoutManager(a)
            adapter = ansicht
            itemAnimator = null
            griff.attachToRecyclerView(this)
        }
        v.findViewById<Button>(R.id.reihe_mischen).setOnClickListener { wiedergabe.befehl(HoerenDienst.MISCHEN) }
        v.findViewById<Button>(R.id.reihe_wiederholen).setOnClickListener {
            wiedergabe.reihe?.run { repeatMode = if (repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL }
            zeigen()
        }
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.setOnDismissListener { zu() }
        zeigen()
        dialog.show()
    }

    /** Asked again with every look at the player. */
    fun zeigen() {
        val p = wiedergabe.reihe ?: return dort(wiedergabe.dortReihe ?: return dialog.dismiss())
        val ids = Folge(Wiedergabe.ids(p))
        val jetzt = p.currentMediaItemIndex
        ansicht.submitList(ids.withIndex().drop(jetzt).mapNotNull { (i, id) -> sammlung.lied(id)?.let { MZeile.Reihe(it, ids, i, i == jetzt, griff = i != jetzt) } })
        v.findViewById<Button>(R.id.reihe_wiederholen).isSelected = p.repeatMode == Player.REPEAT_MODE_ALL
    }

    /** On a speaker the row is there: it is looked at. */
    private fun dort(q: Schlange) {
        val ids = Folge(q.lieder)
        ansicht.submitList(q.lieder.withIndex().drop(q.index).mapNotNull { (i, id) -> sammlung.lied(id)?.let { MZeile.Reihe(it, ids, i, i == q.index, griff = false) } })
        listOf(R.id.reihe_mischen, R.id.reihe_wiederholen).forEach { v.findViewById<Button>(it).isVisible = false }
    }

    override fun spielen(ids: List<String>, index: Int, gemischt: Boolean) {
        wiedergabe.reihe?.run {
            seekTo(index, 0)
            play()
        }
        zeigen()
    }

    override fun ziehen(v: RecyclerView.ViewHolder) = griff.startDrag(v)

    override fun geschoben(z: MZeile.Reihe, nach: Int) {
        wiedergabe.reihe?.moveMediaItem(z.index, nach)
        zeigen()
    }

    override fun raus(z: MZeile.Reihe) {
        wiedergabe.reihe?.removeMediaItem(z.index)
        zeigen()
    }
}
