package cloud.dopp.homes.hoeren.player

import cloud.dopp.homes.ui.KachelActivity
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.hoeren.musik.Dazu
import android.widget.Button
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
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.RepoFiles
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.hoeren.musik.MZeile
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Seiten
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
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
        a.folgen(Podcast(feed, "", listOf(eins, drei), "https://politik.example/podcast.jpg", "https://politik.example", "Zwei Stimmen, eine Woche: was in den Parlamenten geschah und was davon bei uns ankommt."))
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
        override fun laden(s: Stueck, tat: Tat) { getippt += "$tat ${s.titel}" }
        override fun halten(s: Stueck) { getippt += "halten ${s.titel}" }
        override fun weglegen(s: Stueck) { getippt += "weg ${s.titel}" }
        override fun oeffnen(o: Ort) { getippt += "oeffnen ${o.feed ?: o.autor ?: o.dazu}" }
        override fun dazu(z: Zeile.Fund) { getippt += "dazu " + z.titel }
        override fun immer(p: Podcast, an: Boolean) { getippt += "immer $an" }
        override fun beenden(p: Podcast) { getippt += "ende ${p.titel}" }
        override fun webseite(p: Podcast) { getippt += "web ${p.seite}" }
        override fun alsIcon(feed: String) { getippt += "icon $feed" }
    }

    private fun zeilen(ort: Ort = Ort(), suche: String = "", ohneNetz: Boolean = false): List<Zeile> = Liste(ctx, Ablage.von(app), Speicher.von(app), ohneNetz).zeilen(ort, suche)

    private fun suchen(was: String) = Liste(ctx, Ablage.von(app), Speicher.von(app), false).suchen(was)

    private fun liste(zeilen: List<Zeile>, kopf: String? = null, satz: String? = null, reiter: Int? = R.id.hoeren_reiter_alles, suche: String = "", laeuft: Spielstand? = null, name: String): View {
        val v = LayoutInflater.from(dunkel).inflate(R.layout.activity_hoeren, null)
        v.layoutDirection = View.LAYOUT_DIRECTION_LTR
        kopf?.let { v.findViewById<cloud.dopp.homes.ui.Kopf>(R.id.hoeren_kopf).text = it }
        v.findViewById<TextView>(R.id.hoeren_stand).apply {
            text = satz
            isVisible = satz != null
        }
        v.findViewById<View>(R.id.hoeren_nochmal).isVisible = satz != null
        v.findViewById<View>(R.id.hoeren_reiter).isVisible = reiter != null
        reiter?.let { v.findViewById<View>(it).isSelected = true }
        v.findViewById<View>(R.id.hoeren_reiter_radio).isVisible = Ablage.von(app).sender != null
        if (kopf == "Podcasts" && reiter == null) v.findViewById<TextView>(R.id.such_feld).setHint(R.string.hoeren_dazu_name)
        if (kopf == "Radiosender") v.findViewById<TextView>(R.id.such_feld).setHint(R.string.radio_name)
        v.findViewById<TextView>(R.id.such_feld).text = suche
        laeuft?.let {
            v.findViewById<View>(R.id.laeuft).isVisible = true
            LaeuftGerade.zeigen(v, it)
        }
        v.findViewById<RecyclerView>(R.id.hoeren_liste).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = ListeAnsicht(taten).also { it.submitList(zeilen) }
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        malen(v, name)
        return v
    }

    private fun malen(v: View, name: String, b: Int = ctx.resources.displayMetrics.widthPixels, h: Int = ctx.resources.displayMetrics.heightPixels) {
        if (v.background == null) v.setBackgroundColor(androidx.core.content.ContextCompat.getColor(v.context, R.color.gestaltung_bg))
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

    /** Several books of one author, in the order a shelf has them. */
    private fun regal() = Ablage.von(app).run {
        val baende = listOf(10 to 3L, 2 to 9L, 1 to 5L).map { (n, dazu) -> Stueck(Stueck.buchId("s$n"), "Die Sternwarte, Band $n", "Ida Falk", 4000.0 + n, dazu, emptyList()) }
        buecherVonHomes(Wissen(emptyList(), listOf(insel.copy(am = 7), wal) + baende, emptyMap()))
        buch(wal)
    }

    private fun titel(z: List<Zeile>) = z.map {
        when (it) {
            is Zeile.Kopf -> "# " + it.text
            is Zeile.Reihe -> it.stueck.titel
            is Zeile.Gruppe -> it.titel + ": " + it.unten
            is Zeile.Satz -> it.text
            is Zeile.Abo -> "abo"
            is Zeile.Wer -> "wer"
            is Zeile.Fund -> (if (it.da) "= " else "+ ") + it.titel
        }
    }

    private fun alles(ort: Ort = Ort(), suche: String = "") = Ablage.von(app).let { a ->
        val s = Sammlung.von(app)
        Alles(ctx, a, s, Liste(ctx, a, Speicher.von(app), false), Seiten(ctx, s, null)).zeilen(ort, suche)
    }

    private fun worte(z: List<MZeile>) = z.flatMap {
        when (it) {
            is MZeile.Kopf -> listOf("# " + it.text)
            is MZeile.Kacheln -> it.alben.map { k -> k.titel }
            is MZeile.Eintrag -> listOf(it.titel)
            is MZeile.Reihe -> listOf(it.lied.titel)
            is MZeile.Punkt -> listOf(it.name + " " + it.zahl)
            is MZeile.Wunsch -> listOf("? " + it.was)
            is MZeile.Mix -> listOf("mix")
            is MZeile.Satz -> listOf(it.text)
            is MZeile.Andere -> titel(listOf(it.zeile))
            else -> emptyList()
        }
    }

    private fun musik() {
        val jetzt = System.currentTimeMillis()
        val lied = """{"id":"l1","titel":"Nordwind","von":"Nordlicht","band":"Nordlicht","album":"Hafenjahre","album_id":"a1","dauer":200,"zuletzt_ms":$jetzt}"""
        Sammlung.von(app).vonHomes("""{"lieder":[$lied],"playlists":[{"id":"p0","name":"Homes: Dein Mix","lieder":["l1"]}],"mix":"p0"}""".byteInputStream(), "x")
        Vorrat.merke(app, Alles.SEITE, """{"zeilen":[{"stand":"nicht","name":"a.rar"},{"stand":"fertig","name":"b.zip"}],"wuensche":{"arten":["Musik","Buch"],"zeilen":[{"titel":"Amore","text":"Musik · von ben"},{"titel":"Momo","text":"Buch"},{"titel":"Dune","text":"Film"}]}}""")
    }

    private fun seite(name: String, ort: Reiter = Reiter.ALLES, suche: String = ""): HoerenActivity {
        val a = Robolectric.buildActivity(HoerenActivity::class.java, HoerenActivity.intent(app, ort)).setup().get()
        a.findViewById<TextView>(R.id.such_feld).text = suche
        a.findViewById<View>(R.id.hoeren_stand).isVisible = false // no Homes here
        a.findViewById<View>(R.id.hoeren_nochmal).isVisible = false
        repeat(30) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        malen(a.window.decorView, name)
        return a
    }

    /** Owner 2026-12-25: „Könnte da nicht einiges direkt in die "Musik" integriert werden? … Gehört als eine Liste.“ */
    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun onePageForAllThatIsHeard() {
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", "https://homes.example").commit()
        Ablage.von(app).senderVonHomes(listOf(nord, alt))
        musik()
        assertEquals(listOf("# Weiter", "Hafenjahre", eins.titel, wal.titel, "mix", "# Podcasts", "Wissen am Morgen", "Politik der Woche", "# Bücher", insel.titel, "# Radio", "Radio Nord", "Welle Alt"), worte(alles()))
        val a = seite("alles")
        val l = a.findViewById<RecyclerView>(R.id.hoeren_liste)
        fun auf() = shadowOf(a).nextStartedActivity
        l.findViewHolderForAdapterPosition(1)!!.itemView.findViewById<ViewGroup>(R.id.musik_kacheln).getChildAt(1).performClick()
        assertEquals("a tap plays on", SpielerActivity::class.java.name, auf().component?.className)
        l.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        assertTrue("„Weiter“ opens all that was heard", auf().getBooleanExtra("gehoert", false))
        fun zeile(kopf: String) = (l.adapter as cloud.dopp.homes.hoeren.musik.Ansicht).currentList.indexOfFirst { it is MZeile.Kopf && it.text == kopf }
        l.findViewHolderForAdapterPosition(zeile("Podcasts") + 1)!!.itemView.findViewById<ViewGroup>(R.id.musik_kacheln).getChildAt(1).performClick()
        assertEquals("a podcast opens", feed, auf().getStringExtra("feed"))
        fun teil(kopf: String, knopf: Int) {
            for (i in 1..100) { // a list drawn anew meanwhile has other rows
                shadowOf(android.os.Looper.getMainLooper()).idle()
                if (a.findViewById<View>(knopf).isSelected) break
                l.scrollToPosition(zeile(kopf))
                shadowOf(android.os.Looper.getMainLooper()).idle()
                l.findViewHolderForAdapterPosition(zeile(kopf))?.itemView?.performClick()
                Thread.sleep(10)
            }
            assertTrue("„$kopf“ is a part of this page", a.findViewById<View>(knopf).isSelected)
            a.findViewById<View>(R.id.hoeren_reiter_alles).performClick()
            repeat(30) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
        }
        teil("Podcasts", R.id.hoeren_reiter_podcasts)
        teil("Bücher", R.id.hoeren_reiter_buecher)
        teil("Radio", R.id.hoeren_reiter_radio)
        assertEquals(listOf("Musikdateien 1"), worte(alles(Ort(Reiter.MUSIK))).take(1))
        assertEquals("Was wir uns wünschen 1", worte(alles(Ort(Reiter.MUSIK))).last())
        assertEquals("Was wir uns wünschen 1", worte(alles(Ort(Reiter.BUECHER))).last())
        seite("teil-musik", Reiter.MUSIK)
        seite("teil-buecher", Reiter.BUECHER)
        a.findViewById<View>(R.id.such_dazu).performClick()
        malen(ShadowDialog.getLatestDialog().window!!.decorView, "plus")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun oneSearchForMusicAndTheRest() {
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", "https://homes.example").commit()
        Ablage.von(app).senderVonHomes(listOf(nord, alt))
        musik()
        assertEquals(listOf("# Lieder", "Nordwind", "# Bands und Alben", "Nordlicht", "Hafenjahre", "# Radio", "Radio Nord", "# Nicht dabei?", "? nord"), worte(alles(suche = "nord")))
        assertEquals(listOf(app.getString(R.string.suche_nichts, "xyz"), "# Nicht dabei?", "? xyz"), worte(alles(suche = "xyz")))
        seite("suche-alles", suche = "nord")
    }

    /** What was heard, music, episodes, books and stations, on one list by day; a begun one can be put away. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun whatWasHeardByDay() {
        val a = Ablage.von(app)
        val tag = 86_400_000L
        val jetzt = System.currentTimeMillis()
        a.senderVonHomes(listOf(nord))
        musik()
        a.merken(eins.id, Stelle(1840.0, 4510.0, false, jetzt - tag))
        a.merken(wal.id, Stelle(30_120.0, 87_300.0, true, jetzt - 3 * tag))
        a.spielt(nord.id)
        val z = alles(Ort(gehoert = true))
        assertEquals(listOf("# Heute", "# Gestern", eins.titel, "# In den letzten 7 Tagen", wal.titel), worte(z).filterNot { it == "Radio Nord" || it == "Hafenjahre" })
        assertTrue(worte(z).take(3).containsAll(listOf("Radio Nord", "Hafenjahre")))
        assertEquals(listOf(eins.id), z.filterIsInstance<MZeile.Andere>().map { it.zeile as Zeile.Reihe }.filter { it.weglegen }.map { it.stueck.id })
        assertFalse("a station is not begun", nord.id in a.begonnen().map { it.id })
        val s = Robolectric.buildActivity(HoerenActivity::class.java, HoerenActivity.intent(app).putExtra("gehoert", true)).setup().get()
        repeat(30) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertFalse(s.findViewById<View>(R.id.such_dazu).isVisible)
        malen(s.window.decorView, "gehoert")
    }

    /** The newest episodes stand over the podcasts; each says how it is with its sound. */
    @Test
    fun theNewestEpisodesFirst() {
        Ablage.von(app).wuenschen(zwei.id, Wunsch.WLAN)
        val z = zeilen(Ort(Reiter.PODCASTS))
        assertEquals("one new episode of each podcast at most", listOf("# Neu für dich", zwei.titel, "# Podcasts"), titel(z).take(3))
        val r = z[1] as Zeile.Reihe
        assertEquals(Tat.STOPPEN, r.tat)
        assertTrue(r.unten, r.unten.startsWith("Wartet auf WLAN"))
        val v = liste(z, laeuft = Spielstand(eins, 1840.0, 4510.0, spielt = true, box = Box("x", "Küche"), bild = Bilder.quellen(Ablage.von(app), eins)), name = "liste")
        assertTrue(texte(v).contains("Küche · noch 45 Min."))
    }

    /** Owner 2026-12-24: „Und statt einem grünen Haken eher ein Play / Stop Icon . Und bei Stop verschwindet es aus der Liste“. */
    @Test
    fun whatIsHerePlaysPausesAndStops() {
        val l = Liste(ctx, Ablage.von(app), Speicher.von(app), false, eins.id)
        assertEquals(Tat.SPIELT, l.gehoert(eins, true).tat)
        val z = listOf(l.gehoert(eins, true), l.gehoert(wal, true).copy(tat = Tat.DA))
        val v = liste(z, laeuft = Spielstand(eins, 1840.0, 4510.0, spielt = true, bild = Bilder.quellen(Ablage.von(app), eins)), name = "weiter")
        fun knoepfe(i: Int) = v.findViewById<RecyclerView>(R.id.hoeren_liste).findViewHolderForAdapterPosition(i)!!.itemView.let { listOf(it.findViewById<View>(R.id.hoeren_knopf), it.findViewById(R.id.hoeren_stopp)) }
        assertEquals("Pause: ${eins.titel}", knoepfe(0)[0].contentDescription)
        assertEquals("Abspielen: ${wal.titel}", knoepfe(1)[0].contentDescription)
        (knoepfe(0) + knoepfe(1)).forEach { it.performClick() }
        assertEquals(listOf("SPIELT ${eins.titel}", "weg ${eins.titel}", "DA ${wal.titel}", "weg ${wal.titel}"), getippt)
        assertTrue("stop only for what is begun", zeilen(Ort(feed = feed)).filterIsInstance<Zeile.Reihe>().none { it.weglegen })
    }

    @Test
    fun aStopCanBeTakenBack() {
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        a.weglegen(eins)
        assertFalse(eins.id in Ablage.von(app).begonnen().map { it.id })
        val knopf = a.findViewById<TextView>(R.id.hoeren_nochmal)
        assertEquals("Rückgängig", knopf.text)
        assertTrue(a.findViewById<TextView>(R.id.hoeren_stand).text.contains("steht nicht mehr unter „Weiter“"))
        knopf.performClick()
        assertTrue(eins.id in Ablage.von(app).begonnen().map { it.id })
        assertFalse(knopf.isVisible)
    }

    @Test
    fun thePodcasts() {
        val z = zeilen(Ort(Reiter.PODCASTS))
        assertEquals(listOf("Politik der Woche", "Wissen am Morgen"), z.filterIsInstance<Zeile.Gruppe>().map { it.titel })
        val v = liste(z, reiter = R.id.hoeren_reiter_podcasts, name = "podcasts")
        v.findViewById<RecyclerView>(R.id.hoeren_liste).findViewHolderForAdapterPosition(z.indexOfFirst { it is Zeile.Gruppe })!!.itemView.performClick()
        assertEquals(listOf("oeffnen $feed"), getippt)
    }

    private val nord = Stueck.radio("http://nord.example/live", "Radio Nord", null, "https://nord.example/live", "Pop, Rock · Bremen")
    private val alt = Stueck.radio("http://alt.example/live", "Welle Alt", null, null)

    private fun knopf(v: View, i: Int) = v.findViewById<RecyclerView>(R.id.hoeren_liste).findViewHolderForAdapterPosition(i)!!.itemView.findViewById<View>(R.id.hoeren_knopf)

    /** Owner 2026-12-25: „Das mit dem Radio klingt gut. Aber ich möchte auch sender löschen / hinzugefügen können“. */
    @Test
    fun theHousesRadioStations() {
        val a = Ablage.von(app)
        a.senderVonHomes(listOf(nord, alt))
        val z = Liste(ctx, a, Speicher.von(app), false, nord.id).zeilen(Ort(Reiter.RADIO))
        assertEquals(listOf("Radio Nord", "Welle Alt"), titel(z))
        assertEquals(listOf("Pop, Rock · Bremen" to Tat.SPIELT, "Nur auf Lautsprechern" to Tat.DA), z.filterIsInstance<Zeile.Reihe>().map { it.unten to it.tat })
        val v = liste(z, reiter = R.id.hoeren_reiter_radio, laeuft = Spielstand(nord, 0.0, 0.0, spielt = true, springt = false), name = "radio")
        assertEquals("live has no pause", "Stoppen: Radio Nord", knopf(v, 0).contentDescription)
        assertEquals("Stoppen", v.findViewById<View>(R.id.laeuft_pause).contentDescription)
        knopf(v, 1).performClick()
        assertEquals(listOf("DA Welle Alt"), getippt)
        assertEquals(listOf("# Radio", "Radio Nord"), titel(suchen("nord")))
        a.senderVonHomes(emptyList())
        assertEquals(listOf(app.getString(R.string.radio_leer)), titel(zeilen(Ort(Reiter.RADIO))))
    }

    @Test
    fun stationsAreAddedOnTheirPage() {
        val a = Ablage.von(app)
        a.senderVonHomes(listOf(nord, alt))
        val l = Liste(ctx, a, Speicher.von(app), false)
        val eigene = l.dazuSeite(Reiter.RADIO, null)
        assertEquals(listOf(app.getString(R.string.radio_wie)), titel(eigene))
        liste(eigene, kopf = "Radiosender", reiter = null, name = "sender")
        val neu = Stueck.radio("https://see.example/live", "Radio Nordsee", null, null, "Klassik · Hamburg")
        val treffer = l.dazuSeite(Reiter.RADIO, listOf(l.fund(nord, false), l.fund(neu, false)), "nord")
        assertEquals("what the house has is not offered again", listOf("= Radio Nord", "+ Radio Nordsee"), titel(treffer))
        val v = liste(treffer, kopf = "Radiosender", reiter = null, suche = "nord", name = "sender-suche")
        assertFalse(knopf(v, 0).isClickable)
        knopf(v, 1).performClick()
        assertEquals(listOf("dazu Radio Nordsee"), getippt)
        assertEquals(listOf(app.getString(R.string.suche_nichts, "xyz")), titel(l.dazuSeite(Reiter.RADIO, emptyList(), "xyz")))
    }

    /** Owner 2026-12-28: „nicht nur url sondern auch über den Namen starten und eine Vorschlag Liste bekommen“. */
    @Test
    fun podcastsAreFoundByTheirName() {
        val l = Liste(ctx, Ablage.von(app), Speicher.von(app), false)
        liste(l.dazuSeite(Reiter.PODCASTS, null), kopf = "Podcasts", reiter = null, name = "podcast-dazu")
        malen("/wald", Color.rgb(60, 120, 80), "W")
        malen("/funk", Color.rgb(217, 101, 59), "F")
        val treffer = l.dazuSeite(
            Reiter.PODCASTS,
            listOf(
                PodcastFund("https://a.example/1", "Waldfunk", "Ida Falk & Tom Reh", "/wald", 212, "2999-01-01"),
                PodcastFund("https://a.example/2", "Waldfunk Spezial", "Ida Falk", "/funk", 1, "2999-01-01", da = true),
                PodcastFund("https://a.example/3", "Der alte Waldfunk", zuletzt = "2019-05-01"),
            ).map(l::fund),
            "waldfunk",
        )
        assertEquals(listOf("+ Waldfunk", "= Waldfunk Spezial", "+ Der alte Waldfunk"), titel(treffer))
        assertEquals(listOf("Ida Falk & Tom Reh · 212 Folgen", "Hast du schon", "zuletzt 2019"), treffer.map { (it as Zeile.Fund).unten })
        val v = liste(treffer, kopf = "Podcasts", reiter = null, suche = "waldfunk", name = "podcast-suche")
        knopf(v, 0).performClick()
        assertFalse(knopf(v, 1).isClickable)
        val link = l.dazuSeite(Reiter.PODCASTS, null, " https://pod.example/waldfunk ")
        assertEquals("a link is added as it is", listOf("https://pod.example/waldfunk"), link.map { (it as Zeile.Fund).podcast })
        knopf(liste(link, kopf = "Podcasts", reiter = null, suche = "https://pod.example/waldfunk", name = "podcast-link"), 0).performClick()
        assertEquals(listOf("dazu Waldfunk", "dazu Podcast hinter diesem Link"), getippt)
        assertEquals("a name with a dot is no link", listOf(false, false, true), listOf("Dr. Wald", "Wald.Funk", "pod.example/x").map(Liste::istLink))
    }

    /** The owner's sketch 2026-12-25: heart, the songs beside, what comes next, the sleep timer. */
    @Test
    fun aSongHasItsNeighboursAndAHeart() {
        malen("/lied", Color.rgb(217, 101, 59), "")
        val lied = Stueck(Stueck.musikId("l1"), "Lichter am Kai", "Nordlicht", 245.0, 0, listOf(Teil("musik/l1", "/x", 245.0, 1)), bild = "/lied")
        val v = spieler(Spielstand(lied, 97.0, 245.0, spielt = true, bild = listOf("/lied"), herz = true, schlaf = "23 Min."), "lied")
        assertFalse(v.findViewById<View>(R.id.spieler_tempo).isVisible)
        assertFalse("no words yet", v.findViewById<View>(R.id.spieler_kapitel).isEnabled)
        assertEquals("Nächstes Lied", v.findViewById<View>(R.id.spieler_vor).contentDescription)
        listOf(R.id.spieler_vor, R.id.spieler_herz, R.id.spieler_reihe, R.id.spieler_schlaf).forEach { v.findViewById<View>(it).performClick() }
        assertEquals(listOf("springen true", "herz", "reihe", "schlaf"), getippt)
        // owner 2026-12-26: „auf dem Zeitstrahl die Lautstärke darstellen“
        val welle = List(120) { i -> (if (i in 40..55 || i in 80..100) 85 else if (i < 8 || i > 112) 15 else 50) + (i * 37) % 15 }
        val zeilen = listOf("Leinen los, die Nacht ist weit", "Lichter am Kai", "", "Und keiner fragt, wohin wir gehn").mapIndexed { i, t -> Kapitel(60.0 + 30 * i, t) }
        val mit = spieler(Spielstand(lied, 97.0, 245.0, spielt = true, bild = listOf("/lied"), herz = true, dazu = Dazu("l1", welle, zeilen)), "lied-welle")
        assertEquals("Liedtext", mit.findViewById<Button>(R.id.spieler_kapitel).text)
        assertFalse("lines are no chapters", mit.findViewById<View>(R.id.spieler_kapitel_vor).isVisible)
        assertEquals("Lichter am Kai", mit.findViewById<TextView>(R.id.spieler_kapitel_jetzt).text)
        mit.findViewById<View>(R.id.spieler_rolle).scrollTo(0, 2000)
        malen(mit, "lied-text")
        assertFalse("a pause is no empty line", mit.findViewById<ViewGroup>(R.id.spieler_kapitel_liste).getChildAt(2).isVisible)
        // owner 2026-12-26: „der Bandname ist aber draußen“, on a screen this low
        val dichte = ctx.resources.displayMetrics.density
        mit.findViewById<View>(R.id.spieler_rolle).scrollTo(0, 0)
        malen(mit, "lied-niedrig", h = (610 * dichte).toInt())
        val rolle = mit.findViewById<View>(R.id.spieler_rolle)
        val von = mit.findViewById<View>(R.id.spieler_von)
        val unten = android.graphics.Rect(0, 0, von.width, von.height).also { (rolle as ViewGroup).offsetDescendantRectToMyCoords(von, it) }.bottom
        assertTrue("the band is in sight: $unten of ${rolle.height}", unten <= rolle.height)
        val dort = spieler(Spielstand(lied, 97.0, 245.0, spielt = true, box = Box("x", "Küche"), laut = 0.4, herz = false, satz = "Läuft auf „Küche“."), "lied-box")
        assertTrue("there as here", listOf(R.id.spieler_reihe, R.id.spieler_schlaf).all { dort.findViewById<View>(it).isVisible })
        assertTrue(dort.findViewById<View>(R.id.spieler_vor).isVisible)
    }

    /** Owner 2026-12-26: an icon „das direkt in die neueste Folge eines Podcasts springt“; without a net the newest the phone knows. */
    @Test
    fun aPodcastsIconOpensItsNewestEpisode() {
        shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, HoerenDienst::class.java))
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val c = Robolectric.buildActivity(SpielerActivity::class.java, SpielerActivity.neueste(app, feed)).setup()
        val a = c.get()
        assertEquals(feed, HoerenActivity.podcast(app, feed).getStringExtra("feed"))
        val neueste = Ablage.von(app).podcasts.first { it.feed == feed }.folgen.first().titel
        for (i in 1..100) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (a.findViewById<TextView>(R.id.spieler_titel).text == neueste) break
            Thread.sleep(20)
        }
        assertEquals(neueste, a.findViewById<TextView>(R.id.spieler_titel).text)
        assertTrue("its page, as a station's", a.findViewById<View>(R.id.spieler_web).isVisible)
        c.pause().stop().destroy()
    }

    /** Owner 2026-12-26: „Das lädt sorgt für ein paar Veränderungen im Bild das Unruhe verursacht“. */
    @Test
    fun loadingMovesNothing() {
        val lied = Stueck(Stueck.musikId("l1"), "Lichter am Kai", "Nordlicht", 245.0, 0, listOf(Teil("musik/l1", "/x", 245.0, 1)))
        fun orte(z: Spielstand, name: String) = spieler(z, name).let { v ->
            listOf(R.id.spieler_rolle, R.id.spieler_bar, R.id.spieler_pause, R.id.spieler_kapitel, R.id.spieler_lautsprecher).map { v.findViewById<View>(it).run { listOf(top, left, width, height) } }
        }
        val z = Spielstand(lied, 0.0, 245.0, spielt = true, herz = true)
        val ruhig = orte(z, "lied-ruhig")
        assertEquals(ruhig, orte(z.copy(satz = "Lädt …"), "lied-laedt"))
        assertEquals("nor do its words", ruhig, orte(z.copy(dazu = Dazu("l1", emptyList(), listOf(Kapitel(0.0, "Leinen los")))), "lied-worte"))
    }

    /** Owner 2026-12-25: „aktuelles Lied“ and „einen Link auf die Seite des Senders“. */
    @Test
    fun aStationSaysWhatIsOnAirAndLeadsToItsPage() {
        val s = nord.copy(web = "https://nord.example", von = "Seeband - Hafen im Nebel", text = nord.sagtRadio)
        val v = spieler(Spielstand(s, 0.0, 0.0, spielt = true, springt = false), "radio-lied")
        assertTrue(texte(v).containsAll(listOf("Radio Nord", "Seeband - Hafen im Nebel", "Pop, Rock · Bremen", "Zur Webseite")))
        v.findViewById<View>(R.id.spieler_web).performClick()
        assertEquals("webseite", getippt.last())
        assertFalse("no page known", spieler(Spielstand(nord, 0.0, 0.0, spielt = true, springt = false), "radio-laeuft").findViewById<View>(R.id.spieler_web).isVisible)
        assertEquals(listOf(nord.von, nord.von, nord.von, "A - B"), listOf(null, " - ", "radio nord", " A - B ").map(nord::aufSendung))
        assertEquals("kept", s, Stueck.aus(s.json()))
    }

    @Test
    fun aStationHasNoBarAndNoJumps() {
        val v = spieler(Spielstand(nord, 0.0, 0.0, spielt = true, springt = false), "radio-laeuft")
        listOf(R.id.spieler_bar, R.id.spieler_wo, R.id.spieler_tempo, R.id.spieler_vor, R.id.spieler_zurueck, R.id.spieler_kapitel_vor).forEach { assertFalse(v.findViewById<View>(it).isVisible) }
        assertTrue(v.findViewById<View>(R.id.spieler_lautsprecher).isVisible)
        assertEquals("Stoppen", v.findViewById<View>(R.id.spieler_pause).contentDescription)
    }

    /** Owner 2026-12-25: „Ich komme also nicht mehr auf den Hauptscreen“. */
    @Test
    fun backFromThePlayerIsTheListAndFromThereOut() {
        fun zurueck(was: Class<out androidx.appcompat.app.AppCompatActivity>, wurzel: Boolean): List<String> {
            val a = Robolectric.buildActivity(was).create().start().get()
            shadowOf(a).setIsTaskRoot(wurzel)
            a.onBackPressedDispatcher.onBackPressed()
            assertTrue(a.isFinishing)
            return generateSequence { shadowOf(a).nextStartedActivity }.map { it.component!!.className.substringAfterLast('.') }.toList().reversed()
        }
        assertEquals(listOf("HoerenActivity"), zurueck(SpielerActivity::class.java, true))
        assertEquals(listOf("HoerenActivity"), zurueck(RaumActivity::class.java, true))
        assertEquals("the home screen", emptyList<String>(), zurueck(HoerenActivity::class.java, true) + zurueck(cloud.dopp.homes.hoeren.musik.MusikActivity::class.java, true))
        val gesucht = Robolectric.buildActivity(HoerenActivity::class.java).create().start().get()
        val feld = gesucht.findViewById<android.widget.EditText>(R.id.such_feld).apply { setText("wal") }
        gesucht.onBackPressedDispatcher.onBackPressed()
        assertTrue("the search ends first", feld.text.isEmpty() && !gesucht.isFinishing)
        assertEquals("what lies below comes back", emptyList<String>(), zurueck(SpielerActivity::class.java, false) + zurueck(HoerenActivity::class.java, false))
    }

    /** Owner, 2026-12-28: from a notice „Zurück“ is „Hören“, whatever of the app was open; the player comes up from the bar and goes down to it. */
    @Test
    fun aNoticeLeadsToThePlayerOverTheList() {
        fun schirme(p: android.app.PendingIntent): List<String> {
            val i = shadowOf(p).savedIntent
            assertEquals("a task of its own", android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK, i.flags)
            val a = Robolectric.buildActivity(KachelActivity::class.java, i).create().get()
            return generateSequence { shadowOf(a).nextStartedActivity }.map { it.component!!.className.substringAfterLast('.') }.toList().reversed()
        }
        assertEquals(listOf("HoerenActivity", "SpielerActivity"), schirme(KachelIcon.auf(app, KachelIcon.WEITER)))
        assertEquals(listOf("HoerenActivity", "RaumActivity"), schirme(KachelIcon.raum(app, "media_player.wohnen")))
        assertEquals("the widget: its part alone", listOf("HoerenActivity"), schirme(KachelIcon.teil(app, Reiter.PODCASTS)))
        assertTrue("one for each room", KachelIcon.raum(app, "media_player.wohnen") != KachelIcon.raum(app, "media_player.bad"))
        assertTrue(VonUnten::class.java.isAssignableFrom(SpielerActivity::class.java) && VonUnten::class.java.isAssignableFrom(RaumActivity::class.java))
    }

    @Test
    fun theBooksByAuthorAndSorted() {
        regal()
        val a = Ablage.von(app)
        val z = zeilen(Ort(Reiter.BUECHER))
        assertEquals(listOf("Ida Falk: 3 Hörbücher", "# Einzelne Hörbücher", "Der weiße Wal", "Die geheime Insel"), titel(z))
        liste(z, reiter = R.id.hoeren_reiter_buecher, name = "buecher")
        val falk = zeilen(Ort(autor = "Ida Falk"))
        assertEquals("as one counts", listOf(1, 2, 10).map { "Die Sternwarte, Band $it" }, titel(falk))
        Ueber.merken(app, Wer.AUTOR, "Ida Falk", org.json.JSONObject().put("text", FALK).put("von", "Wikipedia").put("link", "https://de.m.wikipedia.org/wiki/Ida_Falk"))
        val mitWort = zeilen(Ort(autor = "Ida Falk"))
        assertEquals("above the books", Zeile.Wer(Ueber(FALK, "Wikipedia", "https://de.m.wikipedia.org/wiki/Ida_Falk")), mitWort.first())
        assertEquals(falk, mitWort.drop(1))
        assertEquals("one who looks for a book sees books", 1, zeilen(Ort(autor = "Ida Falk"), "10").size)
        liste(mitWort, kopf = "Ida Falk", reiter = null, name = "autor")
        a.ordnen(Ordnung.DAZU)
        assertEquals(listOf(2, 1, 10).map { "Die Sternwarte, Band $it" }, titel(zeilen(Ort(autor = "Ida Falk")).drop(1)))
        a.ordnen(Ordnung.GEHOERT)
        assertEquals("Der weiße Wal", titel(zeilen(Ort(Reiter.BUECHER)))[2])
    }

    /** Owner's phone, 2026-12-24: „Abbrechen“ and „Löschen“ stood black on grey. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun aQuestionCanBeRead() {
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        a.halten(eins)
        val d = ShadowDialog.getLatestDialog()
        assertEquals(a.getColor(R.color.gestaltung_bad), d.findViewById<TextView>(R.id.ar_label).currentTextColor)
        malen(d.window!!.decorView, "frage", h = 700)
        a.findViewById<View>(R.id.hoeren_sortieren).performClick()
        malen(ShadowDialog.getLatestDialog().window!!.decorView, "sortieren", h = 700)
        a.findViewById<View>(R.id.such_dazu).performClick()
        malen(ShadowDialog.getLatestDialog().window!!.decorView, "dazu", h = 700)
    }

    @Test
    fun oneFieldFindsEverything() {
        regal()
        assertEquals(listOf("# Folgen", drei.titel), titel(suchen("BRÜCKE bahn")))
        assertEquals("without the dots too", listOf("# Folgen", drei.titel), titel(suchen("brucken")))
        val z = suchen("die")
        assertEquals(listOf("# Hörbücher", "Die geheime Insel", "Die Sternwarte, Band 1"), titel(z).take(3))
        assertEquals(listOf("# Hörbücher", "Ida Falk: 3 Hörbücher"), titel(suchen("falk")))
        assertEquals("only on the page one is on", listOf("Die Sternwarte, Band 10"), titel(zeilen(Ort(autor = "Ida Falk"), "10")))
        assertEquals(emptyList<String>(), titel(suchen("gibt es nicht")))
        liste(suchen("stern"), reiter = null, suche = "stern", name = "suche")
    }

    @Test
    fun onePodcastWithItsSwitchAndWhyOneDidNotCome() {
        Laden.fehler[drei.id] = app.getString(R.string.hoeren_laden_fehler)
        shadowOf(app.getSystemService(android.content.pm.ShortcutManager::class.java)).setIsRequestPinShortcutSupported(true)
        val z = zeilen(Ort(feed = feed))
        assertEquals(Tat.NOCHMAL, (z.last() as Zeile.Reihe).tat)
        val v = liste(z, kopf = "Politik der Woche", reiter = null, name = "podcast")
        assertTrue(texte(v).containsAll(listOf("Die neueste Folge immer laden", "Icon anlegen", "Abo beenden")))
        listOf(R.id.hoeren_web, R.id.hoeren_icon).forEach { v.findViewById<View>(it).performClick() }
        assertEquals(listOf("web https://politik.example", "icon $feed"), getippt)
    }

    @Test
    fun withoutANetWhatIsNotHereIsFaint() {
        val z = zeilen(Ort(Reiter.BUECHER), ohneNetz = true)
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
            override fun laut(wert: Double) { getippt += "laut $wert" }
            override fun herz() { getippt += "herz" }
            override fun reihe() { getippt += "reihe" }
            override fun schlaf() { getippt += "schlaf" }
            override fun webseite() { getippt += "webseite" }
            override fun wer() { getippt += "wer" }
        }
        SpielerAnsicht(v, gerufen).zeigen(z)
        malen(v, name)
        if (z.stueck.kapitel != null) {
            v.findViewById<View>(R.id.spieler_rolle).scrollTo(0, v.findViewById<View>(R.id.spieler_kapitel_liste).top)
            malen(v, "$name-kapitel")
        }
        return v
    }

    /** Owner 2026-12-28: who that is, of bands, authors and stations; a tap unfolds it, then the source opens. */
    @Test
    fun whoItIsUnfolds() {
        val v = LayoutInflater.from(dunkel).inflate(R.layout.item_ueber, null)
        val (text, mehr) = v.findViewById<TextView>(R.id.ueber_text) to v.findViewById<TextView>(R.id.ueber_mehr)
        Ueber.zeigen(v, Ueber(FALK, "Wikipedia", "https://example.org/falk"))
        val quelle = v.findViewById<TextView>(R.id.ueber_quelle)
        assertEquals(listOf<Any>(3, "Mehr lesen", "Wikipedia"), listOf(text.maxLines, mehr.text.toString(), quelle.text.toString()))
        assertTrue("the source opens before one unfolds", quelle.hasOnClickListeners())
        mehr.performClick()
        assertEquals(View.GONE, mehr.visibility)
        assertTrue(text.maxLines > 100)
        v.performClick()
        assertEquals(3, text.maxLines)
        Ueber.zeigen(v, Ueber("Kurz gesagt.", "Wikipedia", null))
        assertEquals("nothing more to read", View.GONE, mehr.visibility)
        assertFalse("no page to open", quelle.isClickable)
    }

    /** What the phone was told stays; a box that knows nothing is not asked at every look. */
    @Test
    fun whoItIsIsAskedOnce() {
        assertNull(Ueber.gemerkt(app, Wer.BAND, "Nordlicht"))
        Ueber.merken(app, Wer.BAND, "Nordlicht", org.json.JSONObject())
        assertNull("nothing known is nothing shown", Ueber.gemerkt(app, Wer.BAND, "Nordlicht"))
        assertFalse(Ueber.holen(app, Wer.BAND, "Nordlicht"))
        Ueber.merken(app, Wer.BAND, "Nordlicht", org.json.JSONObject().put("text", "Eine Band."))
        assertEquals("Eine Band.", Ueber.gemerkt(app, Wer.BAND, "Nordlicht")?.text)
        val datei = java.io.File(app.filesDir, "ueber").listFiles()!!.single()
        datei.setLastModified(System.currentTimeMillis() - 4L * 24 * 60 * 60 * 1000)
        assertFalse("no line to ask on", Ueber.holen(app, Wer.BAND, "Nordlicht"))
        assertEquals("what is old stays until there is something new", "Eine Band.", Ueber.gemerkt(app, Wer.BAND, "Nordlicht")?.text)
        assertNull("the author of that name is another", Ueber.gemerkt(app, Wer.AUTOR, "Nordlicht"))
        Ueber.vergessen(app)
        assertNull(Ueber.gemerkt(app, Wer.BAND, "Nordlicht"))
    }

    @Test
    fun theNameInThePlayerLeadsToTheAuthor() {
        val v = spieler(Spielstand(wal, 10.0, 87_300.0, spielt = true), "buch-wer")
        v.findViewById<View>(R.id.spieler_von).performClick()
        assertEquals(listOf("wer"), getippt)
        val i = SpielerActivity.wessen(app, wal)!!
        assertEquals(wal.von, Robolectric.buildActivity(HoerenActivity::class.java, i).setup().get().findViewById<cloud.dopp.homes.ui.Kopf>(R.id.hoeren_kopf).text)
        assertNull("an episode's podcast has its own page", SpielerActivity.wessen(app, eins))
        assertFalse(spieler(Spielstand(nord, 0.0, 0.0, spielt = true), "x").findViewById<View>(R.id.spieler_von).isClickable)
    }

    @Test
    fun aStationSaysWhatItIs() {
        val u = Ueber("Radio Nord ist ein Hörfunksender aus Kiel. Er spielt Musik von der Küste und bringt jede Stunde Nachrichten.", "Wikipedia", null)
        val v = spieler(Spielstand(nord.copy(text = u.text), 0.0, 0.0, spielt = true, bild = Bilder.quellen(Ablage.von(app), nord)), "radio-ueber")
        assertTrue(texte(v).contains(u.text))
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
    fun aBookHasOneBarOverTheWholeAndGoesToASpeaker() {
        val v = spieler(Spielstand(wal, 30_120.0, 87_300.0, spielt = true), "buch")
        assertTrue(texte(v).containsAll(listOf("8:22:00", "−15:53:00")))
        assertTrue(v.findViewById<View>(R.id.spieler_lautsprecher).isVisible)
    }

    @Test
    fun withoutANetThePlayerSaysWhy() {
        val v = spieler(Spielstand(zwei, 0.0, 720.0, spielt = false, satz = app.getString(R.string.hoeren_nicht_hier)), "folge-ohne-netz")
        assertEquals("Abspielen", v.findViewById<View>(R.id.spieler_pause).contentDescription)
    }

    @Test
    fun aSpeakerIsSteeredAsThePhone() {
        val v = spieler(Spielstand(eins.copy(kapitel = kapitel), 1840.0, 4510.0, spielt = true, satz = app.getString(R.string.hoeren_box_spielt, "Küche"), box = Box("media_player.x", "Küche"), bild = Bilder.quellen(Ablage.von(app), eins), laut = 0.35), "lautsprecher")
        assertTrue(texte(v).containsAll(listOf("Läuft auf „Küche“.", "Küche", "30:40", "Die Zahlen")))
        assertFalse("no speed there", v.findViewById<View>(R.id.spieler_tempo).isVisible)
        assertEquals(35, v.findViewById<android.widget.SeekBar>(R.id.spieler_laut).progress)
        listOf(R.id.spieler_pause, R.id.spieler_vor, R.id.spieler_kapitel_vor).forEach { v.findViewById<View>(it).performClick() }
        assertEquals(listOf("pause", "springen true", "kapitel true"), getippt)
    }

    @Test
    fun aSpeakerThatCannotSeekIsSaid() {
        val satz = app.getString(R.string.hoeren_box_von_vorn, "Küche", "30:40")
        val v = spieler(Spielstand(eins.copy(kapitel = kapitel), 12.0, 4510.0, spielt = true, satz = satz, box = Box("media_player.x", "Küche"), springt = false), "lautsprecher-stur")
        assertTrue(texte(v).contains(satz))
        assertFalse(v.findViewById<View>(R.id.spieler_bar).isEnabled)
        assertFalse(v.findViewById<View>(R.id.spieler_kapitel_vor).isVisible)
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
        malen(HoerenWidget.ansicht(app, null, null).apply(app, android.widget.FrameLayout(app)), "widget-leer", 1050, 192)
    }

    @Test
    fun theWidgetOfASongHasItsNeighbours() {
        malen("/lied", Color.rgb(217, 101, 59), "")
        val lied = Stueck(Stueck.musikId("l1"), "Lichter am Kai", "Nordlicht", 245.0, 0, listOf(Teil("musik/l1", "/x", 245.0, 1)), bild = "/lied")
        fun widget(breit: Boolean) = HoerenWidget.ansicht(app, lied, Bilder.holen(app, listOf("/lied")), breit).apply(app, android.widget.FrameLayout(app))
        val v = widget(true)
        listOf(R.id.wh_zurueck, R.id.wh_spielen, R.id.wh_vor).forEach { assertTrue(v.findViewById<View>(it).isVisible && v.findViewById<View>(it).hasOnClickListeners()) }
        malen(v, "widget-lied", 1050, 192)
        assertFalse("too narrow", widget(false).findViewById<View>(R.id.wh_vor).isVisible)
    }

    private val kapitel = listOf(Kapitel(0.0, "Begrüßung"), Kapitel(212.0, "Was ein Haushalt überhaupt ist"), Kapitel(1685.0, "Die Zahlen"), Kapitel(2700.0, "Gespräch mit der Kämmerin"), Kapitel(3900.0, "Eure Fragen"))

    private companion object {
        const val FALK = "Ida Falk ist eine deutsche Schriftstellerin aus Flensburg. Bekannt wurde sie mit der Reihe „Die Sternwarte“, in der eine Astronomin Fälle an der Küste löst. Für den ersten Band bekam sie 2014 den Deutschen Leuchtturmpreis; seither erschienen zehn weitere."
        const val WORUM = "Der Haushalt steht, und viele Städte rechnen nach. Wir gehen durch, was bei Schulen, Schwimmbädern und Bussen ankommt.\nZu Gast: eine Kämmerin aus dem Ruhrgebiet, die erklärt, wo sie als Erstes spart.\nDazu: was die neuen Regeln für Vereine ändern, warum die Bäder im Süden besser dastehen, und eure Fragen zur letzten Folge."
        const val TAG0 = 1_798_000_000_000L
    }
}
