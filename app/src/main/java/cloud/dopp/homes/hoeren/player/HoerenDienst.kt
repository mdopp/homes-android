package cloud.dopp.homes.hoeren.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import cloud.dopp.homes.R
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * The player (owner 2026-12-24): it plays on with the screen locked, in the foreground only while it plays, with
 * Android's own media notification: pause, 30 seconds back and forth, and the whole piece's bar. A book of many files
 * is one piece. It keeps where it is on the phone every few seconds and tells Homes each minute and at every pause.
 *
 * A caller names only a piece of the [Ablage] (its id as the media id); nothing else is ever played.
 */
@OptIn(UnstableApi::class)
class HoerenDienst : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var ablage: Ablage
    private val uhr = Handler(Looper.getMainLooper())
    private val hinten = Executors.newSingleThreadExecutor()
    private var takte = 0

    override fun onCreate() {
        super.onCreate()
        ablage = Ablage.von(this)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(StueckQuelle(ablage, Speicher.von(this)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SPRUNG_MS)
            .setSeekForwardIncrementMs(SPRUNG_MS)
            .build()
        player.addListener(Ohr())
        val zurueck = CommandButton.Builder(CommandButton.ICON_SKIP_BACK_30)
            .setPlayerCommand(Player.COMMAND_SEEK_BACK).setDisplayName(getString(R.string.hoeren_zurueck)).setSlots(CommandButton.SLOT_BACK).build()
        val vor = CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setDisplayName(getString(R.string.hoeren_vor)).setSlots(CommandButton.SLOT_FORWARD).build()
        session = MediaSession.Builder(this, player).setCallback(Rufe())
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, SpielerActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setMediaButtonPreferences(listOf(zurueck, vor))
            .build()
        val meldung = DefaultMediaNotificationProvider.Builder(this).setChannelId(KANAL).setChannelName(R.string.hoeren_kanal).setNotificationId(MELDUNG).build()
        meldung.setSmallIcon(R.drawable.ic_stat_homes)
        setMediaNotificationProvider(meldung)
    }

    /** Android's own controls and this app; no other app. */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeIf { controllerInfo.packageName == packageName || controllerInfo.isTrusted }

    override fun onTaskRemoved(rootIntent: Intent?) {
        merken()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        merken()
        uhr.removeCallbacksAndMessages(null)
        laeuftGerade = null
        session.release()
        player.release()
        hinten.shutdown()
        super.onDestroy()
    }

    /** Where it is, on the phone; [melden]: and to Homes. */
    private fun merken(melden: Boolean = true, amEnde: Boolean = false) {
        val id = player.currentMediaItem?.mediaId ?: return
        val dauer = player.duration.takeIf { it > 0 }?.div(1000.0) ?: ablage.stueck(id)?.dauer ?: 0.0
        val wo = if (amEnde) dauer else max(0L, player.currentPosition) / 1000.0
        if (!amEnde && wo < 1) return // only just opened: where it was left stands
        ablage.merken(id, Stelle(wo, dauer, amEnde || (dauer > 0 && dauer - wo < REST), System.currentTimeMillis(), offen = true))
        if (melden) {
            hinten.execute {
                Abgleich.senden(applicationContext, id)
                if (amEnde) Laden.aufraeumen(applicationContext)
            }
        }
    }

    private fun ticken() {
        uhr.removeCallbacksAndMessages(null)
        if (!player.isPlaying) return
        uhr.postDelayed({
            merken(melden = ++takte % MELDEN == 0)
            ticken()
        }, TAKT_MS)
    }

    private inner class Ohr : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying && player.playbackState != Player.STATE_ENDED) merken()
            ticken()
            HoerenWidget.neu(this@HoerenDienst)
        }

        /** Live has no pause: what is stopped goes on with what is on air then. */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && Stueck.istRadio(player.currentMediaItem?.mediaId)) player.stop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_ENDED) return
            laeuftGerade = null
            merken(amEnde = true)
        }

        /** Taken off by the person: its sound may go. */
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem == null) laeuftGerade = null
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !player.isPlaying && oldPosition.mediaItem == newPosition.mediaItem) merken()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            if (!Stueck.istRadio(laeuftGerade)) ablage.mitTempo(playbackParameters.speed)
        }
    }

    private inner class Rufe : MediaSession.Callback {
        /** The piece named, from where it was left (or [startPositionMs], when the person said where). */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val s = mediaItems.firstOrNull()?.let { ablage.stueck(it.mediaId) }
            return if (s == null || s.teile.isEmpty()) nichts() else Futures.immediateFuture(auflegen(s, startPositionMs))
        }

        /** A headset's play after the player was closed: the last piece goes on. */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaItemsWithStartPosition> {
            val s = ablage.zuletzt?.let(ablage::stueck)
            return if (s == null || s.teile.isEmpty()) nichts() else Futures.immediateFuture(auflegen(s, C.TIME_UNSET))
        }

        private fun nichts() = Futures.immediateFailedFuture<MediaItemsWithStartPosition>(IllegalArgumentException("no such piece"))
    }

    /** What plays now is kept where it is, then [s] is laid on; the source is built here, the item only names it. */
    private fun auflegen(s: Stueck, ab: Long): MediaItemsWithStartPosition {
        merken()
        laeuftGerade = s.id
        ablage.spielt(s.id)
        player.playbackParameters = PlaybackParameters(if (s.radio == null) ablage.tempo else 1f)
        val wo = if (ab == C.TIME_UNSET) (ablage.beginn(s.id) * 1000).toLong() else ab
        return MediaItemsWithStartPosition(listOf(stueckAlsItem(s, Bilder.datei(this, Bilder.quellen(ablage, s)))), 0, wo)
    }

    companion object {
        private const val KANAL = "hoeren"
        private const val MELDUNG = 7401
        private const val SPRUNG_MS = 30_000L
        private const val TAKT_MS = 10_000L
        private const val MELDEN = 6
        private const val REST = 15.0

        /** The piece in the player, whose sound must not be taken away under it. */
        @Volatile var laeuftGerade: String? = null
            private set

        fun intent(ctx: Context) = Intent(ctx, HoerenDienst::class.java)

        /** [bild]: its picture on the phone, for Android's own controls. */
        fun stueckAlsItem(s: Stueck, bild: File? = null): MediaItem = MediaItem.Builder().setMediaId(s.id)
            .setUri(s.teile.first().uri.toUri())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(s.titel).setArtist(s.von).setArtworkUri(bild?.toUri()).setIsPlayable(true).setIsBrowsable(false).build())
            .build()
    }
}

