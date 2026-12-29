package cloud.dopp.homes

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.anzeige.KuecheActivity
import cloud.dopp.homes.anzeige.KuecheBild
import cloud.dopp.homes.anzeige.Lage
import cloud.dopp.homes.anzeige.Licht
import cloud.dopp.homes.teilen.Tresor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator

/**
 * The tablet's page is the Kobo's (gestaltung ADR 0002 rule 29; owner 2026-12-29: „Können wir Tablet und Kobo nicht näher
 * zusammen bringen“): the same tabs, words and order, against the list Homes tests the Kobo's page with. The file is
 * gestaltung's at the pinned tag; scripts/farben.py writes and checks it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class GleichesDisplayTest {
    private val soll = JSONObject(javaClass.getResource("/displays.json")!!.readText())
    private fun JSONArray.worte() = List(length()) { getString(it) }

    private fun seite(): KuecheBild {
        val k = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Tresor.schluessel = { k }
        Tresor.schreiben(ApplicationProvider.getApplicationContext(), "anzeige_key", "homes_display_x")
        val a = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        val b = KuecheBild(a, { _, _, _, _ -> }, {}, {})
        a.setContentView(b.wurzel)
        val l = Lage(JSONObject("""{"raum":"Küche","raeume":["Küche"],"timer":[{"id":"a","name":"Tee","rest":90000,"steht":false}],"heute":[],"morgen":[],"einkauf":[],"an":[]}"""), 0)
        b.zeichnen(l, l.timer(0), Licht.HELL)
        return b.apply { legen() }
    }

    private fun KuecheBild.legen() {
        val m = wurzel.resources.displayMetrics
        wurzel.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        wurzel.layout(0, 0, m.widthPixels, m.heightPixels)
    }

    /** Left and top on the page; a view outside a window knows no place of its own. */
    private fun KuecheBild.ort(v: View) = Rect().also { (wurzel as ViewGroup).offsetDescendantRectToMyCoords(v, it) }.let { listOf(it.left, it.top) }
    private val reiter = listOf(R.id.reiter_hoeren, R.id.reiter_termine, R.id.reiter_einkauf, R.id.reiter_raum, R.id.reiter_menue)
    private fun KuecheBild.tippe(wort: String) = wurzel.alle().last { it is TextView && it.text.toString() == wort && it.hasOnClickListeners() }.performClick()

    private fun reiterUndMenue(b: KuecheBild) {
        val da = reiter.map { b.wurzel.findViewById<TextView>(it) }
        assertEquals(soll.getJSONArray("reiter").worte(), da.map { (it.contentDescription ?: it.text).toString().substringBefore(" · ") })
        val zeichen = soll.getJSONObject("zeichen")
        da.filter { it.contentDescription != null }.forEach { assertEquals(zeichen.getString(it.contentDescription.toString()), it.text.toString()) }
        val links = da.map { b.ort(it)[0] }
        assertEquals("in one line, in this order", links.sorted().distinct(), links)
        assertEquals(1, da.map { b.ort(it)[1] }.distinct().size)
        val vorher = da.map { b.ort(it) }
        da.forEach {
            it.performClick()
            b.legen()
            assertEquals("no tab moves", vorher, da.map { r -> b.ort(r) })
        }
        val menue = soll.getJSONArray("menue").worte()
        assertEquals(menue, b.wurzel.alle().filterIsInstance<TextView>().filter { it.isShownHere() && it.hasOnClickListeners() && it.text.toString() in menue }.map { it.text.toString() })
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun upright() {
        val b = seite()
        assertEquals(listOf("uhr", "reiter", "inhalt", "jetzt"), soll.getJSONArray("aufbau").worte())
        val oben = listOf(R.id.kueche_uhr, R.id.reiter_hoeren, R.id.menue_inhalt, R.id.kueche_jetzt).map { b.ort(b.wurzel.findViewById(it))[1] }
        assertEquals("clock, tabs, content, what counts now", oben.sorted().distinct(), oben)
        reiterUndMenue(b)
        val worte = soll.getJSONObject("worte")
        b.tippe(soll.getJSONArray("reiter").getString(2))
        assertTrue(worte.getString("drauf"), b.wurzel.alle().any { it is TextView && it.isShownHere() && it.text.toString() == worte.getString("drauf") })
        assertEquals(worte.getString("weg"), b.wurzel.context.getString(R.string.anzeige_weg))
        assertEquals(listOf("timer", "spielt", "wetter"), soll.getJSONArray("jetzt").worte()) // DisplayTest.whatCountsNow walks them
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun lyingDown() = reiterUndMenue(seite())
}
