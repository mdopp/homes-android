package cloud.dopp.homes.hoeren.player

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import cloud.dopp.homes.R
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import androidx.media3.session.R as Media3

/**
 * Homes' own notice for each room where something plays that Homes laid on or can take along (owner 2026-12-28: one
 * box per playback, the same on every phone of the household): a session of Android's beside the phone's player, with
 * the speaker's orders and its volume. Put away, the speaker plays on, and the notice stays away until something new
 * is laid on there. What another app plays there is that app's to show.
 */
@OptIn(UnstableApi::class)
object Raumboxen {
    private val main = Handler(Looper.getMainLooper())
    private val maler = Executors.newSingleThreadExecutor()
    private val da = LinkedHashMap<String, Kasten>()

    /** What was put away, by speaker, as [was] names it. */
    private val still = HashMap<String, String>()

    /** Keeps how far this phone's own episode is that plays on a speaker. */
    @SuppressLint("StaticFieldLeak") // the application's context, which lives as long as the process
    private var wache: Wiedergabe? = null

    private class Kasten(val player: Raumspieler, val session: MediaSession) {
        /** Since when nothing plays there; between two songs a speaker says so for a moment. */
        var fehlt = 0L
    }

    private fun was(r: Raum) = "${r.seit} ${r.art} ${r.wer}"

    /** [sofort]: what is not in [raeume] is over at once. */
    internal fun zeigen(ctx: Context, raeume: List<Raum>, sofort: Boolean) {
        raeume.forEach { r ->
            val id = r.box.id
            if (still[id] != was(r)) still -= id
            val neu = id !in still && r.spielt && r.art != Art.ANDERE
            if (id !in da && !neu) return@forEach
            val k = da.getOrPut(id) { Raumspieler(ctx, r).let { p -> Kasten(p, MediaSession.Builder(ctx, p).setId("raum $id").setSessionActivity(oeffnen(ctx, id)).build()) } }
            k.fehlt = 0
            k.player.zeigen(r)
            melden(ctx, r, k)
        }
        aufraeumen(ctx, raeume.map { it.box.id }.toSet(), sofort)
        if (raeume.isNotEmpty()) (wache ?: Wiedergabe(ctx) {}.also { wache = it }).nachsehen()
    }

    /** Away with the notices of rooms that are not [hier] any more, and with those of an app that was killed. */
    private fun aufraeumen(ctx: Context, hier: Set<String>, sofort: Boolean) {
        val jetzt = SystemClock.elapsedRealtime()
        still.keys.retainAll { it in hier || !sofort && it in da }
        da.filterKeys { it !in hier }.forEach { (id, k) ->
            if (k.fehlt == 0L) k.fehlt = jetzt
            if (sofort || jetzt - k.fehlt >= GEDULD) schliessen(id) else main.postDelayed({ Haus.lesen(ctx) }, GEDULD)
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.id == MELDUNG && it.tag !in da }.forEach { nm.cancel(it.tag, MELDUNG) }
    }

    private fun schliessen(id: String) = da.remove(id)?.run {
        session.release()
        player.release()
    }

    /** Put away by the person. */
    internal fun weg(ctx: Context, id: String) {
        Haus.raum(id)?.let { still[id] = was(it) }
        schliessen(id)
        ctx.getSystemService(NotificationManager::class.java).cancel(id, MELDUNG)
    }

    private fun oeffnen(ctx: Context, id: String) = PendingIntent.getActivity(ctx, 0, RaumActivity.intent(ctx, id).setData("raum:$id".toUri()), FEST)

