package cloud.dopp.homes.hoeren.player

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import cloud.dopp.homes.R

/** What the lines do when tapped. */
interface ListeTaten {
    fun spielen(s: Stueck)
    fun knopf(s: Stueck, tat: Tat)
    fun podcast(p: Podcast)
    fun alleBuecher()
    fun abonnieren(link: String)
    fun immer(p: Podcast, an: Boolean)
    fun beenden(p: Podcast)
}

/** Draws [Zeile]s; a line whose words did not change is left alone, also the field one is typing in. */
class ListeAnsicht(private val taten: ListeTaten) : ListAdapter<Zeile, RecyclerView.ViewHolder>(Vergleich) {

    /** A subscription is being asked for: the button says so and takes no second tap. */
    var abonniert = false
        set(value) {
            field = value
            currentList.indexOf(Zeile.Neu).takeIf { it >= 0 }?.let(::notifyItemChanged)
        }

    @LayoutRes
    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is Zeile.Kopf -> R.layout.item_room_header
        is Zeile.Satz, is Zeile.AlleBuecher -> R.layout.item_hoeren_satz
        is Zeile.Reihe, is Zeile.PodcastReihe -> R.layout.item_hoeren
        Zeile.Neu -> R.layout.item_hoeren_neu
        is Zeile.Abo -> R.layout.item_hoeren_abo
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        object : RecyclerView.ViewHolder(LayoutInflater.from(parent.context).inflate(viewType, parent, false)) {}

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val v = holder.itemView
        when (val z = getItem(position)) {
            is Zeile.Kopf -> (v as TextView).text = z.text
            is Zeile.Satz -> satz(v, z.text, null)
            is Zeile.AlleBuecher -> satz(v, z.text, taten::alleBuecher)
            is Zeile.Reihe -> reihe(v, z)
            is Zeile.PodcastReihe -> podcast(v, z)
            Zeile.Neu -> neu(v)
            is Zeile.Abo -> abo(v, z)
        }
    }

    private fun satz(v: View, text: String, tap: (() -> Unit)?) {
        (v as TextView).text = text
        v.setOnClickListener(tap?.let { { it() } })
        v.isClickable = tap != null
    }

    private fun worte(v: View, titel: String, unten: String, bild: List<String>, text: String = ""): Button {
        Bilder.zeigen(v.findViewById(R.id.hoeren_bild), bild)
        text(v, text)
        v.findViewById<TextView>(R.id.hoeren_titel).text = titel
        v.findViewById<TextView>(R.id.hoeren_unten).text = unten
        return v.findViewById(R.id.hoeren_knopf)
    }

    /** What it is about; nothing when the publisher does not say. */
    private fun text(v: View, text: String) = v.findViewById<TextView>(R.id.hoeren_text).run {
        this.text = text
        isVisible = text.isNotEmpty()
    }

    private fun reihe(v: View, z: Zeile.Reihe) {
        worte(v, z.stueck.titel, z.unten, z.bild, z.text).apply {
            isVisible = true
            text = z.knopf
            contentDescription = context.getString(R.string.hoeren_knopf_fuer, z.knopf, z.stueck.titel)
            setOnClickListener { taten.knopf(z.stueck, z.tat) }
        }
        v.alpha = if (z.blass) BLASS else 1f
        v.setOnClickListener { taten.spielen(z.stueck) }
    }

    private fun podcast(v: View, z: Zeile.PodcastReihe) {
        worte(v, z.podcast.titel, z.unten, Bilder.quellen(z.podcast)).isVisible = false
        v.alpha = 1f
        v.setOnClickListener { taten.podcast(z.podcast) }
    }

    private fun neu(v: View) {
        val feld = v.findViewById<EditText>(R.id.hoeren_link)
        val los = {
            val link = feld.text.toString().trim()
            if (link.isNotEmpty() && !abonniert) {
                feld.setText("")
                taten.abonnieren(link)
            }
        }
        feld.setOnEditorActionListener { _, was, _ -> (was == EditorInfo.IME_ACTION_DONE).also { if (it) los() } }
        v.findViewById<Button>(R.id.hoeren_abonnieren).apply {
            isEnabled = !abonniert
            setText(if (abonniert) R.string.hoeren_abonniert_gerade else R.string.hoeren_abonnieren)
            setOnClickListener { los() }
        }
    }

    private fun abo(v: View, z: Zeile.Abo) {
        Bilder.zeigen(v.findViewById(R.id.hoeren_bild), Bilder.quellen(z.podcast))
        text(v, z.podcast.text)
        v.findViewById<SwitchCompat>(R.id.hoeren_immer).apply {
            setOnCheckedChangeListener(null)
            isChecked = z.immer
            setOnCheckedChangeListener { _, an -> taten.immer(z.podcast, an) }
        }
        v.findViewById<View>(R.id.hoeren_beenden).setOnClickListener { taten.beenden(z.podcast) }
    }

    private object Vergleich : DiffUtil.ItemCallback<Zeile>() {
        override fun areItemsTheSame(a: Zeile, b: Zeile): Boolean = when {
            a is Zeile.Reihe && b is Zeile.Reihe -> a.stueck.id == b.stueck.id
            a is Zeile.PodcastReihe && b is Zeile.PodcastReihe -> a.podcast.feed == b.podcast.feed
            a is Zeile.Abo && b is Zeile.Abo -> true
            else -> a == b
        }

        override fun areContentsTheSame(a: Zeile, b: Zeile): Boolean = a == b
    }

    private companion object {
        const val BLASS = 0.45f
    }
}
