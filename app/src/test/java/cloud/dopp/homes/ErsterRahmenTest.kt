package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.ausloeser.AusloeserActivity
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.ui.StandortActivity
import cloud.dopp.homes.ui.ZurueckholenActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The first frame of every screen that asks Homes on open (the owner, 2026-12-07: „In der App auf Skills klicken
 * dauert fast 10 Sekunden … Stell sicher dass das UI responsive ist!“): against a Homes that answers only after
 * [LANGSAM_MS], each shows its content (what it kept from last time) or a line that says it asks, within [ERST_MS]
 * — never a blank screen while the network is slow. Where something is kept, Homes' answer then draws over it in place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ErsterRahmenTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                Thread.sleep(LANGSAM_MS)
                return when (request.path.orEmpty()) {
                    "/napi/auftraege" -> MockResponse().setBody("""{"karten":[${karte("t_2", "Frische Karte")}]}""")
                    "/napi/skills" -> MockResponse().setBody(SkillsTest.LISTE)
                    else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"nicht hier"}""")
                }
            }
        }
        server.start()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit()
            .putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_ERSTERRAHMEN")
    }

    @After
    fun tearDown() {
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
        TokenStore.clear(ctx)
        ctx.cacheDir.resolve("vorrat").deleteRecursively()
        runCatching { server.shutdown() }
    }

    private fun karte(id: String, titel: String, verlauf: String = "") =
        """{"id":"$id","titel":"$titel","stand":"blockiert","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-07T10:00:00Z"$verlauf}"""

    /** Every visible text of [a]'s window. */
    private fun texte(a: Activity): List<String> {
        val out = mutableListOf<String>()
        fun lauf(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is TextView && !v.text.isNullOrBlank()) out += v.text.toString()
            if (v is ViewGroup) (0 until v.childCount).forEach { lauf(v.getChildAt(it)) }
        }
        lauf(a.window.decorView)
        return out
    }

    /** Waits up to [ms] for [bis] with the main looper running; true when it held in time. */
    private fun binnen(ms: Long, bis: () -> Boolean): Boolean {
        val ende = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < ende) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return true
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return bis()
    }

    private fun zeigt(a: Activity, text: String) = texte(a).any { it.contains(text) }

    private fun <T : Activity> oeffne(k: Class<T>, intent: Intent = Intent(ctx, k)): T = Robolectric.buildActivity(k, intent).setup().get()

    /** Aufträge: the list kept from last time at once, Homes' list over it in place when it answers. */
    @Test
    fun auftraegeZeigenDieListeVomLetztenMalSofort() {
        Vorrat.merke(ctx, AuftraegeClient.VORRAT_LISTE, """{"karten":[${karte("t_1", "Alte Karte")}]}""")
        val a = oeffne(AuftraegeActivity::class.java)
        assertTrue("the kept list within $ERST_MS ms: ${texte(a)}", binnen(ERST_MS) { zeigt(a, "Alte Karte") })
        assertTrue("Homes' list over it: ${texte(a)}", binnen(LANGSAM_MS * 3) { zeigt(a, "Frische Karte") && !zeigt(a, "Alte Karte") })
    }

    /** Aufträge with nothing kept: „Lädt …“ in the first frame, not an empty screen. */
    @Test
    fun auftraegeOhneVorratSagenLaedt() {
        val a = oeffne(AuftraegeActivity::class.java)
        assertTrue(texte(a).toString(), binnen(ERST_MS) { zeigt(a, a.getString(R.string.auftraege_laedt)) })
    }

    /** Skills: the kept list at once on the first tap of the tab; with nothing kept, „Lädt …“. */
    @Test
    fun skillsZeigenDieListeVomLetztenMalSofort() {
        Vorrat.merke(ctx, AuftraegeClient.VORRAT_SKILLS, SkillsTest.LISTE)
        val a = oeffne(AuftraegeActivity::class.java)
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        assertTrue("the kept skills within $ERST_MS ms: ${texte(a)}", binnen(ERST_MS) { zeigt(a, "Versionen") })
    }

    @Test
    fun skillsOhneVorratSagenLaedt() {
        val a = oeffne(AuftraegeActivity::class.java)
        a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
        assertTrue(texte(a).toString(), binnen(ERST_MS) { zeigt(a, a.getString(R.string.auftraege_laedt)) })
    }

    /** A card opened by its link: its chat as kept, at once. */
    @Test
    fun eineKarteZeigtIhrenVerlaufVomLetztenMalSofort() {
        val verlauf = ""","verlauf":[{"id":"l1","von":"arbeiter","name":"Qwen 4","zeit":"2026-12-07T10:01:00Z","text":"Vom letzten Mal.","anhaenge":[]}]"""
        Vorrat.merke(ctx, AuftraegeClient.vorratKarte("t_1"), karte("t_1", "Alte Karte", verlauf))
        val i = Intent(ctx, AuftraegeActivity::class.java).setData(Uri.parse("cloud.dopp.homes://auftrag/t_1"))
        val a = oeffne(AuftraegeActivity::class.java, i)
        assertTrue("the kept chat within $ERST_MS ms: ${texte(a)}", binnen(ERST_MS) { zeigt(a, "Vom letzten Mal.") })
    }

    /** A card tapped in the list: its title and state at once, from the row, while Homes is asked for the chat. */
    @Test
    fun eineKarteAusDerListeZeigtSofortIhrenTitel() {
        Vorrat.merke(ctx, AuftraegeClient.VORRAT_LISTE, """{"karten":[${karte("t_1", "Alte Karte")}]}""")
        val a = oeffne(AuftraegeActivity::class.java)
        assertTrue(binnen(ERST_MS) { zeigt(a, "Alte Karte") })
        a.oeffne("t_1")
        assertTrue("the card's head within $ERST_MS ms: ${texte(a)}", binnen(ERST_MS) { a.findViewById<TextView>(R.id.auftraege_karte_titel)?.text?.contains("Alte Karte") == true })
    }

    /** Auslöser: „Lädt die Tags …“ in the first frame. */
    @Test
    fun ausloeserSagtDassEsDieTagsLaedt() {
        val a = oeffne(AusloeserActivity::class.java)
        assertTrue(texte(a).toString(), binnen(ERST_MS) { zeigt(a, a.getString(R.string.ausloeser_tags_laden)) })
    }

    /** Zurückholen: „Frage die Box, was bereitliegt …“ in the first frame. */
    @Test
    fun zurueckholenSagtDassEsFragt() {
        val a = oeffne(ZurueckholenActivity::class.java)
        assertTrue(texte(a).toString(), binnen(ERST_MS) { zeigt(a, a.getString(R.string.zurueck_laedt)) })
    }

    /** Standort: „Fragt Homes, ob Reitti verbunden ist …“ in the first frame. */
    @Test
    fun standortSagtDassEsFragt() {
        val a = oeffne(StandortActivity::class.java)
        assertTrue(texte(a).toString(), binnen(ERST_MS) { zeigt(a, a.getString(R.string.standort_reitti_laedt)) })
    }

    private companion object {
        const val LANGSAM_MS = 3_000L
        const val ERST_MS = 300L
    }
}
