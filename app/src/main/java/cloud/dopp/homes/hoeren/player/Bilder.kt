package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.get
import androidx.core.graphics.scale
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.laufwerk.Vorschau
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * The pictures of podcasts and episodes (owner 2026-12-24): the episode's own, else the podcast's, else the sign of the
 * publisher's website; a book's cover from Homes. Loaded by the phone when first shown, made small and kept with the sound's
 * record, so that they stand without a net.
 */
object Bilder {
    private const val GRENZE = 12L shl 20
    private const val GRENZE_TEUER = 1L shl 20
    private const val QUALITAET = 85
    private const val IM_KOPF = 24 shl 10
    private const val ZUGLEICH = 3
    private const val RASTER = 16
    private const val VIER = "vier:"
    private const val VIERTEL = 216
    private const val SATT = 0.65f
    private const val BLASS = 0.4f
    private const val TOENE = 12
    private const val SCHEIN = 0.75f
    private const val SCHEIN_TAGS = 0.25f
    private val DUNKEL = 0.2f..0.34f

    private val arbeiter = Executors.newFixedThreadPool(ZUGLEICH)
    private val main = Handler(Looper.getMainLooper())
    private val schloesser = ConcurrentHashMap<String, Any>()

    /** What did not come: not asked for again until the feeds are read afresh. */
    private val gescheitert = CopyOnWriteArraySet<String>()
    private val gemalt = object : LruCache<String, Bitmap>(IM_KOPF) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount shr 10
    }

    /** Where [p]'s picture may be, the best first. */
    fun quellen(p: Podcast): List<String> {
        val wirt = p.seite?.toUri()?.host?.let { "https://$it" }
        return listOfNotNull(p.bild, wirt?.plus("/apple-touch-icon.png"), wirt?.plus("/favicon.ico"))
    }

    /** Where [s]'s picture may be, its podcast's after its own; a book's cover from Homes. */
    fun quellen(ablage: Ablage, s: Stueck): List<String> =
        s.buch?.let { listOf(Napi.HOEREN_BILD.with(it).path) } ?: (listOfNotNull(s.bild) + ablage.podcasts.firstOrNull { it.feed == s.feed }?.let(::quellen).orEmpty()).distinct()

    /** Four of [bilder] as one, the picture of a playlist (owner 2026-12-25: „für Playlist ein Icon erstellen“); what does not come is left out. */
    fun vier(bilder: List<String>): String = VIER + bilder.joinToString("\n")

    private fun zusammen(ctx: Context, url: String): Bitmap? {
        val da = url.removePrefix(VIER).lineSequence().mapNotNull { holen(ctx, listOf(it)) }.take(4).toList()
        if (da.size < 4) return da.firstOrNull()
        return createBitmap(2 * VIERTEL, 2 * VIERTEL).applyCanvas {
            da.forEachIndexed { i, b -> drawBitmap(b, null, Rect(0, 0, VIERTEL, VIERTEL).apply { offset(i % 2 * VIERTEL, i / 2 * VIERTEL) }, Paint(Paint.FILTER_BITMAP_FLAG)) }
        }
    }

    /** Puts the best picture into [v]: at once what is in memory, then what is on the phone, then the publisher's. */
    fun zeigen(v: ImageView, quellen: List<String>, @DrawableRes zeichen: Int = R.drawable.ic_modul_podcasts, dazu: (Bitmap?) -> Unit = {}) {
        if (v.tag == quellen) return
        v.tag = quellen
        val fertig = quellen.firstOrNull()?.let(gemalt::get)
        malen(v, fertig, zeichen)
        dazu(fertig)
        if (fertig != null || quellen.isEmpty()) return
        val ctx = v.context.applicationContext
        val drauf = { b: Bitmap? ->
            main.post {
                if (b != null && v.tag == quellen) {
                    malen(v, b, zeichen)
                    dazu(b)
                }
            }
        }
        arbeiter.execute {
            drauf(vonHier(ctx, quellen))
            drauf(holen(ctx, quellen))
        }
    }

    private fun malen(v: ImageView, b: Bitmap?, @DrawableRes zeichen: Int) {
        val rand = if (b == null) (v.layoutParams.width.takeIf { it > 0 } ?: v.resources.getDimensionPixelSize(R.dimen.kachel)) / 3 else 0
        v.setPadding(rand, rand, rand, rand)
        v.clipToOutline = true
        v.imageTintList = if (b == null) v.context.getColorStateList(R.color.gestaltung_muted) else null
        if (b == null) v.setImageResource(zeichen) else v.setImageBitmap(b)
    }

    /** The first of [quellen] that can be had. Blocking. */
    fun holen(ctx: Context, quellen: List<String>): Bitmap? = quellen.firstNotNullOfOrNull { gemalt.get(it) ?: vonDort(ctx, it)?.also { b -> gemalt.put(it, b) } }

    /** The best of [quellen] that is on the phone. Blocking. */
    fun vonHier(ctx: Context, quellen: List<String>): Bitmap? = datei(ctx, quellen)?.let(::lesen)

    /** Its file. */
    fun datei(ctx: Context, quellen: List<String>): File? = quellen.map { datei(ctx, it) }.firstOrNull { it.exists() }

    /** The colours a picture lives from, the strongest first; dark enough for white words. Mixed, many would be brown; a pale one (black and white, skin, metal) would too: it gets the area's own colour (owner 2026-12-26). */
    fun farben(ctx: Context, b: Bitmap): List<Int> {
        val klein = b.scale(RASTER, RASTER)
        val hsl = FloatArray(3)
        val toene = Array(TOENE) { FloatArray(4) }
        for (i in 0 until RASTER * RASTER) {
            ColorUtils.colorToHSL(klein[i % RASTER, i / RASTER], hsl)
            val gewicht = hsl[1] * (1 - abs(2 * hsl[2] - 1)) + 0.02f
            val ton = toene[(hsl[0] / 360 * TOENE).toInt() % TOENE]
            hsl.forEachIndexed { k, x -> ton[k] += x * gewicht }
            ton[3] += gewicht
        }
        val stark = toene.sortedByDescending { it[3] }
        if (stark[0][1] / stark[0][3] < BLASS) {
            ColorUtils.colorToHSL(ctx.getColor(R.color.gestaltung_dunkel_area_listen), hsl)
            return listOf(DUNKEL.endInclusive, DUNKEL.start).map { ColorUtils.HSLToColor(floatArrayOf(hsl[0], SATT, it)) }
        }
        return stark.take(2).filter { it[3] > stark[0][3] / 3 }.map { ColorUtils.HSLToColor(floatArrayOf(it[0] / it[3], (it[1] / it[3]).coerceAtMost(SATT), (it[2] / it[3]).coerceIn(DUNKEL))) }
    }

    /** The colour of the ground behind it. */
    fun farbe(ctx: Context, b: Bitmap): Int = farben(ctx, b).first()

    /** The same for a ground; without a picture the dark card's. */
    fun grund(ctx: Context, b: Bitmap?): Int = if (b == null) ctx.getColor(R.color.gestaltung_dunkel_card) else farbe(ctx, b)

    /** [v] glows from above in the colour of [b]. */
    fun schein(v: View, b: Bitmap?) {
        val unten = v.context.getColor(R.color.gestaltung_bg)
        v.background = if (b == null) unten.toDrawable() else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(ColorUtils.blendARGB(unten, farbe(v.context, b), if (ColorUtils.calculateLuminance(unten) > 0.5) SCHEIN_TAGS else SCHEIN), unten, unten, unten))
    }

    private fun lesen(f: File): Bitmap? = BitmapFactory.decodeFile(f.path)

    private fun vonDort(ctx: Context, url: String): Bitmap? = synchronized(schloesser.getOrPut(url) { Any() }) {
        if (url.startsWith(VIER)) return zusammen(ctx, url)
        val da = datei(ctx, url)
        if (da.exists()) return lesen(da)
        if (url in gescheitert) return null
        val teuer = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
        val grenze = if (teuer) GRENZE_TEUER else GRENZE
        val b = try {
            Speicher.von(ctx).bytes(url, grenze + 1).takeIf { it.size <= grenze }?.let(Vorschau::kleiner)
        } catch (ignored: IOException) {
            null
        }
        if (b == null) gescheitert += url else behalten(ctx, url, b)
        b
    }

    /** Keeps [b] as the picture of [url]. */
    fun behalten(ctx: Context, url: String, b: Bitmap) {
        val f = datei(ctx, url)
        val neu = File(f.path + ".neu")
        try {
            ordner(ctx).mkdirs()
            neu.outputStream().use { b.compress(if (b.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, QUALITAET, it) }
            neu.renameTo(f)
        } catch (ignored: IOException) {
            neu.delete() // no room: it is shown now and loaded again another time
        }
    }

    private fun ordner(ctx: Context) = File(Ablage.ordner(ctx), "bilder")

    private fun datei(ctx: Context, url: String): File =
        File(ordner(ctx), MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })

    /** Only the pictures of what [ablage] knows stay; what failed may be tried again. */
    fun aufraeumen(ctx: Context, ablage: Ablage) {
        gescheitert.clear()
        val bleibt = (ablage.podcasts.flatMap { p -> quellen(p) + p.folgen.mapNotNull { it.bild } } + (ablage.buecher + ablage.sender.orEmpty()).flatMap { quellen(ablage, it) } + Sammlung.von(ctx).lieder.map { it.albumId }.distinct().mapNotNull(Lieder::bild)).toSet().map { datei(ctx, it).name }.toSet()
        ordner(ctx).listFiles()?.filter { it.name !in bleibt }?.forEach { it.delete() }
    }

    /** The pairing ends. */
    fun vergessen(ctx: Context) {
        gemalt.evictAll()
        ordner(ctx).deleteRecursively()
    }
}
