package cloud.dopp.homes.hoeren.musik

import android.app.Activity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.media3.common.Player
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.hoeren.player.Aenderung
import cloud.dopp.homes.hoeren.player.Box
import cloud.dopp.homes.hoeren.player.Haus
import cloud.dopp.homes.hoeren.player.Hausliste
import cloud.dopp.homes.hoeren.player.HoerenDienst
import cloud.dopp.homes.hoeren.player.Listentat
import cloud.dopp.homes.hoeren.player.Wiedergabe
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** „Als Nächstes“: the song that plays and what comes after it, to move, to swipe out and to jump to; on a speaker ([box]) its room's list, which everybody of the household changes (owner 2026-12-28). */
class ReiheBlatt(private val a: Activity, private val wiedergabe: Wiedergabe, private val box: Box? = wiedergabe.dortReihe, zu: () -> Unit) : MTaten, Griff.Auf {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val sammlung = Sammlung.von(a)
    private val ansicht = Ansicht(this)
    private val griff = ItemTouchHelper(Griff(ansicht, this))
    private val v = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.sheet_reihe, FrameLayout(dialog.context), false)

    /** The room's list as last read, for the song [gelesen]; what is moved stands at once, and [zog] says where it was. */
    private var liste: Hausliste? = null
    private var gelesen: String? = null
    private var zog: Pair<String, Int>? = null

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
        if (box != null) return dort(box)
        val p = wiedergabe.reihe ?: return dialog.dismiss()
        val ids = Folge(Wiedergabe.ids(p))
        val jetzt = p.currentMediaItemIndex
        ansicht.submitList(ids.withIndex().drop(jetzt).mapNotNull { (i, id) -> sammlung.lied(id)?.let { MZeile.Reihe(it, ids, i, i == jetzt, griff = i != jetzt) } })
        v.findViewById<Button>(R.id.reihe_wiederholen).isSelected = p.repeatMode == Player.REPEAT_MODE_ALL
    }

    /** Read anew when another song plays there. */
    private fun dort(b: Box) {
        v.findViewById<View>(R.id.reihe_knoepfe).isVisible = false
        val jetzt = Haus.raum(b.id)?.let { it.titel + it.von }
        if (zog != null || gelesen == jetzt.orEmpty()) return
        gelesen = jetzt.orEmpty()
        if (liste == null) sagen(a.getString(R.string.wort_moment))
        Haus.liste(a, b, ::gekommen)
    }

    private fun gekommen(r: Antwort<Hausliste>) {
        if (!dialog.isShowing) return
        if (r is Antwort.Ok) liste = r.wert
        sagen(Haus.nein(a, r) ?: if (liste?.lieder.isNullOrEmpty()) a.getString(R.string.raum_ohne_liste) else null)
        malen()
    }

    private fun sagen(satz: String?) = v.findViewById<TextView>(R.id.reihe_satz).run {
        text = satz
        isVisible = satz != null
    }

    private fun malen() {
        val l = liste ?: return
        val ids = Folge(l.lieder.map { it.id })
        ansicht.submitList(l.lieder.withIndex().drop(l.stelle).map { (i, e) ->
            val von = listOfNotNull(e.von.ifEmpty { null }, e.wer?.let { a.getString(R.string.raum_von, it) }).joinToString(" · ")
            MZeile.Reihe(Lied(e.id, e.titel, von, "", "", sammlung.finden(e.titel, e.von)?.albumId.orEmpty(), 0, 0, 0, "", e.dauer, 0, 0, 0, false), ids, i, i == l.stelle, griff = i != l.stelle)
        })
    }

    private fun aendern(b: Box, was: Listentat, id: String, um: Int? = null) = Haus.aendern(a, b, Aenderung(was, id, um)) { r ->
        gekommen(r)
        if (r !is Antwort.Ok) Haus.liste(a, b) { neu -> if (neu is Antwort.Ok) liste = neu.wert.also { malen() } } // as it really is; the sentence stays
    }

    /** A speaker takes no jump into its list. */
    override fun spielen(ids: List<String>, index: Int, gemischt: Boolean) {
        if (box != null) return
        wiedergabe.reihe?.run {
            seekTo(index, 0)
            play()
        }
        zeigen()
    }

    override fun ziehen(v: RecyclerView.ViewHolder) = griff.startDrag(v)

    override fun geschoben(z: MZeile.Reihe, nach: Int) {
        val l = liste
        if (box != null && l != null) {
            if (zog == null) zog = z.lied.id to z.index
            liste = l.copy(lieder = l.lieder.toMutableList().apply { add(nach, removeAt(z.index)) })
            return malen()
        }
        wiedergabe.reihe?.moveMediaItem(z.index, nach)
        zeigen()
    }

    /** In a room the whole way is one order. */
    override fun abgelegt(z: MZeile.Reihe) {
        val (id, war) = zog ?: return
        zog = null
        val um = (liste ?: return).lieder.indexOfFirst { it.id == id } - war
        if (um != 0) aendern(box ?: return, Listentat.SCHIEBEN, id, um)
    }

    override fun raus(z: MZeile.Reihe) {
        val l = liste
        if (box != null && l != null) {
            liste = l.copy(lieder = l.lieder.filter { it.id != z.lied.id })
            malen()
            return aendern(box, Listentat.WEG, z.lied.id).let {}
        }
        wiedergabe.reihe?.removeMediaItem(z.index)
        zeigen()
    }
}
