package cloud.dopp.homes.hoeren

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.hoeren.player.PlayerListeActivity
import cloud.dopp.homes.ui.Leiste
import cloud.dopp.homes.ui.StartAngebot
import cloud.dopp.homes.ui.Ueberblick
import cloud.dopp.homes.ui.reihe

/**
 * „Hören & Sehen“ (owner 2026-12-24): what the box has of it, a row each in Homes' order and words, with where it stands. A
 * box with only one of them has no such page: the tile opens that one at once ([Ueberblick]).
 */
class HoerenActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_blatt)
        Leiste.einruecken(findViewById(R.id.blatt_root))
        findViewById<TextView>(R.id.blatt_titel).setText(R.string.hoeren_titel)
        LaeuftGerade(this)
    }

    override fun onResume() {
        super.onResume()
        val inhalt = findViewById<ViewGroup>(R.id.blatt_inhalt)
        inhalt.removeAllViews()
        val karte = karte(inhalt, null)
        Ueberblick.bereiche(this, Ueberblick.HOEREN).forEach { b ->
            karte.addView(reihe(karte, StartAngebot.Zeile("", b.bild, b.name, b.tap), b.stand))
        }
    }

    companion object {
        /** The app's own screen for a row, by Homes' key of the area; null: Homes' page of it. */
        fun bildschirm(id: String): Class<out Activity>? = when (id) {
            "musik" -> MusikActivity::class.java
            "gesehen" -> GesehenActivity::class.java
            "podcasts" -> PlayerListeActivity::class.java
            else -> null
        }
    }
}

/** A card in [ziel] under [titel]; what is returned takes its rows. */
internal fun Activity.karte(ziel: ViewGroup, titel: String?): ViewGroup {
    val v = layoutInflater.inflate(R.layout.blatt_karte, ziel, false)
    v.findViewById<TextView>(R.id.karte_titel).apply {
        text = titel
        isVisible = titel != null
    }
    ziel.addView(v)
    return v.findViewById(R.id.karte_zeilen)
}

/** A row in [karte]: [titel], and quieter [text]; either may be missing. */
internal fun Activity.zeile(karte: ViewGroup, titel: String?, text: String?): View {
    val v = layoutInflater.inflate(R.layout.item_blatt_zeile, karte, false)
    listOf(R.id.zeile_titel to titel, R.id.zeile_unter to text).forEach { (id, was) ->
        v.findViewById<TextView>(id).apply {
            this.text = was
            isVisible = was != null
        }
    }
    karte.addView(v)
    return v
}
