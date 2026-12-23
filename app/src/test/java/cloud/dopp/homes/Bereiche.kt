package cloud.dopp.homes

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import cloud.dopp.homes.ui.HomeActivity

/** Homes' areas as `/napi/kann` lists them, and the start screen's tiles, for the tests. */
internal object Bereiche {

    fun bereich(id: String, name: String, ort: String? = "kachel", pfad: String? = "/$id", icon: String = id) =
        """{"id":"$id","name":"$name","icon":"$icon"${ort?.let { ",\"ort\":\"$it\"" } ?: ""}${pfad?.let { ",\"pfad\":\"$it\"" } ?: ""},"app":false,"nur_telefon":${pfad == null}}"""

    /** The start page Homes sends an admin (owner 2026-12-23): the twelve tiles, and what is behind the gear. */
    val START = listOf(
        bereich("start", "Start", null),
        bereich("kalender", "Kalender"), bereich("einkauf", "Einkauf"), bereich("notizen", "Notizen"),
        bereich("kontakte", "Kontakte"), bereich("fotos", "Fotos"), bereich("dokumente", "Dokumente"),
        bereich("netzlaufwerk", "Dateien"), bereich("hoeren", "Hören & Sehen", pfad = "/hoeren-sehen"), bereich("energie", "Energie"),
        bereich("archiv", "Archiv", pfad = "/meine-daten/archiv"), bereich("standort", "Standort"), bereich("auftraege", "Werkstatt", pfad = null),
        bereich("meine-daten", "Meine Daten", "zahnrad", icon = "daten"), bereich("ausloeser", "Auslöser", "zahnrad", null),
        bereich("austausch", "Kontakt teilen", "zahnrad", null), bereich("apps", "Apps", "zahnrad"), bereich("box", "Box", "zahnrad"),
    )

    /** `/napi/kann` with [bereiche]; the network drive on, the archive and the location offered. */
    fun kann(bereiche: List<String>?, mehr: String = "\"ausloeser\",\"archiv\",\"standortverlauf\",\"daten-sichern\"") =
        """{"version":1,"module":[{"name":"netzlaufwerk","titel":"Netzlaufwerk","an":true}],"app":{"widgets":["geraet"],"teilen":[],"konto":[],"sicherung":[],"mehr":[$mehr]}""" +
            (bereiche?.let { ",\"bereiche\":[${it.joinToString(",")}]" } ?: "") + "}"

    fun kacheln(a: HomeActivity): List<View> {
        val g = a.findViewById<ViewGroup>(R.id.ueberblick_group)
        return (0 until g.childCount).map { g.getChildAt(it) as ViewGroup }.flatMap { z -> (0 until z.childCount).map { z.getChildAt(it) } }
            .filter { it.findViewById<TextView>(R.id.bereich_name) != null }
    }

    fun View.name() = findViewById<TextView>(R.id.bereich_name).text.toString()

    fun View.stand() = findViewById<TextView>(R.id.bereich_stand).text.toString()
}
