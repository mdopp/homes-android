package cloud.dopp.homes.messen

import org.json.JSONObject

/** The kinds a phone measures for the Werkstatt (homes ADR 0006 §2): a fixed list, nothing else. */
enum class Art(val wire: String) {
    PING("ping"), TCP("tcp"), DNS("dns"), MDNS("mdns"), HTTP("http"), IPP("ipp"), NETINFO("netinfo");

    companion object {
        /** The kind Homes names, or null for any other word: an unknown kind is never measured. */
        fun aus(wire: String): Art? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * One request as Homes hands it to this phone (`GET /napi/messen`): [beschreibung] is Homes' one German sentence,
 * shown as it is; [von] who asked (Laib's actor); [bisMs] when it expires, epoch ms.
 */
data class Messung(
    val id: String,
    val art: Art,
    val ziel: String,
    val port: Int?,
    val tls: Boolean,
    val kopf: Boolean,
    val beschreibung: String,
    val von: String,
    val bisMs: Long,
)

/**
 * What a measurement found (homes ADR 0006 §2): [ok] the target was reached; [zusammenfassung] one German line the
 * person reads too; [fehler] the plain reason when not; [daten] the kind's fields, never a body of a public site.
 */
data class Ergebnis(
    val ok: Boolean,
    val zusammenfassung: String,
    val ms: Long,
    val fehler: String? = null,
    val daten: JSONObject = JSONObject(),
) {
    companion object {
        /** Not measured: [grund] is both the line and the reason. */
        fun nicht(grund: String, ms: Long = 0, daten: JSONObject = JSONObject()) = Ergebnis(false, grund, ms, grund, daten)
    }
}
