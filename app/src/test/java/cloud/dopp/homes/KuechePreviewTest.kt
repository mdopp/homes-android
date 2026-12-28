package cloud.dopp.homes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.anzeige.KuecheActivity
import cloud.dopp.homes.anzeige.KuecheBild
import cloud.dopp.homes.anzeige.Lage
import cloud.dopp.homes.anzeige.Licht
import cloud.dopp.homes.teilen.Tresor
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.crypto.KeyGenerator

/** The kitchen's page drawn on the tablet it starts on (a Galaxy Tab A, 1280 × 800 dp), upright and on a phone, into `build/widget-preview/kueche-<tag>.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30])
class KuechePreviewTest {

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun wide() {
        draw("quer", SEITE)
        draw("timer", mit("timer", """[{"id":"a","name":"Nudeln","rest":272000,"steht":false},{"id":"b","rest":-4000,"steht":false},{"id":"c","name":"Kuchen","rest":1810000,"steht":true}]"""))
        draw("raum", mit("raum", "\"\""))
        draw("neu", mit("app", "\"4.1.99\""))
        draw("nacht", SEITE, Licht.NACHT)
        draw("leer", """{"raum":"Küche","raeume":["Küche"],"heute":[],"morgen":[],"einkauf":[],"an":[],"timer":[],"stumm":["kalender"]}""")
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-night-mdpi")
    fun upright() = draw("hoch", SEITE)

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun small() = draw("schmal", SEITE)

    /** The admin's phone: its displays, and none yet. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun thePhonesList() = listOf(
        "liste" to """{"anzeigen":[{"id":"a","raum":"Küche","dose":"switch.k","akku":64},{"id":"b","raum":""}],"raeume":["Küche"],"dosen":[{"id":"switch.k","name":"Steckdose Küche"}]}""",
        "keins" to """{"anzeigen":[],"raeume":[],"dosen":[]}""",
    ).forEach { (tag, o) ->
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        cloud.dopp.homes.data.ServerStore.setBaseUrl(ctx, "https://haus.example")
        cloud.dopp.homes.data.TokenStore.backend = ctx.getSharedPreferences("test_tokens", android.content.Context.MODE_PRIVATE)
        cloud.dopp.homes.data.TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        cloud.dopp.homes.data.Vorrat.merke(ctx, "anzeigen", o)
        val a = Robolectric.buildActivity(cloud.dopp.homes.anzeige.AnzeigenActivity::class.java).setup().get()
        val v = a.window.decorView
        val bild = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bild))
        File("build/widget-preview").apply { mkdirs() }.resolve("anzeigen-$tag.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun mit(key: String, wert: String) = JSONObject(SEITE).put(key, org.json.JSONTokener(wert).nextValue()).toString()

    private fun draw(tag: String, seite: String, licht: Licht = Licht.HELL) {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Tresor.schluessel = { key }
        Tresor.schreiben(ApplicationProvider.getApplicationContext(), "anzeige_key", "homes_display_TEST")
        val a = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        val b = KuecheBild(a, { _, _, _, _ -> }, {})
        b.wurzel.layoutDirection = View.LAYOUT_DIRECTION_LTR // not on a window: nobody else says so
        val l = Lage(JSONObject(seite), SystemClock.elapsedRealtime())
        b.neuer = l.app != null
        b.zeichnen(l, l.timer(SystemClock.elapsedRealtime()), licht)
        val m = a.resources.displayMetrics
        b.wurzel.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        b.wurzel.layout(0, 0, m.widthPixels, m.heightPixels)
        val bild = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888)
        b.wurzel.draw(Canvas(bild))
        File("build/widget-preview").apply { mkdirs() }.resolve("kueche-$tag.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val SEITE = """{"raum":"Küche","raeume":["Bad","Büro","Flur","Küche","Wohnzimmer"],"heute":[{"text":"Chorprobe","wann":"18:30"},{"text":"Oma anrufen","wann":"20:00"}],
            "morgen":[{"text":"Papiertonne","wann":""}],"einkauf":[{"id":"1","text":"Milch"},{"id":"2","text":"Zitronen"},{"id":"3","text":"Hefe"},{"id":"4","text":"Butter"},{"id":"5","text":"Mehl"},{"id":"6","text":"Eier"},{"id":"7","text":"Salz"}],
            "laeuft":{"raum":"Küche","titel":"Nordwind","von":"Glasperlen","spielt":true},"strom":{"sonne":1800,"haus":900,"netz":-100,"akku":72},"an":["Decke Küche","Flur","Sofa","Leselampe","Bad","Treppe"],"timer":[]}"""
    }
}