/** A piece's sound: one file, or a book's files as one with one bar. */
@OptIn(UnstableApi::class)
class StueckQuelle private constructor(private val ablage: Ablage, private val eine: ProgressiveMediaSource.Factory, private val live: ProgressiveMediaSource.Factory) : MediaSource.Factory by eine {

    /** An MP3 without an index is sought by its bit rate: many publishers send none. */
    constructor(ablage: Ablage, speicher: Speicher) :
        this(ablage, ProgressiveMediaSource.Factory(speicher.zumHoeren(), DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)), ProgressiveMediaSource.Factory(speicher.netz))

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val teile = ablage.stueck(mediaItem.mediaId)?.teile.orEmpty()
        if (Stueck.istRadio(mediaItem.mediaId)) return live.createMediaSource(mediaItem)
        if (teile.size < 2) return eine.createMediaSource(teile.firstOrNull()?.let { t -> mediaItem.buildUpon().setCustomCacheKey(t.key).build() } ?: mediaItem)
        val b = ConcatenatingMediaSource2.Builder().setMediaItem(mediaItem)
        teile.forEach { t ->
            b.add(eine.createMediaSource(MediaItem.Builder().setUri(t.uri.toUri()).setCustomCacheKey(t.key).build()), max(1L, (t.dauer * 1000).toLong()))
        }
        return b.build()
    }
}
