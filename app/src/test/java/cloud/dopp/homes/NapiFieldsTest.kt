package cloud.dopp.homes

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The `/napi` fields Homes added for the app (#178, mdopp/homes#30):
 *
 * - no SVG library, no SVG code (the app draws its own icon only); the one exception is an Auftrag's
 *   attachment (laib ADR 0038 §4: a Werkstatt diagram), drawn by an offline WebView in auftraege/Bild.kt;
 * - every card with an id names its own page on Homes (`page`): a
 *   start-screen device opens base + page, a card without one opens
 *   `/start`, and only a path on Homes is ever opened;
 * - the watch names entities only: no active widget asks for `active_set`
 *   any more (owner, 2026-11-02);
 *
 * Written before the code (red first): new names are reached through [Reach].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NapiFieldsTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private val pages = "cloud.dopp.homes.widget.HomesPages"

    @Before
    fun paired() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_T1")
    }

    @After
    fun unpair() {
        ServerStore.clear(ctx())
        Assistent.clear(ctx())
    }

    /** No SVG is left: not the library, not a path, not a parser; an Auftrag's attachment is shown as it came (Bild.kt). */
    @Test
    fun noSvgIsLeft() {
        val gradle = File(RepoFiles.root, "app/build.gradle").readText()
        assertFalse("androidsvg is still a dependency", gradle.contains("androidsvg"))
        val bild = "app/src/main/java/cloud/dopp/homes/auftraege/Bild.kt"
        val svg = RepoFiles.mainKotlin().filter { RepoFiles.relative(it) != bild }.filter { f ->
            f.readLines().any { NapiContractTest.code(it).contains("svg", ignoreCase = true) }
        }.map { RepoFiles.relative(it) }
        assertTrue("SVG in the code: $svg", svg.isEmpty())
    }

    // --- pages: only a path on Homes --------------------------------------------

    @Test
    fun aPageIsAPathOnHomesAndNothingElse() {
        listOf(
            "/raeume/light.kueche", "/kalender/erinnerung/abc-123", "/kontakte/u%201",
            "/dokumente/42", "/notizen/einkauf/liste.md", "/notizen/Notiz:%20Mai.md",
        ).forEach { assertEquals(it, Reach.call(pages, "page", it)) }
        assertEquals("trimmed", "/raeume/light.k", Reach.call(pages, "page", " /raeume/light.k "))
        listOf(
            null, "", " ", "raeume/light.k", "https://evil.example/x", "http://homes.example/raeume/x",
            "//evil.example/x", "/\\evil.example", "/raeume/../box", "/raeume/a b", "/raeume/a\tb",
            "/raeume/a\nb", "javascript:alert(1)", "\u0000/raeume",
        ).forEach { assertNull("taken: $it", Reach.call(pages, "page", it)) }
    }

    @Test
    fun anItemWithoutAPageOpensStart() {
        assertEquals("/raeume/light.k", Reach.call(pages, "item", "/raeume/light.k"))
        assertEquals("/start", Reach.call(pages, "item", null))
        assertEquals("/start", Reach.call(pages, "item", "https://evil.example/x"))
    }

    // --- the card's page ---------------------------------------------------------

    private fun card(page: String?) = ApiClient.parseCardJson(
        JSONObject("""{"entity_id":"light.k","name":"Küche","domain":"light","state":"on","text":"an","wort":"an"}""")
            .apply { page?.let { put("page", it) } },
    )

    @Test
    fun aCardCarriesItsPage() {
        assertEquals("/raeume/light.k", Reach.get(card("/raeume/light.k"), "page"))
        assertNull(Reach.get(card(null), "page"))
    }

    // --- the watch: entities only ------------------------------------------------

    @Test
    fun theWatchNamesEntitiesAndAsksForJetztFrames() {
        assertEquals("""{"entity_ids":["sensor.pv"],"jetzt":true,"laeuft":true}""", ApiClient.watchBody(listOf("sensor.pv")).toString())
        assertEquals(listOf("entity_ids", "jetzt", "laeuft"), Napi.WATCH.body)
    }
}
