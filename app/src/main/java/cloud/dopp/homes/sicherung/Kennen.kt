package cloud.dopp.homes.sicherung

import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient.Korrektur

/**
 * Kennengelernt über, bei, and the Zusatz (owner 2026-11-29; homes#411): the owner's own notes about a
 * person, decided on Homes' page of their own contact and so written like a correction. Über is one
 * Relation row of `TYPE_REFERRED_BY`; bei a group membership (the group made in the contact's account
 * when it lacks one, [HandyKorrektur]); the Zusatz `StructuredName.SUFFIX`, so `FAMILY_NAME` stays the
 * family name, with the display name „Vorname Nachname (Zusatz)“. Pure.
 */
object Kennen {

    /** A group membership row's group title, as [HandyKorrektur] adds it to the row (and a new one carries it). */
    const val TITEL = "homes_titel"

    /** The display name of a name's parts: „Thomas Müller (Kita)“; null when it has none. */
    fun anzeige(vorname: String, nachname: String, zusatz: String): String? {
        val name = listOf(vorname.trim(), nachname.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val z = zusatz.trim()
        return (if (z.isEmpty() || name.isEmpty()) name else "$name ($z)").ifEmpty { null }
    }

    /** The write for one of these changes; null for a kind it is not. */
    fun schritt(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? = when (a.art) {
        "ueber" -> ueber(a, zeilen, ziel)
        "gruppe" -> gruppe(a, zeilen, ziel)
        "zusatz" -> zusatz(a, zeilen)
        else -> null
    }

    /** Über: the one referred-by row, set to the person now, or taken away. */
    private fun ueber(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt> {
        val z = zeilen.firstOrNull { it.mime == Relation.CONTENT_ITEM_TYPE && it.wert(Relation.TYPE) == Relation.TYPE_REFERRED_BY.toString() }
        val neu = a.nachher.trim()
        return when {
            neu.isEmpty() -> listOfNotNull(z?.let { Schritt.Weg(it.id) }) // none: gone already
            z == null -> listOf(Schritt.Neu(ziel, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to neu, Relation.TYPE to Relation.TYPE_REFERRED_BY)))
            z.wert(Relation.NAME).equals(neu, ignoreCase = true) -> emptyList() // written already
            else -> listOf(Schritt.Aendern(z.id, mapOf(Relation.NAME to neu)))
        }
    }

    /** Bei: one group joined (by its title, case aside) or left. */
    private fun gruppe(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt> {
        val titel = (a.nachher.ifBlank { a.vorher }).trim()
        val z = zeilen.firstOrNull { it.mime == GroupMembership.CONTENT_ITEM_TYPE && it.wert(TITEL).equals(titel, ignoreCase = true) }
        return when {
            titel.isEmpty() -> emptyList()
            a.nachher.isBlank() -> listOfNotNull(z?.let { Schritt.Weg(it.id) })
            z != null -> emptyList() // a member already
            else -> listOf(Schritt.Neu(ziel, GroupMembership.CONTENT_ITEM_TYPE, mapOf(TITEL to titel)))
        }
    }

    /** The Zusatz: the name row's suffix, where it still is the one before; the display name with it. */
    private fun zusatz(a: Korrektur.Aenderung, zeilen: List<Zeile>): List<Schritt>? {
        val z = zeilen.firstOrNull { it.mime == StructuredName.CONTENT_ITEM_TYPE } ?: return null
        val neu = a.nachher.trim()
        return when (z.wert(StructuredName.SUFFIX)) {
            neu -> emptyList()
            a.vorher.trim() -> listOf(
                Schritt.Aendern(
                    z.id,
                    mapOf(
                        StructuredName.SUFFIX to neu.ifEmpty { null },
                        StructuredName.DISPLAY_NAME to anzeige(z.wert(StructuredName.GIVEN_NAME), z.wert(StructuredName.FAMILY_NAME), neu),
                    ),
                ),
            )
            else -> null // changed on the phone meanwhile
        }
    }
}
