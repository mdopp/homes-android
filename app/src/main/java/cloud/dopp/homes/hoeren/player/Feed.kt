package cloud.dopp.homes.hoeren.player

import androidx.core.text.HtmlCompat
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * A podcast's feed, read by the phone from its publisher. It is a stranger's XML: no document type and no entity of
 * its own is resolved, every text is cut, reading ends after [HOECHSTENS] episodes or [GRENZE] bytes, and
 * of its HTML only the plain words are kept.
 */
object Feed {
    private const val HOECHSTENS = 300
    private const val GRENZE = 30L * 1024 * 1024
    private const val TEXT = 500
    private const val ADRESSE = 2000
    private const val WORTE = 1200
    private const val ROH = 50_000

    /** Older episodes keep no description: the phone reads its record at every start. */
    private const val MIT_WORTEN = 100
    private const val WARTEN = 15_000
    private const val ITEM = "item"
    private const val OFFEN = "http://"
    private const val SICHER = "https://"

    /** How the phone names itself to publishers: no word of its model or Android. */
    const val WER = "Homes"

    /** A publisher's address without a lock gets one: the app sends nothing in the clear. */
    fun sicher(url: String): String = if (url.startsWith(OFFEN)) SICHER + url.substring(OFFEN.length) else url

    /** The feed as it is now. Blocking. */
    @Throws(IOException::class)
    fun laden(feed: String, podcast: String): Podcast {
        val c = URL(sicher(feed)).openConnection() as? HttpURLConnection ?: throw IOException("no web address")
        try {
            c.connectTimeout = WARTEN
            c.readTimeout = WARTEN
            c.setRequestProperty("User-Agent", WER)
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("feed: ${c.responseCode}")
            return lesen(Begrenzt(c.inputStream, GRENZE), feed, podcast)
        } catch (e: XmlPullParserException) {
            throw IOException("no feed", e)
        } finally {
            c.disconnect()
        }
    }

    /** [ein] as a feed: its episodes newest first, and the first word of the channel on itself. */
    fun lesen(ein: InputStream, feed: String, podcast: String): Podcast {
        val x = XmlPullParserFactory.newInstance().newPullParser()
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        x.setInput(ein, null)
        val folgen = LinkedHashMap<String, Stueck>()
        val worte = HashMap<String, String>()
        while (folgen.size < HOECHSTENS && x.next() != XmlPullParser.END_DOCUMENT) {
            if (x.eventType != XmlPullParser.START_TAG) continue
            if (x.name == ITEM) folge(x, feed, podcast)?.let { folgen.putIfFehlt(it) } else if (x.depth in KANAL) merken(x, worte)
        }
        val bild = adresse(worte[BILD]) ?: adresse(worte["url"])
        val sortiert = folgen.values.sortedByDescending { it.am }.mapIndexed { i, s -> if (i < MIT_WORTEN) s else s.copy(text = "", marken = emptyList()) }
        return Podcast(feed, podcast, sortiert, bild, adresse(worte["link"]), worum(worte))
    }

    private fun LinkedHashMap<String, Stueck>.putIfFehlt(s: Stueck) {
        if (s.id !in this) put(s.id, s)
    }

    /** The channel's own elements, and those of its `<image>`. */
    private val KANAL = 3..4
    private const val BILD = "itunes:image"
    private const val KAPITEL = "podcast:chapters"
    private val WORUM = listOf("description", "itunes:summary", "itunes:subtitle", "content:encoded")
    private val WORT = WORUM + listOf("title", "guid", "pubDate", "itunes:duration", "link", "url")

    /** Keeps the element [x] stands on in [worte], the first of its name. */
    private fun merken(x: XmlPullParser, worte: HashMap<String, String>) {
        val name = x.name
        if (name in worte) return
        when (name) {
            BILD -> worte[name] = x.getAttributeValue(null, "href").orEmpty().trim()
            // the standard says url, Podigee writes href
            KAPITEL -> worte[name] = (x.getAttributeValue(null, "url") ?: x.getAttributeValue(null, "href")).orEmpty().trim()
            in WORUM -> worte[name] = text(x, ROH)
            in WORT -> worte[name] = text(x)
        }
    }

    /** A web address of the publisher's, never in the clear; null when it is none. */
    private fun adresse(url: String?): String? = url?.takeIf { it.length < ADRESSE }?.let(::sicher)?.takeIf { it.startsWith(SICHER) }

    /** What it is about, in plain words: no tag, no link and no picture of its HTML. */
    private fun worum(worte: Map<String, String>): String {
        val t = WORUM.firstNotNullOfOrNull { worte[it]?.ifBlank { null } }?.let(::klar) ?: return ""
        return if (t.length <= WORTE) t else t.take(WORTE).substringBeforeLast(' ') + " …"
    }

