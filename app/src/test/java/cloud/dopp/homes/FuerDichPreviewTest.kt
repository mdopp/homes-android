package cloud.dopp.homes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.ui.EinstellungenActivity
import cloud.dopp.homes.ui.LizenzenActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.StartDevices
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.zeile.LageLeser
import org.json.JSONObject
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
 * „Für dich“ on the start screen (owner 2026-12-22) and the board beside it, dark and light: the owner's evening — two
 * cards ask, sixteen things for another day —, another person, and nobody with anything to do. Into
 * `build/widget-preview/fuer-dich-<name>.png`, to be looked at. Demo data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FuerDichPreviewTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun dunkel() {
        start("besitzer", 2, "1 Auftrag fragt dich · 1 Auftrag kommt nicht weiter", 16, true)
        start("familie", 0, null, 5, false)
        start("leer", 0, null, 0, false)
        brett("brett-dunkel")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun hell() = brett("brett-hell") // the start screen is dark in both

    private fun start(name: String, n: Int, satz: String?, offen: Int, admin: Boolean) {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        Assistent.save(ctx(), "Homes")
        StartDevices.save(ctx(), GERAETE)
        LageLeser.lesen = { null }
        val wartet = satz?.let { ""","wartet":{"anzahl":$n,"satz":"$it","liste":"/fuer-dich","entscheidungen":0,"fragen":$n}""" }.orEmpty()
        LageLeser.neu(ctx(), """{"gut":true,"zeilen":[]$wartet}""", System.currentTimeMillis())
        val bereich = if (admin) ""","auftraege":{"stand":"1 läuft"}""" else ""
        KannStore.neu(ctx(), Bereiche.kann(if (admin) Bereiche.START else Bereiche.START.filterNot { "auftraege" in it || "\"box\"" in it }), "\"k\"")
        EinrichtungStore.neu(ctx(), """{"version":1,"offen":$offen,"module":[],"ziele":{},"bereiche":{"dokumente":{"stand":"3 diese Woche"},"energie":{"stand":"Dach 3,4 kW · Haus 1,2 kW"}$bereich}}""")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        Thread.sleep(SETTLE_MS) // the screen's own reads of homes.example fail: let them end, then Homes answers
        ShadowLooper.idleMainLooper()
        Verbindung.ergebnis(ctx(), null, 200)
        HomeActivity::class.java.getDeclaredMethod("renderDevices").apply { isAccessible = true }.invoke(a)
        Abschnitte.zeichnen(a)
        ShadowLooper.idleMainLooper()
        val gear = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().visible().get()
        male("einstellungen-$name", gear.findViewById<ViewGroup>(R.id.seite_inhalt).getChildAt(0), gear)
        if (name == "besitzer") {
            val l = Robolectric.buildActivity(LizenzenActivity::class.java).setup().visible().get()
            l.findViewById<TextView>(R.id.lizenzen_text).apply { text = text.take(2500) } // its beginning
            male("lizenzen", l.findViewById(R.id.lizenzen_root), l)
        }
        male("fuer-dich-$name", (a.findViewById<ViewGroup>(R.id.home_root)).getChildAt(0), a)
    }

    private fun brett(name: String) {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.space_md)
            setPadding(pad, pad, pad, pad)
        }
        val karten = KARTEN.map { AuftraegeClient.karteAus(JSONObject(it))!! }
        Ansicht.ordnen(karten).offen.forEach { box.addView(Ansicht.zeile(box, it, offen = false, leise = false) {}) }
        male("fuer-dich-$name", box, a)
    }

    private fun male(name: String, v: View, a: Context) {
        val w = (411 * a.resources.displayMetrics.density).toInt()
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        assertTrue(v.measuredHeight > 0)
        val bmp = Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private companion object {
        const val SETTLE_MS = 2500L
        const val GERAETE = """{"ok":true,"favorites":[
            {"entity_id":"light.kueche","name":"Küche","domain":"light","state":"on","brightness":153,"supported_color_modes":["brightness"],"page":"/raeume/light.kueche","text":"an · 60 %","wort":"an"},
            {"entity_id":"cover.garage","name":"Garage","domain":"cover","device_class":"garage","state":"closed","supported_features":3,"page":"/raeume/cover.garage","text":"zu","wort":"zu"}]}"""
        val KARTEN = listOf(
            """{"id":"t1","titel":"Wissen","stand":"rueckfrage","art":"auftrag","aktualisiert":"2026-12-22T14:10:00Z"}""",
            """{"id":"t2","titel":"Kalender: Schulferien eintragen","stand":"blockiert","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-22T15:40:00Z"}""",
            """{"id":"t3","titel":"Druckerseite verschönern","stand":"laeuft","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-22T15:50:00Z"}""",
        )
    }
}
