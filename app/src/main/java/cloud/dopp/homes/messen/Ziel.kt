package cloud.dopp.homes.messen

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * What a phone may measure (homes ADR 0006 §3), checked here again before anything leaves it: one host or one IP
 * literal — no list, range, CIDR or wildcard —, one port 1–65535, an http(s) or ipp(s) URL without `user:pass@`,
 * never the phone itself or nothing (loopback, any, multicast, broadcast). Pure, JVM-tested.
 */
object Ziel {

    private val NAME = Regex("""^(?=.{1,253}$)([A-Za-z0-9_]([A-Za-z0-9_-]{0,61}[A-Za-z0-9])?\.)*[A-Za-z0-9_]([A-Za-z0-9_-]{0,61}[A-Za-z0-9])?\.?$""")
    private val ZIFFERN = Regex("""^[0-9.\-]+$""")
    private val V4 = Regex("""^(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(\.(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])){3}$""")
    private val V6 = Regex("""^[0-9A-Fa-f:.]+$""")
    private val DIENST = Regex("""^_[a-z0-9-]{1,15}\._(tcp|udp)(\.local\.?)?$""")
    private const val PORT_MAX = 65535
    private const val ENDUNG = ".local"

    /** Why [m] is not measured, in German, or null when it may be. */
    fun pruefen(m: Messung): String? {
        if (m.port != null && m.port !in 1..PORT_MAX) return "Ein Port ist eine Zahl von 1 bis 65535."
        return when (m.art) {
            Art.NETINFO -> null
            Art.PING, Art.DNS -> host(m.ziel)
            Art.TCP -> if (m.port == null) "Für eine Verbindung fehlt der Port." else host(m.ziel)
            Art.MDNS -> if (DIENST.matches(m.ziel) || (m.ziel.endsWith(ENDUNG) && host(m.ziel) == null)) {
                null
            } else {
                "Gesucht wird ein Name auf .local oder eine Dienstart wie _ipp._tcp."
            }
            Art.HTTP -> url(m.ziel, setOf("http", "https"))
            Art.IPP -> url(m.ziel, setOf("ipp", "ipps"))
        }
    }

    /** A service type to browse (`_ipp._tcp`), its `.local.` left off; null when [ziel] is none. */
    fun dienst(ziel: String): String? = ziel.takeIf { DIENST.matches(it) }?.substringBefore(".local")

    /** Why [h] is no single host, or null when it is one. */
    fun host(h: String): String? {
        val bloss = h.removePrefix("[").removeSuffix("]")
        val literal = literal(bloss)
        return when {
            bloss.isEmpty() -> "Es fehlt das Ziel."
            literal != null -> if (verboten(literal)) "Das Telefon prüft nicht sich selbst und keine Sammeladresse." else null
            bloss.contains(':') -> "Das ist keine Adresse."
            ZIFFERN.matches(bloss) -> "Das ist keine einzelne Adresse; ein Bereich wird nicht geprüft."
            !NAME.matches(bloss) -> "Ein Ziel ist ein Name oder eine Adresse, nur eins."
            bloss.equals("localhost", ignoreCase = true) -> "Das Telefon prüft nicht sich selbst."
            else -> null
        }
    }

    /** An IP literal as an address, without asking any DNS; null when [h] is none. */
    fun literal(h: String): InetAddress? = when {
        V4.matches(h) -> InetAddress.getByAddress(h.split('.').map { it.toInt().toByte() }.toByteArray())
        h.contains(':') && V6.matches(h) -> runCatching { InetAddress.getByName(h) }.getOrNull()
        else -> null
    }

    /** The phone itself or nothing: loopback, any, multicast, broadcast. */
    fun verboten(a: InetAddress): Boolean =
        a.isLoopbackAddress || a.isAnyLocalAddress || a.isMulticastAddress ||
            (a is Inet4Address && a.address.all { it == 0xFF.toByte() }) ||
            (a is Inet4Address && a.address[0].toInt() == 0)

    private fun url(u: String, schemata: Set<String>): String? {
        val uri = runCatching { URI(u) }.getOrNull() ?: return "Das ist keine Adresse."
        return when {
            uri.scheme?.lowercase() !in schemata -> "Die Adresse beginnt nicht mit ${schemata.joinToString(" oder ") { "$it://" }}."
            uri.rawUserInfo != null -> "Eine Adresse mit Name und Passwort wird nicht geprüft."
            uri.host == null -> "In der Adresse fehlt der Rechner."
            uri.port != -1 && uri.port !in 1..PORT_MAX -> "Ein Port ist eine Zahl von 1 bis 65535."
            else -> host(uri.host)
        }
    }

    /**
     * Whether a body may come back (§3): a `.local` or one-label name, the box's own domain ([box], the paired
     * address' host), or every address in [adressen] private, link-local or unique-local.
     */
    fun istLan(host: String, adressen: List<InetAddress>, box: String?): Boolean {
        val h = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        val domain = box?.lowercase()?.split('.')?.let { if (it.size > 2) it.drop(1) else it }?.joinToString(".")
        val alle = (listOfNotNull(literal(h)) + adressen).distinct()
        return h.endsWith(ENDUNG) || (literal(h) == null && !h.contains('.')) ||
            (domain != null && (h == domain || h.endsWith(".$domain"))) ||
            (alle.isNotEmpty() && alle.all(::privat))
    }

    /** A private (RFC 1918), link-local or unique-local (fc00::/7) address. */
    fun privat(a: InetAddress): Boolean =
        a.isSiteLocalAddress || a.isLinkLocalAddress || (a is Inet6Address && (a.address[0].toInt() and 0xFE) == 0xFC)
}
