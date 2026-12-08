package cloud.dopp.homes.seite

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.Normalizer
import java.util.Locale

/**
 * A shared address (Teilen → Homes, owner 2026-12-08): found in the shared text, its tracking parameters dropped
 * (utm_* and the click ids of the ad networks), the site's short name for the card's line, and a file name from a
 * title. Plain functions, no network.
 */
object Adresse {
    private val URL = Regex("""https?://[^\s<>"'„“]+""", RegexOption.IGNORE_CASE)
    private val SPUR = Regex(
        "utm_[a-z_]*|fbclid|gclid|gclsrc|gbraid|wbraid|dclid|msclkid|yclid|twclid|ttclid|li_fat_id|mc_cid|mc_eid|igshid|" +
            "_hsenc|_hsmi|mkt_tok|oly_anon_id|oly_enc_id|vero_id|srsltid|_ga|_gl",
        RegexOption.IGNORE_CASE,
    )

    /** The hosts whose pages are offers („Inserat“): cars, homes, the classifieds. */
    private val INSERATE = setOf(
        "mobile.de", "autoscout24.de", "autoscout24.com", "kleinanzeigen.de", "immobilienscout24.de", "immowelt.de",
        "willhaben.at", "autoscout24.at", "pkw.de", "markt.de",
    )
    private const val DATEI_MAX = 50

    /** The first web address in [text], without its tracking; null when there is none. */
    fun aus(text: String?): String? {
        val roh = text?.let { URL.find(it)?.value } ?: return null
        return sauber(roh.trimEnd('.', ',', ';', ':', '!', '?', ')', ']'))
    }

    /** [url] without tracking parameters; an address that is no web address stays as it is. */
    fun sauber(url: String): String {
        val u = url.toHttpUrlOrNull() ?: return url
        val ganz = u.toString()
        val anfrage = u.encodedQuery ?: return ganz
        val bleibt = anfrage.split('&').filter { it.isNotEmpty() && !SPUR.matches(it.substringBefore('=')) }
        return ganz.substringBefore('?') + (if (bleibt.isEmpty()) "" else "?" + bleibt.joinToString("&")) + (u.encodedFragment?.let { "#$it" } ?: "")
    }

    /** The site's short name: `suchen.mobile.de` → `mobile.de`, `www.bbc.co.uk` → `bbc.co.uk`. */
    fun ort(url: String): String {
        val host = url.toHttpUrlOrNull()?.host ?: return url
        val teile = host.removePrefix("www.").split('.')
        val zwei = teile.size >= 3 && teile[teile.size - 2].length <= 3 && teile.last().length == 2
        return teile.takeLast(if (zwei) 3 else 2).joinToString(".")
    }

    /** „Inserat“ for an offer's site, „Seite“ for any other. */
    fun istInserat(url: String): Boolean = ort(url) in INSERATE

    /** A file name's stem from [titel]: lower case, umlauts spelled out, dashes, at most 50 characters. */
    fun dateiname(titel: String, sonst: String): String {
        val s = titel.lowercase(Locale.GERMANY)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .let { Normalizer.normalize(it, Normalizer.Form.NFD) }
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(DATEI_MAX)
            .trim('-')
        return s.ifEmpty { sonst }
    }
}
