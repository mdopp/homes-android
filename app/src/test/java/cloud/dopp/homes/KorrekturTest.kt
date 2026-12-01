package cloud.dopp.homes

import android.database.MatrixCursor
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.HandyKontakte
import cloud.dopp.homes.sicherung.Kontakt
import cloud.dopp.homes.sicherung.Kontaktbuch
import cloud.dopp.homes.sicherung.KorrekturenLauf
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Lauf
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Vcard
import cloud.dopp.homes.sicherung.Zeile
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Kontakt prüfen lassen (owner 2026-11-07): an accepted correction of the
 * person's own contact becomes writes into exactly the rows it names, only
 * where the phone still holds what the review showed; a field changed on
 * the phone meanwhile is left alone and not reported written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KorrekturTest {

    private val zeilen = listOf(
        Zeile(1, 10, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "Hilde", StructuredName.FAMILY_NAME to "Oma", StructuredName.DISPLAY_NAME to "Hilde Oma")),
        Zeile(2, 10, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to "0711 44 55 66", Phone.TYPE to Phone.TYPE_HOME.toString())),
        Zeile(3, 10, Email.CONTENT_ITEM_TYPE, mapOf(Email.ADDRESS to "Hilde@Example.org")),
        Zeile(4, 10, StructuredPostal.CONTENT_ITEM_TYPE, mapOf(StructuredPostal.STREET to "Weg 1", StructuredPostal.POSTCODE to "12345", StructuredPostal.CITY to "Stadt")),
        Zeile(5, 11, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to "0171 1")),
    )

    private fun a(nr: Int, art: String, vorher: String, nachher: String, nachherArt: String = "", va: Korrektur.Anschrift? = null, na: Korrektur.Anschrift? = null) =
        Korrektur.Aenderung(nr, art, vorher, nachher, nachherArt = nachherArt, vorherAdresse = va, nachherAdresse = na)

    @Test
    fun eachTakenFieldIsOneWriteOfItsRow() {
        val k = Korrektur(
            "f1", "lookup", "Hilde Oma",
            listOf(
                Korrektur.Aenderung(0, "name", "", "", vorherTeile = Korrektur.Teile(vorname = "Hilde", nachname = "Oma"), nachherTeile = Korrektur.Teile(vorname = "Hilde", nachname = "Beispiel")),
                a(2, "telefon", "0711 445566", "0711 445577", "geschaeftlich"), // the phone writes it with spaces
                a(3, "telefon", "", "0171 2345678", "mobil"),
                a(4, "mail", "hilde@example.org", ""),
                a(5, "adresse", "", "", va = Korrektur.Anschrift("Weg 1", "12345", "Stadt", ""), na = Korrektur.Anschrift("Lindenweg 3", "70173", "Stuttgart", "")),
                a(6, "geburtstag", "", "1941-03-08"),
                a(7, "position", "", "Rentnerin"),
                a(8, "telefon", "0000 999", "0000 998"), // not on the phone any more
            ),
        )
        val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
        assertEquals(listOf(0, 2, 3, 4, 5, 6, 7), geschrieben)
        assertEquals( // the name 1:1, its display name Android's to make (homes Namen-Entwurf 2026-11-30)
            Schritt.Aendern(
                1,
                mapOf(
                    StructuredName.PREFIX to null, StructuredName.GIVEN_NAME to "Hilde", StructuredName.MIDDLE_NAME to null,
                    StructuredName.FAMILY_NAME to "Beispiel", StructuredName.SUFFIX to null, StructuredName.DISPLAY_NAME to null,
                ),
            ),
            schritte[0],
        )
        assertEquals(Schritt.Aendern(2, mapOf(Phone.NUMBER to "0711 445577", Phone.TYPE to Phone.TYPE_WORK)), schritte[1])
        assertEquals(Schritt.Neu(10, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to "0171 2345678", Phone.TYPE to Phone.TYPE_MOBILE)), schritte[2])
        assertEquals(Schritt.Weg(3), schritte[3])
        val adr = schritte[4] as Schritt.Aendern
        assertEquals(4L, adr.zeile)
        assertEquals("Lindenweg 3", adr.werte[StructuredPostal.STREET])
        assertEquals(Schritt.Neu(10, Event.CONTENT_ITEM_TYPE, mapOf(Event.START_DATE to "1941-03-08", Event.TYPE to Event.TYPE_BIRTHDAY)), schritte[5])
        assertEquals(Schritt.Neu(10, Organization.CONTENT_ITEM_TYPE, mapOf(Organization.TITLE to "Rentnerin")), schritte[6])
        assertEquals(7, schritte.size)
    }

    @Test
    fun aFieldChangedOnThePhoneIsLeftAloneAndOneWrittenAlreadyIsSaidWritten() {
        fun name(nr: Int, vor: String, nach: String) =
            Korrektur.Aenderung(nr, "name", "", "", vorherTeile = Korrektur.Teile(vorname = vor, nachname = "Oma"), nachherTeile = Korrektur.Teile(vorname = nach, nachname = "Oma"))
        val k = Korrektur("f", "u", "Hilde Oma", listOf(name(0, "Hildegard", "Hilde"), name(1, "Hilda", "Hildchen"), a(2, "telefon", "0711 999", "0711 445566")))
        val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
        assertTrue("writes $schritte", schritte.isEmpty())
        assertEquals(listOf(0, 2), geschrieben) // both hold what they should; „Hilda“ was never there
        assertEquals(emptyList<Int>(), Korrigieren.plan(k, emptyList()).second)
    }

    /**
     * A number is the same however written, as Homes compares it (caldav.TelSchluessel): the phone's
     * „0711 44 55 66“ is Homes' „+49 711 445566“, and „+49 171 1“ is the „0171 1“ the phone has; red before.
     */
    @Test
    fun aNumberIsFoundInTheOtherForm() {
        val k = Korrektur("f", "u", "Hilde Oma", listOf(a(0, "telefon", "+49 711 445566", "+49 711 445577"), a(1, "telefon", "", "+49 171 1")))
        val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
        assertEquals(listOf(0, 1), geschrieben)
        assertEquals(listOf(Schritt.Aendern(2, mapOf(Phone.NUMBER to "+49 711 445577"))), schritte)
    }

    /**
     * owner 2026-11-08: a kind is written only when it changed, the main number
     * and e-mail address as Android's primary flags, the contact's own photo
     * into the raw contact's picture, the message below the note (once).
     */
    @Test
    fun kindsTheMainOneThePhotoAndTheNote() {
        val bild = byteArrayOf(-1, -40, -1)
        val mit = zeilen + Zeile(6, 10, Photo.CONTENT_ITEM_TYPE, emptyMap()) + Zeile(7, 10, Note.CONTENT_ITEM_TYPE, mapOf(Note.NOTE to "Kennt Anna"))
        val k = Korrektur(
            "f", "u", "Hilde Oma",
            listOf(
                Korrektur.Aenderung(0, "telefon", "0711 445566", "0711 445566", vorherArt = "privat", nachherArt = "privat", nachherHaupt = true),
                Korrektur.Aenderung(1, "mail", "hilde@example.org", "hilde@example.org", vorherArt = "andere", nachherArt = "geschaeftlich"),
                Korrektur.Aenderung(2, "mail", "", "hilde@neu.example", nachherArt = "privat", nachherHaupt = true),
                Korrektur.Aenderung(3, "foto", "", "", bild = bild),
                Korrektur.Aenderung(4, "notiz", "", "Bin umgezogen."),
            ),
        )
        val (schritte, geschrieben) = Korrigieren.plan(k, mit)
        assertEquals(listOf(0, 1, 2, 3, 4), geschrieben)
        assertEquals(Schritt.Aendern(2, mapOf(Phone.NUMBER to "0711 445566", ContactsContract.Data.IS_PRIMARY to 1, ContactsContract.Data.IS_SUPER_PRIMARY to 1)), schritte[0])
        assertEquals(Schritt.Aendern(3, mapOf(Email.ADDRESS to "hilde@example.org", Email.TYPE to Email.TYPE_WORK)), schritte[1])
        assertEquals(
            Schritt.Neu(10, Email.CONTENT_ITEM_TYPE, mapOf(Email.ADDRESS to "hilde@neu.example", Email.TYPE to Email.TYPE_HOME, ContactsContract.Data.IS_PRIMARY to 1, ContactsContract.Data.IS_SUPER_PRIMARY to 1)),
            schritte[2],
        )
        val foto = schritte[3] as Schritt.Aendern
        assertEquals(6L, foto.zeile)
        assertTrue(foto.werte[Photo.PHOTO] === bild)
        assertEquals(Schritt.Aendern(7, mapOf(Note.NOTE to "Kennt Anna\n\nBin umgezogen.")), schritte[4])
        // a contact without a picture or a note gets them as new rows; a note that holds it already, nothing
        val (neu, _) = Korrigieren.plan(k.copy(aenderungen = k.aenderungen.drop(3)), zeilen)
        assertEquals(Photo.CONTENT_ITEM_TYPE, (neu[0] as Schritt.Neu).mime)
        assertEquals(Schritt.Neu(10, Note.CONTENT_ITEM_TYPE, mapOf(Note.NOTE to "Bin umgezogen.")), neu[1])
        val schon = zeilen + Zeile(7, 10, Note.CONTENT_ITEM_TYPE, mapOf(Note.NOTE to "Kennt Anna\n\nBin umgezogen."))
        assertEquals(Pair(emptyList<Schritt>(), listOf(4)), Korrigieren.plan(k.copy(aenderungen = k.aenderungen.drop(4)), schon))
    }

    /**
     * owner 2026-11-09: a relation Homes asks for, on the contact's Relation rows matched by
     * name: new, its kind changed, removed, one there already said written with nothing to
     * write; Android has no sibling type, so geschwister is a custom row with a German label;
     * an unknown kind cannot be written.
     */
    @Test
    fun aRelationIsWrittenByTheOtherPersonsName() {
        val mit = zeilen + Zeile(8, 10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Karl Beispiel", Relation.TYPE to Relation.TYPE_FRIEND.toString()))
        fun b(nr: Int, vorher: String, nachher: String, va: String, na: String) = Korrektur.Aenderung(nr, "beziehung", vorher, nachher, vorherArt = va, nachherArt = na)
        fun plan(vararg x: Korrektur.Aenderung) = Korrigieren.plan(Korrektur("f", "u", "Hilde Oma", x.toList()), mit)
        assertEquals(
            Pair(listOf(Schritt.Neu(10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Anna Beispiel", Relation.TYPE to Relation.TYPE_PARENT, Relation.LABEL to null))), listOf(0)),
            plan(b(0, "", "Anna Beispiel", "", "eltern")),
        )
        assertEquals(
            listOf(Schritt.Aendern(8, mapOf(Relation.NAME to "Karl Beispiel", Relation.TYPE to Relation.TYPE_PARTNER, Relation.LABEL to null))),
            plan(b(1, "Karl Beispiel", "Karl Beispiel", "freund", "partner")).first,
        )
        assertEquals(listOf(Schritt.Aendern(8, mapOf(Relation.TYPE to Relation.TYPE_PARTNER, Relation.LABEL to null))), plan(b(1, "", "karl beispiel", "", "partner")).first)
        assertEquals(Pair(listOf(Schritt.Weg(8)), listOf(2)), plan(b(2, "Karl Beispiel", "", "freund", "")))
        assertEquals(Pair(emptyList<Schritt>(), listOf(3, 4)), plan(b(3, "", "Karl Beispiel", "", "freund"), b(4, "Otto", "", "kollege", ""))) // there already, gone already
        assertEquals(
            listOf(Schritt.Neu(10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Eva Oma", Relation.TYPE to Relation.TYPE_CUSTOM, Relation.LABEL to "Geschwister"))),
            plan(b(5, "", "Eva Oma", "", "geschwister")).first,
        )
        val geschwister = mit + Zeile(9, 10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Eva Oma", Relation.TYPE to Relation.TYPE_CUSTOM.toString(), Relation.LABEL to "Geschwister"))
        assertEquals(Pair(emptyList<Schritt>(), listOf(5)), Korrigieren.plan(Korrektur("f", "u", "Hilde Oma", listOf(b(5, "", "Eva Oma", "", "geschwister"))), geschwister))
        assertEquals(Pair(emptyList<Schritt>(), emptyList<Int>()), plan(b(6, "", "Eva Oma", "", "patenkind"), b(7, "", "", "", "")))
    }

    /**
     * Relations v3 (owner 2026-11-29): Homes' word is a row of its own (TYPE_CUSTOM + LABEL) for every role
     * Android has no type for, a modifier and the person's own words — „Frau meines Cousins“ on Sandra's card
     * (decision 9, the relation to the person, art andere); a former partner keeps the old kind's row; written
     * once, a second time nothing; without a label a built-in kind keeps Android's type.
     */
    @Test
    fun aRelationsLabelIsARowOfItsOwn() {
        fun b(nr: Int, nachher: String, art: String, label: String) = Korrektur.Aenderung(nr, "beziehung", "", nachher, nachherArt = art, nachherLabel = label)
        fun neu(name: String, label: String) = Schritt.Neu(10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to name, Relation.TYPE to Relation.TYPE_CUSTOM, Relation.LABEL to label))
        fun plan(z: List<Zeile>, vararg x: Korrektur.Aenderung) = Korrigieren.plan(Korrektur("f", "u", "Sandra Roth", x.toList()), z)
        assertEquals(listOf(neu("Anna Berg", "Partner/in von Thomas (Cousin/e)")), plan(zeilen, b(0, "Anna Berg", "andere", "Partner/in von Thomas (Cousin/e)")).first)
        assertEquals(listOf(neu("Peter Roth", "Ex-Partner/in")), plan(zeilen, b(1, "Peter Roth", "expartner", "Ex-Partner/in")).first)
        assertEquals(listOf(neu("Lisa Roth", "Kind · Patenkind")), plan(zeilen, b(2, "Lisa Roth", "kind", "Kind · Patenkind")).first)
        assertEquals(listOf(neu("Jan Roth", "Patenkind")), plan(zeilen, b(3, "Jan Roth", "patenkind", "Patenkind")).first)
        val da = zeilen + Zeile(9, 10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Anna Berg", Relation.TYPE to Relation.TYPE_CUSTOM.toString(), Relation.LABEL to "Partner/in von Thomas (Cousin/e)"))
        assertEquals(Pair(emptyList<Schritt>(), listOf(4)), plan(da, b(4, "Anna Berg", "andere", "Partner/in von Thomas (Cousin/e)")))
        assertEquals(
            listOf(Schritt.Neu(10, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to "Thomas Roth", Relation.TYPE to Relation.TYPE_PARTNER, Relation.LABEL to null))),
            plan(zeilen, b(5, "Thomas Roth", "partner", "")).first,
        )
        assertEquals(Pair(emptyList<Schritt>(), emptyList<Int>()), plan(zeilen, b(6, "Anna Berg", "andere", ""))) // the person's words without words: nothing
    }

    /** The other way: the phone's main number and e-mail go to Homes' mirror as TYPE=PREF. */
    @Test
    fun theMainOnesGoToHomesAsPref() {
        val c = MatrixCursor(arrayOf(ContactsContract.Data.MIMETYPE, "data1", "data2", ContactsContract.Data.IS_SUPER_PRIMARY))
        c.addRow(arrayOf<Any?>(Phone.CONTENT_ITEM_TYPE, "0171 1", Phone.TYPE_MOBILE, 1))
        c.addRow(arrayOf<Any?>(Phone.CONTENT_ITEM_TYPE, "0711 2", Phone.TYPE_HOME, 0))
        c.addRow(arrayOf<Any?>(Email.CONTENT_ITEM_TYPE, "a@b.de", Email.TYPE_WORK, 1))
        var k = Kontakt(uid = "u")
        while (c.moveToNext()) k = HandyKontakte.dazu(k, c)
        val text = Vcard.karte(k)
        assertTrue(text, text.contains("TEL;TYPE=CELL,VOICE,PREF:0171 1\r\n"))
        assertTrue(text, text.contains("TEL;TYPE=HOME,VOICE:0711 2\r\n"))
        assertTrue(text, text.contains("EMAIL;TYPE=INTERNET,WORK,PREF:a@b.de\r\n"))
    }

    @Test
    fun theReplyCarriesTheMainOneAndThePhoto() {
        val out = SicherungClient.korrekturenAus(
            200,
            """{"korrekturen":[{"id":"a","uid":"u","name":"N","aenderungen":[{"nr":0,"art":"foto","bild":"/9j/"},{"nr":1,"art":"telefon","vorher":"1","nachher":"1","vorher_haupt":true}]}]}""",
        )
        assertEquals(listOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte()), out[0].aenderungen[0].bild?.toList())
        assertTrue(out[0].aenderungen[1].vorherHaupt && !out[0].aenderungen[1].nachherHaupt)
    }

    // --- the run, against a Homes that serves one correction ----------------------

    private val server = MockWebServer()
    private val erledigt = ArrayList<Pair<String, String>>()

    @After
    fun zu() = server.shutdown()

    private fun homes(antwort: String) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/napi/kontakte/korrekturen" -> MockResponse().setBody(antwort)
                    request.method == "POST" && path.startsWith("/napi/kontakte/korrekturen/") -> {
                        synchronized(erledigt) { erledigt += path.substringAfterLast('/') to request.body.readUtf8() }
                        MockResponse().setBody("""{"ok":true}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    private class Buch(val zeilen: Map<String, List<Zeile>>, val namen: Set<String> = emptySet(), val karten: Map<String, String> = emptyMap()) : Kontaktbuch {
        val geschrieben = ArrayList<List<Schritt>>()
        override fun zeilen(uid: String, name: String) = zeilen[uid]
        override fun neu(name: String) = if (name in namen) null else listOf(Zeile(-1, Korrigieren.NEU, "", emptyMap()))
        override fun schreiben(schritte: List<Schritt>) { geschrieben += schritte }
        override fun karte(uid: String) = karten[uid]
    }

    private val frisch = ArrayList<Pair<String, String>>()

    /** A Homes that serves [antwort] and checks each correction fresh: [geprueft] by its id the answer of `…/frisch` (code to body). */
    private fun homesFrisch(antwort: String, geprueft: Map<String, Pair<Int, String>>) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/napi/kontakte/korrekturen" -> MockResponse().setBody(antwort)
                    request.method == "POST" && path.endsWith("/frisch") -> {
                        val id = path.removeSuffix("/frisch").substringAfterLast('/')
                        synchronized(frisch) { frisch += id to request.body.readUtf8() }
                        val (code, body) = geprueft.getValue(id)
                        MockResponse().setResponseCode(code).setBody(body)
                    }
                    request.method == "POST" && path.startsWith("/napi/kontakte/korrekturen/") -> {
                        synchronized(erledigt) { erledigt += path.substringAfterLast('/') to request.body.readUtf8() }
                        MockResponse().setBody("""{"ok":true}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    /**
     * Owner 2026-12-01 (frisch vor dem Schreiben): before a correction is written the contact's card as the phone has it
     * goes to Homes, and only what Homes answers is still right is written; the rest waits on Homes' page. Nothing left,
     * or nothing waits (404): nothing written, nothing said. Homes not reached: nothing written, the run says so.
     */
    @Test
    fun ersteFrischDannGeschrieben() {
        val tel = """{"nr":1,"art":"telefon","vorher":"0711 445566","nachher":"0711 445577","vorher_art":"privat","nachher_art":"privat"}"""
        val name = """{"nr":0,"art":"name","vorher":"Hilde Oma","nachher":"Hilde Huber","vorher_teile":{"vorname":"Hilde","nachname":"Oma"},"nachher_teile":{"vorname":"Hilde","nachname":"Huber"}}"""
        homesFrisch(
            """{"korrekturen":[{"id":"f1","uid":"lookup.1","name":"Hilde Oma","aenderungen":[$name,$tel]},""" +
                """{"id":"f2","uid":"lookup.1","name":"Hilde Oma","aenderungen":[$tel]},{"id":"f3","uid":"lookup.1","name":"Hilde Oma","aenderungen":[$tel]}]}""",
            mapOf(
                "f1" to (200 to """{"korrektur":{"id":"f1","uid":"lookup.1","name":"Hilde Oma","aenderungen":[$tel]}}"""),
                "f2" to (404 to """{"fehler":"Diese Korrektur wartet nicht mehr auf das Handy."}"""),
                "f3" to (200 to """{"korrektur":{"id":"f3","uid":"lookup.1","name":"Hilde Oma","aenderungen":[]}}"""),
            ),
        )
        val c = SicherungClient(server.url("/").toString().trimEnd('/'), "homes_device_t", OkHttpClient())
        val buch = Buch(mapOf("lookup.1" to zeilen), karten = mapOf("lookup.1" to "BEGIN:VCARD\r\nUID:lookup.1\r\nEND:VCARD\r\n"))
        assertEquals(Lauf.Ergebnis.FERTIG, KorrekturenLauf(c, buch).laufen())
        assertEquals(listOf("f1", "f2", "f3"), frisch.map { it.first })
        assertEquals("BEGIN:VCARD\r\nUID:lookup.1\r\nEND:VCARD\r\n", JSONObject(frisch[0].second).getString("karte"))
        assertEquals("only the number, Homes' answer", listOf(listOf(Schritt.Aendern(2, mapOf(Phone.NUMBER to "0711 445577")))), buch.geschrieben)
        assertEquals(listOf("f1"), erledigt.map { it.first })
        assertEquals("[1]", JSONObject(erledigt[0].second).getJSONArray("geschrieben").toString())
    }

    @Test
    fun frischNichtErreichtNichtsGeschrieben() {
        homesFrisch(
            """{"korrekturen":[{"id":"f1","uid":"lookup.1","name":"Hilde Oma","aenderungen":[{"nr":1,"art":"mail","nachher":"h@example.org"}]}]}""",
            mapOf("f1" to (503 to """{"fehler":"Die Box antwortet gerade nicht."}""")),
        )
        val c = SicherungClient(server.url("/").toString().trimEnd('/'), "homes_device_t", OkHttpClient())
        val buch = Buch(mapOf("lookup.1" to zeilen), karten = mapOf("lookup.1" to "BEGIN:VCARD\r\nUID:lookup.1\r\nEND:VCARD\r\n"))
        assertEquals(Lauf.Ergebnis.UNERREICHBAR, KorrekturenLauf(c, buch).laufen())
        assertTrue(buch.geschrieben.isEmpty() && erledigt.isEmpty())
    }

    /**
     * A new contact Homes asks for (owner 2026-11-09, a person newly named in Immich): one
     * raw contact made with its name row (first, last and display name in one) and its
     * photo, every change said written; one the phone has by that name already is said
     * written with nothing written, so a report that did not arrive makes no second.
     */
    @Test
    fun aNewContactIsMadeOnceWithItsNameAndFace() {
        val bild = byteArrayOf(-1, -40)
        homes(
            """{"korrekturen":[{"id":"n1","uid":"","name":"Yvonne Huber","aenderungen":[{"nr":0,"art":"name","nachher":"Yvonne Huber","vorher_teile":{},""" +
                """"nachher_teile":{"vorname":"Yvonne","nachname":"Huber"}},{"nr":2,"art":"foto","bild":"/9g="}]},""" +
                """{"id":"n2","uid":"","name":"Lia","aenderungen":[{"nr":0,"art":"name","nachher":"Lia","vorher_teile":{},"nachher_teile":{"vorname":"Lia"}}]}]}""",
        )
        val c = SicherungClient(server.url("/").toString().trimEnd('/'), "homes_device_t", OkHttpClient())
        val buch = Buch(emptyMap(), namen = setOf("Lia"))
        assertEquals(Lauf.Ergebnis.FERTIG, KorrekturenLauf(c, buch).laufen())
        assertEquals(1, buch.geschrieben.size)
        val (name, foto) = buch.geschrieben[0]
        assertEquals(
            Schritt.Neu(
                Korrigieren.NEU, StructuredName.CONTENT_ITEM_TYPE,
                mapOf(
                    StructuredName.PREFIX to null, StructuredName.GIVEN_NAME to "Yvonne", StructuredName.MIDDLE_NAME to null,
                    StructuredName.FAMILY_NAME to "Huber", StructuredName.SUFFIX to null, StructuredName.DISPLAY_NAME to null,
                ),
            ),
            name,
        )
        assertTrue(foto is Schritt.Neu && foto.roh == Korrigieren.NEU && foto.mime == Photo.CONTENT_ITEM_TYPE && (foto.werte[Photo.PHOTO] as ByteArray).contentEquals(bild))
        assertEquals("n1" to "[0,2]", erledigt[0].first to JSONObject(erledigt[0].second).getJSONArray("geschrieben").toString())
        assertEquals("n2" to "[0]", erledigt[1].first to JSONObject(erledigt[1].second).getJSONArray("geschrieben").toString())
    }

    @Test
    fun theRunWritesWhatWasTakenAndSaysSo() {
        homes(
            """{"korrekturen":[{"id":"f1","uid":"lookup.1","name":"Hilde Oma","aenderungen":[{"nr":1,"art":"telefon","vorher":"0711 445566","nachher":"0711 445577","vorher_art":"privat","nachher_art":"privat"}]},""" +
                """{"id":"f2","uid":"nicht-da","name":"Karl","aenderungen":[{"nr":0,"art":"name","vorher":"Karl","nachher":"Carl","vorher_teile":{"vorname":"Karl"},"nachher_teile":{"vorname":"Carl"}}]}]}""",
        )
        val c = SicherungClient(server.url("/").toString().trimEnd('/'), "homes_device_t", OkHttpClient())
        assertEquals(2, c.korrekturen().size)
        val buch = Buch(mapOf("lookup.1" to zeilen))
        assertEquals(Lauf.Ergebnis.FERTIG, KorrekturenLauf(c, buch).laufen())
        assertEquals(listOf(listOf(Schritt.Aendern(2, mapOf(Phone.NUMBER to "0711 445577")))), buch.geschrieben) // the kind unchanged: the phone's own TYPE stays
        assertEquals("f1", erledigt[0].first)
        assertEquals("[1]", JSONObject(erledigt[0].second).getJSONArray("geschrieben").toString())
        assertEquals("f2", erledigt[1].first) // not on the phone: nothing written, said so
        assertEquals("[]", JSONObject(erledigt[1].second).getJSONArray("geschrieben").toString())
    }

    /**
     * „Was teilen?“'s „In meine Kontakte“ (owner feedback 2026-11-28): one correction, as `POST
     * /napi/teilen/{id}/uebernehmen` hands it over, written and reported on its own, nothing fetched.
     */
    @Test
    fun oneCorrectionIsWrittenAndReportedOnItsOwn() {
        homes("""{"korrekturen":[]}""")
        val k = SicherungClient.korrekturAus(
            JSONObject("""{"id":"t1","uid":"lookup.1","name":"Hilde Oma","aenderungen":[{"nr":3,"art":"mail","vorher":"","nachher":"hilde@neu.example","nachher_art":"privat"}]}"""),
        )!!
        val c = SicherungClient(server.url("/").toString().trimEnd('/'), "homes_device_t", OkHttpClient())
        val buch = Buch(mapOf("lookup.1" to zeilen))
        assertEquals(listOf(3), KorrekturenLauf(c, buch).eine(k))
        assertEquals(1, buch.geschrieben.size)
        assertTrue(buch.geschrieben[0].single() is Schritt.Neu)
        assertEquals("t1" to "[3]", erledigt.single().first to JSONObject(erledigt.single().second).getJSONArray("geschrieben").toString())
    }

    @Test
    fun aMalformedReplyIsNoCorrection() {
        val out = SicherungClient.korrekturenAus(200, """{"korrekturen":[{"id":"","uid":"x","aenderungen":[]},{"id":"a","uid":"u","name":"N","aenderungen":[{"art":"mail"},{"nr":2,"art":"adresse","vorher_adresse":{"strasse":"S","plz":"1","ort":"O","land":"L"}}]}]}""")
        assertEquals(1, out.size)
        assertEquals(listOf(2), out[0].aenderungen.map { it.nr })
        assertEquals(Korrektur.Anschrift("S", "1", "O", "L"), out[0].aenderungen[0].vorherAdresse)
    }
}
