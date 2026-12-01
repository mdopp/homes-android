package cloud.dopp.homes.sicherung

import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient.Korrektur
import java.text.Normalizer

/**
 * A name 1:1 written into the phone (homes Namen-Entwurf 2026-11-30, owner „Ja“: one name model for every station).
 * Homes' change of art `name` carries the name before exactly as the phone had it — the row it was read from and that
 * row's `DATA_VERSION` — and the name after, part for part.
 *
 * - **Which row**: the one the change names; else the one of the raw contact whose name Android shows
 *   (`NAME_RAW_CONTACT_ID`, [ZEIGT]); else the first. Only that row is written, and with it any other writable name
 *   row that had the same name before; a row with another name stays as it is.
 * - **Only over what was seen**: the row is written when it still has the version the change was made against, or
 *   the same name (the five parts, compared as [form] has them); else nothing, and the run reports the row as it is
 *   now ([jetzt]) for the owner to choose between the two names on Homes' page.
 * - **The display name**: the change's own when it has one, else none — Android makes it of the parts.
 * - The phonetic parts the change carries are written with it; one it leaves empty stays as the row has it.
 *
 * Pure; [HandyKorrektur] reads and writes the rows.
 */
object EinName {

    /** The art of a name's change. */
    const val ART = "name"

    /** The column [HandyKorrektur] adds to a row of the raw contact whose name Android shows: "1". */
    const val ZEIGT = "homes_zeigt"

    /** A name as two are compared: NFC, trimmed, every run of spaces one; case and punctuation stay. */
    fun form(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC).trim().split(LEER).filter { it.isNotEmpty() }.joinToString(" ")

    /** The name row [z] as a name 1:1, with its row and version. */
    fun teile(z: Zeile): Korrektur.Teile = Korrektur.Teile(
        praefix = z.wert(StructuredName.PREFIX), vorname = z.wert(StructuredName.GIVEN_NAME), weitere = z.wert(StructuredName.MIDDLE_NAME),
        nachname = z.wert(StructuredName.FAMILY_NAME), suffix = z.wert(StructuredName.SUFFIX), anzeige = z.wert(StructuredName.DISPLAY_NAME),
        phonVorname = z.wert(StructuredName.PHONETIC_GIVEN_NAME), phonWeitere = z.wert(StructuredName.PHONETIC_MIDDLE_NAME),
        phonNachname = z.wert(StructuredName.PHONETIC_FAMILY_NAME), zeile = z.id, version = z.wert(ContactsContract.Data.DATA_VERSION),
    )

    private fun teileListe(t: Korrektur.Teile) = listOf(t.praefix, t.vorname, t.weitere, t.nachname, t.suffix)

    /** Whether [a] and [b] are one name: the five parts in [form]. */
    fun gleich(a: Korrektur.Teile, b: Korrektur.Teile): Boolean = teileListe(a).zip(teileListe(b)).all { (x, y) -> form(x) == form(y) }

    private fun leer(t: Korrektur.Teile) = teileListe(t).all { form(it).isEmpty() }

    private fun namenszeilen(zeilen: List<Zeile>) = zeilen.filter { it.mime == StructuredName.CONTENT_ITEM_TYPE }

    /** The row a change made against [vorher] is about: the one it names, else the one Android shows, else the first. */
    fun zeile(zeilen: List<Zeile>, vorher: Korrektur.Teile): Zeile? {
        val n = namenszeilen(zeilen)
        return n.firstOrNull { vorher.zeile != 0L && it.id == vorher.zeile } ?: n.firstOrNull { it.wert(ZEIGT) == "1" } ?: n.minByOrNull { it.roh }
    }

    /**
     * The writes for [a]: the row and every other name row that had the same name, set to the name after; empty when the
     * row has it already (a report that did not arrive); null when it cannot be — the row has another name than the one
     * the change was made against, and [Korrektur.Aenderung.erzwingen] is not set.
     */
    fun schritt(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val vorher = a.vorherTeile ?: return null
        val nachher = a.nachherTeile?.takeIf { !leer(it) } ?: return null
        val z = zeile(zeilen, vorher)
            ?: return if (leer(vorher) || a.erzwingen) listOf(Schritt.Neu(ziel, StructuredName.CONTENT_ITEM_TYPE, werte(nachher))) else null
        val jetzt = teile(z)
        return when {
            gleich(jetzt, nachher) -> emptyList()
            !gesehen(a, z, jetzt) -> null
            else -> (listOf(z) + namenszeilen(zeilen).filter { it.id != z.id && gleich(teile(it), vorher) }).map { Schritt.Aendern(it.id, werte(nachher)) }
        }
    }

    /** Whether [a] may be written over the row [z], which holds [jetzt]: the version or the name it was made against, or [Korrektur.Aenderung.erzwingen]. */
    private fun gesehen(a: Korrektur.Aenderung, z: Zeile, jetzt: Korrektur.Teile): Boolean {
        val v = a.vorherTeile ?: return false
        return a.erzwingen || gleich(jetzt, v) || v.zeile == z.id && v.version.isNotEmpty() && v.version == jetzt.version
    }

    /** The row of [a]'s name as the phone has it now, for Homes to show beside the name after; null when [a] is no name 1:1 or there is no row. */
    fun jetzt(a: Korrektur.Aenderung, zeilen: List<Zeile>): Korrektur.Teile? =
        a.vorherTeile?.takeIf { a.art == ART && a.nachherTeile != null }?.let { v -> zeile(zeilen, v)?.let(::teile) }

    /** A name row's columns for [n]: the five parts as they are (NFC), its display name or none (Android makes it), the phonetic parts it has. */
    private fun werte(n: Korrektur.Teile): Map<String, Any?> {
        fun wert(s: String) = Normalizer.normalize(s.trim(), Normalizer.Form.NFC).ifEmpty { null }
        val out = linkedMapOf<String, Any?>(
            StructuredName.PREFIX to wert(n.praefix), StructuredName.GIVEN_NAME to wert(n.vorname), StructuredName.MIDDLE_NAME to wert(n.weitere),
            StructuredName.FAMILY_NAME to wert(n.nachname), StructuredName.SUFFIX to wert(n.suffix), StructuredName.DISPLAY_NAME to wert(n.anzeige),
        )
        listOf(
            StructuredName.PHONETIC_GIVEN_NAME to n.phonVorname, StructuredName.PHONETIC_MIDDLE_NAME to n.phonWeitere,
            StructuredName.PHONETIC_FAMILY_NAME to n.phonNachname,
        ).forEach { (k, v) -> wert(v)?.let { out[k] = it } }
        return out
    }

    private val LEER = Regex("\\s+")
}
