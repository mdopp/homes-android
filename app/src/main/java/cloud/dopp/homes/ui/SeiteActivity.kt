package cloud.dopp.homes.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FrageJson
import cloud.dopp.homes.data.Napi.FrageSeite
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * Every page of Homes that asks something (owner 2026-12-27: „Müssen erst in die App: … Kontakte aufräumen und Familie“):
 * names, groups, who is who, faces, the phone book, the scans nobody could be given, Familie and one of it. Homes says the
 * parts, the buttons and what they ask for ([FrageBlatt]); this only draws them.
 */
class SeiteActivity : KartenBlatt(R.string.kontakte_titel, HomesPages.KONTAKTE, Napi.SEITE, Napi.SEITE_TUN) {
    private val art get() = intent.getStringExtra(ART).orEmpty()
    private val name get() = intent.getStringExtra(NAME).orEmpty()

    override val vorrat get() = "seite-$art-${Integer.toHexString(name.hashCode())}"

    /** Faces and what the archive proposes are there only while Homes shows them. */
    override fun behalten(o: JSONObject) = art in BLEIBT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            if (art == FrageSeite.SCANS) bereich(R.drawable.ic_modul_dokumente, R.color.bereich_papier) else bereich(R.drawable.ic_modul_kontakte, R.color.bereich_menschen)
            intent.getStringExtra(TITEL)?.let { text = it }
        }
    }

    override fun onResume() {
        super.onResume()
        gesagt?.let { leiste.sagen(it) }
        gesagt = null
    }

    override fun pfad(e: Napi.Endpoint): String = e.target(art, name.takeIf { it.isNotEmpty() })

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        HomesHttp.text(o, BlattJson.TITEL)?.let { findViewById<Kopf>(R.id.blatt_titel).text = it }
        karten(o, inhalt)
    }

    override fun auftrag(k: JSONObject, mit: JSONObject): JSONObject =
        JSONObject().put(FrageJson.ART, art).put(FrageJson.NAME, name).put(FrageJson.MIT, mit)

    override fun getan(k: JSONObject, o: JSONObject) {
        if (!k.optBoolean(FrageJson.ZURUECK)) return super.getan(k, o)
        gesagt = HomesHttp.text(o, BlattJson.SATZ)
        finish()
    }

    companion object {
        private const val ART = "art"
        private const val NAME = "name"
        private const val TITEL = "titel"
        private val BLEIBT = setOf(FrageSeite.FAMILIE, FrageSeite.GRUPPEN, FrageSeite.AUFRAEUMEN)

        /** What the page that is no more did, for the one below it. */
        private var gesagt: String? = null

        fun intent(ctx: Context, art: String, name: String = "", titel: String? = null): Intent =
            Intent(ctx, SeiteActivity::class.java).putExtra(ART, art).putExtra(NAME, name).putExtra(TITEL, titel)
    }
}
