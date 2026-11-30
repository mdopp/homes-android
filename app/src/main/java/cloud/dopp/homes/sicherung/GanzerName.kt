package cloud.dopp.homes.sicherung

import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient.Korrektur
import java.text.Normalizer

/**
 * A name is one unit (field bug 2026-11-30: the phone wrote „Björn“, refused „Würfel geb. Siebrands“,
 * and the contact read „Björn Siebrands)“): Homes' change of art `name` carries the whole name before
 * and after, and is written into the contact's name row all at once — first name (the middle name
 * folded into it), last name, the Zusatz when the change carries one, the display name — or not at
 * all. It is written only where the row still holds the name before, compared as [form] has it; else
 * nothing, and [amHandy] says what the phone has instead, for Homes to show the owner („Trotzdem so
 * eintragen“ comes back with [Korrektur.Aenderung.erzwingen]). Pure; the golden vectors of
 * mdopp/homes `internal/kontaktantwort/testdata/namen.json` hold it to Homes' own writer.
 */
object GanzerName {

    /** The art of a whole name's change. */
    const val ART = "name"

    /** A name as two are compared: NFC, trimmed, every run of spaces one; case and punctuation stay. */
    fun form(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC).trim().split(LEER).filter { it.isNotEmpty() }.joinToString(" ")

    /** The name the row [z] holds, its given and middle name as the first name. */
    fun von(z: Zeile): Korrektur.Name {
        val vor = form(z.wert(StructuredName.GIVEN_NAME) + " " + z.wert(StructuredName.MIDDLE_NAME))
        val nach = form(z.wert(StructuredName.FAMILY_NAME))
        val zusatz = form(z.wert(StructuredName.SUFFIX))
        return Korrektur.Name(vor, nach, zusatz, Kennen.anzeige(vor, nach, zusatz).orEmpty())
    }

    /** Whether [a] and [b] are one name; a Zusatz either leaves out is not compared. */
    private fun gleich(a: Korrektur.Name, b: Korrektur.Name): Boolean =
        form(a.vorname) == form(b.vorname) && form(a.nachname) == form(b.nachname) &&
            (a.zusatz == null || b.zusatz == null || form(a.zusatz) == form(b.zusatz))

    /** The contact's name row: the first of its writable raw contacts', as „Kontakte übertragen“ reads it ([HandyKontakte]). */
    private fun zeile(zeilen: List<Zeile>): Zeile? = zeilen.filter { it.mime == StructuredName.CONTENT_ITEM_TYPE }.minByOrNull { it.roh }

    /**
     * The writes for [a]: every name row of the contact set to the name after, in one write; empty when it is so
     * already; null when it cannot be (the phone has another name and [Korrektur.Aenderung.erzwingen] is not set).
     */
    fun schritt(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val vorher = a.vorherName ?: return null
        val nachher = a.nachherName ?: return null
        if (form(nachher.vorname + " " + nachher.nachname).isEmpty()) return null
        val z = zeile(zeilen)
        if (z == null) {
            if (form(vorher.vorname + " " + vorher.nachname).isNotEmpty() && !a.erzwingen) return null
            return listOf(Schritt.Neu(ziel, StructuredName.CONTENT_ITEM_TYPE, werte(nachher, "")))
        }
        return when {
            gleich(von(z), nachher) -> emptyList() // written already (a report that did not arrive)
            !a.erzwingen && !gleich(von(z), vorher) -> null
            else -> listOf(z).plus(zeilen.filter { it.mime == StructuredName.CONTENT_ITEM_TYPE && it.id != z.id })
                .map { Schritt.Aendern(it.id, werte(nachher, it.wert(StructuredName.SUFFIX))) }
        }
    }

    /** What the phone has instead of [a]'s name before, when it cannot write [a]; null when it can, or has no name row. */
    fun amHandy(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): Korrektur.Name? =
        zeile(zeilen)?.takeIf { a.art == ART && schritt(a, zeilen, ziel) == null }?.let { von(it) }

    /** A name row's columns for [n]; [suffix] the row's own Zusatz, kept when [n] carries none. */
    private fun werte(n: Korrektur.Name, suffix: String): Map<String, Any?> {
        val vor = form(n.vorname)
        val nach = form(n.nachname)
        val zusatz = form(n.zusatz ?: suffix)
        return mapOf(
            StructuredName.GIVEN_NAME to vor.ifEmpty { null }, StructuredName.MIDDLE_NAME to null,
            StructuredName.FAMILY_NAME to nach.ifEmpty { null }, StructuredName.SUFFIX to zusatz.ifEmpty { null },
            StructuredName.DISPLAY_NAME to Kennen.anzeige(vor, nach, zusatz),
        )
    }

    private val LEER = Regex("\\s+")
}
