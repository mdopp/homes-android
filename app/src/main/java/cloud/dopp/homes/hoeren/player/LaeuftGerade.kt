package cloud.dopp.homes.hoeren.player

import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.Lieder

/**
 * The bar at the foot of a screen that includes `laeuft_gerade` (owner 2026-12-24: „ein overlay das man direkt sieht was
 * gerade gespielt wird“): what plays here or on a speaker, with pause; a tap opens the player. Gone when nothing plays;
 * what is paused can be put away, as in the list (owner 2026-12-27: „ich habe keine Chance das wieder weg zu bekommen“).
 * [anders]: another piece plays, or none ([spielt]).
 */
class LaeuftGerade(private val activity: ComponentActivity, private val anders: () -> Unit = {}) : DefaultLifecycleObserver {
    private val root = activity.findViewById<View>(R.id.laeuft)
    private val wiedergabe = Wiedergabe(activity) { zeichnen() }.fragend(activity)
    private val uhr = Handler(Looper.getMainLooper())
    private val neu = { zeichnen() }

    /** What is to be heard right now. */
    var spielt: String? = null
        private set

    init {
        activity.lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        // the player's service is not woken for nothing
        if (HoerenDienst.laeuftGerade != null || wiedergabe.laufendes() != null) wiedergabe.verbinden()
        Haus.hoeren(neu)
        umhoeren()
        zeichnen()
    }

    override fun onStop(owner: LifecycleOwner) {
        uhr.removeCallbacksAndMessages(null)
        Haus.nichtHoeren(neu)
        wiedergabe.trennen()
    }

    /** What the rooms play, while somebody looks. */
    private fun umhoeren() {
        Haus.lesen(activity, NACHFRAGEN)
        uhr.postDelayed(::umhoeren, NACHFRAGEN)
    }

    /** The rooms where songs play, but for this phone's own. */
    fun andereListen(): List<Raum> = Haus.raeume.filter { it.liste && it.box.id != wiedergabe.dortReihe?.id }

    override fun onDestroy(owner: LifecycleOwner) = wiedergabe.ende()

    /** Plays [s] without leaving the screen, or pauses it. */
    fun tippen(s: Stueck) = wiedergabe.mit { wiedergabe.pause(s) }

    /** [was] with the player, once it is there. */
    fun mit(was: (Wiedergabe) -> Unit) = wiedergabe.mit { was(wiedergabe) }

    fun aufhoeren(s: Stueck) {
        if (HoerenDienst.laeuftGerade == s.id || wiedergabe.laufendes() == s.id) wiedergabe.mit { wiedergabe.aufhoeren(s) }
    }

    /** The line below: the rooms that play, but for [box]. True: there are some. */
    private fun haus(box: Box?): Boolean {
        val raeume = Haus.raeume.filter { it.spielt && it.box.id != box?.id }
        root.findViewById<View>(R.id.laeuft_haus).run {
            isVisible = raeume.isNotEmpty()
            setOnClickListener { LaeuftBlatt(activity, wiedergabe) }
        }
        root.findViewById<TextView>(R.id.laeuft_raeume).text = raeume.joinToString { it.box.name }
        return raeume.isNotEmpty()
    }

    private fun zeichnen() {
        val s = wiedergabe.laufendes()?.let { Lieder.finden(activity, it) }
        root.isVisible = haus(s?.let { wiedergabe.stand(it).box }) || s != null
        if (!root.clipToOutline) ViewCompat.getRootWindowInsets(root)?.let { i -> // a card on the start page, else the foot
            fuss(root, i.getInsets(Type.navigationBars()).bottom, i.getInsets(Type.tappableElement()).bottom)
        }
        val jetzt = s?.id?.takeIf { wiedergabe.stand(s).spielt }
        if (jetzt != spielt) {
            spielt = jetzt
            anders()
        }
        if (s == null) return root.findViewById<View>(R.id.laeuft_hier).run { isVisible = false }
        zeigen(root, wiedergabe.stand(s))
        wiedergabe.meldet.let { m ->
            root.findViewById<TextView>(R.id.laeuft_unten).run {
                maxLines = if (m == null) 1 else 3
                text = m ?: text
            }
        }
        root.setOnClickListener { activity.startActivity(SpielerActivity.intent(activity, s.id)) }
        root.findViewById<View>(R.id.laeuft_pause).setOnClickListener { wiedergabe.pause(s) }
        root.findViewById<View>(R.id.laeuft_vor).setOnClickListener { wiedergabe.lied(vor = true) }
        root.findViewById<View>(R.id.laeuft_stopp).setOnClickListener { wiedergabe.aufhoeren(s) }
    }

    companion object {
        private const val NACHFRAGEN = 3000L

        /** Down to the screen's edge, under the system's [bar]; over its line for gestures only half of it is kept free, [knoepfe] all. */
        fun fuss(v: View, bar: Int, knoepfe: Int) {
            (v.parent as ViewGroup).clipToPadding = false
            v.updatePadding(bottom = maxOf(bar / 2, knoepfe))
            v.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = -bar }
        }

        fun zeigen(v: View, z: Spielstand) {
            v.findViewById<View>(R.id.laeuft_hier).isVisible = true
            val ctx = v.context
            val musik = z.stueck.musik != null
            Bilder.zeigen(v.findViewById(R.id.laeuft_bild), z.bild, if (musik) R.drawable.ic_modul_musik else R.drawable.ic_modul_podcasts) { v.backgroundTintList = ColorStateList.valueOf(Bilder.grund(ctx, it)) }
            v.findViewById<View>(R.id.laeuft_vor).isVisible = musik && z.spielt
            v.findViewById<View>(R.id.laeuft_stopp).isVisible = !z.spielt
            v.findViewById<TextView>(R.id.laeuft_titel).text = z.stueck.titel
            val rest = if (z.dauer > 0 && !musik) ctx.getString(R.string.hoeren_noch, Liste.lang(ctx, z.dauer - z.wo)) else null
            v.findViewById<TextView>(R.id.laeuft_unten).text = listOfNotNull(z.box?.name ?: z.stueck.von.ifEmpty { null }, rest).joinToString(" · ")
            v.findViewById<ProgressBar>(R.id.laeuft_wo).run {
                isVisible = z.stueck.radio == null
                max = z.dauer.toInt().coerceAtLeast(1)
                progress = z.wo.toInt()
            }
            SpielerAnsicht.pause(v.findViewById<ImageButton>(R.id.laeuft_pause), z.spielt, z.stueck.radio != null)
        }
    }
}
