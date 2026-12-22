package cloud.dopp.homes.e2e

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import cloud.dopp.homes.R
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.Verbindung
import cloud.dopp.homes.laufwerk.Zugang
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Random

/**
 * „Zuhause in Dateien“ on an emulator against the real Samba, started from laib's own unit (e2e/laufwerk.py): through
 * Android's documents interface, as another app sees it. One step a run; e2e/laufwerk_e2e.sh orders them.
 */
class LiveE2ELaufwerk {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val arg = InstrumentationRegistry.getArguments()
    private val cr = ctx.contentResolver
    private val autoritaet = Laufwerk.autoritaet(ctx)

    private fun uri(id: String) = DocumentsContract.buildDocumentUri(autoritaet, id)

    private fun kinder(id: String): Pair<List<String>, String?> =
        cr.query(DocumentsContract.buildChildDocumentsUri(autoritaet, id), null, null, null, null)!!.use { c ->
            val name = c.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            generateSequence { if (c.moveToNext()) c.getString(name) else null }.toList() to c.extras?.getString(DocumentsContract.EXTRA_ERROR)
        }

    /** As if Homes had handed out the account and the switch were on; the port is the emulator's way to the host. */
    private fun verbinden() {
        val z = Zugang("10.0.2.2", arg.getString("benutzer")!!, arg.getString("passwort")!!)
        Laufwerk.merken(ctx, z)
        Laufwerk.setzen(Verbindung(z, arg.getString("port")!!.toInt()))
        ctx.packageManager.setComponentEnabledSetting(
            android.content.ComponentName(ctx, "cloud.dopp.homes.laufwerk.ZuhauseProvider"),
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP,
        )
    }

    @Test
    fun arbeiten() {
        netzDa()
        verbinden()
        assertEquals(listOf("Meine Dateien", "Gemeinsam", "Meine Fotos", "Mein bisheriger Ordner") to null, kinder("zuhause"))
        // each share its own, at the top and in a folder they all have, twice: the second time from whatever is kept
        repeat(2) {
            assertEquals(setOf("Bilder"), kinder("Meine Dateien").first.toSet())
            assertEquals(setOf("Bilder", "music", "photos"), kinder("Gemeinsam").first.toSet())
            assertEquals(setOf("Bilder", "2024"), kinder("Meine Fotos").first.toSet())
            assertEquals(setOf("Bilder", "Sicherung alt"), kinder("Mein bisheriger Ordner").first.toSet())
            assertEquals(
                listOf("meins.jpg", "alle.jpg", "foto.jpg", "alt.jpg"),
                listOf("Meine Dateien", "Gemeinsam", "Meine Fotos", "Mein bisheriger Ordner").map { kinder("$it/Bilder").first.single() },
            )
        }
        assertTrue("lied.mp3" in kinder("Gemeinsam/music").first)
        assertTrue("another person's folder is not there", kinder("Gemeinsam").first.none { it.equals("ben", ignoreCase = true) })

        val ordner = DocumentsContract.createDocument(cr, uri("Meine Dateien"), Document.MIME_TYPE_DIR, "Urlaub")!!
        val gross = ByteArray(MB shl 20).also { Random(1).nextBytes(it) }
        val film = DocumentsContract.createDocument(cr, ordner, "video/mp4", "film.mp4")!!
        messen("write") { cr.openOutputStream(film)!!.use { it.write(gross) } }
        val da = MessageDigest.getInstance("SHA-256") // not the film twice in memory
        messen("read") { DigestInputStream(cr.openInputStream(film)!!, da).use { i -> ByteArray(128 shl 10).let { while (i.read(it) >= 0) Unit } } }
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(gross), da.digest())
        cr.openFileDescriptor(film, "r")!!.use { fd -> // a jump into the middle, as a player makes
            android.system.Os.lseek(fd.fileDescriptor, 5_000_000, android.system.OsConstants.SEEK_SET)
            val b = ByteArray(1000)
            assertEquals(1000, android.system.Os.read(fd.fileDescriptor, b, 0, 1000))
            assertArrayEquals(gross.copyOfRange(5_000_000, 5_001_000), b)
        }

        val zweiter = DocumentsContract.createDocument(cr, ordner, "video/mp4", "film.mp4")!!
        assertEquals("a second one does not overwrite", listOf("film (1).mp4", "film.mp4"), kinder("Meine Dateien/Urlaub").first.sorted())
        val neu = DocumentsContract.renameDocument(cr, zweiter, "abend.mp4")!!
        assertEquals("Meine Dateien/Urlaub/abend.mp4", DocumentsContract.getDocumentId(neu))
        assertTrue(DocumentsContract.deleteDocument(cr, neu))
        assertEquals(listOf("abend.mp4"), kinder("Meine Dateien/Papierkorb/Urlaub").first)

        val bild = DocumentsContract.createDocument(cr, ordner, "image/jpeg", "bild.jpg")!!
        cr.openOutputStream(bild)!!.use { Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        assertNotNull(DocumentsContract.getDocumentThumbnail(cr, bild, Point(256, 256), null))
        assertTrue("a folder goes too", DocumentsContract.deleteDocument(cr, ordner))
        assertTrue("Urlaub" !in kinder("Meine Dateien").first)
    }

    /** A freshly started emulator says it is up before its network is. */
    private fun netzDa() {
        val bis = SystemClock.elapsedRealtime() + 90_000
        while (runCatching { Socket().use { it.connect(InetSocketAddress("10.0.2.2", arg.getString("port")!!.toInt()), 2_000) } }.isFailure) {
            assertTrue("the emulator reaches the host", SystemClock.elapsedRealtime() < bis)
            SystemClock.sleep(1_000)
        }
    }

    /** The phone was removed in Homes: the box takes it no more, and the app says so. */
    @Test
    fun entfernt() {
        verbinden()
        val (liste, fehler) = kinder("Gemeinsam")
        assertEquals(emptyList<String>() to ctx.getString(R.string.laufwerk_abgelehnt), liste to fehler)
    }

    /** Away from home: a sentence, soon, in the list and for an app that opens a file. */
    @Test
    fun unterwegs() {
        verbinden()
        val seit = SystemClock.elapsedRealtime()
        assertEquals(emptyList<String>() to ctx.getString(R.string.laufwerk_draussen), kinder("Gemeinsam"))
        assertTrue("said within ten seconds", SystemClock.elapsedRealtime() - seit < 10_000)
        val e = runCatching { cr.openInputStream(uri("Gemeinsam/music/lied.mp3")) }.exceptionOrNull()
        assertTrue("$e", e is FileNotFoundException)
    }

    private fun messen(was: String, tun: () -> Unit) {
        val seit = SystemClock.elapsedRealtime()
        tun()
        val s = (SystemClock.elapsedRealtime() - seit) / 1000.0
        Log.i("LAUFWERK", "api ${Build.VERSION.SDK_INT} $was $MB MB: ${"%.1f".format(MB / s)} MB/s")
    }

    private companion object {
        const val MB = 64
    }
}
