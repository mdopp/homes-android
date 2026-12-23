package cloud.dopp.homes.verbindung

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.padForSystemBars

/** „Melden, wenn die Box nicht erreichbar ist“ (owner 2026-12-23): its switch and what it does, as every row under „Dieses Telefon“ opens a screen. */
class BoxWegActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_box_weg)
        padForSystemBars(findViewById(R.id.box_weg_root))
        val schalter = findViewById<SwitchCompat>(R.id.box_weg_an)
        fun stand() = findViewById<TextView>(R.id.box_weg_stand).setText(if (schalter.isChecked) R.string.box_weg_an else R.string.box_weg_aus)
        schalter.isChecked = BoxWeg.an(this)
        stand()
        schalter.setOnCheckedChangeListener { _, an ->
            BoxWeg.schalten(this, an)
            stand()
        }
    }
}
