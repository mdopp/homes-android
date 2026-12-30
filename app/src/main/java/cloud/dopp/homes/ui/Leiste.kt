package cloud.dopp.homes.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R

/** The bar at the foot of a screen (`leiste.xml`): what was just done, for a few seconds, with „Rückgängig“ where there is a way back. */
class Leiste(a: Activity) {
    private val balken: View = a.findViewById(R.id.leiste)
    private val haupt = Handler(Looper.getMainLooper())
    private val weg = Runnable { balken.isVisible = false }

    fun sagen(satz: String, zurueck: (() -> Unit)? = null) {
        haupt.removeCallbacks(weg)
        balken.findViewById<TextView>(R.id.leiste_text).text = satz
        balken.findViewById<View>(R.id.leiste_zurueck).apply {
            isVisible = zurueck != null
            setOnClickListener {
                balken.isVisible = false
                zurueck?.invoke()
            }
        }
        balken.isVisible = true
        haupt.postDelayed(weg, if (zurueck != null) RUECK_MS else SATZ_MS)
    }

    /** [satz] while something is on its way: it stands until [still] or another sentence. */
    fun warten(satz: String) {
        sagen(satz)
        haupt.removeCallbacks(weg)
    }

    fun still() = weg.run()

    companion object {
        private const val RUECK_MS = 10_000L
        private const val SATZ_MS = 4_000L

        /** Edge to edge: [root] padded by the system bars, and by the keyboard while it is open, so the bar stands above it. */
        fun einruecken(root: View) = ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom))
            WindowInsetsCompat.CONSUMED
        }
    }
}
