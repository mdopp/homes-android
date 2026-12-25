package cloud.dopp.homes.hoeren.player

import android.view.View
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import cloud.dopp.homes.R

/**
 * The bar at the foot of a screen that includes `laeuft_gerade` (owner 2026-12-24: „ein overlay das man direkt sieht was
 * gerade gespielt wird“): what plays here or on a speaker, with pause; a tap opens the player. Gone when nothing plays.
 * [anders]: another piece plays, or none ([spielt]).
 */
class LaeuftGerade(private val activity: ComponentActivity, private val anders: () -> Unit = {}) : DefaultLifecycleObserver {
    private val ablage = Ablage.von(activity)
    private val root = activity.findViewById<View>(R.id.laeuft)
    private val wiedergabe = Wiedergabe(activity) { zeichnen() }

    /** What is to be heard right now. */
    var spielt: String? = null
        private set

    init {
        activity.lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        // the player's service is not woken for nothing
        if (HoerenDienst.laeuftGerade != null || wiedergabe.laufendes() != null) wiedergabe.verbinden() else root.isVisible = false
    }

    override fun onStop(owner: LifecycleOwner) = wiedergabe.trennen()

    override fun onDestroy(owner: LifecycleOwner) = wiedergabe.ende()

    /** Plays [s] without leaving the screen, or pauses it. */
    fun tippen(s: Stueck) = wiedergabe.mit { wiedergabe.pause(s) }

    fun aufhoeren(s: Stueck) {
        if (HoerenDienst.laeuftGerade == s.id || wiedergabe.laufendes() == s.id) wiedergabe.mit { wiedergabe.aufhoeren(s) }
    }

    private fun zeichnen() {
        val s = wiedergabe.laufendes()?.let(ablage::stueck)
        root.isVisible = s != null
        val jetzt = s?.id?.takeIf { wiedergabe.stand(s).spielt }
        if (jetzt != spielt) {
            spielt = jetzt
            anders()
        }
        if (s == null) return
        zeigen(root, wiedergabe.stand(s))
        root.setOnClickListener { activity.startActivity(SpielerActivity.intent(activity, s.id)) }
        root.findViewById<View>(R.id.laeuft_pause).setOnClickListener { wiedergabe.pause(s) }
    }

    companion object {
        fun zeigen(v: View, z: Spielstand) {
            val ctx = v.context
            Bilder.zeigen(v.findViewById(R.id.laeuft_bild), z.bild)
            v.findViewById<TextView>(R.id.laeuft_titel).text = z.stueck.titel
            val rest = if (z.dauer > 0) ctx.getString(R.string.hoeren_noch, Liste.lang(ctx, z.dauer - z.wo)) else null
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
