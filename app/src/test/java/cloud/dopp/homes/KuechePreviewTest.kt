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
import cloud.dopp.homes.anzeige.Rezept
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
        draw("quer", SEITE) { akku(63) }
        draw("akku-leer", SEITE) { akku(14) }
        draw("timer", mit("timer", """[{"id":"a","name":"Nudeln","rest":272000,"steht":false},{"id":"b","rest":-4000,"steht":false,"stimme":true},{"id":"c","name":"Kuchen","rest":1810000,"steht":true}]"""))
        listOf("sunny" to "sonnig", "clear-night" to "klar", "partlycloudy" to "leicht bewölkt", "cloudy" to "bewölkt", "snowy" to "Schnee", "lightning" to "Gewitter", "fog" to "neblig", "windy" to "windig").forEach { (art, wort) ->
            draw("wetter-$art", mit("wetter", """{"grad":-12,"art":"$art","wort":"$wort"}"""))
        }
        draw("raum", mit("raum", "\"\""))
        val spielt = mit("laeuft", LIED)
        draw("raum-dinge", JSONObject(SEITE).put("geraete", org.json.JSONArray(DINGE)).toString()) { tippe("Raum") }
        draw("timer-musik", JSONObject(spielt).put("timer", org.json.JSONArray("""[{"id":"a","name":"Nudeln","rest":272000},{"id":"c","name":"Kuchen","rest":1810000}]""")).toString())
        draw("musik", spielt) { hoeren.cover(cover()) }
        draw("stille", JSONObject(SEITE).apply { remove("laeuft") }.toString())
        draw("hoeren", spielt) {
            menue.hoeren()
            menue.hoeren(Lage.Hoeren(JSONObject(HOEREN)))
        }
        draw("woanders", SEITE) { menue.hoeren(); menue.hoeren(Lage.Hoeren(JSONObject(HOEREN))) }
        draw("neu", SEITE) { neu.run { text = "Version 4.1.99 ist da · Aktualisieren"; visibility = View.VISIBLE } }
        menue("quer")
        draw("nacht", SEITE, Licht.NACHT)
        draw("leer", """{"raum":"Küche","raeume":["Küche"],"heute":[],"morgen":[],"einkauf":[],"an":[],"timer":[],"stumm":["kalender"]}""")
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-night-mdpi")
    fun upright() {
        draw("hoch", SEITE) { akku(63) }
        val timer = JSONObject(mit("laeuft", LIED)).put("geraete", org.json.JSONArray(DINGE)).put("timer", org.json.JSONArray("""[{"id":"a","name":"Nudeln","rest":272000},{"id":"c","name":"Kuchen","rest":1810000}]"""))
        draw("hoch-timer", timer.toString())
        draw("hoch-raum", timer.toString()) { tippe("Raum") }
        draw("hoch-alle", timer.toString()) { menue.timer() }
        draw("hoch-medien", mit("laeuft", LIED)) { menue.hoeren(); menue.hoeren(Lage.Hoeren(JSONObject(HOEREN))); hoeren.cover(cover()) }
        val buch = JSONObject(LIED).put("titel", "Der Leuchtturm").put("von", "Ada Muster").put("sender", "").put("folge", true)
        draw("hoch-kapitel", mit("laeuft", buch.toString())) { menue.hoeren(); hoeren.cover(cover()); menue.hoeren(Lage.Hoeren(JSONObject(HOEREN))); menue.folge(cloud.dopp.homes.anzeige.Folge(JSONObject(KAPITEL))) }
        draw("hoch-film", mit("laeuft", """{"raum":"Küche","titel":"Der Nachbar","spielt":true,"hier":true,"film":true,"laut":true,"stufe":20}""")) { menue.hoeren(); hoeren.cover(cover()) }
        draw("hoch-wetter", timer.toString()) { menue.wetter(); menue.wetter(cloud.dopp.homes.anzeige.Ausblick(JSONObject(AUSBLICK))) }
        draw("hoch-klingelt", mit("timer", """[{"id":"a","name":"Nudeln","rest":-4000,"stimme":true}]"""))
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("anzeige_schrift", 0).edit().putInt("anzeige_schrift", 2).commit()
        draw("hoch-sehrgross", timer.toString()) { akku(14) }
        draw("hoch-sehrgross-klingelt", mit("timer", """[{"id":"a","name":"Kartoffeln","rest":-4000,"stimme":true}]"""))
        draw("hoch-sehrgross-raum", timer.toString()) { tippe("Raum") }
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("anzeige_schrift", 0).edit().clear().commit()
        draw("hoch-musik", mit("laeuft", LIED)) { hoeren.cover(cover()) }
        menue("hoch")
    }

    /** Read from further away. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun large() = listOf("gross" to 1, "sehrgross" to 2).forEach { (tag, n) ->
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("anzeige_schrift", 0).edit().putInt("anzeige_schrift", n).commit()
        draw("$tag-akku", SEITE) { akku(14) }
        draw(tag, mit("strom", """{"sonne":0,"haus":900,"netz":-100,"akku":100}"""))
        draw("$tag-rezept", SEITE) { rezept() }
        draw("$tag-musik", mit("laeuft", LIED)) { hoeren.cover(cover()) }
        draw("$tag-wetter", SEITE) { menue.wetter(); menue.wetter(cloud.dopp.homes.anzeige.Ausblick(JSONObject(AUSBLICK))) }
        draw("$tag-stille", JSONObject(SEITE).apply { remove("laeuft") }.toString())
    }

    private fun cover() = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(90, 130, 190)) }

    private fun KuecheBild.rezept() {
        menue.auf()
        tippe("Rezepte")
        menue.rezepte(Rezept.alle(JSONObject(REZEPTE)))
        tippe("Lasagne")
    }

    private fun KuecheBild.tippe(wort: String) {
        fun alle(v: View): List<View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { alle(v.getChildAt(it)) } else emptyList()
        alle(wurzel).last { it is android.widget.TextView && it.text.toString() == wort && it.hasOnClickListeners() }.performClick()
    }

    private fun menue(wie: String) {
        val timer = mit("timer", """[{"id":"a","name":"Nudeln","rest":272000,"steht":false}]""")
        draw("menue-$wie", SEITE) { menue.auf() }
        draw("menue-$wie-rezept", timer) { rezept() }
        draw("menue-$wie-einkauf", SEITE) { tippe("Einkaufen · 7"); menue.vorrat(listOf("Brot", "Joghurt", "Kaffee", "Tomaten", "Käse", "Äpfel", "Nudeln", "Reis", "Spülmittel", "Olivenöl")) }
        draw("menue-$wie-timer", SEITE) { menue.auf(); tippe("Timer"); tippe("Nudeln") }
        draw("menue-$wie-schrift", SEITE) { menue.auf(); tippe("Schrift") }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun small() = draw("schmal", SEITE)

    /** A person's own, in a room with several speakers (owner 2026-12-29). */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-night-hdpi")
    fun aPersons() = draw("person", mit("laeuft", "null")) {
        menue.hoeren()
        menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Wohnzimmer","boxen":[{"id":"w","text":"Wohnzimmer"},{"id":"s","text":"Soundbar"}],"sender":[],"listen":[{"id":"playlists","text":"Playlists","dinge":[{"id":"1","text":"Sommerfest"},{"id":"2","text":"Beim Kochen"},{"id":"3","text":"Ruhiger Abend"}]},
            {"id":"buecher","text":"Hörbücher","dinge":[]},{"id":"podcasts","text":"Podcasts","dinge":[]},{"id":"sender","text":"Radio","dinge":[]}]}""")))
    }

    /** The admin's phone: its displays, and none yet. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun thePhonesList() = listOf(
        "liste" to """{"anzeigen":[{"id":"a","raum":"Küche","dose":"switch.k","akku":64},{"id":"b","raum":""}],"raeume":["Küche"],"dosen":[{"id":"switch.k","name":"Steckdose Küche"}],"stimmen":[{"id":"timer_list.v","name":"Flora","raum":"Küche"}]}""",
        "keins" to """{"anzeigen":[],"raeume":[],"dosen":[]}""",
    ).forEach { (tag, o) ->
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        cloud.dopp.homes.data.ServerStore.setBaseUrl(ctx, "https://haus.example")
        cloud.dopp.homes.data.TokenStore.backend = ctx.getSharedPreferences("test_tokens", android.content.Context.MODE_PRIVATE)
        cloud.dopp.homes.data.TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        cloud.dopp.homes.data.Vorrat.merke(ctx, "box/gaeste", """{"einladungen":[],"displays":$o}""")
        val a = Robolectric.buildActivity(cloud.dopp.homes.teilen.GaesteActivity::class.java).setup().get()
        val v = a.window.decorView
        val bild = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bild))
        File("build/widget-preview").apply { mkdirs() }.resolve("anzeigen-$tag.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun mit(key: String, wert: String) = JSONObject(SEITE).put(key, org.json.JSONTokener(wert).nextValue()).toString()

    private fun draw(tag: String, seite: String, licht: Licht = Licht.HELL, dann: KuecheBild.() -> Unit = {}) {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Tresor.schluessel = { key }
        Tresor.schreiben(ApplicationProvider.getApplicationContext(), "anzeige_key", "homes_display_TEST")
        val a = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        val b = KuecheBild(a, { _, _, _, _ -> }, {}, {})
        b.wurzel.layoutDirection = View.LAYOUT_DIRECTION_LTR // not on a window: nobody else says so
        val l = Lage(JSONObject(seite), SystemClock.elapsedRealtime())
        b.zeichnen(l, l.timer(SystemClock.elapsedRealtime()), licht)
        b.dann()
        val m = a.resources.displayMetrics
        b.wurzel.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        b.wurzel.layout(0, 0, m.widthPixels, m.heightPixels)
        val bild = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888)
        b.wurzel.draw(Canvas(bild))
        File("build/widget-preview").apply { mkdirs() }.resolve("kueche-$tag.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val LIED = """{"sender":"Welle Nord","stufe":35,"raum":"Küche","titel":"Mondlied","von":"Glasperlen","spielt":true,"hier":true,"vor":true,"laut":true,"bild":"a1"}"""
        const val KAPITEL = """{"art":"kapitel","an":2,"zeilen":[{"id":"k0","text":"Ankunft","lang":720},{"id":"k1","text":"Der Wärter","lang":1260},{"id":"k2","text":"Nebel über dem Watt","lang":1080},{"id":"k3","text":"Das alte Licht","lang":1500},{"id":"k4","text":"Sturm","lang":900}]}"""
        const val AUSBLICK = """{"heute":[{"wann":"14","art":"rainy","grad":"8°","regen":"2 mm"},{"wann":"16","art":"rainy","grad":"7°","regen":"0,4 mm"},{"wann":"18","art":"cloudy","grad":"6°"},{"wann":"20","art":"cloudy","grad":"5°"},{"wann":"22","art":"clear-night","grad":"3°"}],
            "morgen":[{"wann":"6","art":"fog","grad":"−1°"},{"wann":"9","art":"cloudy","grad":"1°"},{"wann":"12","art":"partlycloudy","grad":"4°"},{"wann":"15","art":"sunny","grad":"4°"},{"wann":"18","art":"snowy","grad":"0°","regen":"1 mm"},{"wann":"21","art":"snowy","grad":"−2°","regen":"3 mm"}],
            "tage":[{"name":"Donnerstag","art":"snowy","von":-4,"bis":1},{"name":"Freitag","art":"partlycloudy","von":-6,"bis":0},{"name":"Samstag","art":"sunny","von":-3,"bis":3},{"name":"Sonntag","art":"cloudy","von":1,"bis":6},{"name":"Montag","art":"rainy","von":4,"bis":9}]}"""
        const val DINGE = """[{"id":"1","name":"Deckenlicht","art":"light","wort":"an, 60 %","an":true},{"id":"2","name":"Herdlicht","art":"light","wort":"aus","an":false},{"id":"3","name":"Rollo","art":"cover","wort":"offen","an":true},{"id":"4","name":"Kaffeemaschine","art":"switch","wort":"aus","an":false},{"id":"5","name":"Fensterbank","art":"light","wort":"aus","an":false}]"""
        const val HOEREN = """{"box":"Küche","sender":[{"id":"sender:1","text":"Welle Nord"},{"id":"sender:2","text":"Radio Glasperle"},{"id":"sender:3","text":"Hafenradio"}]}"""
        const val REZEPTE = """{"rezepte":[{"titel":"Waffeln","zutaten":["500 g Mehl"],"schritte":[]},{"titel":"Lasagne","portionen":4,"zutaten":["500 g Hackfleisch","1 Zwiebel","2 Dosen Tomaten","250 g Lasagneplatten","150 g Käse"],
            "schritte":["Zwiebel würfeln und mit dem Hackfleisch kräftig anbraten.","Tomaten dazugeben und 20 Minuten köcheln lassen.","Soße und Platten abwechselnd in die Form schichten, den Käse darüber streuen.","Bei 180 Grad 35 bis 40 Minuten backen."]}]}"""
        const val SEITE = """{"raum":"Küche","drinnen":20,"wetter":{"grad":8,"art":"rainy","wort":"Regen","heute":"3 bis 9°, Regen","morgen":"−2 bis 4°, bewölkt"},"raeume":["Bad","Büro","Flur","Küche","Wohnzimmer"],"heute":[{"text":"Chorprobe","wann":"18:30"},{"text":"Oma anrufen","wann":"20:00"}],
            "morgen":[{"text":"Papiertonne","wann":""}],"einkauf":[{"id":"1","text":"Milch"},{"id":"2","text":"Zitronen"},{"id":"3","text":"Hefe"},{"id":"4","text":"Butter"},{"id":"5","text":"Mehl"},{"id":"6","text":"Eier"},{"id":"7","text":"Salz"}],
            "laeuft":{"raum":"Küche","titel":"Nordwind","von":"Glasperlen","spielt":true},"strom":{"sonne":1800,"haus":900,"netz":-100,"akku":72},"an":["Decke Küche","Flur","Sofa","Leselampe","Bad","Treppe"],"timer":[]}"""
    }
}
