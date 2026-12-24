package cloud.dopp.homes.hoeren.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.ui.padForSystemBars
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** An episode Homes started on a speaker: the phone is silent meanwhile, and [satz] says what came of the seek. */
private data class AufBox(val stueck: Stueck, val box: Box, val satz: String)

/**
 * The piece that plays: pause, 30 seconds back and forth, the bar over the whole, the speed, and for an episode „Auf
 * Lautsprecher“. The service plays; closing this screen stops nothing. Opened with an [ID] it plays that piece, else it
 * shows what played last.
 */
@OptIn(UnstableApi::class)
class SpielerActivity : AppCompatActivity(), SpielerAnsicht.Taten {
    private lateinit var ablage: Ablage
    private lateinit var ansicht: SpielerAnsicht
    private var verbindung: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    private val hinten = Executors.newSingleThreadExecutor()
    private val uhr = Handler(Looper.getMainLooper())

    /** The piece on the screen, and what is said under it while it is not yet playing or could not. */
    private var stueck: Stueck? = null
    private var satz: String? = null
    private var kapitelVon: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES // always dark, in the colour of the picture
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_spieler)
        padForSystemBars(findViewById(R.id.spieler_root))
        ablage = Ablage.von(this)
        ansicht = SpielerAnsicht(findViewById(R.id.spieler_root), this)
        if (savedInstanceState != null) intent.removeExtra(ID) // turned, not opened again
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, HoerenDienst::class.java))).buildAsync()
        verbindung = f
        f.addListener({ verbunden(f) }, ContextCompat.getMainExecutor(this))
    }

    private fun verbunden(f: ListenableFuture<MediaController>) {
        player = try {
            f.get()
        } catch (ignored: ExecutionException) {
            null
        } catch (ignored: CancellationException) {
            return // the screen was left
        }
        val gewollt = intent.getStringExtra(ID)?.let(ablage::stueck)
        intent.removeExtra(ID)
        stueck = gewollt ?: (player?.currentMediaItem?.mediaId ?: aufBox?.stueck?.id ?: ablage.zuletzt)?.let(ablage::stueck)
        val s = stueck ?: return finish()
        if (gewollt != null && gewollt.id != laufendes() && aufBox?.stueck?.id != gewollt.id) spielen(s, null)
        ticken()
    }

    override fun onStop() {
        super.onStop()
        uhr.removeCallbacksAndMessages(null)
        verbindung?.let(MediaController::releaseFuture)
        verbindung = null
        player = null
    }

    override fun onDestroy() {
        super.onDestroy()
        hinten.shutdown()
    }

    /** What the player holds and did not fail on or finish. */
    private fun laufendes(): String? = player?.takeIf { it.playbackState != Player.STATE_IDLE && it.playbackState != Player.STATE_ENDED }?.currentMediaItem?.mediaId

    /** Plays [s], from where it was left or [ab] seconds; what is begun is kept on the phone, on any net. */
    private fun spielen(s: Stueck, ab: Double?) {
        if (s.teile.isEmpty()) return dateienHolen(s)
        satz = null
        Laden.holen(applicationContext, s)
        player?.run {
            val item = MediaItem.Builder().setMediaId(s.id).build()
            if (ab == null) setMediaItem(item) else setMediaItem(item, (ab * 1000).toLong())
            prepare()
            play()
        }
    }

    private fun dateienHolen(s: Stueck) {
        satz = getString(R.string.hoeren_holt_buch)
        hinten.execute {
            val a = Abgleich.dateien(applicationContext, s)
            runOnUiThread {
                if (a is Antwort.Ok) {
                    stueck = a.wert
                    spielen(a.wert, null)
                } else {
                    satz = Abgleich.warum(this, a)
                }
            }
        }
    }

    private fun ticken() {
        uhr.removeCallbacksAndMessages(null)
        stueck?.let {
            ansicht.zeigen(stand(it))
            kapitelHolen(it)
        }
        uhr.postDelayed({ ticken() }, TAKT)
    }

    /** An episode's chapters are looked for once it is on the screen; without a net another time. */
    private fun kapitelHolen(s: Stueck) {
        if (s.kapitel != null || s.teile.isEmpty() || kapitelVon == s.id) return
        kapitelVon = s.id
        hinten.execute {
            try {
                ablage.kapitel(s.id, Kapitel.holen(applicationContext, s))
            } catch (ignored: IOException) {
                return@execute
            }
            runOnUiThread { if (stueck?.id == s.id) stueck = ablage.stueck(s.id) }
        }
    }

    override fun kapitel(vor: Boolean) {
        val s = stueck ?: return
        Kapitel.ziel(s.kapitel.orEmpty(), stand(s).wo, vor)?.let(::suchen)
        ticken()
    }

    private fun stand(s: Stueck): Spielstand {
        val p = player?.takeIf { it.currentMediaItem?.mediaId == s.id }
        val laeuft = p != null && p.playbackState != Player.STATE_IDLE
        val dauer = p?.duration?.takeIf { laeuft && it > 0 }?.div(1000.0) ?: s.dauer
        val wo = if (p != null && laeuft) p.currentPosition / 1000.0 else ablage.beginn(s.id)
        val b = aufBox?.takeIf { it.stueck.id == s.id }
        return Spielstand(s, wo, dauer, p?.playWhenReady == true && laeuft && p.playbackState != Player.STATE_ENDED, ablage.tempo, b?.satz ?: satz ?: sagt(p), b?.box, Bilder.quellen(ablage, s))
    }

    /** What the player itself has to say: it loads, or why it does not play. */
    private fun sagt(p: Player?): String? = when {
        p == null -> null
        p.playerError != null -> warum(p.playerError?.errorCode)
        p.playbackState == Player.STATE_BUFFERING -> getString(R.string.hoeren_puffert)
        p.playbackState == Player.STATE_ENDED -> getString(R.string.hoeren_zu_ende)
        else -> null
    }

    private fun warum(code: Int?): String = getString(
        when (code) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> R.string.hoeren_nicht_hier
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> R.string.hoeren_gibt_es_nicht
            else -> R.string.hoeren_spielt_nicht
        },
    )

    override fun pause() {
        val s = stueck ?: return
        val p = player ?: return
        when {
            laufendes() != s.id -> spielen(s, null)
            p.playWhenReady -> p.pause()
            else -> p.play()
        }
        ticken()
    }

    override fun springen(vor: Boolean) {
        player?.run { if (vor) seekForward() else seekBack() }
        ticken()
    }

    override fun suchen(sekunden: Double) {
        val s = stueck ?: return
        if (laufendes() == s.id) player?.seekTo((sekunden * 1000).toLong()) else spielen(s, sekunden)
    }

    override fun tempo() {
        val worte = SpielerAnsicht.TEMPI.map { SpielerAnsicht.tempoWort(this, it) }.toTypedArray()
        AlertDialog.Builder(this).setSingleChoiceItems(worte, SpielerAnsicht.TEMPI.indexOf(ablage.tempo)) { d, i ->
            ablage.mitTempo(SpielerAnsicht.TEMPI[i])
            player?.setPlaybackSpeed(ablage.tempo)
            d.dismiss()
            ticken()
        }.show()
    }

    // --- a speaker at home ---

    override fun lautsprecher() {
        val s = stueck ?: return
        aufBox?.takeIf { it.stueck.id == s.id }?.let { return hierWeiter(it) }
        satz = getString(R.string.hoeren_sucht_boxen)
        fragen({ it.lautsprecher() }) { boxen ->
            satz = if (boxen.isEmpty()) getString(R.string.hoeren_keine_box) else null
            if (boxen.isNotEmpty() && !isFinishing) {
                AlertDialog.Builder(this).setTitle(R.string.hoeren_lautsprecher)
                    .setItems(boxen.map { it.name }.toTypedArray()) { _, i -> auf(s, boxen[i]) }.show()
            }
        }
    }

    private fun auf(s: Stueck, box: Box) {
        val wo = stand(s).wo
        player?.pause()
        satz = getString(R.string.hoeren_box_startet, box.name)
        fragen({ it.aufLautsprecher(box.id, s.teile.first().uri, wo) }) { sprung ->
            satz = null
            aufBox = AufBox(s, box, sprungSatz(sprung, box, wo))
        }
    }

    /** Honest about the seek: Homes read back where the speaker really is. */
    private fun sprungSatz(sprung: String, box: Box, wo: Double): String = when (sprung) {
        Napi.SPRUNG_JA -> getString(R.string.hoeren_box_spielt, box.name)
        Napi.SPRUNG_NEIN -> getString(R.string.hoeren_box_von_vorn, box.name, Liste.uhr(wo))
        else -> getString(R.string.hoeren_box_unklar, box.name)
    }

    /** Back to the phone: from where the speaker is, or where the phone was when it does not say. */
    private fun hierWeiter(b: AufBox) {
        satz = getString(R.string.hoeren_box_holt, b.box.name)
        aufBox = null
        val dortGeblieben = { warum: String ->
            satz = null
            aufBox = b.copy(satz = warum)
        }
        fragen({ it.holen(b.box.id, b.stueck.teile.first().uri) }, dortGeblieben) { wo ->
            stueck = b.stueck
            spielen(b.stueck, wo.takeUnless { it.isNaN() })
        }
    }

    /** Asks Homes behind the screen; a refusal is said under the player, or by [sonst]. */
    private fun <T> fragen(was: (HoerenClient) -> Antwort<T>, sonst: (String) -> Unit = { satz = it }, dann: (T) -> Unit) {
        ticken()
        hinten.execute {
            val a = HoerenClient.fuer(applicationContext)?.let(was) ?: Antwort.Nein(0, getString(R.string.share_not_paired))
            runOnUiThread {
                if (a is Antwort.Ok) dann(a.wert) else sonst(Abgleich.warum(this, a))
            }
        }
    }

    companion object {
        private const val ID = "id"
        private const val TAKT = 500L

        /** One at a time, as long as the app lives. */
        private var aufBox: AufBox? = null

        fun intent(ctx: Context, id: String) = Intent(ctx, SpielerActivity::class.java).putExtra(ID, id)
    }
}
