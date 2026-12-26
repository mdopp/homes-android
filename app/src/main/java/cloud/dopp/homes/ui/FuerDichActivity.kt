package cloud.dopp.homes.ui

import android.os.Bundle
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Für dich“ (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): what waits for this person, below it what
 * can be done another day.
 */
class FuerDichActivity : KartenBlatt(R.string.fuer_dich, HomesPages.FUER_DICH, Napi.FUER_DICH, Napi.FUER_DICH_TUN) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            bereich(R.drawable.ic_check, R.color.bereich_haus)
            gross = Kopf.vonAussen(this@FuerDichActivity, savedInstanceState)
        }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) = karten(o, inhalt)
}
