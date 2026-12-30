package cloud.dopp.homes

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.StartDevices
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.neu.NeueVersion
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * The paired start screen drawn whole, with a favorite of each kind (owner,
 * 2026-11-03: the favorites' fine controls, the live line under the widgets,
 * „Gekoppelt mit …“ beside „Kopplung aufheben“). Drawn into
 * `build/widget-preview/start-<tag>.png` (and `$WIDGET_PREVIEW_DIR`), the tag
 * from `$START_PREVIEW_TAG`, to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class StartPreviewTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "+night")
    fun drawTheStartScreen() = draw(exempt = true, suffix = "")

    /** On a light phone or tablet (owner 2026-12-27). */
    @Test
    @Config(qualifiers = "+notnight")
    fun drawTheStartScreenOnALightPhone() = draw(exempt = true, suffix = "-hell")

    /** The same, the battery exemption missing: the live row asks for „Zulassen“. */
    @Test
    @Config(qualifiers = "+night")
    fun drawTheStartScreenWithoutTheExemption() = draw(exempt = false, suffix = "-ohne-akku")

    /** A newer version is there (owner 2026-12-27): the row below the version, dark and light, as it loads, and when it failed. */
    @Test
    fun drawTheNewVersion() {
        KannStore.neu(ctx(), """{"ok":true,"version":1,"module":[],"app_version":"4.1.47"}""", null)
        org.robolectric.Shadows.shadowOf(ctx().packageManager).getInternalMutablePackageInfo(ctx().packageName).versionName = "4.1.46"
        listOf("da" to null, "laedt" to NeueVersion.Lauf.Laedt(42), "fehler" to NeueVersion.Lauf.Fehler(R.string.neu_kam_nicht), "sperre" to NeueVersion.Lauf.Fehler(R.string.neu_darf_nicht)).forEach { (name, l) ->
            NeueVersion.lauf = l
            draw(exempt = true, suffix = "-neu-$name")
        }
        NeueVersion.lauf = null
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun drawTheNewVersionInLight() = drawTheNewVersion()

    /** An admin's twelve tiles, „Gäste & Displays“ the last (owner 2026-12-28: „Gäste sollten eine eigene Kachel sein“); without the module in the app's list, eleven. */
    @Test
    @Config(qualifiers = "+night")
    fun drawTheTilesOfAnAdmin() {
        val alle = listOf("einkauf" to "Einkauf", "notizen" to "Notizen", "kontakte" to "Kontakte", "dokumente" to "Dokumente", "netzlaufwerk" to "Dateien", "hoeren" to "Hören", "sehen" to "Sehen",
            "energie" to "Energie", "archiv" to "Archiv", "standort" to "Standort")
        val b = alle.map { Bereiche.bereich(it.first, it.second) } + Bereiche.bereich("auftraege", "Werkstatt", pfad = null) + Bereiche.bereich("gaeste", "Gäste & Displays", pfad = null)
        KannStore.neu(ctx(), Bereiche.kann(b, "\"archiv\",\"standortverlauf\",\"auftraege\",\"gaeste\""), "\"g\"")
        cloud.dopp.homes.einrichtung.EinrichtungStore.neu(ctx(), """{"version":1,"offen":0,"module":[],"bereiche":{"gaeste":{"stand":"1 möchte herein"}}}""")
        draw(exempt = true, suffix = "-gaeste")
        KannStore.clear(ctx())
    }

    /** Owner 2026-12-27: „Icon, Homes, mic und Zahnrad in eine Zeile nach oben“, once one reads on; what the mic says is seen. */
    @Test
    fun theHeadFoldsIntoOneRow() {
        ServerStore.setBaseUrl(ctx(), "https://haus.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        StartDevices.save(ctx(), FAVORITES)
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        a.findViewById<View>(R.id.sprechen_mikro).visibility = View.VISIBLE
        a.findViewById<View>(R.id.zahnrad).visibility = View.VISIBLE
        val bar = a.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.home_oben)
        fun ruhe() = repeat(6) { ShadowLooper.idleMainLooper() }
        fun ganz(name: String) = a.findViewById<View>(R.id.home_rand).let { v ->
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp).apply { drawColor(a.getColor(R.color.gestaltung_bg)) })
            File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }.resolve("startkopf-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        ruhe()
        val knoepfe = a.findViewById<View>(R.id.home_knoepfe)
        val wo = knoepfe.top
        ganz("gross")
        bar.setExpanded(false, false)
        ruhe()
        ganz("klein")
        val name = a.findViewById<View>(R.id.assistent_name)
        val logo = a.findViewById<View>(R.id.assistent_icon)
        val dp = a.resources.displayMetrics.density
        assertTrue("it folds", bar.totalScrollRange > 100 * dp && bar.top == -bar.totalScrollRange)
        assertTrue("sign, name, buttons side by side", logo.right <= name.left && name.left + name.width * name.scaleX < knoepfe.left)
        listOf(logo.top + logo.height / 2, knoepfe.top + knoepfe.height / 2).forEach { m ->
            assertTrue("one row", kotlin.math.abs(m - bar.totalScrollRange - 28 * dp) <= 2)
        }
        assertTrue("the buttons never moved", wo == knoepfe.top - bar.totalScrollRange)
        assertTrue(a.findViewById<View>(R.id.home_claim).alpha == 0f)
        a.findViewById<android.widget.TextView>(R.id.sprechen_zeile).run {
            text = "Hört zu …"
            visibility = View.VISIBLE
        }
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        ruhe()
        assertTrue("the mic's words are seen", bar.top == 0)
    }

    private fun draw(exempt: Boolean, suffix: String) {
        org.robolectric.Shadows.shadowOf(ctx().getSystemService(android.os.PowerManager::class.java))
            .setIgnoringBatteryOptimizations(ctx().packageName, exempt)
        ServerStore.setBaseUrl(ctx(), "https://haus.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        Assistent.save(ctx(), "Homes")
        StartDevices.save(ctx(), FAVORITES)
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        val content = (a.findViewById<ViewGroup>(R.id.home_root)).getChildAt(0)
        val w = (411 * a.resources.displayMetrics.density).toInt()
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        assertTrue(content.measuredHeight > 0)
        val bmp = Bitmap.createBitmap(content.measuredWidth, content.measuredHeight, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        content.draw(Canvas(bmp))
        val hell = if (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO) "-hell" else ""
        val tag = System.getenv("START_PREVIEW_TAG") ?: "nachher"
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "start-$tag$suffix$hell.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    companion object {
        /** One favorite of each kind, as Homes' `/napi/portal/favorites` sends them. */
        val FAVORITES = """{"ok":true,"favorites":[
            {"entity_id":"light.kueche","name":"Küche","domain":"light","state":"on","brightness":153,"supported_color_modes":["brightness"],"page":"/raeume/light.kueche","text":"an · 60 %","wort":"an"},
            {"entity_id":"switch.kaffee","name":"Kaffeemaschine","domain":"switch","state":"off","page":"/raeume/switch.kaffee","text":"aus","wort":"aus"},
            {"entity_id":"cover.wohnzimmer","name":"Rollladen Wohnzimmer","domain":"cover","device_class":"shutter","state":"open","current_position":40,"supported_features":15,"page":"/raeume/cover.wohnzimmer","text":"offen · 40 %","wort":"offen"},
            {"entity_id":"cover.garage","name":"Garage","domain":"cover","device_class":"garage","state":"closed","supported_features":3,"page":"/raeume/cover.garage","text":"zu","wort":"zu"},
            {"entity_id":"climate.bad","name":"Bad","domain":"climate","state":"heat","current_temperature":21.5,"temperature":22,"target_temp_step":0.5,"min_temp":7,"max_temp":30,"page":"/raeume/climate.bad","text":"21,5 °C · Soll 22 °C","wort":"heizt"},
            {"entity_id":"media_player.kueche","name":"Radio Küche","domain":"media_player","state":"playing","supported_features":21517,"volume_level":0.3,"media_title":"Nachrichten","page":"/raeume/media_player.kueche","text":"spielt","wort":"spielt"},
            {"entity_id":"lock.haustuer","name":"Haustür","domain":"lock","state":"locked","supported_features":1,"page":"/raeume/lock.haustuer","text":"abgeschlossen","wort":"abgeschlossen"}]}"""
    }
}
