package cloud.dopp.homes.hoeren.player

import android.app.Activity
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.LiedBlatt
import cloud.dopp.homes.hoeren.musik.Lieder

/** „Läuft gerade“: this phone, which only its person sees, and every room that plays, each with its own pause (owner 2026-12-28). */
class LaeuftBlatt(private val a: Activity, private val wiedergabe: Wiedergabe) {
    private val blatt = LiedBlatt(a, a.getString(R.string.laeuft_blatt), "")
    private var gezeigt: List<List<Any?>>? = null
    private val neu = { zeigen() }

    init {
        Haus.hoeren(neu)
        blatt.dialog.setOnDismissListener { Haus.nichtHoeren(neu) }
        zeigen()
        blatt.dialog.show()
    }

    private fun zeigen() {
        val hier = wiedergabe.laufendes()?.let { Lieder.finden(a, it) }?.let(wiedergabe::stand)?.takeIf { it.box == null }
        val jetzt = (listOfNotNull(hier) + Haus.raeume.map { it.stand(a) }).map { listOf(it.box, it.stueck.id, it.stueck.titel, it.spielt, it.wer) }
        if (jetzt == gezeigt) return // no row moves under a finger
        gezeigt = jetzt
        if (jetzt.isEmpty()) return blatt.dialog.dismiss()
        blatt.leeren()
        hier?.let { z -> zeile(z, a.getString(R.string.dieses_handy), a.getString(R.string.laeuft_nur_du), R.drawable.ic_handy_klein, { a.startActivity(SpielerActivity.intent(a, z.stueck.id)) }) { wiedergabe.pause(z.stueck).also { zeigen() } } }
        Haus.raeume.forEach { r ->
            val z = r.stand(a)
            val unten = listOfNotNull(r.von.ifEmpty { null }, r.wer?.let { a.getString(R.string.raum_von, it) }).joinToString(" · ")
            zeile(z, r.box.name, unten, R.drawable.ic_lautsprecher_klein, { a.startActivity(wiedergabe.zeigt(r)) }) { Haus.pause(a, Haus.raum(r.box.id) ?: r) { nein -> blatt.sagen(nein.orEmpty()) } }
        }
    }

    private fun zeile(z: Spielstand, ort: String, unten: String, zeichen: Int, oeffnen: () -> Unit, pause: () -> Unit) {
        blatt.mit(R.layout.item_raum, oeffnen) { v: View ->
            Bilder.zeigen(v.findViewById(R.id.raum_bild), z.bild, if (z.stueck.musik != null) R.drawable.ic_modul_musik else R.drawable.ic_modul_podcasts)
            v.findViewById<TextView>(R.id.raum_ort).run {
                text = ort
                setCompoundDrawablesRelativeWithIntrinsicBounds(zeichen, 0, 0, 0)
            }
            v.findViewById<TextView>(R.id.raum_titel).text = z.stueck.titel
            v.findViewById<TextView>(R.id.raum_unten).text = unten
            v.findViewById<ImageButton>(R.id.raum_pause).run {
                SpielerAnsicht.pause(this, z.spielt)
                contentDescription = "$contentDescription, $ort"
                setOnClickListener { pause() }
            }
        }
    }
}
