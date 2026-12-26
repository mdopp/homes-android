package cloud.dopp.homes.hoeren.musik

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.LayoutRes
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.Liste
import cloud.dopp.homes.hoeren.player.ListeAnsicht
import java.text.NumberFormat

/** What a tap on a line does; a list has only some of them. */
interface MTaten {
    /** The picture that sets the colour, for the page behind it. */
    fun schein(b: Bitmap?) = Unit
    fun oeffnen(o: MOrt) = Unit
    fun entdecken() = Unit
    fun spielen(ids: List<String>, index: Int = 0, gemischt: Boolean = false) = Unit
    fun halten(l: Lied) = Unit
    fun herz(id: String) = Unit
    fun aendern(p: Playlist) = Unit
    fun neuePlaylist() = Unit
    fun wuenschen(was: String) = Unit
    fun ziehen(v: RecyclerView.ViewHolder) = Unit
    fun aufsHandy(o: MOrt) = Unit
    fun platz() = Unit
    fun alsIcon(o: MOrt, name: String) = Unit
}

/** Draws [MZeile]s; those of the podcasts, books and stations as [andere] does. */
class Ansicht(private val taten: MTaten, private val andere: ListeAnsicht? = null) : ListAdapter<MZeile, RecyclerView.ViewHolder>(Vergleich) {

