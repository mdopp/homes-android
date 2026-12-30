package cloud.dopp.homes.hoeren.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A publisher's feed is a stranger's XML: what is read of it, and what is not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FeedTest {
    private fun lesen(xml: String) = Feed.lesen(xml.byteInputStream(), "https://f.example/rss", "Lage").folgen

    private fun item(inhalt: String) = "<item>$inhalt</item>"

    private fun ton(url: String = "https://f.example/1.mp3", art: String = "audio/mpeg") = """<enclosure url="$url" type="$art" length="1234"/>"""

    @Test
    fun episodesNewestFirstWithWhatTheScreenNeeds() {
        val f = lesen(
            """<?xml version="1.0" encoding="UTF-8"?><rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>Lage</title>
            ${item("<title>Alt</title><guid>g1</guid><pubDate>Tue, 01 Dec 2026 06:00:00 +0100</pubDate><itunes:duration>1:02:03</itunes:duration>" + ton())}
            ${item("<title>Neu &amp; gut</title><guid isPermaLink='false'> g2 </guid><pubDate>Wed, 23 Dec 2026 06:00:00 GMT</pubDate><itunes:duration>1800</itunes:duration>" + ton("http://f.example/2.mp3"))}
            </channel></rss>""",
        )
        assertEquals(listOf("Neu & gut", "Alt"), f.map { it.titel })
        assertEquals(Stueck.folgeId("https://f.example/rss", "g2"), f[0].id)
        assertEquals("g2", f[0].folge)
        assertEquals(listOf(1800.0, 3723.0), f.map { it.dauer })
        assertEquals("never in the clear", "https://f.example/2.mp3", f[0].teile.single().uri)
        assertEquals(f[0].id, f[0].teile.single().key)
        assertEquals("Lage", f[0].von)
        assertEquals(1234L, f[0].teile.single().groesse)
    }

    @Test
    fun onlySoundFromTheWebAndEachOnce() {
        val f = lesen(
            "<rss><channel>" + item("<title>Text</title><guid>t</guid>") + item("<title>Bild</title><guid>v</guid>" + ton("https://f.example/v.mp4", "video/mp4")) +
                item("<title>Datei</title><guid>d</guid>" + ton("file:///data/x.mp3")) + item("<guid>g</guid>" + ton()) + item("<title>Doppelt</title><guid>g</guid>" + ton()) +
                item("<title>Ohne Kennung</title>" + ton("https://f.example/3.m4a", "")) + "</channel></rss>",
        )
        assertEquals(listOf("Lage", "Ohne Kennung"), f.map { it.titel })
        assertEquals("https://f.example/3.m4a", f[1].folge)
    }

    /** No document type of its own: neither a file of the phone nor a bomb of entities gets in. */
    @Test
    fun entitiesOfTheFeedAreNeverResolved() {
        for (dtd in listOf("""<!ENTITY x SYSTEM "file:///etc/hosts">""", """<!ENTITY a "aaaaaaaaaa"><!ENTITY x "&a;&a;&a;&a;&a;">""")) {
            val f = runCatching { lesen("""<?xml version="1.0"?><!DOCTYPE rss [$dtd]><rss><channel>${item("<title>&x;</title><guid>g</guid>" + ton())}</channel></rss>""") }
            assertFalse(f.getOrNull().orEmpty().any { it.titel.contains("aaa") || it.titel.contains("localhost") })
        }
    }

    @Test
    fun aHugeFeedEndsAndLongWordsAreCut() {
        val lang = "x".repeat(5000)
        val f = lesen("<rss><channel>" + (1..400).joinToString("") { item("<title>$lang</title><guid>g$it</guid>" + ton()) } + "</channel></rss>")
        assertEquals(300, f.size)
        assertEquals(500, f[0].titel.length)
        assertTrue("a page is no feed", runCatching { lesen("<html><body>nein<br></body></html>") }.getOrNull().orEmpty().isEmpty())
    }

    /** Words without a tag, each chapter on a line of its own and its time behind it (owner 2026-12-30). */
    @Test
    fun chaptersInPlainLines() {
        val f = lesen("<rss><channel>" + item("<guid>a</guid><description>Heute mit Mia:\n\nRate mal (05:18)\nDer Mond (10:18)\nBen lacht (50:42) Von Kim.</description>" + ton()) + "</channel></rss>")
        assertEquals(listOf("Anfang", "Rate mal", "Der Mond", "Ben lacht"), f.single().marken.map { it.titel })
    }

    /** Where the chapters are, Podigee's way too, and those its words name, also when only the long text has them. */
    @Test
    fun chaptersTheFeedSpeaksOf() {
        val worte = "<description>Kurz</description><content:encoded><![CDATA[<p>${"Wort ".repeat(900)}</p>(00:00) Intro<br>(02:17) Eins<br/>(05:56) Zwei]]></content:encoded>"
        val f = lesen(
            "<rss><channel>" + item("<guid>a</guid><podcast:chapters url='https://f.example/a.json' type='application/json+chapters'/>" + ton()) +
                item("<guid>b</guid><podcast:chapters href='https://f.example/b.json'/>" + ton()) + item("<guid>c</guid>$worte" + ton()) + "</channel></rss>",
        )
        assertEquals(listOf("https://f.example/a.json", "https://f.example/b.json", null), f.map { it.kapitelVon })
        assertEquals(listOf(Kapitel(0.0, "Intro"), Kapitel(137.0, "Eins"), Kapitel(356.0, "Zwei")), f[2].marken)
        assertEquals("Kurz", f[2].text)
    }

    @Test
    fun durationsAndDatesThatSayNothing() {
        assertEquals(listOf(0.0, 0.0, 3723.0, 65.0), listOf("", "bald", "1:02:03", "1:05").map(Feed::dauer))
        assertEquals(0L, Feed.zeit("gestern"))
        assertTrue(Feed.zeit("23 Dec 2026 06:00:00 +0000") > 0)
    }

    /** The episode's picture, else the podcast's, else the website's sign; and what it is about without its HTML. */
    @Test
    fun picturesAndWhatItIsAbout() {
        val p = Feed.lesen(
            """<rss><channel><title>Lage</title><link>http://lage.example/start</link><description>Politik, &lt;b&gt;jede&lt;/b&gt; Woche</description>
            <image><url>https://lage.example/klein.png</url><link>https://lage.example</link></image><itunes:image href="http://lage.example/gross.png"/>
            ${item("<title>A</title><guid>a</guid><itunes:image href='https://lage.example/a.jpg'/><description><![CDATA[<p>Der &amp; die</p><img src='https://zaehler.example/x.gif'><p><a href='https://x.example'>Links</a></p>]]></description>" + ton())}
            ${item("<title>B</title><guid>b</guid><description> </description><itunes:summary>${"Wort ".repeat(390)}</itunes:summary><itunes:image href='file:///data/x'/>" + ton())}
            </channel></rss>""".byteInputStream(),
            "https://f.example/rss", "Lage",
        )
        assertEquals("Politik, jede Woche", p.text)
        val (a, b) = p.folgen
        assertEquals("Der & die\nLinks", a.text)
        assertTrue(b.text.length <= 1202 && b.text.endsWith("Wort …"))
        assertEquals(null, b.bild)
        val vomPodcast = listOf("https://lage.example/gross.png", "https://lage.example/apple-touch-icon.png", "https://lage.example/favicon.ico")
        assertEquals(vomPodcast, Bilder.quellen(p))
        val ablage = Ablage(java.nio.file.Files.createTempDirectory("ablage").toFile())
        ablage.podcastsVonHomes(Wissen(listOf(Podcast("https://f.example/rss", "Lage", emptyList())), emptyList(), emptyMap()))
        ablage.folgen(p)
        assertEquals(listOf("https://lage.example/a.jpg") + vomPodcast, Bilder.quellen(ablage, a))
        assertEquals(vomPodcast, Bilder.quellen(ablage, b))
        assertEquals("kept as read", a, Stueck.aus(a.json()))
        val nurKlein = Feed.lesen("<rss><channel><image><url>https://l.example/k.png</url></image></channel></rss>".byteInputStream(), "f", "L")
        assertEquals("https://l.example/k.png", nurKlein.bild)
    }
}
