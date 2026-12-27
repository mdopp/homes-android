package cloud.dopp.homes.hoeren

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.ui.KartenBlatt
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/** One music wish: how far it is, its steps, and where it is to be had (owner 2026-12-27, instead of Homes' page). */
class WunschActivity : KartenBlatt(R.string.wunsch_einer, HomesPages.EINKAUF, Napi.WUNSCH, Napi.WUNSCH_TUN) {

    override fun pfad(e: Napi.Endpoint): String = e.target(intent.getStringExtra(NAME))

    /** Of this wish only: another one must not show it. */
    override fun behalten(o: JSONObject): Boolean = false

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) = karten(o, inhalt)

    companion object {
        private const val NAME = "wunsch"

        fun intent(ctx: Context, id: String) = Intent(ctx, WunschActivity::class.java).putExtra(NAME, id)
    }
}