    private fun klar(html: String) = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", "").replace(LEER, "\n").trim()

    /** The time marks in any of its words. */
    private fun marken(worte: Map<String, String>, dauer: Double): List<Kapitel> =
        WORUM.mapNotNull { worte[it] }.distinct().firstNotNullOfOrNull { h -> if (':' in h) Kapitel.ausText(klar(zeilen(h)), dauer).ifEmpty { null } else null }.orEmpty()

    /** Words without any tag have their lines as they are, and HTML would run them together. */
    private fun zeilen(h: String) = if ('<' in h) h else h.replace("\n", "<br>")

    private val LEER = Regex("""\s*\n\s*""")

    /** One `<item>`; null without a sound file. */
    private fun folge(x: XmlPullParser, feed: String, podcast: String): Stueck? {
        val tiefe = x.depth
        val worte = HashMap<String, String>()
        var ton: Teil? = null
        while (!(x.next() == XmlPullParser.END_TAG && x.depth == tiefe)) {
            if (x.eventType == XmlPullParser.END_DOCUMENT) return null
            if (x.eventType != XmlPullParser.START_TAG || x.depth != tiefe + 1) continue
            if (x.name == "enclosure") ton = ton ?: tonAus(x) else merken(x, worte)
        }
        val t = ton ?: return null
        val id = Stueck.folgeId(feed, worte["guid"].orEmpty().ifEmpty { t.uri })
        val dauer = dauer(worte["itunes:duration"].orEmpty())
        val titel = worte["title"].orEmpty().take(TEXT).ifEmpty { podcast }
        return Stueck(id, titel, podcast, dauer, zeit(worte["pubDate"].orEmpty()), listOf(t.copy(key = id, dauer = dauer)), feed, adresse(worte[BILD]), worum(worte), adresse(worte[KAPITEL]), null, marken(worte, dauer))
    }

    /** An enclosure that is sound: by its type, or without one by its ending. */
    private fun tonAus(x: XmlPullParser): Teil? {
        val url = x.getAttributeValue(null, "url").orEmpty().trim()
        val art = x.getAttributeValue(null, "type").orEmpty().trim().lowercase(Locale.ROOT)
        val ton = if (art.isEmpty()) ENDUNG.containsMatchIn(url) else art.startsWith("audio/")
        val adresse = sicher(url)
        if (!ton || url.length > ADRESSE || !adresse.startsWith(SICHER)) return null
        return Teil("", adresse, 0.0, x.getAttributeValue(null, "length").orEmpty().trim().toLongOrNull()?.coerceAtLeast(0) ?: 0)
    }

    private val ENDUNG = Regex("""\.(mp3|m4a|aac|ogg|opus)(\?|$)""", RegexOption.IGNORE_CASE)

    /** The element's text, its children's left out. */
    private fun text(x: XmlPullParser, hoechstens: Int = ADRESSE): String {
        val tiefe = x.depth
        val b = StringBuilder()
        while (!(x.next() == XmlPullParser.END_TAG && x.depth == tiefe) && x.eventType != XmlPullParser.END_DOCUMENT) {
            if (x.eventType == XmlPullParser.TEXT && x.depth == tiefe && b.length < hoechstens) b.append(x.text)
        }
        return b.toString().trim().take(hoechstens)
    }

    /** `3723`, `62:03` or `1:02:03` in seconds; 0 when it says none. */
    fun dauer(s: String): Double {
        val teile = s.trim().split(':').map { it.toDoubleOrNull() ?: return 0.0 }
        return if (teile.size > 3) 0.0 else teile.fold(0.0) { summe, t -> summe * 60 + t }.coerceIn(0.0, 1e6)
    }

    /** An RFC 822 date in Unix milliseconds; 0 when it says none. */
    fun zeit(s: String): Long {
        for (muster in listOf("EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss z", "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z")) {
            try {
                return SimpleDateFormat(muster, Locale.US).parse(s.trim())?.time ?: 0
            } catch (ignored: ParseException) {
                continue
            }
        }
        return 0
    }

    /** A stream that ends with an error after [rest] bytes. */
    private class Begrenzt(ein: InputStream, private var rest: Long) : FilterInputStream(ein) {
        override fun read(): Int = super.read().also { if (it >= 0) zaehlen(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { zaehlen(it) }
        private fun zaehlen(n: Int) {
            rest -= n.coerceAtLeast(0)
            if (rest < 0) throw IOException("the feed is too large")
        }
    }
}
