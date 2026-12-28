package cloud.dopp.homes.hoeren.player

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MusikClient
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Schlange
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.max
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** What one may ask of a speaker: only a look, or an order (the last two for songs in a row); jumping takes seconds, the volume 0 to 1. */
enum class Befehl { STAND, PAUSE, WEITER, SPRINGEN, LAUT, VOR, ZURUECK, SCHLAF, SCHLAFBIS }

/** How it stands on a speaker, as Homes read it: [da] false when something else plays there, or nothing; [titel] of songs in a row the one that plays; [schlaf] seconds until its sleep timer stops it. */
data class Dort(val da: Boolean, val spielt: Boolean, val springt: Boolean, val sekunden: Double?, val laut: Double?, val titel: String? = null, val schlaf: Int? = null, val von: String? = null)

/** The episode [stueck] on [box], as last read at [am]; [vonVorn]: it did not go to where the person was. */
private data class Fern(val box: Box, val stueck: String, val dort: Dort, val satz: String, val vonVorn: Boolean, val am: Long) {
    fun wo(): Double? = dort.sekunden?.let { if (dort.spielt) it + (SystemClock.elapsedRealtime() - am) / 1000.0 else it }
}

/**
 * What plays, on the phone or on a speaker at home, and its steering: one for the player's screen and one for the bar
 * under the lists. On the main thread; Homes is asked behind it, and [neu] told when something changed.
 */
@OptIn(UnstableApi::class)
class Wiedergabe(private val ctx: Context, private val neu: () -> Unit) {
    private val ablage = Ablage.von(ctx)
    private val sammlung = Sammlung.von(ctx)
    private val hinten = Executors.newSingleThreadExecutor()

    /** What must not wait behind an order a speaker takes its time for: the list of speakers, and a newer wish. */
    private val nebenher = Executors.newCachedThreadPool()
    private val uhr = Handler(Looper.getMainLooper())
    private var verbindung: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private var schaut = false

    /** What is said while it is not yet playing, or why it does not. */
    private var satz: String? = null

    /** Until when a look at the speaker leaves [satz] alone: while something starts there, and a while after a refusal. */
    private var haelt = 0L

    /** What a list's bar says in place of the speaker's name: it starts there, or why it did not. */
    val meldet: String? get() = satz?.takeIf { SystemClock.elapsedRealtime() < haelt }

    /** Asks where a piece is to play while a speaker plays something else; the answer null: on this phone. Without it, it goes on there. */
    var fragt: ((Stueck, (Box?) -> Unit) -> Unit)? = null

    init {
        // the app was closed meanwhile, the speaker played on: how it stands is read next
        if (fern == null) fern = ablage.auf?.let { (id, box) -> Fern(box, id, Dort(da = true, spielt = true, springt = false, sekunden = null, laut = null), ctx.getString(R.string.hoeren_box_spielt, box.name), vonVorn = true, am = 0) }
    }

