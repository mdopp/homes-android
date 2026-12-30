package cloud.dopp.homes.hoeren.player

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** Where chapters come from, and where a jump goes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KapitelTest {
    private fun zahl(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    private fun rahmen(id: String, inhalt: ByteArray) = id.toByteArray() + zahl(inhalt.size) + byteArrayOf(0, 0) + inhalt
    private fun kapitel(nr: Int, ms: Int, titel: String) =
        rahmen("CHAP", "c$nr".toByteArray() + 0 + zahl(ms) + zahl(ms + 1000) + zahl(-1) + zahl(-1) + rahmen("TIT2", byteArrayOf(0) + titel.toByteArray(Charsets.ISO_8859_1)))

    private fun marke(vararg rahmen: ByteArray): ByteArray {
        val alles = ByteArrayOutputStream().also { a -> rahmen.forEach(a::write) }.toByteArray()
        val n = alles.size
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0, 0, 0, (n shr 7 and 0x7f).toByte(), (n and 0x7f).toByte()) + alles
    }

    @Test
    fun fromTheSoundFile() {
        val b = marke(rahmen("TIT2", byteArrayOf(0) + "Folge".toByteArray()), kapitel(2, 90_500, "Zürich"), kapitel(1, 0, "Anfang"))
        assertEquals(listOf(Kapitel(0.0, "Anfang"), Kapitel(90.5, "Zürich")), Kapitel.ausId3(b))
        assertEquals("one is none", emptyList<Kapitel>(), Kapitel.ausId3(marke(kapitel(1, 0, "Alles"))))
        assertEquals(emptyList<Kapitel>(), Kapitel.ausId3("kein Ton".toByteArray()))
    }

    @Test
    fun fromTheFeedsList() {
        val json = """{"version":"1.2.0","chapters":[{"startTime":60.5,"title":"B"},{"startTime":0,"title":" A "},{"startTime":30,"title":"still","toc":false},{"startTime":90}]}"""
        assertEquals(listOf(Kapitel(0.0, "A"), Kapitel(60.5, "B")), Kapitel.ausListe(json))
        assertEquals(emptyList<Kapitel>(), Kapitel.ausListe("<html>"))
    }

    @Test
    fun fromTheWords() {
        val drei = listOf(Kapitel(0.0, "Intro"), Kapitel(191.0, "Jensen Huang"), Kapitel(3661.0, "Fragen"))
        for (t in listOf("Heute:\n(00:00:00) Intro\n(00:03:11) Jensen Huang\n(01:01:01) Fragen", "0:00 - Intro\n3:11 – Jensen Huang\n1:01:01 | Fragen\nMehr: x.example", "1. 00:00 Intro\n2. [03:11] Jensen Huang\n3. 1:01:01: Fragen")) {
            assertEquals(t, drei, Kapitel.ausText(t, 4000.0))
        }
        val hinten = listOf(Kapitel(0.0, "Anfang"), Kapitel(318.0, "Rate mal"), Kapitel(618.0, "Über den Mond"), Kapitel(3042.0, "Ben lacht"))
        assertEquals("behind the title", hinten, Kapitel.ausText("Heute mit Mia:\n\nRate mal (05:18)\nÜber den Mond (10:18)\nBen lacht (50:42) Von Kim Beispiel.", 3600.0))
        val keine = emptyList<Kapitel>()
        assertEquals("two are none", keine, Kapitel.ausText("0:00 A\n1:00 B", 0.0))
        assertEquals("out of order", keine, Kapitel.ausText("5:00 A\n1:00 B\n9:00 C", 0.0))
        assertEquals("past its end", keine, Kapitel.ausText("0:00 A\n1:00 B\n9:00 C", 300.0))
        assertEquals("times of day", keine, Kapitel.ausText("18:00 Uhr A\n19:00 Uhr B\n20:15 Uhr C", 0.0))
    }

    @Test
    fun whereAJumpGoes() {
        val ks = listOf(Kapitel(10.0, "A"), Kapitel(60.0, "B"), Kapitel(120.0, "C"))
        fun vor(wo: Double) = Kapitel.ziel(ks, wo, true)
        fun zurueck(wo: Double) = Kapitel.ziel(ks, wo, false)
        assertEquals(listOf(10.0, 60.0, 120.0, null), listOf(0.0, 10.0, 60.0, 130.0).map(::vor))
        assertEquals("first its own begin, then the one before", listOf(0.0, 10.0, 60.0, 10.0, 120.0), listOf(5.0, 40.0, 90.0, 61.0, 500.0).map(::zurueck))
    }

    @Test
    fun whereAChapterEnds() {
        val ks = listOf(Kapitel(0.0, "A"), Kapitel(50.0, "B"))
        assertEquals(listOf(50.0, 100.0, null), listOf(Kapitel.ende(ks, 10.0, 100.0), Kapitel.ende(ks, 60.0, 100.0), Kapitel.ende(emptyList(), 10.0, 100.0)))
    }

    /** What was found stays when the feed is read again. */
    @Test
    fun keptOverANewReading() {
        val a = Ablage(java.nio.file.Files.createTempDirectory("ablage").toFile())
        val id = Stueck.folgeId("f", "1")
        val s = Stueck(id, "Eins", "P", 100.0, 1, listOf(Teil(id, "https://x.example/1.mp3", 100.0, 1)), "f")
        a.podcastsVonHomes(Wissen(listOf(Podcast("f", "P", emptyList())), emptyList(), emptyMap()))
        a.folgen(Podcast("f", "P", listOf(s)))
        a.kapitel(id, listOf(Kapitel(0.0, "A"), Kapitel(5.0, "B")))
        a.folgen(Podcast("f", "P", listOf(s.copy(titel = "Eins!"))))
        val vorher = a.podcasts
        assertEquals(0, a.neuSeit(vorher))
        a.folgen(Podcast("f", "P", listOf(s.copy(titel = "Eins!"), s.copy(id = Stueck.folgeId("f", "2")))))
        assertEquals("a new one counts, a new podcast does not", listOf(1, 0), listOf(a.neuSeit(vorher), a.neuSeit(emptyList())))
        assertEquals("Eins!" to 2, a.stueck(id)!!.run { titel to kapitel!!.size })
        assertEquals(a.stueck(id), Stueck.aus(a.stueck(id)!!.json()))
    }
}
