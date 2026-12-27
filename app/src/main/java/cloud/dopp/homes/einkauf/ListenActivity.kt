package cloud.dopp.homes.einkauf

import android.os.Bundle
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.ListenTun
import cloud.dopp.homes.ui.KartenBlatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/** „Listen verwalten“ (owner 2026-12-27: „Auch gerne direkt“): the lists there are, a deleted one back, and a new one below. */
class ListenActivity : KartenBlatt(R.string.einkauf_verwalten, HomesPages.EINKAUF, Napi.LISTEN, Napi.LISTEN_TUN) {
    override val vorrat = "listen"
    private lateinit var feld: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_einkauf, R.color.bereich_einkauf)
        layoutInflater.inflate(R.layout.liste_neu, findViewById(R.id.blatt_fest)) // not drawn again with the rest: what is being typed stays
        feld = findViewById(R.id.liste_name)
        feld.setOnEditorActionListener { _, _, _ -> anlegen(); true }
        findViewById<TextView>(R.id.liste_los).setOnClickListener { anlegen() }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) = karten(o, inhalt)

    private fun anlegen() {
        val name = feld.text.toString().trim()
        if (name.isEmpty()) {
            feld.requestFocus()
            return leiste.sagen(getString(R.string.liste_wie))
        }
        val wer = if (findViewById<RadioGroup>(R.id.liste_wer).checkedRadioButtonId == R.id.liste_mich) ListenTun.MICH else ListenTun.HAUSHALT
        val body = JSONObject().put(FuerDichJson.TUN, ListenTun.NEU).put(FuerDichJson.NAME, name).put(ListenTun.WERT, wer)
        tun(Napi.LISTEN_TUN, body, null, R.string.fuer_dich_moment) { o -> // refused: the name stays in the field
            if (o != null) {
                if (feld.text.toString().trim() == name) feld.setText("")
                getan(JSONObject(), o)
            }
        }
    }
}
