package cloud.dopp.homes

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.ausloeser.AusloeserActivity
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.einkauf.RezepteActivity
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.UntenBlatt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tab changes what stands below it: the head and the tabs stay where they are, and back leaves the page (owner 2026-12-28). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReiterTest {
    private fun ruhe() = repeat(6) { shadowOf(Looper.getMainLooper()).idle() }

    private fun auf(art: Class<out Activity>, i: Intent? = null) = Robolectric.buildActivity(art, i).setup().visible().get().also { ruhe() }

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun kopf(a: Activity) = views(a.window.decorView).filterIsInstance<Kopf>().first()

    private fun ort(v: View) = Rect().also { v.getGlobalVisibleRect(it) }

    /** As with a box that has it all: every tab, and Einkauf's field. */
    private fun gekoppelt(a: Activity, tabs: List<Int>) {
        (tabs.map { a.findViewById<View>(it) } + listOf(a.findViewById<View>(tabs[0]).parent as View, a.findViewById(R.id.einkauf_eingabe))).forEach { it?.visibility = View.VISIBLE }
        ruhe()
    }

    /** What must not move: the page's name, and each tab. */
    private fun oben(a: Activity, tabs: List<Int>): Map<String, Rect> =
        (tabs.map { a.findViewById<TextView>(it) } + views(kopf(a)).filterIsInstance<TextView>().filter { it.alpha > 0 && it.text.isNotEmpty() }).associate { it.text.toString() to ort(it) }

    private fun tippen(a: Activity, tabs: List<Int>, tab: Int): Activity {
        val vorher = oben(a, tabs)
        a.findViewById<View>(tab).performClick()
        ruhe()
        val i = shadowOf(a).nextStartedActivity ?: return a.also { assertFalse(it.isFinishing) }
        assertTrue("the tab before is gone, so back leaves the page", a.isFinishing)
        assertTrue("without moving", i.flags and Intent.FLAG_ACTIVITY_NO_ANIMATION != 0)
        @Suppress("UNCHECKED_CAST")
        val b = auf(Class.forName(i.component!!.className) as Class<out Activity>, i)
        gekoppelt(b, tabs)
        assertEquals("head and tabs stay", vorher, oben(b, tabs))
        assertEquals("the tapped one is shown", listOf(tab), tabs.filter { b.findViewById<View>(it).isSelected })
        return b
    }

    @Test
    fun theWerkstattsTabs() {
        val tabs = listOf(R.id.auftraege_tab_auftraege, R.id.auftraege_tab_skills, R.id.auftraege_tab_automationen)
        var a: Activity = auf(AuftraegeActivity::class.java)
        gekoppelt(a, tabs)
        a = tippen(a, tabs, tabs[2])
        assertEquals(AusloeserActivity::class.java, a.javaClass)
        a = tippen(a, tabs, tabs[1])
        assertEquals(AuftraegeActivity::class.java, a.javaClass)
        a = tippen(a, tabs, tabs[0])
        assertEquals(AuftraegeActivity::class.java, a.javaClass)
    }

    @Test
    fun einkaufAndItsRecipesLargeAndSmall() {
        val tabs = listOf(R.id.einkauf_reiter_liste, R.id.einkauf_reiter_rezepte)
        for (gross in listOf(true, false)) {
            var a: Activity = auf(EinkaufActivity::class.java)
            kopf(a).gross = gross
            gekoppelt(a, tabs)
            a = tippen(a, tabs, tabs[1])
            assertEquals(RezepteActivity::class.java, a.javaClass)
            a = tippen(a, tabs, tabs[0])
            assertEquals(EinkaufActivity::class.java, a.javaClass)
        }
    }

    /** By the gear or a held tag it is a page of its own, without the Werkstatt's tabs. */
    @Test
    fun automationenAlone() {
        val a = auf(AusloeserActivity::class.java)
        assertEquals("Automationen", kopf(a).text.toString())
        assertFalse(a.findViewById<View>(R.id.werkstatt_reiter).isShown)
    }

    /** Read on in a sheet, a pull brings back what was above; only at its top it closes the sheet. */
    @Test
    fun aSheetScrollsUpBeforeItCloses() {
        val a = auf(EinkaufActivity::class.java)
        val d = UntenBlatt(a)
        val rolle = NestedScrollView(a).apply { addView(View(a).apply { minimumHeight = 9000 }) }
        d.setContentView(rolle)
        d.show()
        ruhe()
        rolle.scrollTo(0, 2000)
        val fenster = d.window!!.decorView
        val von = ort(rolle).top + 200f
        var t = 0L
        fun zug(was: Int, y: Float) = fenster.dispatchTouchEvent(MotionEvent.obtain(0, 16 * t++, was, 300f, y, 0))
        zug(MotionEvent.ACTION_DOWN, von)
        for (n in 1..20) zug(MotionEvent.ACTION_MOVE, von + n * 40)
        assertTrue("it scrolls: ${rolle.scrollY}", rolle.scrollY < 1500)
        assertEquals("the sheet stays", von, ort(rolle).top + 200f)
        zug(MotionEvent.ACTION_CANCEL, von + 800)
        ruhe()
        assertTrue(d.isShowing)
        d.dismiss()
    }
}
