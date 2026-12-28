package cloud.dopp.homes.laufwerk

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.ui.Ueberblick
import cloud.dopp.homes.ui.padForSystemBars
import kotlin.concurrent.thread

/**
 * „Meine Dateien zu Hause“ (owner 2026-12-22): one switch, what it does, and under it where it stands — connecting,
 * there, or why not, in a sentence. Nothing to type. Right after the switch Android
 * offers the icon „Zuhause“ for the home screen: the way to the files.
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
        Laufwerk.gesehen(this)
        zeigen(null)
        schalter.setOnClickListener { if (schalter.isChecked) verbinden() else trennen() }
    }

    private fun verbinden() {
        schalter.isEnabled = false
        stand.setText(R.string.laufwerk_verbindet)
        thread {
            val fehler = Laufwerk.einschalten(applicationContext)
            runOnUiThread {
                zeigen(fehler)
                if (fehler == null && !isFinishing) KachelIcon.anbieten(this, Ueberblick.DATEIEN)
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
        stand.text = fehler ?: getString(if (an) R.string.laufwerk_an else R.string.wort_aus_knopf)
    }
}
