package cloud.dopp.homes.sicherung

import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The phone's calls as XML in the format of „SMS Backup & Restore“ by
 * SyncTech: what the box imports (`msgvault import-synctech-sms`), a
 * `<calls count=…>` file.
 *
 * Pure and streaming: each element is written as it comes. An attribute is a
 * provider column by its name, as SyncTech writes it; an absent value is
 * `null`, as SyncTech writes it.
 */
class AnrufXml(private val w: Writer, private val zone: TimeZone = TimeZone.getDefault()) {

    /** `<calls count=…>`: [anzahl] calls follow. */
    fun anrufeAnfang(anzahl: Int, stand: Long) {
        w.write(XML_KOPF)
        w.write("<calls count=\"$anzahl\" backup_date=\"$stand\" type=\"incremental\">\n")
    }

    fun anrufeEnde() = w.write("</calls>\n")

    /** One call: [spalten] as the provider has them (date in ms), then its readable date and the contact's name. */
    fun anruf(spalten: List<Pair<String, String?>>, datum: Long, kontakt: String?) {
        w.write("  <call")
        val lesbar = listOf("readable_date" to lesbaresDatum(datum, zone), "contact_name" to (kontakt?.ifBlank { null } ?: UNBEKANNT))
        for ((k, v) in spalten + lesbar) w.write(" $k=\"${attribut(v ?: NULL)}\"")
        w.write(" />\n")
    }

    companion object {
        const val XML_KOPF = "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n"

        /** SyncTech's word for a value the phone does not have. */
        const val NULL = "null"

        /** SyncTech's name for a number not in the address book. */
        const val UNBEKANNT = "(Unknown)"

        /** `02.11.2026 03:12:45` in [zone]. */
        fun lesbaresDatum(ms: Long, zone: TimeZone = TimeZone.getDefault()): String =
            SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).apply { timeZone = zone }.format(Date(ms))

        /**
         * [s] as the value of an XML attribute in double quotes: `& < > " '`
         * as entities, a newline, carriage return and tab as character
         * references (a parser would fold them into spaces otherwise), an
         * emoji as itself in UTF-8. A character XML 1.0 does not allow at all
         * (a control character, a lone surrogate) becomes U+FFFD: a strict
         * parser refuses the whole file for one.
         */
        fun attribut(s: String): String {
            val out = StringBuilder(s.length + 16)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '&' -> out.append("&amp;")
                    c == '<' -> out.append("&lt;")
                    c == '>' -> out.append("&gt;")
                    c == '"' -> out.append("&quot;")
                    c == '\'' -> out.append("&apos;")
                    c == '\n' -> out.append("&#10;")
                    c == '\r' -> out.append("&#13;")
                    c == '\t' -> out.append("&#9;")
                    Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1]) -> {
                        out.append(c).append(s[i + 1])
                        i++
                    }
                    c < ' ' || Character.isSurrogate(c) || c == '￾' || c == '￿' -> out.append('�')
                    else -> out.append(c)
                }
                i++
            }
            return out.toString()
        }
    }
}
