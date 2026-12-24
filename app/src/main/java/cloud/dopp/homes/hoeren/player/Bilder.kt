package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.laufwerk.Vorschau
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * The pictures of podcasts and episodes (owner 2026-12-24): the episode's own, else the podcast's, else the sign of the
 * publisher's website. Loaded by the phone from the publisher when first shown, made small and kept with the sound's
 * record, so that they stand without a net.
 */
object Bilder {
    private const val GRENZE = 12L shl 20
    private const val GRENZE_TEUER = 1L shl 20
    private const val QUALITAET = 85
    private const val IM_KOPF = 24 shl 10
    private const val ZUGLEICH = 3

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

    /** Where [s]'s picture may be, its podcast's after its own; none for a book. */
    fun quellen(ablage: Ablage, s: Stueck): List<String> =
        (listOfNotNull(s.bild) + ablage.podcasts.firstOrNull { it.feed == s.feed }?.let(::quellen).orEmpty()).distinct()

    /** Puts the best picture into [v]: at once what is in memory, then what is on the phone, then the publisher's. */
    fun zeigen(v: ImageView, quellen: List<String>) {
        if (v.tag == quellen) return
        v.tag = quellen
        val fertig = quellen.firstOrNull()?.let(gemalt::get)
        malen(v, fertig)
        if (fertig != null || quellen.isEmpty()) return
        val ctx = v.context.applicationContext
        val drauf = { b: Bitmap? -> main.post { if (b != null && v.tag == quellen) malen(v, b) } }
        arbeiter.execute {
            drauf(datei(ctx, quellen)?.let(::lesen))
            drauf(holen(ctx, quellen))
        }
    }

    private fun malen(v: ImageView, b: Bitmap?) {
        val rand = if (b == null) v.resources.getDimensionPixelSize(R.dimen.space_md) else 0
        v.setPadding(rand, rand, rand, rand)
        v.clipToOutline = true
        v.imageTintList = if (b == null) v.context.getColorStateList(R.color.gestaltung_accent) else null
        if (b == null) v.setImageResource(R.drawable.ic_modul_podcasts) else v.setImageBitmap(b)
    }

    /** The first of [quellen] that can be had. Blocking. */
    fun holen(ctx: Context, quellen: List<String>): Bitmap? = quellen.firstNotNullOfOrNull { gemalt.get(it) ?: vonDort(ctx, it)?.also { b -> gemalt.put(it, b) } }

    /** The best of [quellen] that is on the phone. */
    fun datei(ctx: Context, quellen: List<String>): File? = quellen.map { datei(ctx, it) }.firstOrNull { it.exists() }

    private fun lesen(f: File): Bitmap? = BitmapFactory.decodeFile(f.path)

    private fun vonDort(ctx: Context, url: String): Bitmap? = synchronized(schloesser.getOrPut(url) { Any() }) {
        val da = datei(ctx, url)
        if (da.exists()) return lesen(da)
        if (url in gescheitert) return null
        val teuer = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
        val b = try {
            Feed.holen(url, if (teuer) GRENZE_TEUER else GRENZE) { Vorschau.kleiner(it.readBytes()) }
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
        val bleibt = ablage.podcasts.flatMap { p -> quellen(p) + p.folgen.mapNotNull { it.bild } }.toSet().map { datei(ctx, it).name }.toSet()
        ordner(ctx).listFiles()?.filter { it.name !in bleibt }?.forEach { it.delete() }
    }

    /** The pairing ends. */
    fun vergessen(ctx: Context) {
        gemalt.evictAll()
        ordner(ctx).deleteRecursively()
    }
}
