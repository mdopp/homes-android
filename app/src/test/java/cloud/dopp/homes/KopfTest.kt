package cloud.dopp.homes

import android.graphics.Rect
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.coordinatorlayout.widget.CoordinatorLayout
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.einkauf.ListenActivity
import cloud.dopp.homes.einkauf.RezepteActivity
import cloud.dopp.homes.energie.EnergieActivity
import cloud.dopp.homes.notizen.NotizenActivity
import cloud.dopp.homes.ui.Kopf
import com.google.android.material.appbar.AppBarLayout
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
import java.io.File
import kotlin.math.abs

/** The head of every page (gestaltung ADR 0002). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KopfTest {
    private val a = Robolectric.buildActivity(EinkaufActivity::class.java).setup().visible().get()
    private val kopf = a.findViewById<Kopf>(R.id.einkauf_kopf)
    private val bar = a.findViewById<AppBarLayout>(R.id.einkauf_oben)
    private val feld = a.findViewById<View>(R.id.einkauf_eingabe).also { it.visibility = View.VISIBLE }

    private fun ruhe() = repeat(6) { shadowOf(Looper.getMainLooper()).idle() }

    private fun wort(t: String) = (0 until kopf.childCount).map(kopf::getChildAt).filterIsInstance<TextView>().first { it.text.toString() == t }

    private fun ort(v: View) = Rect(v.left, v.top, v.left + (v.width * v.scaleX).toInt(), v.top + (v.height * v.scaleY).toInt())

    private fun gross(ja: Boolean) {
        kopf.gross = ja
        ruhe()
    }

    @Test
    fun largeTheGreenLineStandsInTheMiddle() {
        gross(true)
        val h = wort("Homes")
        val t = wort("Einkauf")
        val strich = (0 until kopf.childCount).map(kopf::getChildAt).first { it.javaClass == View::class.java }
        val oben = strich.top - (h.top + h.baseline)
        val gross = Rect().also { t.paint.getTextBounds("H", 0, 1, it) }.height()
        val unten = t.top + t.baseline - gross - strich.bottom
        assertTrue("$oben above, $unten below", oben > 0 && abs(oben - unten) <= 1)
        listOf(h, t, strich).forEach { assertTrue("in the middle", abs((it.left + it.right) / 2 - kopf.width / 2) <= 1) }
        assertTrue("the field below", feld.top > t.bottom && feld.width == kopf.width)
    }

    @Test
    fun smallSignNameAndFieldShareOneRow() {
        gross(true)
        bar.setExpanded(false, false)
        ruhe()
        reihe()
        gross(false)
        assertEquals("from Homes it is small at once", 0, bar.totalScrollRange)
        reihe()
    }

    private fun reihe() {
        val t = ort(wort("Einkauf"))
        assertTrue("name $t before the field ${feld.left}", t.right < feld.left && feld.right == kopf.width)
        assertTrue("one row", t.top < feld.bottom && t.bottom > feld.top)
        assertEquals("Homes is gone", 0f, wort("Homes").alpha, 0f)
        assertTrue("the field stays usable", feld.width > 120 * kopf.resources.displayMetrics.density)
    }

    /** On its way nothing runs over the name. */
    @Test
    fun onTheWayNothingOverlaps() {
        gross(true)
        val b = (bar.layoutParams as CoordinatorLayout.LayoutParams).behavior as AppBarLayout.Behavior
        for (i in 0..20) {
            b.topAndBottomOffset = -bar.totalScrollRange * i / 20
            bar.offsetTopAndBottom(0)
            bar.requestLayout()
            ruhe()
            val t = ort(wort("Einkauf"))
            val f = Rect(feld.left, feld.top, feld.right, feld.bottom)
            assertFalse("step $i: name $t, field $f", Rect.intersects(Rect(t).apply { inset(2, t.height() / 6) }, f))
        }
    }

    @Test
    fun aShortSwipeRunsOnAndATinyOneBack() {
        gross(true)
        val dp = kopf.resources.displayMetrics.density
        assertEquals("tiny", 0, wischen((10 * dp).toInt()))
        assertEquals("short", bar.totalScrollRange, wischen((40 * dp).toInt()))
        assertEquals("a tiny pull", bar.totalScrollRange, wischen((-10 * dp).toInt()))
        assertEquals("a short pull", 0, wischen((-40 * dp).toInt()))
    }

    private fun wischen(y: Int): Int {
        val eltern = bar.parent as CoordinatorLayout
        val ziel = (0 until eltern.childCount).map(eltern::getChildAt).first { it !== bar }
        eltern.onStartNestedScroll(ziel, ziel, ViewCompat.SCROLL_AXIS_VERTICAL, ViewCompat.TYPE_TOUCH)
        eltern.onNestedScrollAccepted(ziel, ziel, ViewCompat.SCROLL_AXIS_VERTICAL, ViewCompat.TYPE_TOUCH)
        if (y > 0) eltern.onNestedPreScroll(ziel, 0, y, IntArray(2), ViewCompat.TYPE_TOUCH) else eltern.onNestedScroll(ziel, 0, 0, 0, y, ViewCompat.TYPE_TOUCH, IntArray(2))
        eltern.onStopNestedScroll(ziel, ViewCompat.TYPE_TOUCH)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        ruhe()
        return -bar.top
    }

    @Test
    fun onlyFromOutsideItStartsLarge() {
        shadowOf(a).setIsTaskRoot(false)
        assertFalse("from the start page", Kopf.vonAussen(a, null))
        Kopf.kommtVonAussen()
        assertTrue("an icon", Kopf.vonAussen(a, null))
        assertFalse("said once", Kopf.vonAussen(a, null))
        shadowOf(a).setIsTaskRoot(true)
        assertTrue("nothing below it", Kopf.vonAussen(a, null))
        assertFalse("turned around", Kopf.vonAussen(a, Bundle()))
    }

    /** Every page of [cloud.dopp.homes.ui.Blatt] starts large from outside; said there, not by each (owner 2026-12-28: Energie had none). */
    @Test
    fun everyPageStartsLargeFromOutside() {
        for (seite in listOf(EnergieActivity::class.java, RezepteActivity::class.java, ListenActivity::class.java, NotizenActivity::class.java)) {
            Kopf.kommtVonAussen()
            assertTrue(seite.simpleName, Robolectric.buildActivity(seite).create().get().findViewById<Kopf>(R.id.blatt_titel).gross)
        }
        val wo = File("src/main/java").walk().filter { it.extension == "kt" && "Kopf.vonAussen(" in it.readText() }.map { it.name }.toSet()
        assertEquals("a page of its own layout says it itself", setOf("Blatt.kt", "EinkaufActivity.kt", "HoerenActivity.kt", "AustauschActivity.kt"), wo)
    }

    @Test
    fun aLongNameLeavesTheFieldItsRoom() {
        kopf.text = "Der ganz große Einkauf für das Sommerfest"
        gross(false)
        assertTrue(feld.width > 120 * kopf.resources.displayMetrics.density)
        assertTrue((kopf as ViewGroup).width > 0)
    }
}