    @LayoutRes
    override fun getItemViewType(position: Int): Int = when (val z = getItem(position)) {
        is MZeile.Andere -> andere!!.typ(z.zeile)
        is MZeile.Kopf -> R.layout.item_hoeren_kopf
        is MZeile.Satz, is MZeile.Platz -> R.layout.item_hoeren_satz
        is MZeile.Mix -> R.layout.item_musik_mix
        is MZeile.Kacheln -> R.layout.item_musik_kacheln
        is MZeile.Gross -> R.layout.item_musik_gross
        is MZeile.Punkt, is MZeile.Wunsch, MZeile.NeuePlaylist -> R.layout.item_musik_punkt
        is MZeile.Reihe, is MZeile.Eintrag -> R.layout.item_musik_lied
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        object : RecyclerView.ViewHolder(LayoutInflater.from(parent.context).inflate(viewType, parent, false)) {}

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val z = getItem(position)) {
            is MZeile.Andere -> andere!!.binden(holder.itemView, z.zeile)
            is MZeile.Reihe -> reihe(holder, z)
            is MZeile.Eintrag -> eintrag(holder.itemView, z)
            else -> binden(holder.itemView, z)
        }
    }

    private fun binden(v: View, z: MZeile) {
        when (z) {
            is MZeile.Kopf -> kopf(v as TextView, z)
            is MZeile.Satz -> satz(v, z.text, null)
            is MZeile.Platz -> satz(v, z.text, taten::platz)
            is MZeile.Mix -> mix(v, z)
            is MZeile.Kacheln -> kacheln(v, z)
            is MZeile.Gross -> gross(v, z)
            is MZeile.Punkt -> punkt(v, z.bild, z.name, z.zahl) { z.ort?.let(taten::oeffnen) ?: taten.entdecken() }
            is MZeile.Wunsch -> punkt(v, R.drawable.ic_ctl_plus, v.context.getString(R.string.musik_wuenschen, z.was), null) { taten.wuenschen(z.was) }
            MZeile.NeuePlaylist -> punkt(v, R.drawable.ic_ctl_plus, v.context.getString(R.string.musik_playlist_neu), null, taten::neuePlaylist)
            else -> Unit
        }
    }

    private fun kopf(v: TextView, z: MZeile.Kopf) {
        v.text = z.text
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (z.ort == null) 0 else R.drawable.ic_weiter_pfeil, 0)
        TextViewCompat.setCompoundDrawableTintList(v, v.context.getColorStateList(R.color.gestaltung_muted))
        v.setOnClickListener { z.ort?.let(taten::oeffnen) }
        v.isClickable = z.ort != null
    }

    /** A sentence, or ([tap]) a quiet thing to do. */
    private fun satz(v: View, text: String, tap: (() -> Unit)?) {
        (v as TextView).text = text
        v.setTextColor(v.context.getColorStateList(if (tap == null) R.color.gestaltung_muted else R.color.gestaltung_accent))
        v.setOnClickListener { tap?.invoke() }
        v.isClickable = tap != null
    }

    private fun mix(v: View, z: MZeile.Mix) {
        Bilder.zeigen(v.findViewById(R.id.musik_bild), listOfNotNull(z.bild), zeichen = R.drawable.ic_modul_musik) { b ->
            val farben = b?.let(Bilder::farben) ?: listOf(Bilder.grund(v.context, null))
            v.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(farben.first(), farben.last())).apply { cornerRadius = v.resources.getDimension(R.dimen.radius_lg) }
            taten.schein(b)
        }
        v.findViewById<TextView>(R.id.musik_unten).text = z.unten
        v.findViewById<View>(R.id.musik_spielen).setOnClickListener { taten.spielen(z.ids) }
        v.setOnClickListener { taten.oeffnen(z.ort) }
        v.setOnLongClickListener { taten.alsIcon(z.ort.copy(was = ""), v.context.getString(R.string.musik_mix)).let { true } }
    }

    private fun kacheln(v: View, z: MZeile.Kacheln) {
        val reihe = v.findViewById<ViewGroup>(R.id.musik_kacheln)
        while (reihe.childCount < z.alben.size) LayoutInflater.from(v.context).inflate(R.layout.item_musik_kachel, reihe)
        if (v.tag != z.alben.first().titel) v.scrollTo(0, 0)
        v.tag = z.alben.first().titel
        reihe.children.forEachIndexed { i, k ->
            val e = z.alben.getOrNull(i)
            k.isVisible = e != null
            if (e != null) kachel(k, e, z.ids)
        }
    }

    /** A song is played and held as everywhere, the rest opens. */
    private fun kachel(v: View, z: MZeile.Eintrag, ids: List<String>) {
        worte(v, z.titel, z.unten, z.bild, if (z.stueck == null && z.ort.art != Art.PODCAST) R.drawable.ic_modul_musik else R.drawable.ic_modul_podcasts)
        v.setOnClickListener { if (z.stueck != null) andere?.spielen(z.stueck) else if (z.lied != null) taten.spielen(ids, ids.indexOf(z.lied.id)) else taten.oeffnen(z.ort) }
        v.setOnLongClickListener {
            if (z.stueck != null) andere?.halten(z.stueck) else if (z.lied != null) taten.halten(z.lied) else if (z.ort.art == Art.PODCAST) taten.oeffnen(z.ort) else taten.alsIcon(z.ort, z.titel)
            true
        }
    }

    private fun worte(v: View, titel: String, unten: String, bild: List<String>, @DrawableRes zeichen: Int = R.drawable.ic_modul_musik, dazu: (Bitmap?) -> Unit = {}) {
        Bilder.zeigen(v.findViewById(R.id.musik_bild), bild, zeichen, dazu)
        v.findViewById<TextView>(R.id.musik_titel).text = titel
        v.findViewById<TextView>(R.id.musik_unten).text = unten
    }

    private fun gross(v: View, z: MZeile.Gross) {
        worte(v, z.titel, z.unten, listOfNotNull(z.bild), dazu = taten::schein)
        v.findViewById<TextView>(R.id.musik_band).apply {
            isVisible = z.band != null
            text = z.band
            setOnClickListener { z.band?.let { taten.oeffnen(MOrt(Art.BAND, it)) } }
        }
        herz(v.findViewById(R.id.musik_herz), z.herz)
        v.findViewById<View>(R.id.musik_herz).apply {
            isVisible = z.herzId != null
            setOnClickListener { z.herzId?.let(taten::herz) }
        }
        v.findViewById<View>(R.id.musik_spielen).setOnClickListener { taten.spielen(z.ids) }
        v.findViewById<View>(R.id.musik_mischen).setOnClickListener { taten.spielen(z.ids, gemischt = true) }
        v.findViewById<View>(R.id.musik_knoepfe).isVisible = z.ids.isNotEmpty()
        v.findViewById<ImageView>(R.id.musik_laden).apply {
            isVisible = z.laden != null
            isSelected = z.fest
            contentDescription = context.getString(if (z.fest) R.string.musik_vom_handy else R.string.musik_aufs_handy)
            setOnClickListener { z.laden?.let(taten::aufsHandy) }
        }
        v.findViewById<View>(R.id.musik_stift).apply {
            isVisible = z.playlist != null
            setOnClickListener { z.playlist?.let(taten::aendern) }
        }
    }

    private fun reihe(h: RecyclerView.ViewHolder, z: MZeile.Reihe) {
        val v = h.itemView
        val ctx = v.context
        worte(v, z.lied.titel, listOf(z.lied.von, z.lied.album.takeIf { z.nr == null && !z.griff }).filterNot { it.isNullOrEmpty() }.joinToString(" · "), listOfNotNull(Lieder.bild(z.lied.albumId)))
        v.findViewById<View>(R.id.musik_bild).isVisible = z.nr == null
        v.findViewById<View>(R.id.musik_bild).setBackgroundResource(R.drawable.hoeren_bild)
        v.findViewById<TextView>(R.id.musik_nr).apply {
            isVisible = z.nr != null
            text = z.nr?.let(ZAHL::format)
        }
        v.findViewById<View>(R.id.musik_unten).isVisible = z.nr == null || z.lied.von != z.lied.band
        v.findViewById<TextView>(R.id.musik_titel).setTextColor(ctx.getColorStateList(if (z.spielt) R.color.gestaltung_accent else R.color.gestaltung_ink))
        v.findViewById<TextView>(R.id.musik_ende).text = if (z.griff) "" else if (z.spielt && z.nr == null) ctx.getString(R.string.musik_laeuft) else Liste.uhr(z.lied.dauer)
        v.findViewById<ImageView>(R.id.musik_zeichen).apply {
            isVisible = z.griff
            setImageResource(R.drawable.ic_griff)
            contentDescription = ctx.getString(R.string.musik_griff, z.lied.titel)
            @Suppress("ClickableViewAccessibility") // a tap does nothing here: only a drag begins
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) taten.ziehen(h)
                false
            }
        }
        v.setOnClickListener { taten.spielen(z.ids, z.index) }
        v.setOnLongClickListener { taten.halten(z.lied).let { true } }
    }

    private fun eintrag(v: View, z: MZeile.Eintrag) {
        worte(v, z.titel, z.unten, z.bild)
        v.findViewById<View>(R.id.musik_bild).isVisible = true
        v.findViewById<View>(R.id.musik_bild).setBackgroundResource(if (z.ort.art == Art.BAND) R.drawable.hoeren_rund else R.drawable.hoeren_bild)
        v.findViewById<View>(R.id.musik_unten).isVisible = true
        v.findViewById<View>(R.id.musik_nr).isVisible = false
        v.findViewById<TextView>(R.id.musik_titel).setTextColor(v.context.getColorStateList(R.color.gestaltung_ink))
        v.findViewById<TextView>(R.id.musik_ende).text = ""
        v.findViewById<ImageView>(R.id.musik_zeichen).apply {
            isVisible = true
            setOnTouchListener(null)
            contentDescription = null
            setImageResource(R.drawable.ic_weiter_pfeil)
        }
        v.setOnClickListener { taten.oeffnen(z.ort) }
        v.setOnLongClickListener { taten.alsIcon(z.ort, z.titel).let { true } }
        v.isLongClickable = z.ort.art == Art.PLAYLIST || z.ort.art == Art.ALBUM
    }

    private object Vergleich : DiffUtil.ItemCallback<MZeile>() {
        override fun areItemsTheSame(a: MZeile, b: MZeile) = when {
            a is MZeile.Reihe && b is MZeile.Reihe -> a.lied.id == b.lied.id
            a is MZeile.Eintrag && b is MZeile.Eintrag -> a.ort == b.ort
            a is MZeile.Andere && b is MZeile.Andere -> ListeAnsicht.Vergleich.areItemsTheSame(a.zeile, b.zeile)
            else -> a::class == b::class
        }

        override fun areContentsTheSame(a: MZeile, b: MZeile) = a == b
    }

    companion object {
        private val ZAHL = NumberFormat.getIntegerInstance()

        /** A line with a sign, also on the sheets. */
        fun punkt(v: View, @DrawableRes bild: Int, name: String, zahl: Int?, tap: () -> Unit) {
            v.findViewById<ImageView>(R.id.musik_zeichen).setImageResource(bild)
            v.findViewById<TextView>(R.id.musik_titel).text = name
            v.findViewById<TextView>(R.id.musik_ende).text = zahl?.let(ZAHL::format).orEmpty()
            v.setOnClickListener { tap() }
        }

        fun herz(v: ImageView, an: Boolean) {
            v.setImageResource(if (an) R.drawable.ic_herz_voll else R.drawable.ic_herz)
            v.contentDescription = v.context.getString(if (an) R.string.musik_herz_weg else R.string.musik_herz)
        }
    }
}
