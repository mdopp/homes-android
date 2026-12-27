package cloud.dopp.homes.hoeren.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MusikClient
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Schlange
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.pow

/**
 * The player (owner 2026-12-24): it plays on with the screen locked, in the foreground only while it plays, with
 * Android's own media notification: pause, 30 seconds back and forth, and the whole piece's bar. A book of many files
 * is one piece. It keeps where it is on the phone every few seconds and tells Homes each minute and at every pause.
 *
 * Songs (owner 2026-12-25) play in a row, with the one before and the next, heart and shuffle in the notification; a play
 * is counted when half of it was heard. The row and the place in it are kept, and a podcast's place stays its own.
 *
 * A caller names only a piece of the [Ablage] or the [Sammlung] (its id as the media id); nothing else is ever played.
 */
@OptIn(UnstableApi::class)
class HoerenDienst : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var ablage: Ablage
    private val uhr = Handler(Looper.getMainLooper())
    private val hinten = Executors.newSingleThreadExecutor()
    private var takte = 0
    private lateinit var sammlung: Sammlung
    private val schlaf = Schlafuhr({ player })
    private lateinit var fern: Fernanzeige

    override fun onCreate() {
        super.onCreate()
        ablage = Ablage.von(this)
        sammlung = Sammlung.von(this)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(StueckQuelle(Speicher.von(this), { Lieder.finden(this, it) }, { Lieder.teuer(this) }))
            .setAudioAttributes(TON_WORT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SPRUNG_MS)
            .setSeekForwardIncrementMs(SPRUNG_MS)
            .build()
        player.addListener(Ohr())
        player.addListener(Sendung(player, ablage::stueck))
        val oeffnen = PendingIntent.getActivity(this, 0, Intent(this, SpielerActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fern = Fernanzeige(this, oeffnen)
        session = MediaSession.Builder(this, player).setCallback(Rufe())
            .setSessionActivity(oeffnen)
            .setMediaButtonPreferences(knoepfe())
            .build()
        val meldung = DefaultMediaNotificationProvider.Builder(this).setChannelId(KANAL).setChannelName(R.string.hoeren_kanal).setNotificationIdProvider { if (it.id == Fernanzeige.ID) MELDUNG + 1 else MELDUNG }.build()
        meldung.setSmallIcon(R.drawable.ic_stat_homes)
        setMediaNotificationProvider(meldung)
    }

    /** The notification's buttons: a song's neighbours, heart and shuffle; else 30 seconds back and forth. */
    private fun knoepfe(): List<CommandButton> {
        val lied = player.currentMediaItem?.mediaId?.takeIf(Stueck::istMusik)
            ?: return listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_30).setPlayerCommand(Player.COMMAND_SEEK_BACK).setDisplayName(getString(R.string.hoeren_zurueck)).setSlots(CommandButton.SLOT_BACK).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setDisplayName(getString(R.string.hoeren_vor)).setSlots(CommandButton.SLOT_FORWARD).build(),
            )
        val herz = sammlung.herz(lied.removePrefix(Stueck.musikId("")))
        return listOfNotNull(
            CommandButton.Builder(CommandButton.ICON_PREVIOUS).setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS).setDisplayName(getString(R.string.musik_zurueck)).setSlots(CommandButton.SLOT_BACK).build(),
            CommandButton.Builder(CommandButton.ICON_NEXT).setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT).setDisplayName(getString(R.string.musik_vor)).setSlots(CommandButton.SLOT_FORWARD).build(),
            CommandButton.Builder(if (herz) CommandButton.ICON_STAR_FILLED else CommandButton.ICON_STAR_UNFILLED).setSessionCommand(HERZ).setDisplayName(getString(if (herz) R.string.favorit_weg else R.string.favorit)).setSlots(CommandButton.SLOT_OVERFLOW).build().takeUnless { ServerStore.zuGast(this) },
            CommandButton.Builder(CommandButton.ICON_SHUFFLE_OFF).setSessionCommand(MISCHEN).setDisplayName(getString(R.string.musik_mischen)).setSlots(CommandButton.SLOT_OVERFLOW).build(),
        )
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
        schlaf.aus()
        fern.ende()
        laeuftGerade = null
        spielt = false
        session.release()
        player.release()
        hinten.shutdown()
        super.onDestroy()
    }

    /** Where it is, on the phone; [melden]: and to Homes. */
    private fun merken(melden: Boolean = true, amEnde: Boolean = false) {
        val id = player.currentMediaItem?.mediaId ?: return
        if (Stueck.istMusik(id)) return reihe(amEnde)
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

    /** The songs laid on, which one and where; heard to the end it begins anew. */
    private fun reihe(amEnde: Boolean = false) = sammlung.mitSchlange(
        Schlange(Wiedergabe.ids(player), if (amEnde) 0 else player.currentMediaItemIndex, if (amEnde) 0 else max(0L, player.currentPosition)),
    )

    /** Half a song, or four minutes of a long one, is a play; Homes hears of it now or when there is a net again. */
    private fun gehoert(id: String?, ms: Long) {
        val l = id?.takeIf(Stueck::istMusik)?.let { sammlung.lied(it.removePrefix(Stueck.musikId(""))) } ?: return
        if (ms < minOf(l.dauer * 1000 / 2, LANG_MS) || ServerStore.zuGast(this)) return // a guest's plays are not their hosts'
        sammlung.gehoert(l.id, System.currentTimeMillis())
        nachreichen()
    }

    private fun nachreichen() = hinten.execute { MusikClient.fuer(applicationContext)?.nachreichen(sammlung) }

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
            spielt = isPlaying
            HoerenWidget.neu(this@HoerenDienst)
        }

        /** Live has no pause: what is stopped goes on with what is on air then. */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && Stueck.istRadio(player.currentMediaItem?.mediaId)) player.stop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_ENDED) return
            gehoert(player.currentMediaItem?.mediaId, player.currentPosition)
            laeuftGerade = null
            merken(amEnde = true)
        }

        /** Taken off by the person: its sound may go. */
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem == null) laeuftGerade = null
            session.setMediaButtonPreferences(knoepfe())
            schlaf.laut = laut(mediaItem?.mediaId)
            if (mediaItem == null || !Stueck.istMusik(mediaItem.mediaId)) return
            laeuftGerade = mediaItem.mediaId
            ablage.spielt(mediaItem.mediaId)
            reihe()
            weiter(mediaItem.mediaId)
            HoerenWidget.neu(this@HoerenDienst)
        }

        /** Shuffled, put next, moved or taken out: the row on the phone follows. */
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && Stueck.istMusik(player.currentMediaItem?.mediaId)) reihe()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) gehoert(oldPosition.mediaItem?.mediaId, oldPosition.positionMs)
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !player.isPlaying && oldPosition.mediaItem == newPosition.mediaItem) merken()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            if (!Stueck.istRadio(laeuftGerade) && !Stueck.istMusik(laeuftGerade)) ablage.mitTempo(playbackParameters.speed)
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
            val lieder = lieder(mediaItems)
            if (lieder.isNotEmpty()) return Futures.immediateFuture(auflegen(lieder, startIndex, startPositionMs))
            val s = mediaItems.firstOrNull()?.let { ablage.stueck(it.mediaId) }
            return if (s == null || s.teile.isEmpty()) nichts() else Futures.immediateFuture(auflegen(s, startPositionMs))
        }

        /** A headset's play after the player was closed: the last piece goes on. */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaItemsWithStartPosition> {
            val q = sammlung.schlange.takeIf { Stueck.istMusik(ablage.zuletzt) }
            val lieder = q?.lieder.orEmpty().map { MediaItem.Builder().setMediaId(Stueck.musikId(it)).build() }.let(::lieder)
            if (q != null && lieder.isNotEmpty()) return Futures.immediateFuture(auflegen(lieder, q.index.coerceIn(lieder.indices), q.ms))
            val s = ablage.zuletzt?.let(ablage::stueck)
            return if (s == null || s.teile.isEmpty()) nichts() else Futures.immediateFuture(auflegen(s, C.TIME_UNSET))
        }

        /** Songs put into the row; only of the collection, and only to songs. */
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(if (Stueck.istMusik(player.currentMediaItem?.mediaId)) lieder(mediaItems) else emptyList())

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(HERZ).add(MISCHEN).add(SCHLAF).add(FERN).build()).build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                HERZ.customAction -> herz()
                MISCHEN.customAction -> mischen()
                FERN.customAction -> fern.an()
                SCHLAF.customAction -> schlaf.stellen(args.getInt(MINUTEN), args.getDouble(STELLE).takeIf { args.containsKey(STELLE) })
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        private fun nichts() = Futures.immediateFailedFuture<MediaItemsWithStartPosition>(IllegalArgumentException("no such piece"))
    }

    private fun lieder(items: List<MediaItem>): List<MediaItem> = items.filter { Stueck.istMusik(it.mediaId) }.mapNotNull { Lieder.finden(this, it.mediaId) }.map { stueckAlsItem(it, Bilder.datei(this, Bilder.quellen(ablage, it))) }

    private fun herz() {
        val id = player.currentMediaItem?.mediaId?.takeIf(Stueck::istMusik)?.removePrefix(Stueck.musikId("")) ?: return
        sammlung.mitHerz(id, !sammlung.herz(id))
        session.setMediaButtonPreferences(knoepfe())
        nachreichen()
    }

    /** Songs are brought down to the same loudness; what is quieter already stays. */
    private fun laut(id: String?): Float {
        val db = id?.takeIf(Stueck::istMusik)?.let { sammlung.lied(it.removePrefix(Stueck.musikId("")))?.db } ?: 0.0
        return 10.0.pow(db / DB_JE_ZEHN).coerceAtMost(1.0).toFloat()
    }

    /** With the last song of the row, more that go with it are laid on behind; without a net it ends there. */
    private fun weiter(id: String) {
        if (player.hasNextMediaItem() || player.repeatMode != Player.REPEAT_MODE_OFF) return
        hinten.execute {
            val mehr = (MusikClient.fuer(applicationContext)?.ausLied(id.removePrefix(Stueck.musikId(""))) as? Antwort.Ok)?.wert.orEmpty()
            uhr.post {
                val da = Wiedergabe.ids(player).toSet()
                if (player.currentMediaItem?.mediaId == id && !player.hasNextMediaItem()) player.addMediaItems(lieder(mehr.filter { it !in da }.map { MediaItem.Builder().setMediaId(Stueck.musikId(it)).build() }))
            }
        }
    }

    /** What comes after this song, in another order; what is seen as next is what plays next. */
    private fun mischen() {
        val ab = player.currentMediaItemIndex + 1
        if (!Stueck.istMusik(player.currentMediaItem?.mediaId) || player.mediaItemCount - ab < 2) return
        player.replaceMediaItems(ab, player.mediaItemCount, (ab until player.mediaItemCount).map(player::getMediaItemAt).shuffled())
    }

    /** Songs in a row from [index] on. */
    private fun auflegen(lieder: List<MediaItem>, index: Int, ab: Long): MediaItemsWithStartPosition {
        merken()
        val i = if (index in lieder.indices) index else 0
        laeuftGerade = lieder[i].mediaId
        player.setAudioAttributes(TON_MUSIK, true)
        player.playbackParameters = PlaybackParameters.DEFAULT
        return MediaItemsWithStartPosition(lieder, i, if (ab == C.TIME_UNSET) 0 else ab)
    }

    /** What plays now is kept where it is, then [s] is laid on; the source is built here, the item only names it. */
    private fun auflegen(s: Stueck, ab: Long): MediaItemsWithStartPosition {
        merken()
        laeuftGerade = s.id
        ablage.spielt(s.id)
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setAudioAttributes(TON_WORT, true)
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
        private const val DB_JE_ZEHN = 20
        private const val LANG_MS = 240_000.0
        private val TON_WORT = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
        private val TON_MUSIK = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

        /** What Android's player has no order for: the heart of this song, another order of the rest, and when to stop ([MINUTEN]). */
        val HERZ = SessionCommand("homes.herz", Bundle.EMPTY)
        val MISCHEN = SessionCommand("homes.mischen", Bundle.EMPTY)
        val SCHLAF = SessionCommand("homes.schlaf", Bundle.EMPTY)

        /** A speaker at home plays now, not the phone. */
        val FERN = SessionCommand("homes.fern", Bundle.EMPTY)
        const val MINUTEN = "minuten"
        const val STELLE = "stelle"

        /** The piece in the player, whose sound must not be taken away under it. */
        @Volatile var laeuftGerade: String? = null
            private set

        /** It is loud, for the widget. */
        @Volatile var spielt = false
            private set

        fun intent(ctx: Context) = Intent(ctx, HoerenDienst::class.java)

        /** [bild]: its picture on the phone, for Android's own controls. */
        fun stueckAlsItem(s: Stueck, bild: File? = null): MediaItem = MediaItem.Builder().setMediaId(s.id)
            .setUri(s.teile.first().uri.toUri())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(s.titel).setArtist(s.von).setArtworkUri(bild?.toUri()).setIsPlayable(true).setIsBrowsable(false).build())
            .build()
    }
}

