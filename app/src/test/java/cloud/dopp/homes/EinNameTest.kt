package cloud.dopp.homes

import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.EinName
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Zeile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A name 1:1 (homes Namen-Entwurf 2026-11-30, owner „Ja“): only the row the change names, and others that had the same
 * name; only over the version or the name the change was made against, else the row as it is now for Homes; the display
 * name left to Android; nothing folded.
 */
class EinNameTest {

    private fun zeile(id: Long, roh: Long, vor: String, nach: String, weitere: String = "", version: String = "0", zeigt: Boolean = false, suffix: String = "", phon: String = "") =
        Zeile(
            id, roh, StructuredName.CONTENT_ITEM_TYPE,
            mapOf(
                StructuredName.GIVEN_NAME to vor, StructuredName.MIDDLE_NAME to weitere, StructuredName.FAMILY_NAME to nach, StructuredName.SUFFIX to suffix,
                StructuredName.DISPLAY_NAME to listOf(vor, weitere, nach).filter { it.isNotEmpty() }.joinToString(" "),
                StructuredName.PHONETIC_FAMILY_NAME to phon, ContactsContract.Data.DATA_VERSION to version, EinName.ZEIGT to (if (zeigt) "1" else null),
            ),
        )

    private fun name(a: Korrektur.Teile, n: Korrektur.Teile) = Korrektur.Aenderung(0, "name", "", "", vorherTeile = a, nachherTeile = n)

    @Suppress("UNCHECKED_CAST")
    private fun werte(s: Schritt) = (s as Schritt.Aendern).werte

    @Test
    fun theRowItNamesAndThoseOfTheSameNameNoOther() {
        val zeilen = listOf(zeile(1, 10, "Tom", "Kraus", zeigt = true), zeile(2, 20, "Thomas", "Kraus"), zeile(3, 30, "Tom", "Kraus"))
        val vorher = Korrektur.Teile(vorname = "Tom", nachname = "Kraus", anzeige = "Tom Kraus", zeile = 1, version = "0")
        val s = EinName.schritt(name(vorher, Korrektur.Teile(vorname = "Tom", nachname = "Krause")), zeilen, 10)!!
        assertEquals(listOf(1L, 3L), s.map { (it as Schritt.Aendern).zeile })
        val w = werte(s[0])
        assertEquals("Krause", w[StructuredName.FAMILY_NAME])
        assertEquals("Tom", w[StructuredName.GIVEN_NAME])
        assertEquals("Android makes the display name", true, w.containsKey(StructuredName.DISPLAY_NAME) && w[StructuredName.DISPLAY_NAME] == null)
        assertEquals("a phonetic part not in the change stays as it is", false, w.containsKey(StructuredName.PHONETIC_FAMILY_NAME))
    }

    @Test
    fun nothingFoldedTheMiddleNameAndTheSuffixAsTheyAre() {
        val zeilen = listOf(zeile(1, 10, "Hans", "Meier", weitere = "Peter", suffix = "Kita"))
        val vorher = Korrektur.Teile(vorname = "Hans", weitere = "Peter", nachname = "Meier", suffix = "Kita", zeile = 1, version = "0")
        val w = werte(EinName.schritt(name(vorher, vorher.copy(nachname = "Meyer", zeile = 0, version = "")), zeilen, 10)!!.single())
        assertEquals("Peter", w[StructuredName.MIDDLE_NAME])
        assertEquals("Kita", w[StructuredName.SUFFIX])
        assertEquals("Meyer", w[StructuredName.FAMILY_NAME])
    }

    @Test
    fun aRowChangedMeanwhileIsNotWrittenAndSaid() {
        val zeilen = listOf(zeile(1, 10, "Hans", "Maier", version = "1"))
        val vorher = Korrektur.Teile(vorname = "Hans", nachname = "Meier", zeile = 1, version = "0")
        val a = name(vorher, Korrektur.Teile(vorname = "Hans", nachname = "Meyer"))
        assertNull(EinName.schritt(a, zeilen, 10))
        assertEquals(Korrektur.Teile(vorname = "Hans", nachname = "Maier", anzeige = "Hans Maier", zeile = 1, version = "1"), EinName.jetzt(a, zeilen))
        val k = Korrektur("k", "u", "Hans", listOf(a))
        assertEquals(emptyList<Int>(), Korrigieren.plan(k, zeilen).second)
        assertEquals("Maier", Korrigieren.namen(k, zeilen, emptyList())[0]?.nachname)
        // the owner's „Hans Meyer eintragen“: the change again, against what the phone has now
        val nochmal = name(EinName.jetzt(a, zeilen)!!, Korrektur.Teile(vorname = "Hans", nachname = "Meyer"))
        assertEquals(1, EinName.schritt(nochmal, zeilen, 10)!!.size)
    }

    @Test
    fun theSameVersionOrTheSameNameOrWrittenAlready() {
        val vorher = Korrektur.Teile(vorname = "Björn", nachname = "Müller", zeile = 1, version = "4")
        val nachher = Korrektur.Teile(vorname = "Björn", nachname = "Müller-Lang")
        assertEquals(1, EinName.schritt(name(vorher, nachher), listOf(zeile(1, 10, "Björn", "Müller", version = "5")), 10)!!.size) // NFC: the same name
        assertEquals(0, EinName.schritt(name(vorher, nachher), listOf(zeile(1, 10, "Björn", "Müller-Lang", version = "6")), 10)!!.size)
        val ohne = Korrektur.Teile(anzeige = "Bäckerei")
        val neu = EinName.schritt(name(ohne, Korrektur.Teile(vorname = "Anna")), emptyList(), 10)!!.single()
        assertEquals(StructuredName.CONTENT_ITEM_TYPE, (neu as Schritt.Neu).mime)
    }
}
