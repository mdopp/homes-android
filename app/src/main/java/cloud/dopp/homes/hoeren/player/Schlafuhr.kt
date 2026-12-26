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

    /** [minuten] from now; [NACH_DIESEM]: at the end of this piece; [AUS]: not at all. */
    fun stellen(minuten: Int) {
        aus()
        if (minuten == NACH_DIESEM) player().pauseAtEndOfMediaItems = true
        if (minuten > 0) uhr.postDelayed({ leiser(SCHRITTE) }, minuten * MINUTE - SCHRITTE * SCHRITT)
        bis = if (minuten > 0) SystemClock.elapsedRealtime() + minuten * MINUTE else minuten.toLong()
    }

    fun aus() {
        uhr.removeCallbacksAndMessages(null)
        player().volume = laut
        player().pauseAtEndOfMediaItems = false
        bis = AUS.toLong()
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

        /** When it stops, by the phone's running clock; [AUS] or [NACH_DIESEM] else. */
        @Volatile var bis: Long = AUS.toLong()
            private set

        /** What its button says; null: it is not set. */
        fun wort(ctx: Context): String? = when (bis) {
            AUS.toLong() -> null
            NACH_DIESEM.toLong() -> ctx.getString(R.string.schlaf_nach)
            else -> ctx.getString(R.string.hoeren_min, ((bis - SystemClock.elapsedRealtime()) / MINUTE + 1).toInt())
        }
    }
}
