package cloud.dopp.homes.messen

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer

/**
 * IPP 1.1's one request a phone sends (RFC 8011 §4.2.5, homes ADR 0006 §2): Get-Printer-Attributes for the printer's
 * state, its reasons, its message, its model and its markers; and the reply read back. Bytes in, bytes out: pure,
 * JVM-tested against a fixed reply.
 */
object Ipp {

    const val TYP = "application/ipp"

    private const val GET_PRINTER_ATTRIBUTES = 0x000B
    private const val OPERATION = 0x01
    private const val ENDE = 0x03
    private const val CHARSET = 0x47
    private const val SPRACHE = 0x48
    private const val URI = 0x45
    private const val KEYWORD = 0x44
    private const val INTEGER = 0x21
    private const val BOOLEAN = 0x22
    private const val ENUM = 0x23
    private const val KOPF = 8
    private const val ERFOLG_BIS = 0xFF

    /** What the reply is read for. */
    val GEFRAGT = listOf(
        "printer-state", "printer-state-reasons", "printer-state-message", "printer-make-and-model",
        "marker-names", "marker-colors", "marker-levels",
    )

    /** The request for [druckerUri] (`ipp://…`, as Homes named it). */
    fun anfrage(druckerUri: String): ByteArray {
        val b = ByteArrayOutputStream()
        val d = DataOutputStream(b)
        d.writeShort(0x0101) // version 1.1
        d.writeShort(GET_PRINTER_ATTRIBUTES)
        d.writeInt(1)
        d.writeByte(OPERATION)
        wert(d, CHARSET, "attributes-charset", "utf-8")
        wert(d, SPRACHE, "attributes-natural-language", "de")
        wert(d, URI, "printer-uri", druckerUri)
        GEFRAGT.forEachIndexed { i, a -> wert(d, KEYWORD, if (i == 0) "requested-attributes" else "", a) }
        d.writeByte(ENDE)
        return b.toByteArray()
    }

    private fun wert(d: DataOutputStream, tag: Int, name: String, wert: String) {
        val n = name.toByteArray(Charsets.UTF_8)
        val w = wert.toByteArray(Charsets.UTF_8)
        d.writeByte(tag)
        d.writeShort(n.size)
        d.write(n)
        d.writeShort(w.size)
        d.write(w)
    }

    /** A reply: its status (0x0000–0x00FF is success) and every attribute with its values, an Int or a String. */
    data class Antwort(val status: Int, val attribute: Map<String, List<Any>>) {
        val erfolg: Boolean get() = status in 0..ERFOLG_BIS
        fun text(name: String): String? = attribute[name]?.firstOrNull()?.toString()
        fun texte(name: String): List<String> = attribute[name].orEmpty().map { it.toString() }
        fun zahlen(name: String): List<Int> = attribute[name].orEmpty().filterIsInstance<Int>()
    }

    /** [bytes] read as an IPP reply; null when they are none (too short, or cut in the middle of a value). */
    fun lesen(bytes: ByteArray): Antwort? {
        if (bytes.size < KOPF) return null
        val bb = ByteBuffer.wrap(bytes)
        bb.short // version
        val status = bb.short.toInt() and 0xFFFF
        bb.int // request id
        val out = LinkedHashMap<String, MutableList<Any>>()
        var letzter: String? = null
        while (bb.hasRemaining()) {
            val tag = bb.get().toInt() and 0xFF
            if (tag == ENDE) break
            if (tag < 0x10) continue // a group's delimiter
            val name = String(stueck(bb) ?: return null, Charsets.UTF_8)
            val roh = stueck(bb) ?: return null
            if (name.isNotEmpty()) letzter = name
            letzter?.let { out.getOrPut(it) { mutableListOf() }.add(wert(tag, roh)) }
        }
        return Antwort(status, out)
    }

    /** One value as its tag says: a number, a yes or no, else text. */
    private fun wert(tag: Int, roh: ByteArray): Any = when (tag) {
        INTEGER, ENUM -> if (roh.size == 4) ByteBuffer.wrap(roh).int else 0
        BOOLEAN -> roh.firstOrNull()?.toInt() == 1
        else -> String(roh, Charsets.UTF_8)
    }

    private fun stueck(bb: ByteBuffer): ByteArray? {
        if (bb.remaining() < 2) return null
        val n = bb.short.toInt() and 0xFFFF
        if (bb.remaining() < n) return null
        return ByteArray(n).also { bb.get(it) }
    }

    /** printer-state as the family reads it (3 idle, 4 processing, 5 stopped). */
    fun zustand(n: Int?): String = when (n) {
        3 -> "bereit"
        4 -> "druckt"
        5 -> "angehalten"
        else -> "unbekannt"
    }
}
