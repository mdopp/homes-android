package cloud.dopp.homes.teilen

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.TagInhalt
import cloud.dopp.homes.ausloeser.WlanAnbietenActivity

/**
 * Auslöser's „Weitergeben“ (owner feedback 2026-11-28: the list „Teilen“ went, the kept cards moved to where
 * tags are written): each tag kept on this phone („Im Telefon behalten“) by its name and what it carries, with
 * [NFC] — this phone answers a reader with it, on „WLAN anbieten“'s screen ([WlanAnbietenActivity], two
 * minutes, only while in front) — and [QR], full-screen and bright (off, with the reason, for one without).
 */
object Weitergabe {

    /** The kept tags as rows into [g]; [abschnitt] only while there is one. */
    fun zeigen(a: Activity, abschnitt: View, g: ViewGroup) {
        g.removeAllViews()
        val alle = Behalten.alle(a)
        abschnitt.isVisible = alle.isNotEmpty()
        alle.forEach { t ->
            val inhalt = TagInhalt.lesen(t.nachricht, null)
            val qr = Visitenkarte.qrText(t.nachricht)
            val iphone = inhalt is TagInhalt.Wlan || t.nachricht.records.firstOrNull()?.toMimeType() == Visitenkarte.MIME
            val unter = listOfNotNull(art(a, inhalt), a.getString(R.string.teilen_iphone).takeIf { iphone }, a.getString(R.string.teilen_kein_qr).takeIf { qr == null })
            g.addView(
                LayoutInflater.from(a).inflate(R.layout.item_teilen, g, false).apply {
                    findViewById<ImageView>(R.id.teile_bild).setImageResource(R.drawable.ic_ausloeser)
                    findViewById<TextView>(R.id.teile_titel).text = t.name
                    findViewById<TextView>(R.id.teile_unter).apply {
                        text = unter.joinToString(" · ")
                        isVisible = true
                    }
                    findViewById<Button>(R.id.teile_nfc).setOnClickListener { WlanAnbietenActivity.oeffnen(a, t.name, t.nachricht, karte = inhalt !is TagInhalt.Wlan) }
                    findViewById<Button>(R.id.teile_qr).apply {
                        isEnabled = qr != null
                        setOnClickListener { qr?.let { Anbieten.qr(a, t.name, it) } }
                    }
                },
            )
        }
    }

    /** What a kept tag carries, in a few words. */
    fun art(a: Activity, i: TagInhalt): String = when (i) {
        is TagInhalt.Wlan -> a.getString(R.string.teilen_art_wlan, i.netz.ssid)
        is TagInhalt.Homes -> a.getString(R.string.teilen_art_homes)
        is TagInhalt.Fremd -> i.zeilen.first()
    }
}
