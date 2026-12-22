package cloud.dopp.homes.laufwerk

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.padForSystemBars
import kotlin.concurrent.thread

/**
 * „Meine Dateien zu Hause“ (owner 2026-12-22): one switch, what it does, and under it where it stands — connecting,
 * there, or why not, in a sentence. Nothing to type. Once on, the way to the files, and the
 * icon for the home screen, which Android offers right after the switch.
 */
class LaufwerkActivity : AppCompatActivity() {

    private lateinit var schalter: SwitchCompat
    private lateinit var stand: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_laufwerk)
        padForSystemBars(findViewById<View>(R.id.laufwerk_root))
        schalter = findViewById(R.id.laufwerk_an)
        stand = findViewById(R.id.laufwerk_stand)
        findViewById<View>(R.id.laufwerk_oeffnen).setOnClickListener { ZuhauseActivity.oeffnen(this) }
        findViewById<View>(R.id.laufwerk_anheften).setOnClickListener { ZuhauseIcon.anheften(this) }
        Laufwerk.gesehen(this)
        zeigen(null)
        schalter.setOnClickListener { if (schalter.isChecked) verbinden() else trennen() }
    }

    override fun onResume() {
        super.onResume()
        if (schalter.isEnabled) zeigen(null) // back from the home screen, the icon may be there
    }

    private fun verbinden() {
        schalter.isEnabled = false
        stand.setText(R.string.laufwerk_verbindet)
        thread {
            val fehler = Laufwerk.einschalten(applicationContext)
            runOnUiThread {
                zeigen(fehler)
                if (fehler == null && !isFinishing && ZuhauseIcon.fehlt(this)) ZuhauseIcon.anheften(this)
            }
        }
    }

    private fun trennen() {
        Laufwerk.nichtMehr(applicationContext)
        zeigen(null)
    }

    private fun zeigen(fehler: String?) {
        val an = Laufwerk.an(this)
        schalter.isEnabled = true
        schalter.isChecked = an
        findViewById<View>(R.id.laufwerk_oeffnen).isVisible = an
        findViewById<View>(R.id.laufwerk_anheften).isVisible = an && ZuhauseIcon.fehlt(this)
        stand.text = fehler ?: getString(if (an) R.string.laufwerk_an else R.string.laufwerk_aus)
    }
}