    /** From here on it knows what plays, and [neu] comes twice a second. */
    fun verbinden(dann: () -> Unit = {}) {
        val f = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, HoerenDienst::class.java))).buildAsync()
        verbindung = f
        f.addListener({
            player = try {
                f.get()
            } catch (ignored: ExecutionException) {
                null
            } catch (ignored: CancellationException) {
                return@addListener // the screen was left
            }
            dann()
            ticken()
        }, ContextCompat.getMainExecutor(ctx))
    }

    /** [dann] once it is connected, now or later. */
    fun mit(dann: () -> Unit) {
        verbindung?.addListener({ dann() }, ContextCompat.getMainExecutor(ctx)) ?: verbinden(dann)
    }

    fun trennen() {
        uhr.removeCallbacksAndMessages(null)
        verbindung?.let(MediaController::releaseFuture)
        verbindung = null
        player = null
    }

    fun ende() {
        hinten.shutdown()
        nebenher.shutdown()
    }

    fun ticken() {
        uhr.removeCallbacksAndMessages(null)
        nachsehen()
        neu()
        uhr.postDelayed({ ticken() }, TAKT)
    }

    /** Asks the speaker how it stands, where nobody just did; whether it has answered lately. */
    fun nachsehen(): Boolean {
        val f = fern ?: return false
        if (!schaut && haelt != Long.MAX_VALUE && SystemClock.elapsedRealtime() - gefragt > NACHFRAGEN) steuern(Befehl.STAND)
        return SystemClock.elapsedRealtime() - f.am < LANGE
    }

    /** What is loud or paused, on a speaker or here. */
    fun laufendes(): String? = fern?.stueck ?: hier()

    /** What this phone's player holds and did not fail on or finish. */
    private fun hier(): String? = player?.takeIf { it.playbackState != Player.STATE_IDLE && it.playbackState != Player.STATE_ENDED }?.currentMediaItem?.mediaId

    private fun dort(s: Stueck): Fern? = fern?.takeIf { it.stueck == s.id }

    /**
     * Plays [s] from where it was left, or from [ab] seconds; what is begun is kept on the phone, on any net. Where a
     * speaker plays, it goes on there.
     */
    fun spielen(s: Stueck, ab: Double? = null) {
        if (s.musik != null) return weiterReihe(s)
        fern?.let { f -> return wohin(s, f, { auf(s, it, ab ?: ablage.beginn(s.id)) }) { spielen(s, ab) } }
        if (s.teile.isEmpty()) return dateienHolen(s)
        satz = null
        if (s.nurBox) {
            satz = ctx.getString(R.string.radio_nur_box_satz)
            return ticken()
        }
        if (s.radio == null) Laden.holen(ctx.applicationContext, s)
        player?.run {
            val item = MediaItem.Builder().setMediaId(s.id).build()
            if (ab == null) setMediaItem(item) else setMediaItem(item, (ab * 1000).toLong())
            prepare()
            play()
        }
    }

    /** Songs one after the other, by their ids, from [index] on, [ms] into that one. */
    fun reihe(ids: List<String>, index: Int = 0, ms: Long = 0) {
        fern?.let { f -> return wohin(Lieder.finden(ctx, Stueck.musikId(ids.getOrNull(index).orEmpty())), f, { aufReihe(Schlange(ids, index, ms), it) }) { reihe(ids, index, ms) } }
        satz = null
        player?.run {
            setMediaItems(ids.map(::item), index, ms)
            prepare()
            play()
        }
        ticken()
    }

    /** While [f] plays on its speaker: where [s] is to go ([fragt]). On the phone, or in another room, it plays beside that one, which plays on. */
    private fun wohin(s: Stueck?, f: Fern, dort: (Box) -> Unit, hier: () -> Unit) {
        val frage = fragt
        if (s == null || f.stueck == s.id) return dort(f.box)
        if (frage == null || !Haus.kann(ctx)) return dort(f.box)
        frage(s) { b ->
            Lieder.finden(ctx, f.stueck)?.takeIf { it.musik == null }?.let { merken(it, f, f.dort.copy(sekunden = f.wo())) }
            if (b != null) return@frage dort(b)
            vergessen()
            hier()
        }
    }

    /** The songs laid on last go on where they were; one that is not among them plays alone. */
    private fun weiterReihe(s: Stueck) {
        val q = jetzige(s)
        reihe(q.lieder, q.index, q.ms)
    }

    /** The row [s] stands in, in the player or as it was left. */
    private fun jetzige(s: Stueck): Schlange = reihe?.takeIf { it.currentMediaItem?.mediaId == s.id }?.let { p -> Schlange(ids(p), p.currentMediaItemIndex, p.currentPosition) }
        ?: sammlung.schlange?.takeIf { it.lieder.getOrNull(it.index) == s.musik } ?: Schlange(listOfNotNull(s.musik), 0, 0)

    private fun item(lied: String) = MediaItem.Builder().setMediaId(Stueck.musikId(lied)).build()

    /** [ids] behind the song that plays, or ([amEnde]) behind the last, on a speaker into its room's list; with nothing laid on they play now. [sagt] why not, or null. */
    fun dazu(ids: List<String>, amEnde: Boolean, sagt: (String?) -> Unit) {
        val p = player
        val f = fern?.takeIf { Stueck.istMusik(it.stueck) }
        when {
            f != null && Haus.kann(ctx) -> return Haus.aendern(ctx, f.box, Aenderung(if (amEnde) Listentat.DAZU else Listentat.DANACH, lieder = ids)) { sagt(Haus.nein(ctx, it)) }
            f != null -> return sagt(ctx.getString(R.string.musik_nur_handy))
            p == null || !Stueck.istMusik(hier()) -> reihe(ids)
            else -> p.addMediaItems(if (amEnde) p.mediaItemCount else p.currentMediaItemIndex + 1, ids.map(::item))
        }
        sagt(null)
    }

    /** To the song before or after; the one before only at a song's beginning, else its own start. */
    fun lied(vor: Boolean) {
        if (Stueck.istMusik(fern?.stueck)) steuern(if (vor) Befehl.VOR else Befehl.ZURUECK) else player?.run { if (vor) seekToNext() else seekToPrevious() }
        ticken()
    }

    /** What is laid on, for „Als Nächstes“: the player's own row. */
    val reihe: MediaController? get() = player?.takeIf { Stueck.istMusik(it.currentMediaItem?.mediaId) }

    /** The speaker this phone's songs play on: what comes next there is its room's list. */
    val dortReihe: Box? get() = fern?.takeIf { Stueck.istMusik(it.stueck) }?.box

    /** The player of what plays in [r]: this phone's own piece there has its chapters and words. */
    fun zeigt(r: Raum): Intent = fern?.takeIf { it.box.id == r.box.id }?.let { SpielerActivity.intent(ctx, it.stueck) } ?: RaumActivity.intent(ctx, r.box.id)

    fun befehl(was: SessionCommand, args: Bundle = Bundle.EMPTY) {
        player?.sendCustomCommand(was, args)
    }

    /** Stops [s] where it plays: in [minuten] ([Schlafuhr.AUS]: not), or after this song or chapter, which ends at [stelle]. A speaker's time is kept by Homes, the phone may sleep. */
    fun schlafen(s: Stueck, minuten: Int, stelle: Double? = null) {
        when {
            dort(s) == null -> befehl(HoerenDienst.SCHLAF, Bundle().apply {
                putInt(HoerenDienst.MINUTEN, minuten)
                stelle?.takeIf { s.musik == null }?.let { putDouble(HoerenDienst.STELLE, it) } // a song's end the player knows itself
            })
            minuten == Schlafuhr.NACH_DIESEM -> steuern(Befehl.SCHLAFBIS, stelle ?: return)
            else -> steuern(Befehl.SCHLAF, minuten.toDouble())
        }
        ticken()
    }

    private fun dateienHolen(s: Stueck) {
        satz = ctx.getString(R.string.hoeren_holt_buch)
        hinten({ Abgleich.dateien(ctx.applicationContext, s) }) { a -> if (a is Antwort.Ok) spielen(a.wert) else satz = Abgleich.warum(ctx, a) }
    }

    fun pause(s: Stueck) {
        val p = player
        val f = dort(s)
        when {
            f != null -> steuern(if (f.dort.spielt) Befehl.PAUSE else Befehl.WEITER)
            hier() != s.id -> spielen(s)
            p?.playWhenReady == true -> p.pause()
            else -> p?.play()
        }
        ticken()
    }

    /** Ends [s] where it plays or rests, here or on a speaker. */
    fun aufhoeren(s: Stueck) {
        if (dort(s) != null) {
            steuern(Befehl.PAUSE)
            vergessen()
        }
        if (hier() == s.id) {
            player?.stop()
            player?.clearMediaItems()
        }
        ticken()
    }

    fun springen(s: Stueck, vor: Boolean) {
        val f = dort(s)
        if (f != null) f.wo()?.let { suchen(s, it + if (vor) SPRUNG else -SPRUNG) } else player?.run { if (vor) seekForward() else seekBack() }
        ticken()
    }

    fun suchen(s: Stueck, sekunden: Double) {
        when {
            dort(s) != null -> steuern(Befehl.SPRINGEN, max(0.0, sekunden))
            hier() == s.id -> player?.seekTo((sekunden * 1000).toLong())
            else -> spielen(s, sekunden)
        }
        ticken()
    }

    fun laut(wert: Double) = steuern(Befehl.LAUT, wert)

    fun tempo(t: Float) {
        ablage.mitTempo(t)
        player?.setPlaybackSpeed(t)
        ticken()
    }

    fun stand(s: Stueck): Spielstand {
        val bild = Bilder.quellen(ablage, s)
        dort(s)?.let { f -> return drueben(s, f, bild) }
        val p = player?.takeIf { it.currentMediaItem?.mediaId == s.id }
        val laeuft = p != null && p.playbackState != Player.STATE_IDLE
        val dauer = p?.duration?.takeIf { laeuft && it > 0 }?.div(1000.0) ?: s.dauer
        val wo = if (p != null && laeuft) p.currentPosition / 1000.0 else sammlung.schlange?.takeIf { s.musik != null }?.let { it.ms / 1000.0 } ?: ablage.beginn(s.id)
        return Spielstand(if (laeuft && s.radio != null) mitLied(s, p) else s, wo, dauer, p?.playWhenReady == true && laeuft && p.playbackState != Player.STATE_ENDED, ablage.tempo, satz ?: sagt(p, s.radio != null), bild = bild, springt = s.radio == null, herz = herz(s), schlaf = Schlafuhr.wort(ctx))
    }

    /** A song's heart; a guest's would be their hosts'. */
    private fun herz(s: Stueck): Boolean? = s.musik?.takeUnless { ServerStore.zuGast(ctx) }?.let(sammlung::herz)

    /** A station with the song on air, its description below. */
    private fun mitLied(s: Stueck, p: Player?): Stueck =
        p?.currentMediaItem?.mediaMetadata?.artist?.toString()?.takeIf { it != s.von }?.let { s.copy(von = it, text = s.sagtRadio) } ?: s

    private fun drueben(s: Stueck, f: Fern, bild: List<String>) = Spielstand(s, f.wo() ?: ablage.beginn(s.id), s.dauer, f.dort.spielt, satz = satz ?: f.satz, box = f.box, bild = bild, springt = s.radio == null && f.dort.springt && f.dort.sekunden != null, laut = f.dort.laut, herz = herz(s), schlaf = f.dort.schlaf?.let { Schlafuhr.wort(ctx, it) }, wer = Haus.raum(f.box.id)?.wer)

    /** What the player itself has to say: it loads, or why it does not play. */
    private fun sagt(p: Player?, radio: Boolean): String? = when {
        p == null -> null
        p.playerError != null -> warum(p.playerError?.errorCode, radio)
        p.playbackState == Player.STATE_BUFFERING -> ctx.getString(R.string.wort_laedt)
        p.playbackState == Player.STATE_ENDED -> ctx.getString(if (radio) R.string.radio_still else R.string.hoeren_zu_ende)
        else -> null
    }

    private fun warum(code: Int?, radio: Boolean): String = ctx.getString(
        when (code) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> if (radio) R.string.radio_still else R.string.hoeren_nicht_hier
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> if (radio) R.string.radio_still else R.string.hoeren_gibt_es_nicht
            else -> R.string.hoeren_spielt_nicht
        },
    )

    // --- a speaker at home ---

    /** The speakers that take [s]. */
    fun boxen(s: Stueck, dann: (Antwort<List<Box>>) -> Unit) = hinten({
        val app = ctx.applicationContext
        val a = (if (s.musik != null) MusikClient.fuer(app)?.boxen() else HoerenClient.fuer(app)?.lautsprecher()) ?: Antwort.Nein(0, ctx.getString(R.string.share_not_paired))
        if (a is Antwort.Ok && a.wert.isNotEmpty()) Vorrat.merke(app, vorrat(s), Box.alsJson(a.wert).toString())
        a
    }, nebenher, dann)

    /** The speakers as last seen: they stand there at once (field report 2026-12-27: „Ab und zu sehe ich meine Lautsprecher nicht“). */
    fun bekannte(s: Stueck): List<Box> = HomesHttp.json(Vorrat.lies(ctx, vorrat(s)))?.let(Box::alle).orEmpty()

    private fun vorrat(s: Stueck) = if (s.musik != null) "boxen_musik" else "boxen"

    /** The songs of [q] on [box], the phone's player empty: the row is kept, and it goes on here from there. */
    private fun aufReihe(q: Schlange, box: Box) {
        val lied = q.lieder.getOrNull(q.index)?.let(Stueck::musikId) ?: return
        player?.run {
            stop()
            clearMediaItems()
        }
        sammlung.mitSchlange(q)
        satz = ctx.getString(R.string.hoeren_box_startet, box.name)
        fragen({ MusikClient.fuer(it)?.auf(box.id, q.lieder.drop(q.index).take(REIHE), q.ms / 1000.0) }) { dort ->
            satz = null
            fern = Fern(box, lied, dort, ctx.getString(R.string.hoeren_box_spielt, box.name), vonVorn = false, SystemClock.elapsedRealtime())
            ablage.aufBox(lied to box)
            ablage.spielt(lied)
            Haus.lesen(ctx)
        }
    }

    /** The song that plays on the speaker by now, by its [titel] in the row; else one that somebody added there. */
    private fun dortLied(bisher: String, titel: String, von: String): String {
        val q = sammlung.schlange
        fun passt(id: String?) = id != null && sammlung.lied(id)?.titel.equals(titel, ignoreCase = true)
        if (q == null || !Stueck.istMusik(bisher) || passt(bisher.removePrefix(Stueck.musikId("")))) return bisher
        val i = (q.lieder.indices.drop(q.index) + q.lieder.indices).firstOrNull { passt(q.lieder[it]) } ?: return sammlung.finden(titel, von)?.let { Stueck.musikId(it.id) } ?: bisher
        sammlung.mitSchlange(q.copy(index = i, ms = 0))
        return Stueck.musikId(q.lieder[i]).also(ablage::spielt)
    }

    fun auf(s: Stueck, box: Box, wo: Double = stand(s).wo) {
        if (s.musik != null) return aufReihe(jetzige(s), box)
        player?.stop() // its own notice goes, the speaker's comes
        satz = ctx.getString(R.string.hoeren_box_startet, box.name)
        fragen({ HoerenClient.fuer(it)?.aufLautsprecher(box.id, s, wo) }) { ging ->
            val sprung = if (s.radio == null) ging else Napi.SPRUNG_JA // live: there is no place to go to
            satz = null
            val ab = if (sprung == Napi.SPRUNG_NEIN) 0.0 else wo
            fern = Fern(box, s.id, Dort(da = true, spielt = true, springt = false, sekunden = ab, laut = null), sprungSatz(sprung, box, wo), sprung != Napi.SPRUNG_JA, SystemClock.elapsedRealtime())
            ablage.aufBox(s.id to box)
            ablage.spielt(s.id)
            Haus.lesen(ctx)
        }
    }

    /** Honest about the seek: Homes read back where the speaker really is. */
    private fun sprungSatz(sprung: String, box: Box, wo: Double): String = when (sprung) {
        Napi.SPRUNG_JA -> ctx.getString(R.string.hoeren_box_spielt, box.name)
        Napi.SPRUNG_NEIN -> ctx.getString(R.string.hoeren_box_von_vorn, box.name, Liste.uhr(wo))
        else -> ctx.getString(R.string.hoeren_box_unklar, box.name)
    }

    /** Back to the phone: from where the speaker is, or where the phone was when it does not say. */
    fun hierWeiter(s: Stueck) = wegVon(s, { reihe(it.lieder, it.index, it.ms) }) { spielen(s, it) }

    /** To [box], from here or from another speaker, which stops; from there with the list as everybody left it. */
    fun dorthin(s: Stueck, box: Box) = when {
        dort(s) == null -> auf(s, box)
        Haus.kann(ctx) -> umziehen(dort(s)!!, box)
        else -> wegVon(s, { aufReihe(it, box) }) { auf(s, box, it ?: ablage.beginn(s.id)) }
    }

    private fun umziehen(f: Fern, box: Box) {
        satz = ctx.getString(R.string.hoeren_box_startet, box.name)
        fragen({ HoerenClient.fuer(it)?.umziehen(f.box.id, box.id) }) {
            satz = null
            fern = f.copy(box = box, satz = ctx.getString(R.string.hoeren_box_spielt, box.name), am = SystemClock.elapsedRealtime(), dort = f.dort.copy(sekunden = f.wo()))
            ablage.aufBox(f.stueck to box)
            Haus.lesen(ctx)
        }
    }

    /** Stops the speaker; then [lieder] with the row, or [sonst] with the place it was at, if it says one. */
    private fun wegVon(s: Stueck, lieder: (Schlange) -> Unit, sonst: (Double?) -> Unit) {
        val f = dort(s) ?: return
        satz = ctx.getString(R.string.hoeren_box_holt, f.box.name)
        if (s.musik != null) {
            val gemeinsam = Haus.kann(ctx)
            return fragen({ c -> // what others added comes along
                if (gemeinsam) (HoerenClient.fuer(c)?.hausliste(f.box.id) as? Antwort.Ok)?.wert?.let(::vonDort)
                MusikClient.fuer(c)?.steuern(f.box.id, Befehl.PAUSE)
            }) { d ->
                val q = jetzige(s)
                vergessen()
                lieder(q.copy(ms = ((d.sekunden ?: f.wo() ?: 0.0) * 1000).toLong()))
            }
        }
        fragen({ HoerenClient.fuer(it)?.holen(f.box.id, s.adresse) }) { wo ->
            vergessen()
            sonst(wo.takeUnless { it.isNaN() })
        }
    }

    /** The room's list as this phone's row, as far as it knows the songs. */
    private fun vonDort(l: Hausliste) {
        val lieder = l.lieder.map { sammlung.finden(it.titel, it.von)?.id }
        if (lieder.getOrNull(l.stelle) != null) sammlung.mitSchlange(Schlange(lieder.filterNotNull(), lieder.take(l.stelle).count { it != null }, 0))
    }

    private fun vergessen() {
        fern = null
        still = 0L
        ablage.aufBox(null)
    }

    /**
     * One order to the speaker, or only a look ([Befehl.STAND]). What was tapped shows at once; what the speaker
     * then says stands. A look sent before a tap must not undo it.
     */
    private fun steuern(was: Befehl, wert: Double = 0.0) {
        val f = fern ?: return
        val s = Lieder.finden(ctx, f.stueck) ?: return vergessen()
        gefragt = SystemClock.elapsedRealtime()
        schaut = true
        if (was != Befehl.STAND) {
            befehl++
            fern = f.copy(dort = gleich(f, was, wert), am = gefragt, vonVorn = f.vonVorn && was != Befehl.SPRINGEN)
        }
        val meiner = befehl
        hinten({
            val app = ctx.applicationContext
            val a = (if (s.musik != null) MusikClient.fuer(app)?.steuern(f.box.id, was, wert) else HoerenClient.fuer(app)?.steuern(f.box.id, s.adresse, was, wert)) ?: Antwort.Nein(0, ctx.getString(R.string.share_not_paired))
            if (a is Antwort.Ok && s.musik == null && meiner == befehl) merken(s, f, a.wert)
            a
        }) { a ->
            schaut = false
            if (meiner != befehl) return@hinten
            nachBlick(was, a)
            if (a !is Antwort.Ok) return@hinten
            if (a.wert.da) {
                still = 0L
                fern = fern?.copy(stueck = dortLied(f.stueck, a.wert.titel.orEmpty(), a.wert.von.orEmpty()), dort = a.wert, am = SystemClock.elapsedRealtime())
            } else if (!geduld(s, f)) {
                vergessen()
                satz = ctx.getString(R.string.hoeren_box_vorbei, f.box.name)
            }
        }
    }

    /** A speaker says „nothing“ for a moment while it loads or goes on to the next song (field report 2026-12-27): only when it keeps saying so is it over. An episode's end is one. */
    private fun geduld(s: Stueck, f: Fern): Boolean {
        val jetzt = SystemClock.elapsedRealtime()
        if (still == 0L) still = jetzt
        val amEnde = s.musik == null && s.dauer > 0 && (f.wo() ?: 0.0) > s.dauer - REST
        return !amEnde && jetzt - still < GEDULD
    }

    /** A mere look leaves alone what is being said. */
    private fun nachBlick(was: Befehl, a: Antwort<*>) {
        if (was != Befehl.STAND || meldet == null) satz = if (a is Antwort.Ok) null else Abgleich.warum(ctx, a)
    }

    private fun gleich(f: Fern, was: Befehl, wert: Double): Dort {
        val jetzt = f.dort.copy(sekunden = f.wo())
        return when (was) {
            Befehl.PAUSE -> jetzt.copy(spielt = false)
            Befehl.WEITER -> jetzt.copy(spielt = true)
            Befehl.SPRINGEN -> jetzt.copy(sekunden = wert)
            Befehl.LAUT -> jetzt.copy(laut = wert)
            Befehl.SCHLAF -> jetzt.copy(schlaf = (wert * 60).toInt().takeIf { it > 0 })
            Befehl.SCHLAFBIS -> jetzt.copy(schlaf = Schlafuhr.NACH_DIESEM)
            else -> jetzt
        }
    }

    /** Where it is there counts as heard here; one that began anew loses nothing of where the person was. Blocking. */
    private fun merken(s: Stueck, f: Fern, d: Dort) {
        val amEnde = !d.da && s.dauer > 0 && (f.wo() ?: 0.0) > s.dauer - REST
        val wo = if (amEnde) s.dauer else d.sekunden ?: return
        val alt = ablage.stelle(s.id)
        val verloere = f.vonVorn && wo < ablage.beginn(s.id)
        val eben = d.spielt && alt != null && System.currentTimeMillis() - alt.am < MERKEN
        if (!amEnde && (verloere || eben)) return
        ablage.merken(s.id, Stelle(wo, s.dauer, amEnde, System.currentTimeMillis(), offen = true))
        Abgleich.senden(ctx.applicationContext, s.id)
    }

    /** Asks Homes for another source or place; a refusal is said under the player. No look at what played before counts from here to the answer: it would end what follows. The newest wish counts: it does not wait for the one before, whose answer is dropped. */
    private fun <T> fragen(was: (Context) -> Antwort<T>?, dann: (T) -> Unit) {
        haelt = Long.MAX_VALUE
        still = 0L
        befehl++
        val meiner = ++wunsch
        hinten({ was(ctx.applicationContext) ?: Antwort.Nein(0, ctx.getString(R.string.share_not_paired)) }, nebenher) { a ->
            if (meiner != wunsch) return@hinten
            haelt = SystemClock.elapsedRealtime() + SAGEN
            befehl++
            if (a is Antwort.Ok) dann(a.wert) else satz = Abgleich.warum(ctx, a)
        }
        ticken()
    }

    private fun <T> hinten(was: () -> T, wer: ExecutorService = hinten, dann: (T) -> Unit) {
        if (wer.isShutdown) return
        wer.execute {
            val t = was()
            MAIN.post {
                dann(t)
                if (!hinten.isShutdown) neu() // the screen may be gone
            }
        }
    }

    /** Its question is asked on the screen [a], as a sheet. */
    fun fragend(a: Activity) = apply {
        fragt = { s, dann ->
            val box = fern?.box
            BoxenBlatt(a, this, s, dort = null, handy = box?.let { a.getString(R.string.boxen_daneben, a.getString(R.string.dieses_handy), it.name) }, wahl = dann)
        }
    }

    companion object {
        private const val TAKT = 500L
        private const val NACHFRAGEN = 2000L
        private const val LANGE = 10_000L
        private const val GEDULD = 15_000L
        private const val SAGEN = 8_000L
        private const val MERKEN = 20_000L
        private const val SPRUNG = 30.0
        private const val REST = 30.0
        private const val REIHE = 200 // as many as Homes takes

        /** The songs in a row, by their ids. */
        fun ids(p: Player): List<String> = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId.removePrefix(Stueck.musikId("")) }

        private val MAIN = Handler(Looper.getMainLooper())

        /** One speaker at a time; every screen and the notice see the same, and one of them asks. */
        private var fern: Fern? = null
        private var gefragt = 0L

        /** Since when the speaker says that nothing of ours plays; 0: it plays. */
        private var still = 0L

        /** The pairing ends. */
        fun abmelden() {
            fern = null
            gefragt = 0L
            still = 0L
        }

        @Volatile private var befehl = 0

        /** Counts the wishes for another source or place, on the main thread. */
        private var wunsch = 0
    }
}
