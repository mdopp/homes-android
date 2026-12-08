package cloud.dopp.homes.seite

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A read page's pictures (Teilen → Homes, owner 2026-12-08), fetched as the browser that loaded the page would: its
 * User-Agent, its cookies for each address, the page as Referer. Only pictures (JPEG, PNG, WebP, GIF, AVIF), each at
 * most [MAX_BILD], all together at most [MAX_ALLE]; one that does not come is left out. Blocking; off the main thread.
 */
object Bilder {

    class Bild(val url: String, val bytes: ByteArray, val typ: String) {
        /** The file's ending for its type. */
        val endung: String get() = ENDUNGEN[typ] ?: "jpg"
    }

    private val ENDUNGEN = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp", "image/gif" to "gif", "image/avif" to "avif")
    private const val MAX_BILD = 8 * 1024 * 1024
    private const val MAX_ALLE = 20 * 1024 * 1024
    private val HTTP: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
    }

    fun holen(urls: List<String>, seite: String, userAgent: String, cookie: (String) -> String?, http: OkHttpClient = HTTP): List<Bild> {
        var zusammen = 0
        return urls.mapNotNull { u ->
            if (zusammen >= MAX_ALLE) return@mapNotNull null
            eines(http, u, seite, userAgent, cookie(u))?.also { zusammen += it.bytes.size }
        }
    }

    private fun eines(http: OkHttpClient, url: String, seite: String, userAgent: String, cookie: String?): Bild? {
        val b = runCatching { Request.Builder().url(url) }.getOrNull() ?: return null
        b.header("Accept", "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8").header("Referer", seite)
        if (userAgent.isNotEmpty()) b.header("User-Agent", userAgent)
        if (!cookie.isNullOrEmpty()) b.header("Cookie", cookie)
        return try {
            http.newCall(b.build()).execute().use { res -> if (res.isSuccessful) lesen(url, res.body) else null }
        } catch (ignored: IOException) {
            null
        }
    }

    /** A picture's bytes, when it is one of [ENDUNGEN] and not over [MAX_BILD]. */
    private fun lesen(url: String, body: ResponseBody?): Bild? {
        val typ = body?.contentType()?.let { "${it.type}/${it.subtype}".lowercase() } ?: return null
        if (typ !in ENDUNGEN || body.contentLength() > MAX_BILD) return null
        val s = body.source()
        s.request(MAX_BILD + 1L)
        val bytes = s.buffer.readByteArray(minOf(s.buffer.size, MAX_BILD + 1L))
        return if (bytes.isEmpty() || bytes.size > MAX_BILD) null else Bild(url, bytes, typ)
    }
}
