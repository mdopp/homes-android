package cloud.dopp.homes.hoeren.player

import android.app.PendingIntent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.Lieder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What plays on a speaker at home stands in Android's own controls as Homes too, with its orders and the speaker's
 * volume, where Google does not show it itself: not on a Cast device (owner 2026-12-27: „die direkte Anzeige sonst von
 * Google war doch OK“), but on a voice satellite. A session of its own beside
 * the phone's player; put away, the speaker plays on. Nobody looks while the screen is off, so nobody asks then.
 */
@OptIn(UnstableApi::class)
class Fernanzeige(private val dienst: MediaSessionService, private val oeffnen: PendingIntent) {
    private val wiedergabe = Wiedergabe(dienst) {}
    private val uhr = Handler(Looper.getMainLooper())
    private val strom = dienst.getSystemService(PowerManager::class.java)
    private var session: MediaSession? = null
    private var gezeigt: Spielstand? = null
    private var still = 0

    /** A speaker began to play what Homes laid on; also what was put away comes back. */
    fun an() {
        still = 0
        uhr.removeCallbacksAndMessages(null)
        takt()
    }

    private fun takt() {
        val s = wiedergabe.laufendes()?.let { Lieder.finden(dienst, it) }
        if (s == null || still > GEDULD) return weg()
        val z = wiedergabe.stand(s)
        if (z.box?.google == true) return weg()
        val sp = (session?.player as? Fernspieler) ?: Fernspieler(z).also { neu ->
            session = MediaSession.Builder(dienst, neu).setId(ID).setSessionActivity(oeffnen).build().also(dienst::addSession)
        }
        if (z.copy(wo = 0.0) != gezeigt?.copy(wo = 0.0) || abs(z.wo - sp.jetzt()) > SPRUNG) sp.zeigen(z)
        gezeigt = z
        if (strom.isInteractive) {
            if (wiedergabe.nachsehen()) still = 0 else still++
        }
        uhr.postDelayed(::takt, TAKT)
    }

    fun weg() {
        uhr.removeCallbacksAndMessages(null)
        session?.run {
            dienst.removeSession(this)
            release()
            player.release()
        }
        session = null
        gezeigt = null
    }

    fun ende() {
        weg()
        wiedergabe.ende()
    }

    /** The speaker as a player of Android's: it shows [z], and its orders go to Homes. */
    private inner class Fernspieler(private var z: Spielstand) : SimpleBasePlayer(Looper.getMainLooper()) {
        private var ort = PositionSupplier.getConstant(0)

        init {
            zeigen(z)
        }

        fun jetzt(): Double = ort.get() / 1000.0

        fun zeigen(neu: Spielstand) {
            z = neu
            val ms = (z.wo * 1000).toLong()
            ort = if (z.spielt) PositionSupplier.getExtrapolating(ms, 1f) else PositionSupplier.getConstant(ms)
            invalidateState()
        }

        override fun getState(): State {
            val s = z.stueck
            val worte = MediaMetadata.Builder().setTitle(s.titel).setArtist(dienst.getString(R.string.hoeren_auf_box, s.von, z.box?.name.orEmpty()).removePrefix(" · "))
                .setArtworkUri(Bilder.datei(dienst, z.bild)?.toUri()).build()
            val befehle = Player.Commands.Builder().addAll(COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA)
                .addIf(COMMAND_SEEK_TO_NEXT, s.musik != null).addIf(COMMAND_SEEK_TO_PREVIOUS, s.musik != null)
            if (z.springt) befehle.addAll(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD)
            if (z.laut != null) befehle.addAll(COMMAND_GET_DEVICE_VOLUME, COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
            return State.Builder().setAvailableCommands(befehle.build())
                .setPlaylist(listOf(MediaItemData.Builder(s.id).setMediaItem(MediaItem.Builder().setMediaId(s.id).setMediaMetadata(worte).build()).setMediaMetadata(worte)
                    .setIsSeekable(z.springt).setDurationUs(if (s.radio == null && z.dauer > 0) (z.dauer * C.MICROS_PER_SECOND).toLong() else C.TIME_UNSET).build()))
                .setPlaybackState(STATE_READY).setPlayWhenReady(z.spielt, PLAY_WHEN_READY_CHANGE_REASON_REMOTE).setContentPositionMs(ort)
                .setSeekBackIncrementMs(SPRUNG_MS).setSeekForwardIncrementMs(SPRUNG_MS)
                .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(STUFEN).build()).setDeviceVolume(((z.laut ?: 0.0) * STUFEN).roundToInt())
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = tun { if (z.spielt != playWhenReady) wiedergabe.pause(z.stueck) }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = tun {
            when (seekCommand) {
                COMMAND_SEEK_TO_NEXT -> wiedergabe.lied(vor = true)
                COMMAND_SEEK_TO_PREVIOUS -> wiedergabe.lied(vor = false)
                else -> wiedergabe.suchen(z.stueck, positionMs / 1000.0)
            }
        }

        /** Put away: the notice goes, the speaker plays on. */
        override fun handleStop() = tun { uhr.post(::weg) }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
        override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = lauter(deviceVolume)
        override fun handleIncreaseDeviceVolume(flags: Int) = lauter(state.deviceVolume + 1)
        override fun handleDecreaseDeviceVolume(flags: Int) = lauter(state.deviceVolume - 1)
        private fun lauter(stufe: Int) = tun { wiedergabe.laut(stufe.coerceIn(0, STUFEN).toDouble() / STUFEN) }

        /** What was tapped shows at once, as in the app. */
        private fun tun(was: () -> Unit): ListenableFuture<*> {
            was()
            wiedergabe.trennen() // [takt] looks here, no second beat
            wiedergabe.laufendes()?.let { Lieder.finden(dienst, it) }?.let { z = wiedergabe.stand(it) }
            return Futures.immediateVoidFuture()
        }
    }

    companion object {
        const val ID = "fern"
        private const val TAKT = 1000L
        private const val GEDULD = 300 // looks without an answer: the phone left the house
        private const val SPRUNG = 2.0
        private const val SPRUNG_MS = 30_000L
        private const val STUFEN = 25
    }
}
