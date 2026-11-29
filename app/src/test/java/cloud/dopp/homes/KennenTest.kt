package cloud.dopp.homes

import android.database.MatrixCursor
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.HandyKontakte
import cloud.dopp.homes.sicherung.Kennen
import cloud.dopp.homes.sicherung.Kontakt
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Vcard
import cloud.dopp.homes.sicherung.Zeile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Kennengelernt über, bei and the Zusatz (owner 2026-11-29; homes#411): decided on Homes, written like a
 * correction — a Relation of TYPE_REFERRED_BY, a group membership (by the group's title), the name's
 * SUFFIX with the display name „Vorname Nachname (Zusatz)“ (FAMILY_NAME untouched); and sent back to
 * Homes' mirror as RELATED;TYPE=x-referred-by and CATEGORIES.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KennenTest {

    private val zeilen = listOf(
        Zeile(1, 10, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "Thomas", StructuredName.FAMILY_NAME to "Kita", StructuredName.DISPLAY_NAME to "Thomas Kita")),
        Zeile(2, 10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Eva", Relation.TYPE to Relation.TYPE_FRIEND.toString())),
        Zeile(3, 10, GroupMembership.CONTENT_ITEM_TYPE, mapOf("data1" to "7", Kennen.TITEL to "Yoga")),
    )

    private fun a(nr: Int, art: String, vorher: String, nachher: String) = Korrektur.Aenderung(nr, art, vorher, nachher)

    @Test
    fun theNotesAreRowsOfTheirOwn() {
        val k = Korrektur(
            "f", "u", "Thomas Kita",
            listOf(
                a(0, "nachname", "Kita", ""),
                a(1, "zusatz", "", "Kita"),
                a(2, "gruppe", "", "Kita"),
                a(3, "gruppe", "", "yoga"), // a member already
                a(4, "gruppe", "Yoga", ""),
                a(5, "ueber", "", "Björn Beispiel"),
                a(6, "zusatz", "Schule", "Hort"), // the phone's is another: changed meanwhile
            ),
        )
        val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), geschrieben)
        assertEquals(
            listOf(
                Schritt.Aendern(1, mapOf(StructuredName.FAMILY_NAME to null, StructuredName.DISPLAY_NAME to "Thomas")),
                Schritt.Aendern(1, mapOf(StructuredName.SUFFIX to "Kita", StructuredName.DISPLAY_NAME to "Thomas (Kita)")),
                Schritt.Neu(10, GroupMembership.CONTENT_ITEM_TYPE, mapOf(Kennen.TITEL to "Kita")),
                Schritt.Weg(3),
                Schritt.Neu(10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Björn Beispiel", Relation.TYPE to Relation.TYPE_REFERRED_BY)),
            ),
            schritte,
        )
    }

    @Test
    fun ueberIsOneRowSetOrTakenAway() {
        val mit = zeilen + Zeile(4, 10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Björn", Relation.TYPE to Relation.TYPE_REFERRED_BY.toString()))
        fun plan(vararg x: Korrektur.Aenderung) = Korrigieren.plan(Korrektur("f", "u", "T", x.toList()), mit)
        assertEquals(listOf(Schritt.Aendern(4, mapOf(Relation.NAME to "Lisa"))), plan(a(0, "ueber", "Björn", "Lisa")).first)
        assertEquals(listOf(Schritt.Weg(4)), plan(a(0, "ueber", "Björn", "")).first)
        assertEquals(Pair(emptyList<Schritt>(), listOf(0)), plan(a(0, "ueber", "", "björn")))
        assertEquals("a name change keeps the Zusatz", "Thomas Müller (Kita)", Kennen.anzeige("Thomas", "Müller", "Kita"))
    }

    @Test
    fun thePhonesGoToHomesAsRelatedAndCategories() {
        val c = MatrixCursor(arrayOf(ContactsContract.Data.MIMETYPE, "data1", "data2"))
        c.addRow(arrayOf<Any?>(Relation.CONTENT_ITEM_TYPE, "Eva", Relation.TYPE_FRIEND))
        c.addRow(arrayOf<Any?>(Relation.CONTENT_ITEM_TYPE, "Björn, der Erste", Relation.TYPE_REFERRED_BY))
        c.addRow(arrayOf<Any?>(GroupMembership.CONTENT_ITEM_TYPE, "7", null))
        c.addRow(arrayOf<Any?>(GroupMembership.CONTENT_ITEM_TYPE, "1", null)) // a system group: no title known
        c.addRow(arrayOf<Any?>(GroupMembership.CONTENT_ITEM_TYPE, "8", null))
        var k = Kontakt(uid = "u", vorname = "Thomas", nachname = "Müller", suffix = "Kita")
        while (c.moveToNext()) k = HandyKontakte.mitGruppe(HandyKontakte.dazu(k, c), c, mapOf(7L to "Kita", 8L to "Yoga; Montag"))
        assertEquals("Björn, der Erste", k.ueber)
        assertEquals(listOf("Kita", "Yoga; Montag"), k.gruppen)
        val text = Vcard.karte(k)
        assertTrue(text, text.contains("N:Müller;Thomas;;;Kita\r\n"))
        assertTrue(text, text.contains("RELATED;TYPE=x-referred-by;VALUE=text:Björn\\, der Erste\r\n"))
        assertTrue(text, text.contains("CATEGORIES:Kita,Yoga\\; Montag\r\n"))
    }
}
