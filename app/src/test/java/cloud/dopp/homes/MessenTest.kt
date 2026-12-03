package cloud.dopp.homes

import cloud.dopp.homes.messen.Art
import cloud.dopp.homes.messen.Freigabe
import cloud.dopp.homes.messen.Ipp
import cloud.dopp.homes.messen.MessenClient
import cloud.dopp.homes.messen.Messgeraet
import cloud.dopp.homes.messen.Messung
import cloud.dopp.homes.messen.Ziel
import cloud.dopp.homes.realtime.RealtimeProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Das Telefon misst für die Werkstatt (homes ADR 0006): what a phone may measure (§3, each refusal), what counts as
 * the house, IPP's request and reply, the redirect rules and the body only from the LAN, the reply's parsing and the
 * phone's own count.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MessenTest {

    private fun m(art: Art, ziel: String, port: Int? = null, kopf: Boolean = false) =
        Messung("m1", art, ziel, port, false, kopf, "Prüfe $ziel", "claude:werkstatt", 0)

    @Test
    fun einZielNichtMehr() {
        assertNull(Ziel.pruefen(m(Art.TCP, "drucker.local", 631)))
        assertNull(Ziel.pruefen(m(Art.PING, "192.168.1.20")))
        assertNull(Ziel.pruefen(m(Art.DNS, "example.org")))
        assertNull(Ziel.pruefen(m(Art.HTTP, "https://example.org/a?b=1")))
        assertNull(Ziel.pruefen(m(Art.IPP, "ipp://drucker.local/ipp/print")))
        assertNull(Ziel.pruefen(m(Art.MDNS, "_ipp._tcp")))
        assertNull(Ziel.pruefen(m(Art.MDNS, "drucker.local")))
        assertNull(Ziel.pruefen(m(Art.NETINFO, "")))
        assertNull(Ziel.pruefen(m(Art.PING, "[fe80::1]")))
        val nein = listOf(
            m(Art.TCP, "drucker.local") to "fehlt der Port",
            m(Art.TCP, "drucker.local", 70000) to "1 bis 65535",
            m(Art.PING, "192.168.1.1-20") to "Bereich",
            m(Art.PING, "10.0.0.0/24") to "nur eins",
            m(Art.PING, "*.example.org") to "nur eins",
            m(Art.PING, "a.example,b.example") to "nur eins",
            m(Art.PING, "127.0.0.1") to "nicht sich selbst",
            m(Art.PING, "::1") to "nicht sich selbst",
            m(Art.PING, "0.0.0.0") to "nicht sich selbst",
            m(Art.PING, "255.255.255.255") to "nicht sich selbst",
            m(Art.PING, "224.0.0.251") to "nicht sich selbst",
            m(Art.PING, "localhost") to "nicht sich selbst",
            m(Art.PING, "") to "fehlt das Ziel",
            m(Art.HTTP, "https://u:p@example.org/") to "Name und Passwort",
            m(Art.HTTP, "ftp://example.org/") to "beginnt nicht",
            m(Art.IPP, "http://drucker.local/") to "beginnt nicht",
            m(Art.MDNS, "example.org") to ".local",
        )
        nein.forEach { (x, wort) ->
            val grund = Ziel.pruefen(x)
            assertNotNull("$x was let through", grund)
            assertTrue("$x: $grund", grund!!.contains(wort))
        }
    }

    @Test
    fun wasDasHausIst() {
        val box = "www.dopp.cloud"
        fun a(s: String) = InetAddress.getByName(s)
        assertTrue(Ziel.istLan("drucker.local", emptyList(), box))
        assertTrue(Ziel.istLan("drucker", emptyList(), box))
        assertTrue(Ziel.istLan("photos.dopp.cloud", emptyList(), box))
        assertTrue(Ziel.istLan("dopp.cloud", emptyList(), box))
        assertTrue(Ziel.istLan("192.168.1.5", emptyList(), box))
        assertTrue(Ziel.istLan("nas.example.org", listOf(a("10.0.0.4")), box))
        assertTrue(Ziel.istLan("[fd00::4]", emptyList(), box))
        assertTrue(Ziel.istLan("169.254.1.1", emptyList(), box))
        assertFalse(Ziel.istLan("example.org", listOf(a("93.184.216.34")), box))
        assertFalse("one public address is enough to keep the body back", Ziel.istLan("x.example.org", listOf(a("10.0.0.4"), a("8.8.8.8")), box))
        assertFalse(Ziel.istLan("example.org", emptyList(), null))
        assertFalse(Ziel.istLan("notdopp.cloud", emptyList(), box))
    }

    /** A printer's reply, built byte by byte as IPP writes it: state, two reasons, a message, two markers. */
    private fun druckerAntwort(): ByteArray {
        val b = ByteArrayOutputStream()
        val d = DataOutputStream(b)
        fun w(tag: Int, n: String, v: ByteArray) {
            d.writeByte(tag); d.writeShort(n.length); d.writeBytes(n); d.writeShort(v.size); d.write(v)
        }
        fun t(tag: Int, n: String, v: String) = w(tag, n, v.toByteArray())
        fun i(tag: Int, n: String, v: Int) = w(tag, n, byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte()))
        d.writeShort(0x0101); d.writeShort(0x0000); d.writeInt(1)
        d.writeByte(0x01)
        t(0x47, "attributes-charset", "utf-8")
        d.writeByte(0x04) // printer-attributes-tag
        i(0x23, "printer-state", 5)
        t(0x44, "printer-state-reasons", "media-empty-error")
        t(0x44, "", "toner-low-warning")
        t(0x41, "printer-state-message", "Papier fehlt")
        t(0x41, "printer-make-and-model", "Brother HL-L2350DW")
        t(0x42, "marker-names", "Black Toner")
        t(0x42, "", "Drum")
        i(0x21, "marker-levels", 12)
        i(0x21, "", 80)
        d.writeByte(0x03)
        return b.toByteArray()
    }

    @Test
    fun ippHinUndZurueck() {
        val a = Ipp.anfrage("ipp://drucker.local/ipp/print")
        assertEquals(listOf<Byte>(1, 1, 0, 0x0B), a.take(4))
        assertEquals("ends with end-of-attributes", 0x03.toByte(), a.last())
        val gelesen = Ipp.lesen(a)!!
        assertEquals("ipp://drucker.local/ipp/print", gelesen.text("printer-uri"))
        assertEquals(Ipp.GEFRAGT, gelesen.texte("requested-attributes"))
        val r = Ipp.lesen(druckerAntwort())!!
        assertTrue(r.erfolg)
        assertEquals(listOf(5), r.zahlen("printer-state"))
        assertEquals("angehalten", Ipp.zustand(r.zahlen("printer-state").first()))
        assertEquals(listOf("media-empty-error", "toner-low-warning"), r.texte("printer-state-reasons"))
        assertEquals(listOf(12, 80), r.zahlen("marker-levels"))
        assertEquals("Brother HL-L2350DW", r.text("printer-make-and-model"))
        assertNull("cut in a value", Ipp.lesen(druckerAntwort().copyOf(30)))
        assertNull(Ipp.lesen(ByteArray(3)))
    }

    /** A server on loopback answering each connection with the next of [antworten], its request kept. */
    private fun server(vararg antworten: (Int) -> ByteArray): Pair<Int, MutableList<String>> {
        val s = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val gesehen = mutableListOf<String>()
        thread(isDaemon = true) {
            for (a in antworten) {
                s.accept().use { c ->
                    val ein = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val kopf = generateSequence { ein.readLine()?.takeIf { it.isNotEmpty() } }.toList()
                    synchronized(gesehen) { gesehen += kopf.joinToString("\n") }
                    val laenge = kopf.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
                    repeat(laenge) { ein.read() }
                    c.getOutputStream().write(a(s.localPort))
                }
            }
            s.close()
        }
        return s.localPort to gesehen
    }

    private fun http(status: String, kopf: String = "", body: String = "") =
        "HTTP/1.1 $status\r\n${kopf}Content-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray(Charsets.ISO_8859_1)

    @Test
    fun weiterleitungenNurHttpUndDerKoerperNurAusDemHaus() {
        val (port, gesehen) = server(
            { p -> http("302 Found", "Location: http://localhost:$p/da\r\n") },
            { _ -> http("200 OK", "Server: Drucker\r\nContent-Type: text/html\r\n", "<h1>Hallo</h1>" + "x".repeat(3000)) },
        )
        val e = Messgeraet(null, "www.dopp.cloud", selbstErlaubt = true).messen(m(Art.HTTP, "http://localhost:$port/"))
        assertTrue(e.zusammenfassung, e.ok)
        assertTrue(e.zusammenfassung, e.zusammenfassung.startsWith("HTTP 200 in ") && e.zusammenfassung.contains("nach 1 Weiterleitung"))
        assertEquals(2, e.daten.getJSONArray("kette").length())
        assertEquals("Drucker", e.daten.getString("server"))
        assertEquals("the first 2 KB only", 2048, e.daten.getString("koerper").length)
        assertTrue(gesehen.all { !it.contains("Cookie") && !it.contains("Authorization") && it.startsWith("GET ") })

        val (p2, _) = server({ _ -> http("301 Moved", "Location: ftp://example.org/x\r\n") })
        val ftp = Messgeraet(null, null, selbstErlaubt = true).messen(m(Art.HTTP, "http://127.0.0.1:$p2/"))
        assertTrue(ftp.zusammenfassung, ftp.zusammenfassung.contains("HTTP 301") && ftp.zusammenfassung.contains("nicht verfolgt"))
        assertFalse("a public-looking literal on loopback is no house: no body", ftp.daten.has("koerper"))
    }

    @Test
    fun hoechstensFuenfWeiterleitungen() {
        val schleife = Array<(Int) -> ByteArray>(6) { { p -> http("302 Found", "Location: http://127.0.0.1:$p/\r\n") } }
        val (port, _) = server(*schleife)
        val e = Messgeraet(null, null, selbstErlaubt = true).messen(m(Art.HTTP, "http://127.0.0.1:$port/"))
        assertTrue(e.zusammenfassung, e.zusammenfassung.contains("mehr als 5 Weiterleitungen"))
        assertEquals(6, e.daten.getJSONArray("kette").length())
    }

    @Test
    fun einDruckerUeberIpp() {
        val body = druckerAntwort()
        val (port, gesehen) = server({ _ -> "HTTP/1.1 200 OK\r\nContent-Type: application/ipp\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray() + body })
        val e = Messgeraet(null, null, selbstErlaubt = true).messen(m(Art.IPP, "ipp://127.0.0.1:$port/ipp/print"))
        assertTrue(e.zusammenfassung, e.ok)
        assertEquals("Drucker angehalten (media-empty-error, toner-low-warning) · Black Toner 12 % · Drum 80 %", e.zusammenfassung)
        assertEquals("POST /ipp/print HTTP/1.1", gesehen.single().lines().first())
        assertTrue(gesehen.single().contains("Content-Type: application/ipp"))
    }

    @Test
    fun eineVerbindungUndKeine() {
        val (port, _) = server({ _ -> ByteArray(0) })
        val ja = Messgeraet(null, null, selbstErlaubt = true).messen(m(Art.TCP, "127.0.0.1", port))
        assertTrue(ja.zusammenfassung, ja.ok && ja.zusammenfassung.startsWith("verbunden in "))
        val zu = ServerSocket(0).let { val p = it.localPort; it.close(); p }
        val nein = Messgeraet(null, null, selbstErlaubt = true).messen(m(Art.TCP, "127.0.0.1", zu))
        assertFalse(nein.ok)
        assertEquals("Die Verbindung wird abgelehnt.", nein.fehler)
        val selbst = Messgeraet(null, null).messen(m(Art.TCP, "127.0.0.1", port))
        assertFalse("the phone never measures itself", selbst.ok)
    }

    @Test
    fun homesAntwortGelesen() {
        val l = MessenClient.messungenAus(
            """{"messungen":[{"id":"7","art":"tcp","ziel":"drucker.local","port":631,"tls":true,"kopf":false,""" +
                """"beschreibung":"Ist drucker.local auf Port 631 erreichbar?","von":"claude:werkstatt","bis_ms":1764800000000},""" +
                """{"id":"8","art":"portscan","ziel":"x"},{"art":"ping","ziel":"y"}]}""",
        )
        assertEquals(1, l.size)
        assertEquals(Messung("7", Art.TCP, "drucker.local", 631, true, false, "Ist drucker.local auf Port 631 erreichbar?", "claude:werkstatt", 1764800000000), l[0])
        assertEquals(MessenClient.Antwort.Ok, MessenClient.antwortAus(200, """{"ok":true}"""))
        assertEquals(MessenClient.Antwort.Abgelehnt(409, "Ein anderes Telefon hat schon geantwortet, oder die Anfrage ist abgelaufen."),
            MessenClient.antwortAus(409, """{"fehler":"Ein anderes Telefon hat schon geantwortet, oder die Anfrage ist abgelaufen."}"""))
        assertTrue(MessenClient.messungenAus("kein json").isEmpty())
    }

    @Test
    fun dreissigInZehnMinuten() {
        val jetzt = 10_000_000L
        val kette = (0 until 30).joinToString(",") { (jetzt - it * 1000L).toString() } + ",${jetzt - Freigabe.FENSTER_MS - 1}"
        assertEquals(30, Freigabe.imFenster(kette, jetzt).size)
        assertEquals("older than ten minutes no longer counts", 0, Freigabe.imFenster("${jetzt - Freigabe.FENSTER_MS}", jetzt).size)
    }

    @Test
    fun derStromBringtMessungen() {
        assertEquals(RealtimeProtocol.MessungEvent("7"), RealtimeProtocol.frame("messung", """{"id":"7"}"""))
        assertNull(RealtimeProtocol.frame("messung", """{"id":""}"""))
        assertNull(RealtimeProtocol.frame("messung", "kaputt"))
    }
}
