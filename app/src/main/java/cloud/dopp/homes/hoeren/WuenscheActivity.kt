package cloud.dopp.homes.hoeren

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/** What the household wishes to hear, of the kinds it was opened with; from a search the title stands in the field already. */
class WuenscheActivity : Blatt(R.string.wunsch_titel, HomesPages.MUSIK, Napi.MUSIK_SEITE) {
    private lateinit var wuensche: Wuensche

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val arten = intent.getStringArrayExtra(ARTEN).orEmpty()
        wuensche = Wuensche(this, arten::contains, { body, warte, fertig -> tun(Napi.WUENSCHE, body, null, warte, fertig) }, { satz, zurueck -> leiste.sagen(satz, zurueck) }, ::oeffnen)
        findViewById<View>(R.id.wunsch_kopf).isVisible = false // it is the screen's title
        if (savedInstanceState == null) wuensche.feld.setText(intent.getStringExtra(TITEL))
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) = wuensche.zeichnen(o, unten)

    override fun ergaenzen(neu: JSONObject, alt: JSONObject) = Wuensche.ergaenzen(neu, alt)

    companion object {
        private const val ARTEN = "wunsch_arten"
        private const val TITEL = "wunsch_titel"

        fun intent(ctx: Context, vararg arten: String, titel: String = "") = Intent(ctx, WuenscheActivity::class.java).putExtra(ARTEN, arten).putExtra(TITEL, titel)
    }
}
