package cloud.dopp.homes.ui

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Driving a robot vacuum by hand (owner 2026-12-15, measured on the box: Home Assistant's ecovacs
 * integration drives it on `vacuum.send_command` `{command: move, params: {act}}`, and it stops by itself
 * when the commands end; `stop` took about two seconds). While a key is held, [druecken] sends its act and
 * again every [WIEDER_MS]; [loslassen] sends `stop` at once and once more [NOCHMAL_MS] later, and the line
 * says „hält an …“ for [SETZT_MS], then „steht“. A refusal or no answer ends the repeats and is said.
 * The calls go one after the other (one thread), so a stop never overtakes the move before it.
 */
class GeraetFahren(
    /** One call through `/napi/ha/call`: did Homes do it? Off the main thread. */
    private val rufen: (service: String, data: JSONObject) -> Boolean,
    /** The line under the keys: its words, and whether they say a failure. */
    private val stand: (text: String, fehler: Boolean) -> Unit,
    private val worte: Worte,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    /** The words the line says, from the screen's strings. */
    class Worte(val laeuft: Map<String, String>, val haeltAn: String, val steht: String, val fehler: String)

    private val reihe = Executors.newSingleThreadExecutor()

    /** The act held now; null while none is. */
    var act: String? = null
        private set
    private var bisMs = 0L

    private val wieder = object : Runnable {
        override fun run() {
            val a = act ?: return
            senden(a, still = false)
            handler.postDelayed(this, WIEDER_MS)
        }
    }

    /** A key pressed: its act now, and again while it is held. */
    fun druecken(a: String) {
        if (a == STOP) return loslassen(immer = true)
        handler.removeCallbacks(wieder)
        act = a
        stand(worte.laeuft[a].orEmpty(), false)
        senden(a, still = false)
        handler.postDelayed(wieder, WIEDER_MS)
    }

    /** Let go (or the sheet left, hidden): stop now and again; [immer] also when nothing was held (Stopp). */
    fun loslassen(immer: Boolean = false) {
        val war = act
        handler.removeCallbacks(wieder)
        act = null
        if (war == null && !immer) return
        stand(worte.haeltAn, false)
        bisMs = android.os.SystemClock.uptimeMillis() + SETZT_MS
        senden(STOP, still = true)
        handler.postDelayed({ senden(STOP, still = true) }, NOCHMAL_MS)
        handler.postDelayed({ if (act == null && android.os.SystemClock.uptimeMillis() >= bisMs) stand(worte.steht, false) }, SETZT_MS + 50)
    }

    private fun senden(a: String, still: Boolean) {
        val data = JSONObject().put("command", "move").put("params", JSONObject().put("act", a))
        reihe.execute {
            val ok = runCatching { rufen("vacuum.send_command", data) }.getOrDefault(false)
            if (!ok) {
                handler.post {
                    if (!still && act == a) {
                        handler.removeCallbacks(wieder)
                        act = null
                    }
                    stand(worte.fehler, true)
                }
            }
        }
    }

    companion object {
        const val STOP = "stop"
        const val VOR = "forward"
        const val ZURUECK = "backward"
        const val LINKS = "turnLeft"
        const val RECHTS = "turnRight"
        const val WIEDER_MS = 250L
        const val NOCHMAL_MS = 300L
        const val SETZT_MS = 2500L

        /** The keys: act, arrow ("" for Stopp). */
        val TASTEN = listOf(VOR to "▲", LINKS to "◀", STOP to "", RECHTS to "▶", ZURUECK to "▼")
    }
}
