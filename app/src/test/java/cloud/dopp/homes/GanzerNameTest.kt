package cloud.dopp.homes

import android.content.OperationApplicationException
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.GanzerName
import cloud.dopp.homes.sicherung.Kontaktbuch
import cloud.dopp.homes.sicherung.KorrekturenLauf
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Zeile
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A name is one unit (field bug 2026-11-30: „Björn Würfel“ → „Björn“ written, „Siebrands)“ → „Würfel geb.
 * Siebrands“ refused, the contact „Björn Siebrands)“). Why the tests before did not see it: each built the
 * contact's rows and the correction's „before“ from the same strings, and the per-field writer checked each
 * field on its own; nothing held a phone whose name row differs from what Homes knows. Here: the golden
 * vectors both sides hold to (`src/test/resources/namen.json`, a copy of mdopp/homes
 * `internal/kontaktantwort/testdata/namen.json`), all or none, and what the phone says instead. Their phone rows
 * are what Android's provider stored, measured (`src/test/resources/android-split.json`, a copy of homes'
 * `testdata/android-split.json`, from `LiveE2ENamenMessung`); the real contacts provider is e2e's (`LiveE2EName`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GanzerNameTest {

    private fun name(o: JSONObject?): Korrektur.Name? = o?.let {
        Korrektur.Name(it.getString("vorname"), it.getString("nachname"), if (it.has("zusatz")) it.getString("zusatz") else null, it.optString("anzeige"))
    }

    private fun zeile(o: JSONObject): Zeile {
        val given = o.getString("vorname")
        val middle = o.getString("weitere")
        val family = o.getString("nachname")
        val zusatz = o.getString("zusatz")
        return Zeile(
            1, 10, StructuredName.CONTENT_ITEM_TYPE,
            mapOf(StructuredName.GIVEN_NAME to given, StructuredName.MIDDLE_NAME to middle, StructuredName.FAMILY_NAME to family, StructuredName.SUFFIX to zusatz),
        )
    }

    /** The measured row [ref] names in android-split.json: "<shape>", or "<shape>@<n>" after its n-th write; stored alike on every Android. */
    private fun gemessen(formen: JSONObject, was: String, ref: String): Zeile {
        val f = formen.optJSONObject(ref.substringBefore('@')) ?: error("$was: the phone row $ref is not measured")
        val (z, gleich) = if ('@' in ref) {
            val n = f.getJSONArray("zeilen").getJSONObject(ref.substringAfter('@').toInt())
            n.getJSONObject("zeile") to n.getBoolean("ueberall_gleich")
        } else {
            f.getJSONObject("zeile") to f.getBoolean("zeile_ueberall_gleich")
        }
        assertTrue("$was: $ref stored alike on every Android measured", gleich)
        return zeile(z)
    }

    /** [z] after [s]: its columns written over. */
    private fun nach(z: Zeile, s: Schritt): Zeile = when (s) {
        is Schritt.Aendern -> z.copy(werte = z.werte + s.werte.mapValues { (_, v) -> v?.toString() })
        is Schritt.Neu -> Zeile(1, s.roh, s.mime, s.werte.mapValues { (_, v) -> v?.toString() })
        is Schritt.Weg -> error("a name row taken away")
    }

    @Test
    fun theGoldenVectors() {
        val text = javaClass.classLoader!!.getResourceAsStream("namen.json")!!.bufferedReader().use { it.readText() }
        val faelle = JSONObject(text).getJSONArray("faelle")
        // the phone's rows are measured, not written here: android-split.json (LiveE2ENamenMessung, homes Namen-Entwurf PR 0)
        val gemessen = JSONObject(javaClass.classLoader!!.getResourceAsStream("android-split.json")!!.bufferedReader().use { it.readText() }).getJSONObject("formen")
        assertTrue("only ${faelle.length()} cases", faelle.length() >= 10)
        for (i in 0 until faelle.length()) {
            val g = faelle.getJSONObject(i)
            val was = g.getString("was")
            val row = g.optString("telefon").ifEmpty { null }?.let { ref -> gemessen(gemessen, was, ref) }
            val zeilen = listOfNotNull(row).ifEmpty { listOf(Zeile(-1, 10, "", emptyMap())) }
            val a = Korrektur.Aenderung(
                0, GanzerName.ART, "", "", vorherName = name(g.getJSONObject("vorher")), nachherName = name(g.getJSONObject("nachher")),
                erzwingen = g.optBoolean("erzwingen"),
            )
            val k = Korrektur("g$i", "u", "", listOf(a))
            val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
            assertEquals(was, g.getBoolean("geschrieben"), geschrieben == listOf(0))
            if (!g.getBoolean("geschrieben")) {
                assertTrue("$was: writes $schritte", schritte.isEmpty())
                assertEquals(was, name(g.getJSONObject("am_handy")), Korrigieren.abweichend(k, zeilen)[0])
                continue
            }
            assertNull("$was: said different", Korrigieren.abweichend(k, zeilen)[0])
            val danach = schritte.fold(row ?: Zeile(1, 10, "", emptyMap())) { z, s -> nach(z, s) }
            assertEquals(was, name(g.getJSONObject("danach")), GanzerName.von(danach))
            if (schritte.isNotEmpty()) {
                assertEquals(was, g.getJSONObject("danach").getString("anzeige"), danach.wert(StructuredName.DISPLAY_NAME))
                assertEquals("$was: the middle name folded in", "", danach.wert(StructuredName.MIDDLE_NAME))
            }
        }
    }

    /** The field bug's own shape: the per-field writer of before wrote the first name and refused the last; the whole name writes neither. */
    @Test
    fun theFieldBugWritesNothingNotHalf() {
        val row = Zeile(
            1, 10, StructuredName.CONTENT_ITEM_TYPE,
            mapOf(StructuredName.GIVEN_NAME to "Björn", StructuredName.MIDDLE_NAME to "Würfel", StructuredName.FAMILY_NAME to "(Siebrands)"),
        )
        fun a(nr: Int, art: String, vorher: String, nachher: String) = Korrektur.Aenderung(nr, art, vorher, nachher)
        val alt = Korrigieren.plan(Korrektur("f", "u", "", listOf(a(0, "vorname", "Björn Würfel", "Björn"), a(1, "nachname", "Siebrands)", "Würfel geb. Siebrands"))), listOf(row))
        assertEquals("the old per-field changes: the first name said written, the last refused — half", listOf(0), alt.second)
        val ganz = Korrektur.Aenderung(
            0, GanzerName.ART, "", "",
            vorherName = Korrektur.Name("Björn Würfel", "Siebrands)", null), nachherName = Korrektur.Name("Björn", "Würfel geb. Siebrands", null),
        )
        val k = Korrektur("f", "u", "", listOf(ganz))
        assertEquals(Pair(emptyList<Schritt>(), emptyList<Int>()), Korrigieren.plan(k, listOf(row)))
        assertEquals(mapOf(0 to Korrektur.Name("Björn Würfel", "(Siebrands)", "", "Björn Würfel (Siebrands)")), Korrigieren.abweichend(k, listOf(row)))
        val trotzdem = Korrigieren.plan(Korrektur("f", "u", "", listOf(ganz.copy(erzwingen = true))), listOf(row))
        assertEquals(listOf(0), trotzdem.second)
        assertEquals(
            Schritt.Aendern(
                1,
                mapOf(
                    StructuredName.GIVEN_NAME to "Björn", StructuredName.MIDDLE_NAME to null, StructuredName.FAMILY_NAME to "Würfel geb. Siebrands",
                    StructuredName.SUFFIX to null, StructuredName.DISPLAY_NAME to "Björn Würfel geb. Siebrands",
                ),
            ),
            trotzdem.first.single(),
        )
    }

    /** A contact with two writable name rows (two accounts): both written in the one batch, the first one checked. */
    @Test
    fun everyNameRowInOneBatch() {
        val zeilen = listOf(
            Zeile(5, 11, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "B", StructuredName.FAMILY_NAME to "W")),
            Zeile(2, 10, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "Björn", StructuredName.FAMILY_NAME to "Würfel")),
            Zeile(3, 10, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to "0171 1")),
        )
        val a = Korrektur.Aenderung(0, GanzerName.ART, "", "", vorherName = Korrektur.Name("Björn", "Würfel", null), nachherName = Korrektur.Name("Björn", "Würfel geb. Siebrands", null))
        val (schritte, geschrieben) = Korrigieren.plan(Korrektur("f", "u", "", listOf(a)), zeilen)
        assertEquals(listOf(0), geschrieben)
        assertEquals(listOf(2L, 5L), schritte.map { (it as Schritt.Aendern).zeile })
    }

    private val server = MockWebServer()
    private val erledigt = ArrayList<Pair<String, String>>()

    @After
    fun zu() = server.shutdown()

    /** The phone refusing the batch (a row went meanwhile) is reported as nothing written; a name it has another of, with that name. */
    @Test
    fun aRefusedBatchIsNothingWrittenAndADifferentNameIsSaid() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(erledigt) { erledigt += request.path.orEmpty().substringAfterLast('/') to request.body.readUtf8() }
                return MockResponse().setBody("""{"ok":true}""")
            }
        }
        val c = SicherungClient(server.url("/").toString().trimEnd('/'), "homes_device_t", OkHttpClient())
        val row = Zeile(1, 10, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "Björn", StructuredName.FAMILY_NAME to "(Siebrands)"))
        val buch = object : Kontaktbuch {
            override fun zeilen(uid: String, name: String) = listOf(row, Zeile(3, 10, Phone.CONTENT_ITEM_TYPE, mapOf(Phone.NUMBER to "0171 1")))
            override fun neu(name: String): List<Zeile>? = null
            override fun schreiben(schritte: List<Schritt>) { throw OperationApplicationException("a row went") }
        }
        val name = Korrektur.Aenderung(0, GanzerName.ART, "", "", vorherName = Korrektur.Name("Björn", "Siebrands)", null), nachherName = Korrektur.Name("Björn", "Würfel", null))
        val tel = Korrektur.Aenderung(1, "telefon", "0171 1", "0171 2")
        assertEquals(emptyList<Int>(), KorrekturenLauf(c, buch).eine(Korrektur("k1", "u", "Björn", listOf(name, tel))))
        val body = JSONObject(erledigt.single().second)
        assertEquals("[]", body.getJSONArray("geschrieben").toString())
        val ab = body.getJSONArray("abweichend").getJSONObject(0)
        assertEquals(0, ab.getInt("nr"))
        assertEquals("(Siebrands)", ab.getJSONObject("name").getString("nachname"))
        assertEquals("Björn (Siebrands)", ab.getJSONObject("name").getString("anzeige"))
    }

    /** NFC: a name decomposed on one side and composed on the other is one name; spaces do not count. */
    @Test
    fun formIsNfcTrimmedSingleSpaced() {
        assertEquals("Björn Müller", GanzerName.form("  Björn   Müller "))
        assertEquals("Anna-Lena", GanzerName.form("Anna-Lena"))
    }
}
