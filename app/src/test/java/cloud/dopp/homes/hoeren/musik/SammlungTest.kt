package cloud.dopp.homes.hoeren.musik

import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The collection on the phone: found, sorted, and what was done without a net sent later, once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SammlungTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun voll() = Sammlung(tmp.root).apply { vonHomes(JSONObject(LISTE), "\"a\"") }

    @Test
    fun aWordFindsSongsBandsAndAlbumsWithoutAccents() {
        val t = voll().suchen("bjorn")
        assertEquals(listOf("The Björns"), t.baender)
        assertEquals(listOf("Nordlicht"), t.alben.map { it.name })
        assertEquals(listOf("l2", "l1"), t.lieder.map { it.id }) // the one heard more
        assertEquals(listOf("l1"), voll().suchen("björn eis").lieder.map { it.id })
        assertTrue(voll().suchen(" ").lieder.isEmpty())
    }

    @Test
    fun albumsAreInTheirOrderAndArticlesDoNotSort() {
        val s = voll()
        assertEquals(listOf("l2", "l1"), s.album("a1")!!.lieder.map { it.id })
        assertEquals(listOf("The Björns", "Cello"), s.baender())
        assertEquals(listOf("a2", "a1"), s.zuletzt(3).map { it.id })
        s.gehoert("l1", 900)
        assertEquals("a1", s.zuletzt(3).first().id)
    }

    @Test
    fun theListAndWhatWasDoneSurviveTheAppsEnd() {
        voll().run {
            mitHerz("l1", true)
            gehoert("l1", 5)
        }
        val wieder = Sammlung(tmp.root)
        assertEquals(3, wieder.lieder.size)
        assertEquals("\"a\"", wieder.marke)
        assertTrue(wieder.herz("l1"))
        assertEquals(listOf("l1" to 5L), wieder.gehoertOffen())
        assertEquals("p1", wieder.playlist(wieder.mix)!!.id)
    }

    @Test
    fun withoutANetItIsKeptAndSentLaterOnce() {
        val s = voll()
        s.mitHerz("l1", true)
        s.gehoert("l1", 5)
        s.gehoert("l2", 6)
        MockWebServer().use { homes ->
            val c = MusikClient(homes.url("/").toString(), "t")
            homes.enqueue(MockResponse().setResponseCode(502))
            assertFalse(c.nachreichen(s))
            assertEquals(mapOf("l1" to true), s.herzenOffen())
            homes.enqueue(MockResponse().setBody("""{"ok":true}"""))
            homes.enqueue(MockResponse().setBody("""{"genommen":1}"""))
            homes.enqueue(MockResponse().setBody("""{"genommen":1}"""))
            assertTrue(c.nachreichen(s))
            assertTrue(s.herzenOffen().isEmpty() && s.gehoertOffen().isEmpty())
            assertTrue(s.herz("l1"))
            repeat(2) { homes.takeRequest() }
            assertEquals("""{"lieder":[{"id":"l1","am_ms":5},{"id":"l2","am_ms":6}]}""", homes.takeRequest().body.readUtf8())
        }
    }

    @Test
    fun onlyAChangedListIsTakenAndARefusalLeavesTheOldOne() {
        val s = voll()
        MockWebServer().use { homes ->
            val c = MusikClient(homes.url("/").toString(), "t")
            homes.enqueue(MockResponse().setResponseCode(304))
            assertTrue(c.holen(s) is Antwort.Ok)
            assertEquals("\"a\"", homes.takeRequest().getHeader("If-None-Match"))
            homes.enqueue(MockResponse().setResponseCode(502).setBody("""{"fehler":"Die Musik antwortet nicht."}"""))
            assertTrue(c.holen(s) is Antwort.Nein)
            assertEquals(3, s.lieder.size)
            homes.enqueue(MockResponse().setHeader("ETag", "\"b\"").setBody("""{"lieder":[],"playlists":[]}"""))
            assertTrue(c.holen(s) is Antwort.Ok)
            assertEquals("\"b\"", s.marke)
            assertTrue(s.lieder.isEmpty())
            assertNull(s.mix)
        }
    }

    private companion object {
        const val LISTE = """{"lieder":[
            {"id":"l1","titel":"Eis","von":"The Björns","band":"The Björns","album":"Nordlicht","album_id":"a1","nr":2,"jahr":2001,"dauer":200,"mal":1,"zuletzt_ms":100},
            {"id":"l2","titel":"Schnee","von":"The Björns","band":"The Björns","album":"Nordlicht","album_id":"a1","nr":1,"jahr":2001,"dauer":180,"mal":4},
            {"id":"l3","titel":"Bogen","von":"Cello","band":"Cello","album":"Saiten","album_id":"a2","nr":1,"dauer":90,"zuletzt_ms":300,"herz":true}],
            "herz_alben":["a2"],"playlists":[{"id":"p1","name":"Homes: Dein Mix","lieder":["l3","l1"],"eigen":true}],"mix":"p1"}"""
    }
}
