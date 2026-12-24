package cloud.dopp.homes

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.ApiClient.Merken
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.Bilder
import cloud.dopp.homes.ui.ShareActivity
import cloud.dopp.homes.widget.DeviceWidgetProvider
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The owner, 2026-11-27: „Widget für Notizen brauche ich nicht mehr! Widget
 * für Dokumente … Kann ganz weg.“ — and on 2026-11-28 the tool widget with them. And „Wenn ich Rezepte mit der App
 * teile …“: a shared recipe says so and opens on Homes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AusgebautRezepteTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()

    @Before
    fun gekoppelt() {
        server.start()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit()
            .putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
    }

    @After
    fun zu() {
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
        TokenStore.clear(ctx)
        runCatching { server.shutdown() }
    }

    // --- the widgets that went ------------------------------------------------------------

    /**
     * The owner, 2026-11-28: „Ein leeres Widget kann weg.“ — the tool widget is gone
     * altogether: the device widget and „Podcasts“ (he asked for it on 2026-12-24) are the providers the app declares. „Zuhause“, a widget for an evening, is an icon (owner 2026-12-22).
     */
    @Test
    fun onlyTheWidgetsHeAskedFor() {
        val update = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(ctx.packageName)
        val providers = ctx.packageManager.queryBroadcastReceivers(update, 0).map { it.activityInfo.name }
        assertEquals(setOf(DeviceWidgetProvider::class.java.name, cloud.dopp.homes.hoeren.player.HoerenWidget::class.java.name), providers.toSet())
    }

    // --- recipes --------------------------------------------------------------------------

    @Test
    fun theRecipesHaveTheirOwnPicture() {
        assertTrue(Bilder.fuer("rezepte") != Bilder.fuer("unbekannt"))
    }

    private val base get() = server.url("/").toString().trimEnd('/')
    private val host get() = server.url("/").host

    @Test
    fun aSharedRecipeSaysSoAndOpensOnHomes() {
        val r = ApiClient.merkenOutcome(
            200,
            """{"titel":"Kürbissuppe","art":"rezept","kurz":"Rezept gemerkt: Kürbissuppe, 2 Zutaten.","schon":false,"notiz":"https://$host/rezepte/kuerbissuppe"}""",
        ) as Merken.Kept
        val g = ShareActivity.gemerkt(ctx, r, base)
        assertEquals("„Kürbissuppe“ als Rezept gemerkt", g.titel)
        assertEquals("Rezept gemerkt: Kürbissuppe, 2 Zutaten.", g.text)
        assertEquals("https://$host/rezepte/kuerbissuppe", g.link)
        assertEquals("Ansehen", ctx.getString(g.knopf))
    }

    @Test
    fun anyOtherNoteIsSaidAsBefore() {
        val r = ApiClient.merkenOutcome(
            200, """{"titel":"Ein Artikel","art":"link","kurz":"Gemerkt: Ein Artikel.","notiz":"https://$host/notizen/artikel.md"}""",
        ) as Merken.Kept
        val g = ShareActivity.gemerkt(ctx, r, base)
        assertEquals("Gemerkt", g.titel)
        assertEquals("Notiz öffnen", ctx.getString(g.knopf))
    }

    @Test
    fun aLinkOffThePairedHomesIsNotOffered() {
        val r = ApiClient.merkenOutcome(
            200, """{"titel":"Kürbissuppe","art":"rezept","kurz":"x","notiz":"https://evil.example/rezepte/x"}""",
        ) as Merken.Kept
        assertNull(ShareActivity.gemerkt(ctx, r, base).link)
        assertNull("unpaired: no link", ShareActivity.gemerkt(ctx, r, null).link)
    }
}