/** What a station says is on air stands under its name, in the app and in Android's own controls. */
@OptIn(UnstableApi::class)
class Sendung(private val player: Player, private val finden: (String) -> Stueck?) : Player.Listener {
    override fun onMetadata(metadata: Metadata) {
        val item = player.currentMediaItem?.takeIf { Stueck.istRadio(it.mediaId) } ?: return
        val sagt = (0 until metadata.length()).firstNotNullOfOrNull { metadata[it] as? IcyInfo } ?: return
        val von = finden(item.mediaId)?.aufSendung(sagt.title) ?: return
        if (von == item.mediaMetadata.artist?.toString()) return
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setArtist(von).build()).build())
    }
}

/** A piece's sound: one file, or a book's files as one with one bar. */
@OptIn(UnstableApi::class)
class StueckQuelle private constructor(
    private val speicher: Speicher,
    private val finden: (String) -> Stueck?,
    private val teuer: () -> Boolean,
    private val eine: ProgressiveMediaSource.Factory,
    private val live: ProgressiveMediaSource.Factory,
) : MediaSource.Factory by eine {

    /** An MP3 without an index is sought by its bit rate: many publishers send none. */
    constructor(speicher: Speicher, finden: (String) -> Stueck?, teuer: () -> Boolean) :
        this(speicher, finden, teuer, ProgressiveMediaSource.Factory(speicher.zumHoeren(), DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)), ProgressiveMediaSource.Factory(speicher.netz))

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val teile = finden(mediaItem.mediaId)?.teile.orEmpty().map(::passend)
        if (Stueck.istRadio(mediaItem.mediaId)) return live.createMediaSource(mediaItem)
        if (teile.size < 2) return eine.createMediaSource(teile.firstOrNull()?.let { t -> mediaItem.buildUpon().setUri(t.uri.toUri()).setCustomCacheKey(t.key).build() } ?: mediaItem)
        val b = ConcatenatingMediaSource2.Builder().setMediaItem(mediaItem)
        teile.forEach { t ->
            b.add(eine.createMediaSource(MediaItem.Builder().setUri(t.uri.toUri()).setCustomCacheKey(t.key).build()), max(1L, (t.dauer * 1000).toLong()))
        }
        return b.build()
    }

    /** A song as it is on the phone; on a metered net the small file, unless the whole one is here. */
    private fun passend(t: Teil): Teil {
        val klein = Lieder.klein(t) ?: return t
        return if (!speicher.ganz(t) && (speicher.ganz(klein) || teuer())) klein else t
    }
}
