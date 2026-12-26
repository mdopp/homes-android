package cloud.dopp.homes

import cloud.dopp.homes.sicherung.AnrufXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.StringWriter
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The SyncTech XML the box imports (`msgvault import-synctech-sms`, whose
 * parser is Go's strict encoding/xml): attributes escaped so a parser gives
 * back exactly what the phone had. The file is parsed back here.
 */
class AnrufXmlTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun parse(xml: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))).documentElement

    private fun Element.kinder(name: String): List<Element> {
        val l = getElementsByTagName(name)
        return (0 until l.length).map { l.item(it) as Element }
    }

    @Test
    fun attributesAreEscaped() {
        assertEquals("a &amp; b &lt;c&gt; &quot;d&quot; &apos;e&apos;", AnrufXml.attribut("a & b <c> \"d\" 'e'"))
        assertEquals("eins&#10;zwei&#13;&#10;drei&#9;vier", AnrufXml.attribut("eins\nzwei\r\ndrei\tvier"))
        assertEquals("Grüße 😀", AnrufXml.attribut("Grüße 😀"))
        assertEquals("a�b�c�", AnrufXml.attribut("a\u0001b\uD800c￿"))
    }

    @Test
    fun callsAreTheirOwnFile() {
        val w = StringWriter()
        AnrufXml(w, utc).apply {
            anrufeAnfang(2, 0)
            anruf(listOf("number" to "+491701234567", "duration" to "62", "date" to "1762050000000", "type" to "1", "presentation" to "1"), 1_762_050_000_000, "Oma & \"Opa\"\n😀")
            anruf(listOf("number" to "", "duration" to "0", "date" to "1762050100000", "type" to "3", "presentation" to null), 1_762_050_100_000, null)
            anrufeEnde()
        }
        val wurzel = parse(w.toString())
        assertTrue(w.toString().startsWith("<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n<calls count=\"2\""))
        assertEquals("calls", wurzel.tagName)
        assertEquals("2", wurzel.getAttribute("count"))
        val anrufe = wurzel.kinder("call")
        assertEquals(listOf("Oma & \"Opa\"\n😀", "(Unknown)"), anrufe.map { it.getAttribute("contact_name") })
        assertEquals("62", anrufe[0].getAttribute("duration"))
        assertEquals("", anrufe[1].getAttribute("number"))
        assertEquals("null", anrufe[1].getAttribute("presentation"))
        assertEquals("02.11.2025 02:20:00", anrufe[0].getAttribute("readable_date"))
    }
}
