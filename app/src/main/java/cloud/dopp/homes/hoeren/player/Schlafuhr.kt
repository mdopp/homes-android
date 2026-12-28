package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import cloud.dopp.homes.R

/** Stops the player after some minutes, getting quieter over the last seconds, or at the end of what plays now. */
@OptIn(UnstableApi::class)
class Schlafuhr(private val player: () -> ExoPlayer) {
    private val uhr = Handler(Looper.getMainLooper())

    /** How loud what plays now is played, so that all are equally loud. */
    var laut = 1f
        set(neu) {
            field = neu
            player().volume = neu
        }

    /** [minuten] from now; [NACH_DIESEM]: at the end of this piece, or of the chapter that ends at [stelle] seconds; [AUS]: not at all. */
    fun stellen(minuten: Int, stelle: Double? = null) {
        aus()
        bis = if (minuten > 0) SystemClock.elapsedRealtime() + minuten * MINUTE else minuten.toLong()
        when {
            minuten > 0 -> uhr.postDelayed({ leiser(SCHRITTE) }, minuten * MINUTE - SCHRITTE * SCHRITT)
            minuten == AUS -> Unit
            stelle == null -> player().pauseAtEndOfMediaItems = true
            else -> beiStelle(player().currentMediaItem?.mediaId, (stelle * 1000).toLong())
        }
    }

    fun aus() {
        uhr.removeCallbacksAndMessages(null)
        player().volume = laut
        player().pauseAtEndOfMediaItems = false
        bis = AUS.toLong()
    }

    /** Somebody who jumps past [ms], or to another piece, does not want it any more. */
    private fun beiStelle(id: String?, ms: Long) {
        val p = player()
        if (p.currentMediaItem?.mediaId != id || p.currentPosition > ms + SPRUNG) return aus()
        if (p.currentPosition < ms) return uhr.postDelayed({ beiStelle(id, ms) }, SCHRITT).let {}
        p.pause()
        aus()
    }

    private fun leiser(noch: Int) {
        if (noch == 0) {
            player().pause()
            return aus()
        }
        player().volume = laut * noch / SCHRITTE
        uhr.postDelayed({ leiser(noch - 1) }, SCHRITT)
    }

    companion object {
        const val AUS = 0
        const val NACH_DIESEM = -1
        private const val MINUTE = 60_000L
        private const val SCHRITTE = 20
        private const val SCHRITT = 500L
        private const val SPRUNG = 3000L

        /** When it stops, by the phone's running clock; [AUS] or [NACH_DIESEM] else. */
        @Volatile var bis: Long = AUS.toLong()
            private set

        /** What its button says; null: it is not set. */
        fun wort(ctx: Context): String? = when (bis) {
            AUS.toLong() -> null
            NACH_DIESEM.toLong() -> wort(ctx, NACH_DIESEM)
            else -> wort(ctx, ((bis - SystemClock.elapsedRealtime()) / 1000).toInt())
        }

        /** The same of a speaker, which says the seconds left. */
        fun wort(ctx: Context, sekunden: Int): String = if (sekunden == NACH_DIESEM) ctx.getString(R.string.schlaf_nach) else ctx.getString(R.string.wort_minuten, sekunden / 60 + 1)
    }
}
