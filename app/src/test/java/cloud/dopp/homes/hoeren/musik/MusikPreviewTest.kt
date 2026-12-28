package cloud.dopp.homes.hoeren.musik

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import cloud.dopp.homes.R
import cloud.dopp.homes.RepoFiles
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.Reiter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.ui.KachelActivity
import cloud.dopp.homes.hoeren.player.Podcast
import cloud.dopp.homes.hoeren.player.Wissen
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.hoeren.player.SpielerActivity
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

/** „Musik“ page by page with an invented collection, drawn into `build/widget-preview/musik-<name>.png` beside the sketch. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class MusikPreviewTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun lied(id: Int, titel: String, band: String, album: String, nr: Int, jahr: Int, dauer: Int, zuletzt: Long = 0) = JSONObject()
        .put("id", "l$id").put("titel", titel).put("von", band).put("band", band).put("album", album).put("album_id", album).put("nr", nr).put("jahr", jahr)
        .put("genre", "Indie").put("dauer", dauer).put("mal", 20 - id).put("zuletzt_ms", zuletzt).put("herz", id % 2 == 0)

    @Before
    fun setUp() {
        if (runCatching { WorkManager.getInstance(app) }.isFailure) WorkManagerTestInitHelper.initializeTestWorkManager(app)
        Ablage.vergessen(app)
        Sammlung.vergessen(app)
        val lieder = listOf(
            lied(1, "Ablegen", "Nordlicht", "Hafenjahre", 1, 2019, 192), lied(2, "Lichter am Kai", "Nordlicht", "Hafenjahre", 2, 2019, 245, 900),
            lied(3, "Nordwind", "Nordlicht", "Hafenjahre", 3, 2019, 228), lied(4, "Zwei Uhr früh", "Nordlicht", "Hafenjahre", 4, 2019, 320),
            lied(5, "Zu Fuß", "Lina Morgen", "Zu Fuß", 1, 2021, 200, 800), lied(6, "Nach Norden", "Kaffee um drei", "Montag", 1, 2015, 180, 700),
            lied(7, "Moosgrün", "Moos", "Wald", 1, 2010, 240), lied(8, "Letzte Bahn", "Night Tram", "Nordstern", 1, 2018, 260),
        ) + (10..45).map { lied(it, "Lied $it", "${'A' + it % 26} Band $it", "Album $it", 1, 2000, 200) }
        val lists = JSONArray()
            .put(JSONObject().put("id", "p0").put("name", "Homes: Dein Mix").put("eigen", true).put("lieder", JSONArray((1..8).map { "l$it" })))
            .put(JSONObject().put("id", "p1").put("name", "Fürs Kochen").put("eigen", true).put("lieder", JSONArray(listOf("l3", "l5", "l7", "l8"))))
        Sammlung.von(app).vonHomes(JSONObject().put("lieder", JSONArray(lieder)).put("playlists", lists).put("mix", "p0").toString().byteInputStream(), "x")
        listOf("Hafenjahre" to 0xffd9653b, "Zu Fuß" to 0xff4c8c96, "Montag" to 0xffb98a2e, "Wald" to 0xff3f9a6c, "Nordstern" to 0xff7c5cbf).forEach { (a, f) -> malen(Lieder.bild(a)!!, f.toInt()) }
    }

    private fun malen(url: String, farbe: Int) {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 512f, 512f, farbe, Color.rgb(70, 24, 60), Shader.TileMode.CLAMP) })
        Canvas(b).apply {
            val stift = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 255, 255, 255) }
            when (farbe and 3) {
                0 -> (1..5).forEach { drawCircle(400f, 400f, it * 80f, stift.apply { alpha = 30 }) }
                1 -> (0..7).forEach { drawRect(it * 64f, 512f - 60f * (1 + it * 5 % 8), it * 64f + 40f, 512f, stift) }
                2 -> drawCircle(256f, 230f, 130f, stift)
                else -> (0..5).forEach { drawRect(0f, 250f + it * 45f, 512f, 262f + it * 45f, stift) }
            }
        }
        Bilder.behalten(app, url, b)
        Bilder.holen(app, listOf(url))
    }

    private fun seite(o: MOrt, name: String): MusikActivity {
        val a = Robolectric.buildActivity(MusikActivity::class.java, MusikActivity.intent(app, o)).setup().get()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        malen(a.window.decorView, name)
        return a
    }

    private fun zeilen(a: MusikActivity) = (a.findViewById<RecyclerView>(R.id.musik_liste).adapter as Ansicht).currentList

    private fun zeile(a: MusikActivity, i: Int): View {
        val l = a.findViewById<RecyclerView>(R.id.musik_liste)
        l.scrollToPosition(i)
        shadowOf(Looper.getMainLooper()).idle()
        malen(a.window.decorView, "gerollt")
        return l.findViewHolderForAdapterPosition(i)!!.itemView
    }

    private fun teil(name: String): HoerenActivity {
        val a = Robolectric.buildActivity(HoerenActivity::class.java, HoerenActivity.intent(app, Reiter.MUSIK)).setup().get()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        malen(a.window.decorView, name)
        return a
    }

    @Test
    fun itOpensWithTheMixWhatWasHeardAndTheCollection() {
        val a = teil("start")
        val l = a.findViewById<RecyclerView>(R.id.hoeren_liste)
        val z = (l.adapter as Ansicht).currentList
        assertEquals(listOf("l1", "l2", "l3", "l4", "l5", "l6", "l7", "l8"), (z[0] as MZeile.Mix).ids)
        assertEquals(listOf("Hafenjahre", "Zu Fuß", "Montag"), (z[2] as MZeile.Kacheln).alben.map { it.titel })
        assertEquals(listOf("Zuletzt gehört" to Art.ZULETZT, "Playlists" to Art.PLAYLISTS, "Favoriten" to Art.LIEBLINGE, "Eure Sammlung" to null), z.filterIsInstance<MZeile.Kopf>().map { it.text to it.ort?.art })
        fun auf() = shadowOf(a).nextStartedActivity.getIntExtra("art", -1)
        fun zeile(i: Int): View {
            l.scrollToPosition(i)
            shadowOf(Looper.getMainLooper()).idle()
            malen(a.window.decorView, "gerollt")
            return l.findViewHolderForAdapterPosition(i)!!.itemView
        }
        zeile(1).performClick()
        assertEquals("the heading opens the list", Art.ZULETZT.ordinal, auf())
        val listen = z[4] as MZeile.Kacheln
        assertEquals("owner 2026-12-25: „Mein Mix wird nicht unter den Playlist dargestellt“", "Dein Mix", listen.alben.first().titel)
        zeile(4).findViewById<android.view.ViewGroup>(R.id.musik_kacheln).getChildAt(0).performClick()
        assertEquals(Art.PLAYLIST.ordinal, auf())
        val lieblinge = z[6] as MZeile.Kacheln
        assertEquals("a song plays, and the other favourites after it", lieblinge.alben.map { it.lied?.id }, lieblinge.ids.take(lieblinge.alben.size))
        zeile(8).performClick()
        assertEquals(Art.SAMMLUNG.ordinal, auf())
    }

    /** Owner, 2026-12-26: „Oben der fixe Bereich nimmt viel Platz ein, den man nicht immer braucht.“ */
    /** Black and white, skin and metal once made the page brown; a strong picture keeps its colours. */
    @Test
    fun aPaleCoverGetsTheAreasColour() {
        fun ton(rgb: Int) = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(rgb, it) }
        fun bild(f: Int) = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(f) }
        val hier = ton(app.getColor(R.color.gestaltung_dunkel_area_listen))[0]
        listOf(0xff5c4942, 0xff786239, 0xff808080, 0xff000000, 0xffffffff).forEach { f ->
            Bilder.farben(app, bild(f.toInt())).let { assertEquals(2, it.size); it.forEach { c -> assertEquals(hier, ton(c)[0], 3f) } }
        }
        assertEquals(ton(0xffd9653b.toInt())[0], ton(Bilder.farbe(app, bild(0xffd9653b.toInt())))[0], 3f)
        val grau = listOf(0xffd0ccc8, 0xff181818, 0xff5c4942, 0xff303030).mapIndexed { i, f ->
            Bilder.behalten(app, Lieder.bild("Grau $i")!!, bild(f.toInt()))
            Bilder.holen(app, listOf(Lieder.bild("Grau $i")!!))
            lied(60 + i, "Lied $i", "Band $i", "Grau $i", 1, 2020, 200)
        }
        val listen = JSONArray().put(JSONObject().put("id", "p0").put("name", "Homes: Dein Mix").put("eigen", true).put("lieder", JSONArray(grau.map { it.getString("id") })))
        Sammlung.von(app).vonHomes(JSONObject().put("lieder", JSONArray(grau)).put("playlists", listen).put("mix", "p0").toString().byteInputStream(), "y")
        teil("blass")
    }

    @Test
    fun theHeadGivesWayWhileReadingOn() {
        fun weiter(a: android.app.Activity, liste: Int, kopf: Int, name: String): Pair<Int, Int> {
            fun oben() = IntArray(2).also { a.findViewById<View>(kopf).getLocationInWindow(it) }[1] + a.findViewById<View>(kopf).height
            val vorher = oben()
            a.findViewById<com.google.android.material.appbar.AppBarLayout>(kopf).setExpanded(false, false)
            a.findViewById<RecyclerView>(liste).scrollBy(0, 700)
            repeat(5) { shadowOf(Looper.getMainLooper()).idle() }
            malen(a.window.decorView, name)
            return vorher to oben()
        }
        val h = teil("platz-ruhe")
        listOf(R.id.hoeren_stand, R.id.hoeren_nochmal).forEach { h.findViewById<View>(it).visibility = View.GONE } // no Homes here
        val lied = Lieder.finden(app, Stueck.musikId("l2"))!!
        h.findViewById<View>(R.id.laeuft).visibility = View.VISIBLE
        val bar = (24 * h.resources.displayMetrics.density).toInt()
        h.findViewById<View>(R.id.hoeren_root).run { setPadding(0, bar, 0, bar) }
        cloud.dopp.homes.hoeren.player.LaeuftGerade.fuss(h.findViewById(R.id.laeuft), bar, 0)
        cloud.dopp.homes.hoeren.player.LaeuftGerade.zeigen(h.findViewById(R.id.laeuft), cloud.dopp.homes.hoeren.player.Spielstand(lied, 90.0, 245.0, spielt = true, bild = listOfNotNull(lied.bild)))
        repeat(5) { shadowOf(Looper.getMainLooper()).idle() }
        malen(h.window.decorView, "platz-ruhe")
        assertEquals("owner: „Grundsätzlich sollte so etwas da sein!“", "Hören", h.findViewById<cloud.dopp.homes.ui.Kopf>(R.id.hoeren_kopf).run { if (visibility == View.VISIBLE) text.toString() else null })
        assertEquals("down to the edge", h.findViewById<View>(R.id.hoeren_root).height, h.findViewById<View>(R.id.laeuft).bottom)
        val (vor, nach) = weiter(h, R.id.hoeren_liste, R.id.hoeren_oben, "platz-weiter")
        assertTrue("$vor -> $nach", nach < vor)
        val b = seite(MOrt(Art.SAMMLUNG, Teilung.BAENDER.name), "platz-baender")
        assertEquals(View.VISIBLE, b.findViewById<View>(R.id.musik_sortieren).visibility)
        weiter(b, R.id.musik_liste, R.id.musik_oben, "platz-baender-weiter")
    }

    /** The bar of what plays: a card on the start page, the foot of the screen elsewhere. */
    @Test
    fun whatPlaysOnTheOtherPages() {
        val lied = Lieder.finden(app, Stueck.musikId("l2"))!!
        listOf(cloud.dopp.homes.ui.HomeActivity::class.java to "leiste-start", cloud.dopp.homes.hoeren.SehenActivity::class.java to "leiste-sehen").forEach { (k, name) ->
            val a = Robolectric.buildActivity(k).setup().get()
            val v = a.findViewById<View>(R.id.laeuft)
            v.visibility = View.VISIBLE
            cloud.dopp.homes.hoeren.player.LaeuftGerade.zeigen(v, cloud.dopp.homes.hoeren.player.Spielstand(lied, 90.0, 245.0, spielt = true, bild = listOfNotNull(lied.bild)))
            repeat(5) { shadowOf(Looper.getMainLooper()).idle() }
            malen(a.window.decorView, name)
            assertEquals(name == "leiste-start", v.clipToOutline)
            assertEquals(View.GONE, v.findViewById<View>(R.id.laeuft_stopp).visibility)
            cloud.dopp.homes.hoeren.player.LaeuftGerade.zeigen(v, cloud.dopp.homes.hoeren.player.Spielstand(lied, 90.0, 245.0, spielt = false, bild = listOfNotNull(lied.bild)))
            malen(a.window.decorView, "$name-pause")
            assertEquals("paused, it can be put away", listOf(View.VISIBLE, View.GONE), listOf(R.id.laeuft_stopp, R.id.laeuft_vor).map { v.findViewById<View>(it).visibility })
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun byDay() {
        teil("hell")
    }

    private fun seiten(ohneNetz: Boolean = false) = Seiten(app, Sammlung.von(app), null, ohneNetz = ohneNetz)

    @Test
    fun aWordFinds() {
        val z = seiten().suchen("nord")
        assertEquals("Nordwind", (z[1] as MZeile.Reihe).lied.titel)
        assertTrue(z.filterIsInstance<MZeile.Eintrag>().map { it.titel }.containsAll(listOf("Nordlicht", "Nordstern")))
    }

    @Test
    fun anAlbumABandAPlaylistAndTheLetters() {
        val a = seite(MOrt(Art.ALBUM, "Hafenjahre"), "album")
        assertEquals(listOf(1, 2, 3, 4), zeilen(a).filterIsInstance<MZeile.Reihe>().map { it.nr })
        zeile(a, 0).findViewById<View>(R.id.musik_herz).performClick()
        assertTrue(Sammlung.von(app).herz("Hafenjahre"))
        zeile(a, 1).performLongClick()
        val blatt = ShadowDialog.getLatestDialog()
        assertEquals("Ablegen", blatt.findViewById<TextView>(R.id.musik_titel).text.toString())
        malen(blatt.window!!.decorView, "gehalten")
        cloud.dopp.homes.hoeren.player.Ueber.merken(app, cloud.dopp.homes.hoeren.player.Wer.BAND, "Nordlicht", JSONObject().put("text", "Nordlicht ist eine deutsche Indie-Pop-Band aus Kiel. Sie wurde 2016 von vier Schulfreunden gegründet und singt vom Hafen, vom Fortgehen und vom Wiederkommen. Ihr zweites Album „Hafenjahre“ machte sie im ganzen Land bekannt.").put("von", "Wikipedia"))
        val band = seite(MOrt(Art.BAND, "Nordlicht"), "band")
        assertTrue("who it is, below its head", zeilen(band)[1] is MZeile.Wer)
        assertTrue(zeilen(seite(MOrt(Art.PLAYLIST, "p1"), "playlist")).filterIsInstance<MZeile.Reihe>().all { it.griff })
        assertTrue("Homes makes its own anew", zeilen(seite(MOrt(Art.PLAYLIST, "p0"), "mix")).filterIsInstance<MZeile.Reihe>().none { it.griff })
        val s = seite(MOrt(Art.SAMMLUNG, Teilung.BAENDER.name), "baender")
        assertEquals(View.VISIBLE, s.findViewById<View>(R.id.musik_buchstaben).visibility)
        seite(MOrt(Art.LIEBLINGE), "lieblinge")
        seite(MOrt(Art.HANDY), "handy")
    }

    /** Owner, 2026-12-25: „Wenn ich eine Playlist oder Album oder ein Radio lange gedrückt halte … Die Icons sollen dann aber nach Album Cover und co aussehen“. */
    @Test
    fun whatIsHeldBecomesAnIconWithItsPicture() {
        val manager = app.getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        val nord = Stueck.radio("https://nord.example/live?a=b#c", "Radio Nord", "https://nord.example/logo.png", null)
        Ablage.von(app).senderVonHomes(listOf(nord))
        malen(nord.bild!!, 0xff2255aa.toInt())
        val alben = seite(MOrt(Art.SAMMLUNG, Teilung.ALBEN.name), "alben-halten").findViewById<RecyclerView>(R.id.musik_liste)
        val album = generateSequence(0) { it + 1 }.map { alben.findViewHolderForAdapterPosition(it)!!.itemView }.first { it.findViewById<TextView>(R.id.musik_titel)?.text == "Hafenjahre" || it.isLongClickable }
        val name = album.findViewById<TextView>(R.id.musik_titel).text.toString()
        val soll = listOf(name, "Hafenjahre", "Fürs Kochen", "Dein Mix", "Radio Nord", "Hafenfunk")
        val funk = "https://funk.example/rss"
        Ablage.von(app).podcastsVonHomes(Wissen(listOf(Podcast(funk, "Hafenfunk", emptyList())), emptyList(), emptyMap()))
        fun da() = manager.pinnedShortcuts.map { it.shortLabel.toString() }

        // one after the other, as a finger does
        fun halten(was: String, tun: () -> Unit) {
            tun()
            val bis = System.currentTimeMillis() + 20_000
            while (was !in da() && System.currentTimeMillis() < bis) Thread.sleep(25)
            assertTrue("$was in ${da()}", was in da())
        }
        halten(soll[0]) { assertTrue(album.performLongClick()) }
        halten(soll[1]) { KachelIcon.musik(app, MOrt(Art.ALBUM, "Hafenjahre"), "Hafenjahre") }
        halten(soll[2]) { KachelIcon.musik(app, MOrt(Art.PLAYLIST, "p1"), "Fürs Kochen") }
        halten(soll[3]) { KachelIcon.musik(app, MOrt(Art.PLAYLIST), "Dein Mix") }
        halten(soll[4]) { KachelIcon.sender(app, nord) }
        halten(soll[5]) { KachelIcon.podcast(app, funk) }
        val out = Bitmap.createBitmap(soll.size * 200 + 40, 240, Bitmap.Config.ARGB_8888)
        manager.pinnedShortcuts.forEachIndexed { i, s ->
            val icon = android.content.pm.ShortcutInfo::class.java.getMethod("getIcon").invoke(s) as android.graphics.drawable.Icon
            val b = android.graphics.drawable.Icon::class.java.getMethod("getBitmap").invoke(icon) as Bitmap
            android.graphics.drawable.AdaptiveIconDrawable(null, android.graphics.drawable.BitmapDrawable(app.resources, b)).apply { setBounds(40 + i * 200, 40, 200 + i * 200, 200) }.draw(Canvas(out))
        }
        File("build/widget-preview/musik-icons.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val logo = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        fun rand(b: Bitmap, rand: Int = 96) = KachelIcon.cover(app, b, rand).getPixel(80, 216)
        assertEquals("the logo's own white to the edge", 0xffffffff.toInt(), rand(logo.apply { eraseColor(0xffffffff.toInt()) }))
        Canvas(logo).drawRect(0f, 0f, 50f, 100f, android.graphics.Paint().apply { color = 0xff00aa00.toInt() })
        assertEquals("one with differing edges fills it", 0xff00aa00.toInt(), rand(logo))
        assertEquals("a see-through one keeps our ground", app.getColor(cloud.dopp.homes.R.color.terminal_ground), rand(logo.apply { eraseColor(0) }))
        fun hin(was: String) = Robolectric.buildActivity(KachelActivity::class.java, manager.pinnedShortcuts.first { it.shortLabel == was }.intent!!).create().get().let { a -> generateSequence { shadowOf(a).nextStartedActivity }.toList() }.also { assertEquals("a list itself, else over its page", if (it.first().component!!.className.endsWith("SpielerActivity")) 2 else 1, it.size) }.first()
        assertEquals(MusikActivity.intent(app, MOrt(Art.ALBUM, "Hafenjahre")).extras.toString(), hin("Hafenjahre").extras.toString())
        assertEquals(MusikActivity.intent(app, MOrt(Art.PLAYLIST, "p1")).extras.toString(), hin("Fürs Kochen").extras.toString())
        assertEquals(SpielerActivity.intent(app, nord.id).extras.toString(), hin("Radio Nord").extras.toString())
        assertEquals(SpielerActivity.neueste(app, funk).extras.toString(), hin("Hafenfunk").extras.toString())
    }

    /** Owner, 2026-12-25: „öffnet es und schließt sofort wieder“: the pictures' cleanup and every row asked for the cover of no album. */
    @Test
    fun aSongWithoutAnAlbumBreaksNothing() {
        val ohne = lied(1, "Demo", "Nordlicht", "", 0, 0, 100, 900).put("herz", true)
        Sammlung.von(app).vonHomes(JSONObject().put("lieder", JSONArray(listOf(ohne))).put("playlists", JSONArray().put(JSONObject().put("id", "p1").put("name", "Demos").put("lieder", JSONArray(listOf("l1"))))).toString().byteInputStream(), "y")
        Bilder.aufraeumen(app, Ablage.von(app))
        listOf(MOrt(Art.START), MOrt(Art.LIEBLINGE), MOrt(Art.BAND, "Nordlicht"), MOrt(Art.PLAYLIST, "p1"), MOrt(Art.SAMMLUNG, Teilung.GENRES.name), MOrt(Art.GENRE, "Indie")).forEach { assertTrue("$it", seiten().zeilen(it).isNotEmpty()) }
        teil("ohne-album")
        seite(MOrt(Art.LIEBLINGE), "ohne-album").halten(Sammlung.von(app).lieder.single())
    }

    @Test
    fun withoutANet() {
        val z = seiten(ohneNetz = true).zeilen(MOrt(Art.START))
        assertEquals("Kein Netz. Du siehst, was auf dem Handy ist.", (z[0] as MZeile.Satz).text)
        assertEquals(2, z.filterIsInstance<MZeile.Punkt>().size)
    }

    companion object {
        private fun runden(v: View) {
            if (v is android.widget.ImageView && v.clipToOutline && v.background != null) {
                val b = (v.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
                val r = if ((v.background as? android.graphics.drawable.GradientDrawable)?.shape == android.graphics.drawable.GradientDrawable.OVAL) v.width / 2f else 16 * v.resources.displayMetrics.density
                v.foreground = object : android.graphics.drawable.Drawable() {
                    override fun draw(c: Canvas) = c.drawRoundRect(android.graphics.RectF(bounds), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(bounds.width() / b.width.toFloat(), bounds.height() / b.height.toFloat()) }) } })
                    override fun setAlpha(a: Int) = Unit
                    override fun setColorFilter(f: android.graphics.ColorFilter?) = Unit
                    @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
                }
                v.imageAlpha = 0
            }
            if (v is android.view.ViewGroup) (0 until v.childCount).forEach { runden(v.getChildAt(it)) }
        }

        fun malen(v: View, name: String) {
            val m = v.resources.displayMetrics
            v.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, m.widthPixels, m.heightPixels)
            val out = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888)
            // round corners are the renderer's work: a view drawn by hand has none
            runden(v)
            v.draw(Canvas(out))
            File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }.let { File(it, "musik-$name.png") }.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
