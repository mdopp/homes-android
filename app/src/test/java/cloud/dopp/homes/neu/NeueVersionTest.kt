package cloud.dopp.homes.neu

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.kann.KannStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** The row below the version, in each of its states, and what a tap does. Its pictures: StartPreviewTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NeueVersionTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var a: Activity
    private lateinit var zeile: TextView

    @Before
    fun vorher() {
        NeueVersion.lauf = null
        // the provider keeps the first test's cache folder for the whole run
        FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as MutableMap<*, *>).clear() }
        a = Robolectric.buildActivity(Activity::class.java).get().apply { setTheme(R.style.Theme_Homes) }
        zeile = TextView(a, null, 0, R.style.Text_Homes_Label)
        sagt("4.1.47")
    }

    @After
    fun nachher() {
        NeueVersion.lauf = null
    }

    private fun sagt(v: String?) = KannStore.neu(ctx, """{"ok":true,"version":1,"module":[]${v?.let { ""","app_version":"$it"""" }.orEmpty()}}""", null)

    private fun neu(hier: String? = "4.1.46") = NeueVersion(a, zeile, hier).apply { vorne() }

    private fun blatt(): TextView? = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.findViewById(R.id.ad_message)

    private fun knopf(n: Int) {
        val stapel = ShadowDialog.getLatestDialog().findViewById<android.widget.LinearLayout>(R.id.ad_items)
        stapel.getChildAt(n).findViewById<View>(R.id.ar_knopf).performClick()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun itShowsOnlyWhenThereIsANewerOne() {
        neu()
        assertTrue(zeile.isVisible)
        assertEquals("Version 4.1.47 ist da · Aktualisieren", zeile.text.toString())
        neu("4.1.47")
        assertFalse("up to date", zeile.isVisible)
        sagt(null)
        neu()
        assertFalse("an older Homes does not say", zeile.isVisible)
    }

    /** Owner 2026-12-27: „zusätzlich zu prod auch dev Folgen“. Off until switched on; the row behind the gear says which. */
    @Test
    fun whoSwitchesTestVersionsOnIsOfferedThem() {
        KannStore.neu(ctx, """{"ok":true,"version":1,"module":[],"app_version":"4.1.47","app_version_test":"4.1.48-dev.1121"}""", null)
        neu("4.1.47")
        assertFalse("off at first", zeile.isVisible)
        NeueVersion.setzeTest(ctx, true)
        neu("4.1.47")
        assertEquals("Version 4.1.48-dev.1121 ist da · Aktualisieren", zeile.text.toString())
        NeueVersion.lauf = NeueVersion.Lauf.Geladen(File(ctx.cacheDir, "neu/homes.apk"))
        NeueVersion.setzeTest(ctx, false)
        assertNull("what was loaded of the other kind is dropped", NeueVersion.lauf)
        neu("4.1.47")
        assertFalse(zeile.isVisible)
        NeueVersion.setzeTest(ctx, true)
        sagt("4.1.47")
        neu()
        assertEquals("an older Homes knows only the release", "Version 4.1.47 ist da · Aktualisieren", zeile.text.toString())
    }

    /** Owner 2026-12-27: „die Box macht es und schickt eine Push Nachricht“: each version once, gone when it is in. */
    @Test
    fun eachNewVersionIsAnnouncedOnce() {
        val nm = shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java))
        Meldung.sagen(ctx, "4.1.46")
        assertEquals("Homes 4.1.47 ist da", nm.getNotification(Meldung.ID).extras.getString("android.title"))
        nm.getNotification(Meldung.ID).let { assertEquals(cloud.dopp.homes.ui.HomeActivity::class.java.name, shadowOf(it.contentIntent).savedIntent.component?.className) }
        ctx.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        Meldung.sagen(ctx, "4.1.46")
        assertEquals("once", 0, nm.size())
        sagt("4.1.48")
        Meldung.sagen(ctx, "4.1.46")
        assertEquals(1, nm.size())
        Meldung.sagen(ctx, "4.1.48")
        assertEquals("installed: gone", 0, nm.size())
    }

    @Test
    fun withoutAndroidsPermissionItExplainsAndOpensExactlyThatPage() {
        ctx.packageManager.let { shadowOf(it).setCanRequestPackageInstalls(false) }
        neu()
        zeile.performClick()
        assertEquals(ctx.getString(R.string.neu_erlauben), blatt()?.text.toString())
        knopf(0)
        val seite = shadowOf(a).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, seite.action)
        assertEquals("package:${ctx.packageName}", seite.dataString)
        assertNull("nothing loads before the yes", NeueVersion.lauf)
        neu()
        assertEquals("back without a yes: said", NeueVersion.Lauf.Fehler(R.string.neu_darf_nicht), NeueVersion.lauf)
        neu()
        assertTrue("and asked for once only", zeile.text.contains("darf noch keine Apps"))
    }

    @Test
    fun whatPlaysHereIsNeverStoppedUnasked() {
        NeueVersion(a, zeile, "4.1.46") { true }.vorne()
        zeile.performClick()
        assertEquals(ctx.getString(R.string.neu_musik), blatt()?.text.toString())
        ShadowDialog.getLatestDialog().cancel()
        assertNull(NeueVersion.lauf)
    }

    @Test
    fun aLoadedOneWaitsForTheTapAndGoesToAndroidsInstaller() {
        val datei = File(ctx.cacheDir, "neu/homes.apk").apply { parentFile!!.mkdirs(); writeText("x") }
        NeueVersion.lauf = NeueVersion.Lauf.Geladen(datei)
        neu()
        assertNull("nothing by itself", shadowOf(a).nextStartedActivity)
        zeile.performClick()
        val los = shadowOf(a).nextStartedActivity
        @Suppress("DEPRECATION") assertEquals(Intent.ACTION_INSTALL_PACKAGE, los.action)
        assertEquals("content", los.data?.scheme)
        assertTrue(los.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        datei.delete()
        zeile.performClick()
        assertEquals("cleared by Android meanwhile", NeueVersion.Lauf.Fehler(R.string.neu_geht_nicht), NeueVersion.lauf)
    }

    @Test
    fun aFailureSaysWhyAndOffersTheBrowser() {
        NeueVersion.lauf = NeueVersion.Lauf.Fehler(R.string.neu_kam_nicht)
        neu()
        assertTrue(zeile.text.startsWith("Die neue Version ist nicht angekommen."))
        zeile.performClick()
        knopf(1)
        assertEquals(Herunterladen.adresse("4.1.47"), shadowOf(a).nextStartedActivity?.dataString)
    }

    @Test
    fun theLastFileGoesWhenThePageComesBack() {
        val datei = File(ctx.cacheDir, "neu/homes.apk").apply { parentFile!!.mkdirs(); writeText("x") }
        neu()
        assertFalse(datei.exists())
    }
}
