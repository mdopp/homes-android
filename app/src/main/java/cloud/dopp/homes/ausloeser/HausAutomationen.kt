package cloud.dopp.homes.ausloeser

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isEmpty
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.AusloeserClient.Ausgang
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.ui.AutomationZeile
import kotlin.concurrent.thread

/**
 * „Läuft von selbst“ (owner 2026-12-24: triggers and automations in one place): the house's automations, those that ran
 * last first and only [KURZ] of them until „Alle … anzeigen“, each with its switch. A switch answers at once and goes
 * back with a sentence when Home Assistant refused.
 */
internal class HausAutomationen(private val a: Activity, private val kopplung: () -> Pair<String, String>?) {

    private val liste = a.findViewById<LinearLayout>(R.id.auto_haus_liste)
    private var alle: List<Automation> = emptyList()
    private val schaltet = mutableSetOf<String>()
    private var offen = false
    private var fehler: String? = null

    fun laden() {
        val k = kopplung() ?: return sagen(Ausloeser.NICHT_GEKOPPELT)
        if (liste.isEmpty()) sagen(a.getString(R.string.auto_haus_laden))
        thread(name = "haus-automationen") {
            val r = AusloeserClient(k.first, k.second).haus()
            a.runOnUiThread {
                if (a.isFinishing) return@runOnUiThread
                when {
                    r is Ausgang.Haus -> {
                        alle = r.automationen.sortedByDescending { it.zuletztMs ?: 0L }
                        zeichnen()
                    }
                    alle.isEmpty() -> sagen(Ausloeser.fehler(r) ?: AusloeserClient.UNLESBAR)
                }
            }
        }
    }

    private fun zeichnen() {
        liste.removeAllViews()
        if (alle.isEmpty()) sagen(a.getString(R.string.auto_haus_keine))
        fehler?.let { dazu(text(it).apply { setTextColor(a.getColor(R.color.gestaltung_bad)) }) }
        (if (offen) alle else alle.take(KURZ)).forEach { auto ->
            dazu(AutomationZeile.zeile(a, auto, auto.entityId in schaltet) { an -> schalten(auto, an) })
        }
        if (!offen && alle.size > KURZ) {
            dazu(text(a.getString(R.string.auto_haus_alle, alle.size)).apply {
                setTextColor(a.getColor(R.color.gestaltung_accent))
                setOnClickListener {
                    offen = true
                    zeichnen()
                }
            })
        }
    }

    private fun schalten(auto: Automation, an: Boolean) {
        schaltet += auto.entityId
        fehler = null
        zeichnen()
        thread(name = "automation-schalten") {
            val ok = AutomationZeile.schalte(a, auto, an)
            a.runOnUiThread {
                schaltet -= auto.entityId
                if (ok) alle = alle.map { if (it.entityId == auto.entityId) it.copy(an = an) else it }
                else fehler = a.getString(R.string.auto_fehlgeschlagen, auto.name)
                zeichnen()
            }
        }
    }

    private fun sagen(satz: String) {
        liste.removeAllViews()
        dazu(text(satz))
    }

    private fun text(t: String) = TextView(a, null, 0, R.style.Text_Homes_Body).apply { text = t }

    private fun dazu(v: View) {
        val oben = a.resources.getDimensionPixelSize(R.dimen.space_sm)
        liste.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = oben })
    }

    companion object {
        const val KURZ = 6
    }
}
