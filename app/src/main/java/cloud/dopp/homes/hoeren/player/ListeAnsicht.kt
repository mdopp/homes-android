package cloud.dopp.homes.hoeren.player

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.ui.KachelIcon

/** What the lines do when tapped. */
interface ListeTaten {
    fun spielen(s: Stueck)
    fun laden(s: Stueck, tat: Tat)

    /** Held down: a piece on the phone may go, a station becomes an icon. */
    fun halten(s: Stueck)

    /** Stop: out of „Weiter“. */
    fun weglegen(s: Stueck)
    fun oeffnen(o: Ort)
    fun neu()

    /** A station into the house's list, or out of it. */
    fun sender(z: Zeile.Sender)
    fun sortieren()
    fun immer(p: Podcast, an: Boolean)
    fun beenden(p: Podcast)

    fun webseite(p: Podcast)

    /** Its newest episode as an icon on the home screen. */
    fun alsIcon(feed: String)
}

/** Draws [Zeile]s. */
class ListeAnsicht(private val taten: ListeTaten) : ListAdapter<Zeile, RecyclerView.ViewHolder>(Vergleich) {

    override fun getItemViewType(position: Int): Int = typ(getItem(position))

    @LayoutRes
    fun typ(z: Zeile): Int = when (z) {
        is Zeile.Kopf -> R.layout.item_hoeren_kopf
        is Zeile.Satz, is Zeile.Sortiert, Zeile.Neu, Zeile.Aendern -> R.layout.item_hoeren_satz
        is Zeile.Reihe, is Zeile.Gruppe, is Zeile.Sender -> R.layout.item_hoeren
        is Zeile.Wer -> R.layout.item_ueber
        is Zeile.Abo -> R.layout.item_hoeren_abo
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        object : RecyclerView.ViewHolder(LayoutInflater.from(parent.context).inflate(viewType, parent, false)) {}

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = binden(holder.itemView, getItem(position))

    fun spielen(s: Stueck) = taten.spielen(s)

    fun halten(s: Stueck) = taten.halten(s)

    fun binden(v: View, z: Zeile) {
        when (z) {
            is Zeile.Kopf -> (v as TextView).text = z.text
            is Zeile.Satz -> satz(v, z.text, null)
            is Zeile.Sortiert -> satz(v, v.context.getString(R.string.hoeren_sortiert, v.context.getString(z.nach.wort)), taten::sortieren)
            Zeile.Neu -> satz(v, v.context.getString(R.string.hoeren_dazu), taten::neu)
            Zeile.Aendern -> satz(v, v.context.getString(R.string.radio_aendern)) { taten.oeffnen(Ort(sender = true)) }
            is Zeile.Sender -> sender(v, z)
            is Zeile.Reihe -> reihe(v, z)
            is Zeile.Gruppe -> gruppe(v, z)
            is Zeile.Wer -> Ueber.zeigen(v, z.ueber)
            is Zeile.Abo -> abo(v, z)
        }
    }

    private fun worte(v: View, titel: String, unten: String, bild: List<String>, text: String = "") {
        Bilder.zeigen(v.findViewById(R.id.hoeren_bild), bild)
        text(v, text)
        v.findViewById<TextView>(R.id.hoeren_titel).text = titel
        v.findViewById<TextView>(R.id.hoeren_unten).run {
            this.text = zusammen(unten)
            isVisible = unten.isNotEmpty()
        }
    }

    /** „noch 45 Min.“, the last of several, is not torn apart at the line's end. */
    private fun zusammen(unten: String): String {
        val i = unten.lastIndexOf(" · ")
        return if (i < 0) unten else unten.substring(0, i) + "\u00a0· " + unten.substring(i + 3).replace(' ', '\u00a0')
    }

    /** What it is about; nothing when the publisher does not say. */
    private fun text(v: View, text: String) = v.findViewById<TextView>(R.id.hoeren_text).run {
        this.text = text
        isVisible = text.isNotEmpty()
    }

    private fun reihe(v: View, z: Zeile.Reihe) {
        worte(v, z.stueck.titel, z.unten, z.bild, z.text)
        zeichen(v, z)
        v.findViewById<ImageView>(R.id.hoeren_stopp).apply {
            imageTintList = context.getColorStateList(R.color.gestaltung_muted)
            isVisible = z.weglegen
            contentDescription = context.getString(R.string.hoeren_knopf_fuer, context.getString(R.string.hoeren_weglegen), z.stueck.titel)
            setOnClickListener { taten.weglegen(z.stueck) }
        }
        v.alpha = if (z.blass) BLASS else 1f
        v.setOnClickListener { taten.spielen(z.stueck) }
        v.setOnLongClickListener { taten.halten(z.stueck).let { true } }
        v.isLongClickable = z.tat == Tat.DA || z.stueck.radio != null
    }

    /** The sign at the end: an arrow to load, a ring that fills while it loads, play and pause when it is here. */
    private fun zeichen(v: View, z: Zeile.Reihe) {
        val laedt = z.tat == Tat.STOPPEN
        val prozent = z.prozent?.takeIf { it >= 0 }
        v.findViewById<View>(R.id.hoeren_knopf).apply {
            isVisible = true
            contentDescription = context.getString(R.string.hoeren_knopf_fuer, context.getString(z.wort()), z.stueck.titel)
            setOnClickListener { taten.laden(z.stueck, z.tat) }
        }
        v.findViewById<ImageView>(R.id.hoeren_zeichen).apply {
            isInvisible = laedt
            setImageResource(z.zeichen())
            imageTintList = context.getColorStateList(if (z.tat == Tat.DA || z.tat == Tat.SPIELT) R.color.gestaltung_accent else R.color.gestaltung_muted)
        }
        v.findViewById<ProgressBar>(R.id.hoeren_ring).apply {
            isVisible = laedt
            progress = prozent ?: 0
        }
        v.findViewById<TextView>(R.id.hoeren_prozent).apply {
            isVisible = laedt
            text = prozent?.toString() ?: "…"
        }
    }

    private fun Zeile.Reihe.wort() = if (tat == Tat.SPIELT && stueck.radio != null) R.string.radio_stopp else tat.wort()

    private fun Zeile.Reihe.zeichen() = if (tat == Tat.SPIELT && stueck.radio != null) R.drawable.ic_ctl_stop else tat.zeichen()

    private fun Tat.wort() = when (this) {
        Tat.LADEN -> R.string.hoeren_laden
        Tat.NOCHMAL -> R.string.hoeren_nochmal
        Tat.STOPPEN -> R.string.hoeren_stoppen
        Tat.DA -> R.string.wort_abspielen
        Tat.SPIELT -> R.string.wort_pause
    }

    private fun Tat.zeichen() = when (this) {
        Tat.DA -> R.drawable.ic_ctl_play
        Tat.SPIELT -> R.drawable.ic_ctl_pause
        Tat.NOCHMAL -> R.drawable.ic_refresh
        else -> R.drawable.ic_laden
    }

    /** The whole line adds or deletes; one that is in the list already says so. */
    private fun sender(v: View, z: Zeile.Sender) {
        worte(v, z.stueck.titel, if (z.da) v.context.getString(R.string.radio_schon) else z.stueck.sagtRadio, listOfNotNull(z.stueck.bild))
        listOf(R.id.hoeren_stopp, R.id.hoeren_ring, R.id.hoeren_prozent).forEach { v.findViewById<View>(it).isVisible = false }
        val tun = { _: View -> taten.sender(z) }.takeUnless { z.da }
        v.findViewById<View>(R.id.hoeren_knopf).run {
            isVisible = true
            contentDescription = context.getString(R.string.hoeren_knopf_fuer, context.getString(if (z.eigen) R.string.wort_loeschen else R.string.hoeren_hinzufuegen), z.stueck.titel)
            setOnClickListener(tun)
            isClickable = tun != null
        }
        v.findViewById<ImageView>(R.id.hoeren_zeichen).run {
            isInvisible = false
            setImageResource(if (z.da) R.drawable.ic_check else if (z.eigen) R.drawable.ic_ctl_minus else R.drawable.ic_ctl_plus)
            imageTintList = context.getColorStateList(if (z.eigen || z.da) R.color.gestaltung_muted else R.color.gestaltung_accent)
        }
        v.alpha = 1f
        v.setOnClickListener(tun)
        v.isClickable = tun != null
        v.isLongClickable = false
    }

    private fun gruppe(v: View, z: Zeile.Gruppe) {
        worte(v, z.titel, z.unten, z.bild)
        v.findViewById<View>(R.id.hoeren_knopf).isVisible = false
        v.findViewById<View>(R.id.hoeren_stopp).isVisible = false
        v.alpha = 1f
        v.setOnClickListener { taten.oeffnen(z.ort) }
        v.setOnLongClickListener { z.ort.feed?.let(taten::alsIcon) != null }
        v.isLongClickable = z.ort.feed != null
    }

    private fun abo(v: View, z: Zeile.Abo) {
        Bilder.zeigen(v.findViewById(R.id.hoeren_bild), Bilder.quellen(z.podcast))
        text(v, z.podcast.text)
        v.findViewById<SwitchCompat>(R.id.hoeren_immer).apply {
            setOnCheckedChangeListener(null)
            isChecked = z.immer
            setOnCheckedChangeListener { _, an -> taten.immer(z.podcast, an) }
        }
        val gast = ServerStore.zuGast(v.context) // reads what it is and its website; the subscription is the hosts'
        listOf(R.id.hoeren_immer, R.id.hoeren_immer_was, R.id.hoeren_beenden).forEach { v.findViewById<View>(it).isVisible = !gast }
        v.findViewById<View>(R.id.hoeren_beenden).setOnClickListener { taten.beenden(z.podcast) }
        v.findViewById<View>(R.id.hoeren_web).apply {
            isVisible = z.podcast.seite != null
            setOnClickListener { taten.webseite(z.podcast) }
        }
        v.findViewById<View>(R.id.hoeren_icon).apply {
            isVisible = KachelIcon.geht(context)
            setOnClickListener { taten.alsIcon(z.podcast.feed) }
        }
    }

    internal object Vergleich : DiffUtil.ItemCallback<Zeile>() {
        override fun areItemsTheSame(a: Zeile, b: Zeile): Boolean = when {
            a is Zeile.Reihe && b is Zeile.Reihe -> a.stueck.id == b.stueck.id
            a is Zeile.Sender && b is Zeile.Sender -> a.stueck.id == b.stueck.id
            a is Zeile.Gruppe && b is Zeile.Gruppe -> a.ort == b.ort
            a is Zeile.Abo && b is Zeile.Abo -> true
            else -> a == b
        }

        override fun areContentsTheSame(a: Zeile, b: Zeile): Boolean = a == b
    }

    private companion object {
        const val BLASS = 0.45f
    }
}

/** A row that is a sentence, or ([tap]) a quiet thing to do. */
internal fun satz(v: View, text: String, tap: (() -> Unit)?) {
    (v as TextView).text = text
    v.setTextColor(v.context.getColorStateList(if (tap == null) R.color.gestaltung_muted else R.color.gestaltung_accent))
    v.setOnClickListener(tap?.let { { it() } })
    v.isClickable = tap != null
}
