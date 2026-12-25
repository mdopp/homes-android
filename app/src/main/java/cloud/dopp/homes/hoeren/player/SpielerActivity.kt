package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.padForSystemBars
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The piece that plays, here or on a speaker: pause, 30 seconds back and forth, the bar over the whole, the chapters,
 * the speed or the speaker's volume. The service plays; closing this screen stops nothing. Opened with an [ID] it plays
 * that piece, else it shows what played last.
 */
class SpielerActivity : AppCompatActivity(), SpielerAnsicht.Taten {
    private lateinit var ablage: Ablage
    private lateinit var ansicht: SpielerAnsicht
    private lateinit var wiedergabe: Wiedergabe
    private val hinten = Executors.newSingleThreadExecutor()

    /** The piece on the screen. */
    private var id: String? = null
    private var kapitelVon: String? = null
    private val stueck: Stueck? get() = id?.let(ablage::stueck)

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES // always dark, in the colour of the picture
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_spieler)
        padForSystemBars(findViewById(R.id.spieler_root))
        ablage = Ablage.von(this)
        ansicht = SpielerAnsicht(findViewById(R.id.spieler_root), this)
        wiedergabe = Wiedergabe(this) { zeichnen() }
        zurueckZu(Intent(this, HomeActivity::class.java), PlayerListeActivity.intent(this))
        if (savedInstanceState != null) intent.removeExtra(ID) // turned, not opened again
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        wiedergabe.verbinden {
            val gewollt = intent.getStringExtra(ID)?.let(ablage::stueck)
            intent.removeExtra(ID)
            id = gewollt?.id ?: id ?: wiedergabe.laufendes() ?: ablage.zuletzt
            if (stueck == null) { // nothing heard yet: the list to choose from
                if (isTaskRoot) startActivity(PlayerListeActivity.intent(this)) // else it lies below
                finish()
            } else if (gewollt != null && gewollt.id != wiedergabe.laufendes()) wiedergabe.spielen(gewollt)
        }
    }

    override fun onStop() {
        super.onStop()
        wiedergabe.trennen()
    }

    override fun onDestroy() {
        super.onDestroy()
        wiedergabe.ende()
        hinten.shutdown()
    }

    private fun zeichnen() {
        val s = stueck ?: return
        ansicht.zeigen(wiedergabe.stand(s))
        kapitelHolen(s)
    }

    /** An episode's chapters are looked for once it is on the screen; without a net another time. */
    private fun kapitelHolen(s: Stueck) {
        if (s.kapitel != null || s.teile.isEmpty() || kapitelVon == s.id) return
        kapitelVon = s.id
        hinten.execute {
            try {
                ablage.kapitel(s.id, Kapitel.holen(applicationContext, s))
            } catch (ignored: IOException) {
                // no net: the next time it is opened
            }
        }
    }

    private fun mit(was: (Stueck) -> Unit) = stueck?.let(was) ?: Unit

    override fun pause() = mit(wiedergabe::pause)

    override fun springen(vor: Boolean) = mit { wiedergabe.springen(it, vor) }

    override fun suchen(sekunden: Double) = mit { wiedergabe.suchen(it, sekunden) }

    override fun kapitel(vor: Boolean) = mit { s -> Kapitel.ziel(s.kapitel.orEmpty(), wiedergabe.stand(s).wo, vor)?.let { wiedergabe.suchen(s, it) } }

    override fun laut(wert: Double) = wiedergabe.laut(wert)

    override fun tempo() {
        val worte = SpielerAnsicht.TEMPI.map { SpielerAnsicht.tempoWort(this, it) }.toTypedArray()
        AlertDialog.Builder(this).setSingleChoiceItems(worte, SpielerAnsicht.TEMPI.indexOf(ablage.tempo)) { d, i ->
            wiedergabe.tempo(SpielerAnsicht.TEMPI[i])
            d.dismiss()
        }.show()
    }

    override fun lautsprecher() = mit { s ->
        if (wiedergabe.stand(s).box != null) return@mit wiedergabe.hierWeiter(s)
        wiedergabe.boxen { boxen ->
            if (isFinishing) return@boxen
            AlertDialog.Builder(this).setTitle(R.string.hoeren_lautsprecher)
                .setItems(boxen.map { it.name }.toTypedArray()) { _, i -> wiedergabe.auf(s, boxen[i]) }.show()
        }
    }

    companion object {
        private const val ID = "id"

        /** The list, and over it what plays or played last. */
        fun hinterListe(ctx: Context) = arrayOf(PlayerListeActivity.intent(ctx), Intent(ctx, SpielerActivity::class.java))

        /** Opened from the widget or the notification nothing lies behind a screen: then back leads to [hin], not out of the app. */
        fun ComponentActivity.zurueckZu(vararg hin: Intent) = onBackPressedDispatcher.addCallback(this) {
            if (isTaskRoot) startActivities(hin)
            finish()
        }

        fun intent(ctx: Context, id: String) = Intent(ctx, SpielerActivity::class.java).putExtra(ID, id)
    }
}