    private fun knopf(ctx: Context, id: String, tat: String) = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, RaumKnopf::class.java).setAction(tat).setData("raum:$id".toUri()), FEST)

    /** Posted when its words, its state or its picture changed; the bar runs by itself. */
    private fun melden(ctx: Context, r: Raum, k: Kasten) {
        val neu = listOf(r.titel, r.von, r.box.name, r.spielt, r.musik, k.player.bild != null)
        if (k.player.gemeldet == neu) return
        k.player.gemeldet = neu
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) nm.createNotificationChannel(NotificationChannel(KANAL, ctx.getString(R.string.raum_kanal), NotificationManager.IMPORTANCE_LOW))
        val b = NotificationCompat.Builder(ctx, KANAL).setSmallIcon(R.drawable.ic_stat_homes).setContentTitle(r.titel).setContentText(unten(ctx, r)).setLargeIcon(k.player.bild)
            .setContentIntent(oeffnen(ctx, r.box.id)).setDeleteIntent(knopf(ctx, r.box.id, RaumKnopf.WEG)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setSilent(true).setShowWhen(false)
            .addAction(if (r.spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play, ctx.getString(if (r.spielt) R.string.wort_pause else R.string.wort_abspielen), knopf(ctx, r.box.id, RaumKnopf.PAUSE))
        if (r.musik) b.addAction(Media3.drawable.media3_icon_next, ctx.getString(R.string.musik_vor), knopf(ctx, r.box.id, RaumKnopf.VOR))
        nm.notify(r.box.id, MELDUNG, b.setStyle(MediaStyleNotificationHelper.MediaStyle(k.session).setShowActionsInCompactView(0)).build())
        val quelle = r.stueck().bild ?: return
        if (k.player.bildVon == quelle) return
        k.player.bildVon = quelle
        k.player.bild = null
        maler.execute {
            val bild = Bilder.holen(ctx, listOf(quelle)) ?: return@execute
            main.post {
                if (da[r.box.id] !== k || k.player.bildVon != quelle) return@post
                k.player.bild = bild
                k.player.zeigen(k.player.r)
                melden(ctx, k.player.r, k)
            }
        }
    }

    private fun unten(ctx: Context, r: Raum) = if (r.von.isEmpty()) r.box.name else ctx.getString(R.string.hoeren_auf_box, r.von, r.box.name)

    /** The speaker as a player of Android's: it shows [r], and its orders go to Homes. */
    internal class Raumspieler(private val ctx: Context, var r: Raum) : SimpleBasePlayer(Looper.getMainLooper()) {
        private var ort = PositionSupplier.getConstant(0)
        var bild: android.graphics.Bitmap? = null
        var bildVon: String? = null
        var gemeldet: List<Any>? = null

        fun zeigen(neu: Raum) {
            r = neu
            val ms = (r.wo() * 1000).toLong()
            ort = if (r.spielt) PositionSupplier.getExtrapolating(ms, 1f) else PositionSupplier.getConstant(ms)
            invalidateState()
        }

        override fun getState(): State {
            val s = r.stueck()
            val worte = MediaMetadata.Builder().setTitle(r.titel).setArtist(unten(ctx, r)).setArtworkUri(Bilder.datei(ctx, listOfNotNull(s.bild))?.toUri()).build()
            val befehle = Player.Commands.Builder().addAll(COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA)
                .addIf(COMMAND_SEEK_TO_NEXT, r.musik).addIf(COMMAND_SEEK_TO_PREVIOUS, r.musik)
            if (r.springt) befehle.addAll(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD)
            if (r.laut != null) befehle.addAll(COMMAND_GET_DEVICE_VOLUME, COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
            return State.Builder().setAvailableCommands(befehle.build())
                .setPlaylist(listOf(MediaItemData.Builder(r.titel + r.von).setMediaItem(MediaItem.Builder().setMediaId(s.id).setMediaMetadata(worte).build()).setMediaMetadata(worte)
                    .setIsSeekable(r.springt).setDurationUs(if (s.radio == null && r.dauer > 0) (r.dauer * C.MICROS_PER_SECOND).toLong() else C.TIME_UNSET).build()))
                .setPlaybackState(STATE_READY).setPlayWhenReady(r.spielt, PLAY_WHEN_READY_CHANGE_REASON_REMOTE).setContentPositionMs(ort)
                .setSeekBackIncrementMs(SPRUNG_MS).setSeekForwardIncrementMs(SPRUNG_MS)
                .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(STUFEN).build()).setDeviceVolume(((r.laut ?: 0.0) * STUFEN).roundToInt())
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = tun(if (playWhenReady) Befehl.WEITER else Befehl.PAUSE)

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = when (seekCommand) {
            COMMAND_SEEK_TO_NEXT -> tun(Befehl.VOR)
            COMMAND_SEEK_TO_PREVIOUS -> tun(Befehl.ZURUECK)
            else -> tun(Befehl.SPRINGEN, positionMs / 1000.0)
        }

        override fun handleStop(): ListenableFuture<*> {
            main.post { weg(ctx, r.box.id) } // not under Android's own call
            return Futures.immediateVoidFuture()
        }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
        override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = lauter(deviceVolume)
        override fun handleIncreaseDeviceVolume(flags: Int) = lauter(state.deviceVolume + 1)
        override fun handleDecreaseDeviceVolume(flags: Int) = lauter(state.deviceVolume - 1)
        private fun lauter(stufe: Int) = tun(Befehl.LAUT, stufe.coerceIn(0, STUFEN).toDouble() / STUFEN)

        /** What was tapped shows at once, as in the app. */
        private fun tun(was: Befehl, wert: Double = 0.0): ListenableFuture<*> {
            Haus.steuern(ctx, r, was, wert)
            return Futures.immediateVoidFuture()
        }
    }

    private const val KANAL = "raeume"
    private const val MELDUNG = 7403
    private const val GEDULD = 8_000L
    private const val SPRUNG_MS = 30_000L
    private const val STUFEN = 25
    private const val FEST = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
}

/** The buttons of a room's notice, and putting it away. */
class RaumKnopf : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.data?.schemeSpecificPart ?: return
        val r = Haus.raum(id)
        when (intent.action) {
            WEG -> Raumboxen.weg(ctx.applicationContext, id)
            PAUSE -> r?.let { Haus.pause(ctx, it) }
            VOR -> r?.let { Haus.steuern(ctx, it, Befehl.VOR) }
        }
    }

    companion object {
        const val WEG = "weg"
        const val PAUSE = "pause"
        const val VOR = "vor"
    }
}
