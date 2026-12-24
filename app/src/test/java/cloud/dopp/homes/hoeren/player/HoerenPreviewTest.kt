package cloud.dopp.homes.hoeren.player

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.RepoFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * „Podcasts und Hörbücher“ as it looks: the list, one podcast, an episode playing, a book, a speaker that could not
 * seek, and no net; drawn into `build/widget-preview/hoeren-<name>.png` (and `$WIDGET_PREVIEW_DIR`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class HoerenPreviewTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ctx: Context = ContextThemeWrapper(app, R.style.Theme_Homes)
    private val dunkel: Context = ContextThemeWrapper(app.createConfigurationContext(Configuration(app.resources.configuration).apply { uiMode = Configuration.UI_MODE_NIGHT_YES }), R.style.Theme_Homes)
    private val getippt = ArrayList<String>()

    private val feed = "https://politik.example/rss"
    private val wissen = "https://wissen.example/rss"

    private fun folge(feed: String, von: String, n: Int, titel: String, dauer: Double, tag: Long, bild: String? = null, text: String = ""): Stueck {
        val id = Stueck.folgeId(feed, "$n")
        return Stueck(id, titel, von, dauer, TAG0 - tag * 86_400_000, listOf(Teil(id, "https://cdn.example/$n.mp3", dauer, 0)), feed, bild, text)
    }

    private val eins = folge(feed, "Politik der Woche", 1, "Folge 412: Was der Haushalt für die Städte bedeutet", 4510.0, 1, "https://politik.example/412.jpg", WORUM)
    private val zwei = folge(wissen, "Wissen am Morgen", 2, "Warum Schnee leise macht", 720.0, 0)
    private val drei = folge(feed, "Politik der Woche", 3, "Folge 411: Die Bahn und ihre Brücken", 5120.0, 8, text = "Jede achte Brücke ist älter als hundert Jahre. Was kostet es, sie zu erneuern, und wer entscheidet darüber?")
    private val wal = Stueck(Stueck.buchId("b1"), "Der weiße Wal", "Klassiker der See", 87_300.0, 0, listOf(Teil("b/1", "/napi/x", 87_300.0, 0)))
    private val insel = Stueck(Stueck.buchId("b2"), "Die geheime Insel", "Abenteuer", 41_000.0, 0, emptyList())

    @Before
    fun setUp() {
        Laden.fehler.clear()
        Laden.laeuft.clear()
        val a = Ablage.von(app)
        a.podcastsVonHomes(Wissen(listOf(Podcast(feed, "Politik der Woche", emptyList()), Podcast(wissen, "Wissen am Morgen", emptyList())), emptyList(), emptyMap()))
        a.folgen(Podcast(feed, "", listOf(eins, drei), "https://politik.example/podcast.jpg", null, "Zwei Stimmen, eine Woche: was in den Parlamenten geschah und was davon bei uns ankommt."))
        malen("https://politik.example/412.jpg", Color.rgb(176, 84, 48), "412")
        malen("https://politik.example/podcast.jpg", Color.rgb(44, 92, 132), "PdW")
        a.folgen(Podcast(wissen, "", listOf(zwei)))
        a.buecherVonHomes(Wissen(emptyList(), listOf(wal, insel), emptyMap()))
        a.buch(wal)
        a.merken(eins.id, Stelle(1840.0, 4510.0, false, 20))
        a.merken(wal.id, Stelle(30_120.0, 87_300.0, false, 10))
    }

    /** A publisher's picture as it is once loaded. */
    private fun malen(url: String, farbe: Int, wort: String) {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val stift = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 190f
            textAlign = Paint.Align.CENTER
        }
        Canvas(b).run {
            drawColor(farbe)
            drawText(wort, 256f, 320f, stift)
        }
        Bilder.behalten(app, url, b)
        Bilder.holen(app, listOf(url))
    }

    @After
    fun tearDown() {
        Laden.fehler.clear()
        Laden.laeuft.clear()
    }

    private val taten = object : ListeTaten {
        override fun spielen(s: Stueck) { getippt += "spielen ${s.titel}" }
        override fun knopf(s: Stueck, tat: Tat) { getippt += "$tat ${s.titel}" }
        override fun podcast(p: Podcast) { getippt += "podcast ${p.titel}" }
        override fun alleBuecher() { getippt += "alle" }
        override fun abonnieren(link: String) { getippt += "abo $link" }
        override fun immer(p: Podcast, an: Boolean) { getippt += "immer $an" }
        override fun beenden(p: Podcast) { getippt += "ende ${p.titel}" }
    }

    private fun zeilen(ohneNetz: Boolean = false, p: Podcast? = null): List<Zeile> =
        Liste(ctx, Ablage.von(app), Speicher.von(app), ohneNetz).run { if (p == null) alles(false) else podcast(p) }

    private fun liste(zeilen: List<Zeile>, kopf: String? = null, satz: String? = null, name: String): View {
        val v = LayoutInflater.from(ctx).inflate(R.layout.activity_hoeren, null)
        kopf?.let { v.findViewById<TextView>(R.id.hoeren_kopf).text = it }
        v.findViewById<TextView>(R.id.hoeren_stand).apply {
            text = satz
            isVisible = satz != null
        }
        v.findViewById<View>(R.id.hoeren_nochmal).isVisible = satz != null
        v.findViewById<RecyclerView>(R.id.hoeren_liste).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = ListeAnsicht(taten).also { it.submitList(zeilen) }
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        malen(v, name)
        return v
    }

    private fun malen(v: View, name: String, b: Int = ctx.resources.displayMetrics.widthPixels, h: Int = ctx.resources.displayMetrics.heightPixels) {
        if (v.background == null) v.setBackgroundResource(R.color.gestaltung_bg)
        v.measure(View.MeasureSpec.makeMeasureSpec(b, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, b, h)
        val out = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(out))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "hoeren-$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun texte(v: View): List<String> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texte(v.getChildAt(it)) }
        is TextView -> if (v.isVisible) listOf(v.text.toString()) else emptyList()
        else -> emptyList()
    }

    @Test
    fun theListBegunFirstThenNewThenBooks() {
        Ablage.von(app).wuenschen(eins.id, Wunsch.JETZT)
        Laden.laeuft[eins.id] = 43
        Ablage.von(app).wuenschen(zwei.id, Wunsch.WLAN)
        val z = zeilen()
        val koepfe = z.filterIsInstance<Zeile.Kopf>().map { it.text }
        assertEquals(listOf("Weiterhören", "Neue Folgen", "Deine Podcasts", "Hörbücher"), koepfe)
        val reihen = z.filterIsInstance<Zeile.Reihe>()
        assertEquals("a begun one is not new too", listOf(eins, wal, zwei, drei, insel), reihen.map { it.stueck })
        assertEquals(listOf("43 %", "Laden", "Wartet auf WLAN", "Laden", "Laden"), reihen.map { it.knopf })
        assertTrue(reihen[0].unten, reihen[0].unten.endsWith("noch 45 Min."))
        assertTrue(reihen[1].unten, reihen[1].unten.endsWith("noch 15 Std. 53 Min."))
        val v = liste(z, name = "liste")
        val r = v.findViewById<RecyclerView>(R.id.hoeren_liste)
        r.findViewHolderForAdapterPosition(1)!!.itemView.run {
            performClick()
            findViewById<Button>(R.id.hoeren_knopf).performClick()
        }
        assertEquals(listOf("spielen ${eins.titel}", "NICHT_LADEN ${eins.titel}"), getippt)
    }

    @Test
    fun onePodcastWithItsSwitchAndWhyOneDidNotCome() {
        Laden.fehler[drei.id] = app.getString(R.string.hoeren_laden_fehler)
        val z = zeilen(p = Ablage.von(app).podcasts.first())
        assertEquals(Tat.LADEN, (z.last() as Zeile.Reihe).tat)
        val v = liste(z, kopf = "Politik der Woche", name = "podcast")
        assertTrue(texte(v).containsAll(listOf("Die neueste Folge immer laden", "Abo beenden", "Nochmal")))
    }

    @Test
    fun withoutANetWhatIsNotHereIsFaint() {
        val z = zeilen(ohneNetz = true)
        assertTrue(z.filterIsInstance<Zeile.Reihe>().all { it.blass })
        liste(z, satz = app.getString(R.string.hoeren_kein_netz), name = "ohne-netz")
    }

    private fun spieler(z: Spielstand, name: String): View {
        val v = LayoutInflater.from(dunkel).inflate(R.layout.activity_spieler, null)
        val gerufen = object : SpielerAnsicht.Taten {
            override fun pause() { getippt += "pause" }
            override fun springen(vor: Boolean) { getippt += "springen $vor" }
            override fun suchen(sekunden: Double) { getippt += "suchen" }
            override fun tempo() { getippt += "tempo" }
            override fun lautsprecher() { getippt += "lautsprecher" }
            override fun kapitel(vor: Boolean) { getippt += "kapitel $vor" }
        }
        SpielerAnsicht(v, gerufen).zeigen(z)
        malen(v, name)
        if (z.stueck.kapitel != null) {
            v.findViewById<View>(R.id.spieler_rolle).scrollTo(0, v.findViewById<View>(R.id.spieler_kapitel_liste).top)
            malen(v, "$name-kapitel")
        }
        return v
    }

    @Test
    fun anEpisodePlaying() {
        val v = spieler(Spielstand(eins.copy(kapitel = kapitel), 1840.0, 4510.0, spielt = true, tempo = 1.2f, bild = Bilder.quellen(Ablage.von(app), eins)), "folge")
        assertTrue(texte(v).containsAll(listOf("30:40", "−44:30", "Tempo 1,2", "Lautsprecher", WORUM, "Die Zahlen", "28:05")))
        assertEquals("Pause", v.findViewById<View>(R.id.spieler_pause).contentDescription)
        listOf(R.id.spieler_kapitel_zurueck, R.id.spieler_kapitel_vor, R.id.spieler_pause, R.id.spieler_zurueck, R.id.spieler_vor, R.id.spieler_tempo, R.id.spieler_lautsprecher).forEach { v.findViewById<View>(it).performClick() }
        assertEquals(listOf("kapitel false", "kapitel true", "pause", "springen false", "springen true", "tempo", "lautsprecher"), getippt)
    }

    @Test
    fun aBookHasOneBarOverTheWholeAndNoSpeaker() {
        val v = spieler(Spielstand(wal, 30_120.0, 87_300.0, spielt = true), "buch")
        assertTrue(texte(v).containsAll(listOf("8:22:00", "−15:53:00")))
        assertFalse(v.findViewById<View>(R.id.spieler_lautsprecher).isVisible)
    }

    @Test
    fun withoutANetThePlayerSaysWhy() {
        val v = spieler(Spielstand(zwei, 0.0, 720.0, spielt = false, satz = app.getString(R.string.hoeren_nicht_hier)), "folge-ohne-netz")
        assertEquals("Abspielen", v.findViewById<View>(R.id.spieler_pause).contentDescription)
    }

    @Test
    fun aSpeakerThatDidNotSeekIsSaid() {
        val satz = app.getString(R.string.hoeren_box_von_vorn, "Küche", "30:40")
        val v = spieler(Spielstand(eins, 1840.0, 4510.0, spielt = false, satz = satz, box = Box("media_player.x", "Küche"), bild = Bilder.quellen(Ablage.von(app), eins)), "lautsprecher")
        assertTrue(texte(v).containsAll(listOf(satz, "Hier weiterhören")))
    }

    @Test
    fun theWidgetGoesOnWithWhatWasHeard() {
        val a = Ablage.von(app)
        assertEquals("the last begun", eins, HoerenWidget.was(a))
        a.spielt(wal.id)
        assertEquals("what played last", wal.id, HoerenWidget.was(a)?.id)
        a.merken(wal.id, Stelle(87_300.0, 87_300.0, true, 30))
        a.merken(eins.id, Stelle(4510.0, 4510.0, true, 30))
        assertEquals("all heard: the newest episode", zwei, HoerenWidget.was(a))
        a.merken(eins.id, Stelle(1840.0, 4510.0, false, 40))
        val v = HoerenWidget.ansicht(app, eins, Bilder.holen(app, Bilder.quellen(a, eins))).apply(app, android.widget.FrameLayout(app))
        assertTrue(texte(v).any { it.startsWith("noch 45 Min.") })
        malen(v, "widget", 1050, 192)
        val klein = HoerenWidget.klein(app).apply(app, android.widget.FrameLayout(app))
        assertEquals(listOf("Podcasts"), texte(klein))
        malen(klein, "widget-klein", 240, 270)
        malen(HoerenWidget.ansicht(app, null, null).apply(app, android.widget.FrameLayout(app)), "widget-leer", 1050, 192)
    }

    private val kapitel = listOf(Kapitel(0.0, "Begrüßung"), Kapitel(212.0, "Was ein Haushalt überhaupt ist"), Kapitel(1685.0, "Die Zahlen"), Kapitel(2700.0, "Gespräch mit der Kämmerin"), Kapitel(3900.0, "Eure Fragen"))

    private companion object {
        const val WORUM = "Der Haushalt steht, und viele Städte rechnen nach. Wir gehen durch, was bei Schulen, Schwimmbädern und Bussen ankommt.\nZu Gast: eine Kämmerin aus dem Ruhrgebiet, die erklärt, wo sie als Erstes spart.\nDazu: was die neuen Regeln für Vereine ändern, warum die Bäder im Süden besser dastehen, und eure Fragen zur letzten Folge."
        const val TAG0 = 1_798_000_000_000L
    }
}
