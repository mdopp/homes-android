package cloud.dopp.homes.laufwerk

import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.laufwerk.LaufwerkClient.Antwort
import cloud.dopp.homes.teilen.Tresor
import com.hierynomus.mserref.NtStatus
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.spec.SecretKeySpec

/** „Meine Dateien zu Hause“ on the JVM; the drive itself is asked on emulators against the real Samba (e2e/laufwerk_e2e.sh). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaufwerkTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val homes = MockWebServer()
    private val alterSchluessel = Tresor.schluessel

    @Before
    fun setUp() {
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        homes.start()
    }

    @After
    fun tearDown() {
        Laufwerk.ausschalten(ctx)
        Tresor.schluessel = alterSchluessel
        TokenStore.clear(ctx)
        TokenStore.backend = null
        homes.shutdown()
    }

    @Test
    fun anIdLeadsNowhereElse() {
        assertEquals(Pfad("Gemeinsam", listOf("music", "lied.mp3")), Pfad.von("Gemeinsam/music/lied.mp3"))
        assertEquals("music\\lied.mp3", Pfad.von("Gemeinsam/music/lied.mp3")?.smb)
        assertEquals("", Pfad.von("Meine Dateien")?.smb)
        for (id in listOf("", "/", "data", "werkstatt/x", "Gemeinsam/../Meine Dateien", "Gemeinsam/", "Gemeinsam//x", "Gemeinsam/.", "Gemeinsam/a\\..\\b", "IPC$", "zuhause")) {
            assertNull(id, Pfad.von(id))
        }
        val musik = Pfad("Gemeinsam", listOf("music"))
        assertTrue(musik.kind("a").kind("b").unter(musik))
        assertFalse("music2 is not below music", Pfad("Gemeinsam", listOf("music2", "a")).unter(musik))
        assertFalse(Pfad("Meine Dateien", listOf("music", "a")).unter(musik))
        assertFalse(musik.unter(musik))
    }

    @Test
    fun aNameTheBoxTakes() {
        assertEquals("a_b_c.txt", Pfad.erlaubt("a/b:c.txt"))
        assertEquals("_", Pfad.erlaubt(" .. "))
        val da = setOf("foto.jpg", "foto (1).jpg", ".profil", "ordner")
        assertEquals("foto (2).jpg", Pfad.frei("foto.jpg", da::contains))
        assertEquals("ordner (1)", Pfad.frei("ordner", da::contains))
        assertEquals(".profil (1)", Pfad.frei(".profil", da::contains))
        assertEquals("neu.txt", Pfad.frei("neu.txt", da::contains))
    }

    @Test
    fun aFileIsReadInLargeBlocksAheadAndRight() {
        val datei = ByteArray((3 shl 20) + 12_345) { (it * 31 + (it shr 12)).toByte() }
        val gefragt = AtomicInteger()
        Bloecke(datei.size.toLong()) { o, n -> gefragt.incrementAndGet(); datei.copyOfRange(o.toInt(), o.toInt() + n) }.use { b ->
            val aus = ByteArrayOutputStream()
            val teil = ByteArray(128 shl 10)
            do {
                val n = b.lesen(aus.size().toLong(), teil.size, teil)
                aus.write(teil, 0, n)
            } while (n > 0)
            assertArrayEquals(datei, aus.toByteArray())
            assertEquals("four blocks, each asked for once", 4, gefragt.get())
            val mitte = ByteArray(10)
            assertEquals(10, b.lesen((1L shl 20) - 5, 10, mitte)) // across two blocks, after a jump back
            assertArrayEquals(datei.copyOfRange((1 shl 20) - 5, (1 shl 20) + 5), mitte)
            assertEquals(5, b.lesen(datei.size - 5L, 10, mitte))
            assertEquals(0, b.lesen(datei.size + 5L, 10, mitte))
        }
    }

    @Test
    fun aBlockThatFailedIsReadAgain() {
        var weg = true
        Bloecke(10) { _, n -> if (weg) throw IOException("weg") else ByteArray(n) { 1 } }.use { b ->
            assertTrue(runCatching { b.lesen(0, 10, ByteArray(10)) }.exceptionOrNull() is IOException)
            weg = false
            assertEquals(10, b.lesen(0, 10, ByteArray(10)))
        }
    }

    @Test
    fun whatHomesAnswers() {
        val da = """{"ok":true,"server":"192.168.1.10","benutzer":"geraet-0a1b2c3d4e5f","passwort":"geheim"}"""
        assertEquals(Antwort.Da(Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim")), LaufwerkClient.antwortAus(200, da))
        assertEquals(Antwort.Draussen, LaufwerkClient.antwortAus(409, """{"ok":false,"grund":"draussen","fehler":"Unterwegs …"}"""))
        assertEquals(Antwort.Entkoppelt, LaufwerkClient.antwortAus(401, """{"error":"unauthorized"}"""))
        assertEquals(Antwort.Nein("Noch nicht."), LaufwerkClient.antwortAus(404, """{"ok":false,"fehler":"Noch nicht."}"""))
        assertEquals("a Homes from before", Antwort.Nein(null), LaufwerkClient.antwortAus(404, """{"ok":false,"reason":"not_found"}"""))
        assertEquals(Antwort.Nein(null), LaufwerkClient.antwortAus(200, """{"ok":true,"server":"x"}"""))
    }

    @Test
    fun offUntilSwitchedOnAndOffAgainWhenItDoesNotCome() {
        val provider = ComponentName(ctx, ZuhauseProvider::class.java)
        fun an() = ctx.packageManager.getComponentEnabledSetting(provider) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        assertFalse(Laufwerk.an(ctx) || an())
        assertEquals(ctx.getString(R.string.laufwerk_entkoppelt), Laufwerk.einschalten(ctx)) // not paired
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", homes.url("/").toString()).commit() // http: only a test's
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_x")
        homes.enqueue(MockResponse().setResponseCode(409).setBody("""{"grund":"draussen"}"""))
        assertEquals(ctx.getString(R.string.laufwerk_draussen), Laufwerk.einschalten(ctx))
        // the account comes, the drive does not answer: said, and nothing is left on
        homes.enqueue(MockResponse().setBody("""{"ok":true,"server":"127.0.0.1","benutzer":"geraet-0a1b2c3d4e5f","passwort":"geheim"}"""))
        assertNotNull(Laufwerk.einschalten(ctx))
        assertFalse(Laufwerk.an(ctx) || an())
        assertEquals("POST /napi/netzlaufwerk", homes.takeRequest().run { "$method $path" })
    }

    /** Owner's field test 2026-12-22, a Samsung: the way in is the app's own, wherever Android hides „Zuhause“. */
    @Test
    fun theWayIn() {
        fun ziele(browser: Boolean): List<Intent> {
            shadowOf(ctx as Application).apply { checkActivities(true); clearNextStartedActivities() }
            if (browser) {
                val c = ComponentName("com.google.android.documentsui", "Files")
                shadowOf(ctx.packageManager).apply {
                    addActivityIfNotPresent(c)
                    addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_VIEW).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataScheme("content"); addDataType(DocumentsContract.Root.MIME_TYPE_ITEM) })
                }
            }
            for (k in listOf(LaufwerkActivity::class.java)) shadowOf(ctx.packageManager).addActivityIfNotPresent(ComponentName(ctx, k))
            val a = Robolectric.buildActivity(ZuhauseActivity::class.java).create().get()
            return generateSequence { shadowOf(a).nextStartedActivity }.toList()
        }
        assertEquals("off: the switch", listOf(LaufwerkActivity::class.java.name), ziele(browser = false).map { it.component?.className })
        Laufwerk.merken(ctx, Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        val auf = ziele(browser = true).single()
        assertEquals("com.google.android.documentsui", auf.`package`)
        assertEquals("content://cloud.dopp.homes.zuhause/root/zuhause", auf.dataString)
        assertEquals("vnd.android.document/root", auf.type)
    }

    /** Owner 2026-12-22: on by itself, but only where it may, once in a while, and never against the person's no. */
    @Test
    fun onByItself() {
        val schloss = shadowOf(ctx.getSystemService(KeyguardManager::class.java))
        fun kann(an: Boolean) = Kann.lesen("""{"version":1,"module":[{"name":"netzlaufwerk","titel":"Netzlaufwerk","an":$an}],"app":{}}""")
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", homes.url("/").toString()).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_x")
        Laufwerk.vergessen(ctx)
        val t = 1_800_000_000_000L
        schloss.setIsDeviceSecure(false)
        assertFalse("no screen lock", Laufwerk.vonSelbst(ctx, kann(true), t))
        schloss.setIsDeviceSecure(true)
        assertFalse("the box has no network drive", Laufwerk.vonSelbst(ctx, kann(false), t) || Laufwerk.vonSelbst(ctx, null, t))
        assertEquals("nobody was asked", 0, homes.requestCount)
        homes.enqueue(MockResponse().setResponseCode(409).setBody("""{"grund":"draussen"}"""))
        assertFalse("away from home: quiet", Laufwerk.vonSelbst(ctx, kann(true), t))
        assertFalse(Laufwerk.an(ctx) || Laufwerk.neu(ctx))
        assertFalse(Laufwerk.vonSelbst(ctx, kann(true), t + 60_000))
        assertEquals("not again a minute later", 1, homes.requestCount)
        homes.enqueue(MockResponse().setResponseCode(409).setBody("""{"grund":"draussen"}"""))
        Laufwerk.vonSelbst(ctx, kann(true), t + 11 * 60_000)
        assertEquals("but later", 2, homes.requestCount)
        Laufwerk.nichtMehr(ctx)
        assertFalse(Laufwerk.vonSelbst(ctx, kann(true), t + 9 * 60 * 60_000))
        assertEquals("the person's no holds", 2, homes.requestCount)
        Laufwerk.vergessen(ctx)
    }

    /** The second icon: there while it is on, also for whom an update brings it; its long press the folders, beside the app's own menu. */
    @Test
    fun theIconComesAndGoesWithTheFeature() {
        fun an() = ctx.packageManager.getComponentEnabledSetting(ZuhauseIcon.alias(ctx)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        Laufwerk.abgleichen(ctx)
        assertFalse("off: no icon", an())
        assertEquals(0, ZuhauseIcon.ordner(ctx, 5).size)
        Laufwerk.merken(ctx, Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        Laufwerk.abgleichen(ctx) // on since a version that had no icon
        assertTrue(an())
        Laufwerk.ordner(ctx, Pfad.SHARES)
        val menue = ZuhauseIcon.ordner(ctx, 3)
        assertEquals(Pfad.SHARES.take(3), menue.map { it.shortLabel.toString() })
        assertEquals(setOf(ZuhauseIcon.alias(ctx)), menue.map { it.activity }.toSet())
        assertEquals("Gemeinsam", menue[1].intent.getStringExtra("ordner"))
        Laufwerk.vergessen(ctx)
        assertFalse(an())
    }

    @Test
    fun theAccessIsKeptEncrypted() {
        Laufwerk.merken(ctx, Zugang("192.168.1.10", "geraet-0a1b2c3d4e5f", "geheim"))
        assertTrue(Laufwerk.an(ctx))
        val prefs = ctx.getSharedPreferences("tresor", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(prefs, prefs.contains("geheim") || prefs.contains("geraet-"))
        Laufwerk.ausschalten(ctx)
        assertFalse(Laufwerk.an(ctx))
    }

    @Test
    fun onlyAnEncryptedSessionOfOurOwn() {
        assertTrue(Verbindung.sicher(gast = false, anonym = false, verschluesselt = true))
        assertFalse(Verbindung.sicher(gast = true, anonym = false, verschluesselt = true))
        assertFalse(Verbindung.sicher(gast = false, anonym = true, verschluesselt = true))
        assertFalse(Verbindung.sicher(gast = false, anonym = false, verschluesselt = false))
    }

    @Test
    fun everyFailureHasItsSentence() {
        val saetze = LaufwerkFehler.Art.values().map { Laufwerk.satz(ctx, LaufwerkFehler(it)) }
        assertEquals("each says something else", saetze.size, saetze.toSet().size)
        assertTrue(Laufwerk.satz(ctx, LaufwerkFehler(LaufwerkFehler.Art.NICHT_DA)).contains("VPN"))
        assertEquals(LaufwerkFehler.Art.ABGELEHNT, Verbindung.art(NtStatus.STATUS_LOGON_FAILURE))
        assertEquals(LaufwerkFehler.Art.VOLL, Verbindung.art(NtStatus.STATUS_DISK_FULL))
        assertEquals(LaufwerkFehler.Art.NICHT_DA, runCatching { Verbindung.uebersetzt { throw IOException("weg") } }.exceptionOrNull().let { (it as LaufwerkFehler).art })
    }

    @Test
    fun awayFromHomeTheListSaysWhy() {
        Laufwerk.merken(ctx, Zugang("127.0.0.1", "geraet-0a1b2c3d4e5f", "geheim")) // nothing listens on 445 here
        val p = Robolectric.setupContentProvider(ZuhauseProvider::class.java)
        p.queryChildDocuments("Gemeinsam", null, null as String?).use {
            assertEquals(0, it.count)
            assertEquals(ctx.getString(R.string.laufwerk_draussen), it.extras.getString(DocumentsContract.EXTRA_ERROR))
        }
        p.queryRoots(null).use { assertEquals(1, it.count) } // the root is there without the box
        assertEquals(listOf("zuhause", "Gemeinsam", "Gemeinsam/a"), p.findDocumentPath(null, "Gemeinsam/a").path)
        assertEquals(listOf("Gemeinsam/a", "Gemeinsam/a/b"), p.findDocumentPath("Gemeinsam/a", "Gemeinsam/a/b").path)
        assertTrue(p.isChildDocument("zuhause", "Gemeinsam/a") && p.isChildDocument("Gemeinsam", "Gemeinsam/a/b"))
        assertFalse(p.isChildDocument("Gemeinsam/a", "Gemeinsam/ab") || p.isChildDocument("Gemeinsam", "Gemeinsam/../Meine Dateien/x"))
    }

    @Test
    fun aPictureGetsASmallOne() {
        val gross = ByteArrayOutputStream().also { Bitmap.createBitmap(2000, 1000, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        fun von(b: ByteArray, groesse: Long = b.size.toLong()) = Vorschau.von(groesse) { o, ziel ->
            minOf(ziel.size, b.size - o.toInt()).coerceAtLeast(0).also { b.copyInto(ziel, 0, o.toInt(), o.toInt() + it) }
        }
        assertNotNull(von(gross))
        assertNull("a film named .jpg is not fetched whole", von(ByteArray(300 shl 10), 13L shl 20))
    }
}
