package cloud.dopp.homes

import android.database.MatrixCursor
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.HandyKontakte
import cloud.dopp.homes.sicherung.ImZeile
import cloud.dopp.homes.sicherung.Kontakt
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Profil
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Vcard
import cloud.dopp.homes.sicherung.Zeile
import cloud.dopp.homes.teilen.Austausch
import cloud.dopp.homes.teilen.Visitenkarte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Spitznamen and Gamer-Tags & Profile (owner 2026-11-29): a correction taken on Homes writes one
 * Nickname row per nickname and an Im row of its own protocol per tag; the phone's go to Homes'
 * mirror as NICKNAME and X-SOCIALPROFILE; the person's own card shares them when ticked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpitznamenTest {

    private val zeilen = listOf(
        Zeile(1, 10, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "Tom")),
        Zeile(2, 10, Nickname.CONTENT_ITEM_TYPE, mapOf(Nickname.NAME to "Tommy")),
        Zeile(3, 10, ImZeile.MIME, mapOf(ImZeile.NAME to "tom_88", ImZeile.PROTOKOLL to "-1", ImZeile.EIGENES to "Steam")),
        Zeile(4, 10, ImZeile.MIME, mapOf(ImZeile.NAME to "tom@example.org", ImZeile.PROTOKOLL to "7")), // XMPP, a standard protocol
    )

    private fun a(nr: Int, art: String, vorher: String, nachher: String, vorherArt: String = "", nachherArt: String = "") =
        Korrektur.Aenderung(nr, art, vorher, nachher, vorherArt = vorherArt, nachherArt = nachherArt)

    @Test
    fun aNicknameAndATagAreRowsOfTheirOwn() {
        val k = Korrektur(
            "f", "u", "Tom",
            listOf(
                a(0, "spitzname", "", "Der Lange"),
                a(1, "spitzname", "tommy", ""), // case aside
                a(2, "profil", "", "Tom#1234", nachherArt = "Battle.net"),
                a(3, "profil", "TOM_88", "", vorherArt = "steam"),
                a(4, "profil", "", "tom@example.org", nachherArt = "XMPP"), // there already
                a(5, "profil", "tom_88", "", vorherArt = "Xbox"), // none on that platform: gone already, nothing to write
                a(6, "spitzname", "", "der lange"), // the first one's row, planned already
            ),
        )
        val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), geschrieben)
        assertEquals(
            listOf(
                Schritt.Neu(10, Nickname.CONTENT_ITEM_TYPE, mapOf(Nickname.NAME to "Der Lange", Nickname.TYPE to Nickname.TYPE_DEFAULT)),
                Schritt.Weg(2),
                Schritt.Neu(10, ImZeile.MIME, mapOf(ImZeile.NAME to "Tom#1234", ImZeile.PROTOKOLL to -1, ImZeile.EIGENES to "Battle.net", ImZeile.TYP to 3)),
                Schritt.Weg(3),
            ),
            schritte,
        )
    }

    @Test
    fun thePhonesGoToHomesAsNicknameAndSocialProfile() {
        val c = MatrixCursor(arrayOf(ContactsContract.Data.MIMETYPE, "data1", "data2", "data5", "data6"))
        c.addRow(arrayOf<Any?>(Nickname.CONTENT_ITEM_TYPE, "Tommy", 1, null, null))
        c.addRow(arrayOf<Any?>(Nickname.CONTENT_ITEM_TYPE, "Tom, der Große", 1, null, null))
        c.addRow(arrayOf<Any?>(Nickname.CONTENT_ITEM_TYPE, "tommy", 1, null, null))
        c.addRow(arrayOf<Any?>(ImZeile.MIME, "tom_88", 3, -1, "Steam"))
        c.addRow(arrayOf<Any?>(ImZeile.MIME, "tom.live", 3, 3, null))
        c.addRow(arrayOf<Any?>(ImZeile.MIME, "x", 3, -1, "Ev;il:\"=1"))
        var k = Kontakt(uid = "u", vorname = "Tom")
        while (c.moveToNext()) k = HandyKontakte.dazu(k, c)
        assertEquals(listOf("Tommy", "Tom, der Große"), k.spitznamen)
        assertEquals(listOf(Profil("Steam", "tom_88"), Profil("Skype", "tom.live"), Profil("Ev;il:\"=1", "x")), k.profile)
        val text = Vcard.karte(k)
        assertTrue(text, text.contains("NICKNAME:Tommy,Tom\\, der Große\r\n"))
        assertTrue(text, text.contains("X-SOCIALPROFILE;TYPE=Steam:tom_88\r\n"))
        assertTrue(text, text.contains("X-SOCIALPROFILE;TYPE=Skype:tom.live\r\n"))
        assertTrue(text, text.contains("X-SOCIALPROFILE;TYPE=Ev il 1:x\r\n"))
    }

    @Test
    fun theOwnCardSharesThemWhenTicked() {
        val k = Visitenkarte.kontakt(
            listOf(
                Visitenkarte.Zeile(StructuredName.CONTENT_ITEM_TYPE, "Anna Muster"),
                Visitenkarte.Zeile(Nickname.CONTENT_ITEM_TYPE, "Anni"),
                Visitenkarte.Zeile(Nickname.CONTENT_ITEM_TYPE, "Die, Bäckerin"),
                Visitenkarte.Zeile(ImZeile.MIME, "anni_88", 3, -1, "Steam"),
                Visitenkarte.Zeile(ImZeile.MIME, "anna.b", 3, -1, "Discord"),
            ),
        )
        assertEquals("Anni\nDie, Bäckerin", k.wert(Visitenkarte.Feld.SPITZNAMEN))
        assertEquals("Steam: anni_88, Discord: anna.b", Visitenkarte.anzeige(Visitenkarte.Feld.PROFILE, k.wert(Visitenkarte.Feld.PROFILE)!!))
        val ohne = Visitenkarte.vcard(k, setOf(Visitenkarte.Feld.NAME))
        assertFalse(ohne, ohne.contains("NICKNAME") || ohne.contains("SOCIALPROFILE"))
        val karte = Visitenkarte.vcard(k, Visitenkarte.Feld.entries.toSet())
        assertTrue(karte, karte.contains("NICKNAME:Anni,Die\\, Bäckerin\r\n"))
        val (_, felder) = Visitenkarte.lesen(karte)
        assertEquals("Anni\nDie, Bäckerin", felder[Visitenkarte.Feld.SPITZNAMEN])
        assertEquals(listOf(Profil("Steam", "anni_88"), Profil("Discord", "anna.b")), Visitenkarte.profile(felder.getValue(Visitenkarte.Feld.PROFILE)))
        val json = Austausch.karteJson(felder, setOf(Visitenkarte.Feld.SPITZNAMEN, Visitenkarte.Feld.PROFILE))!!
        assertEquals(
            """{"spitznamen":["Anni","Die, Bäckerin"],"profile":[{"plattform":"Steam","name":"anni_88"},{"plattform":"Discord","name":"anna.b"}]}""",
            json.toString(),
        )
    }
}
