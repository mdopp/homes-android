package cloud.dopp.homes.hoeren.player

import android.app.Activity
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.teilen.Visitenkarte
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.Date
import java.util.concurrent.ExecutorService

/** The party for guests: what it does and one button; while it runs, the code to scan and when it ends (owner 2026-12-27). */
class PartyBlatt(private val a: Activity, private val box: Box?, private val hinten: ExecutorService) {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val v = a.layoutInflater.cloneInContext(dialog.context).inflate(R.layout.sheet_party, FrameLayout(dialog.context), false)
    private val sagt = v.findViewById<TextView>(R.id.party_sagt)
    private val knopf = v.findViewById<Button>(R.id.party_knopf)

    init {
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.show()
        fragen(R.string.wort_moment) { it.party() }
    }

    private fun fragen(wort: Int, was: (HoerenClient) -> Antwort<Party>) {
        knopf.isEnabled = false
        knopf.setText(wort)
        hinten.execute {
            val r = HoerenClient.fuer(a.applicationContext)?.let(was) ?: Antwort.Nein(0, a.getString(R.string.share_not_paired))
            a.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                if (r is Antwort.Ok) return@runOnUiThread zeigen(r.wert)
                sagt.text = Abgleich.warum(a, r)
                tun(R.string.wort_noch_einmal) { fragen(R.string.wort_moment) { it.party() } } // how it stands is not known now
            }
        }
    }

    fun zeigen(p: Party) {
        v.findViewById<TextView>(R.id.party_titel).text = if (p.an && box != null) a.getString(R.string.party_wo, box.name) else a.getString(R.string.party)
        sagt.setText(if (p.an) R.string.party_an else R.string.party_vorher)
        v.findViewById<TextView>(R.id.party_ohne).isVisible = box == null
        v.findViewById<ImageView>(R.id.party_qr).run {
            isVisible = p.an && p.link != null
            p.link?.let { setImageBitmap(Visitenkarte.qrBild(it, layoutParams.width)) }
        }
        v.findViewById<TextView>(R.id.party_bis).run {
            isVisible = p.an
            text = bis(p)
        }
        knopf.isVisible = !p.an || p.bis > 0
        if (p.an) tun(R.string.party_beenden) { fragen(R.string.party_endet) { it.party(false) } } else tun(R.string.party_starten) { fragen(R.string.wort_startet) { it.party(true) } }
    }

    private fun tun(wort: Int, was: () -> Unit) {
        knopf.isEnabled = true
        knopf.setText(wort)
        knopf.setOnClickListener { was() }
    }

    private fun bis(p: Party): String {
        if (p.bis <= 0) return a.getString(R.string.party_immer)
        val ms = p.bis * 1000
        return a.getString(if (DateUtils.isToday(ms)) R.string.party_heute else R.string.party_morgen, DateFormat.getTimeFormat(a).format(Date(ms)))
    }
}
