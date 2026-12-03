package cloud.dopp.homes.messen

import android.annotation.SuppressLint
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import java.security.KeyStore

/**
 * One HTTP/1.1 exchange over a plain socket, for the measurements only (homes ADR 0006 §2): GET or HEAD, or IPP's
 * one POST of its own fixed request; no cookie, no credential, no redirect followed here. A socket, not
 * HttpURLConnection, so a `http://` target in the house is measured as it is (the app's own calls to Homes stay
 * https, its network policy untouched) and a TLS certificate is read even when the phone does not trust it.
 */
object Http1 {

    /** Connect and read, each. */
    const val WARTEN_MS = 5_000

    /** The most of a reply body read at all (IPP's attributes); a measured page keeps only its first 2 KB. */
    private const val MAX_KOERPER = 64 * 1024

    /** What the TLS handshake showed; [vertraut] false with [fehler] when the phone's trust or the name refused it. */
    data class Tls(
        val protokoll: String?,
        val subjekt: String?,
        val aussteller: String?,
        val gueltigBis: Long?,
        val vertraut: Boolean,
        val fehler: String?,
    )

    class Antwort(val status: Int, val kopf: Map<String, String>, val koerper: ByteArray, val ms: Long, val tls: Tls?)

    /** A TLS handshake to [host] on [s] that keeps the certificate even when it is refused. */
    @Suppress("SwallowedException") // a refused certificate is the measurement's answer, said in [Tls.fehler]
    fun tls(s: Socket, host: String, port: Int): Pair<SSLSocket, Tls> {
        val standard = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        val gesehen = Merkend(standard)
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(gesehen), null) }
        val ssl = ctx.socketFactory.createSocket(s, host, port, true) as SSLSocket
        ssl.soTimeout = WARTEN_MS
        var fehler: String? = null
        try {
            ssl.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) fehler = "Das Zertifikat gilt nicht für $host."
        } catch (e: javax.net.ssl.SSLException) {
            fehler = if (gesehen.kette == null) "TLS ist fehlgeschlagen: ${e.javaClass.simpleName}" else "Das Telefon vertraut dem Zertifikat nicht."
            if (gesehen.kette == null) throw e
        }
        val c = gesehen.kette?.firstOrNull()
        val info = Tls(
            ssl.session?.protocol?.takeIf { fehler == null }, c?.subjectX500Principal?.name, c?.issuerX500Principal?.name,
            c?.notAfter?.time, fehler == null, fehler,
        )
        return ssl to info
    }

    /** The default trust, asked; the chain it was asked about kept for reading. */
    @SuppressLint("CustomX509TrustManager") // it trusts nothing itself: every check is the platform's, it only keeps the chain to show it
    private class Merkend(private val standard: X509TrustManager) : X509TrustManager {
        @Volatile
        var kette: Array<X509Certificate>? = null

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = standard.checkClientTrusted(chain, authType)
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            kette = chain
            standard.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = standard.acceptedIssuers
    }

    /**
     * [methode] on [uri] (http or https; ipp and ipps as http and https on 631), [body] only for IPP. An untrusted
     * certificate still answers, its [Tls] saying so — for HTTP the caller reports that instead of the page.
     */
    fun abrufen(uri: URI, methode: String, body: ByteArray? = null, typ: String? = null): Antwort {
        val sicher = uri.scheme in setOf("https", "ipps")
        val port = portVon(uri, sicher)
        val start = System.nanoTime()
        val roh = Socket().apply { soTimeout = WARTEN_MS; connect(InetSocketAddress(uri.host, port), WARTEN_MS) }
        val (s, tls) = if (sicher) tls(roh, uri.host, port) else roh to null
        s.use {
            if (tls?.vertraut == false) return Antwort(0, emptyMap(), ByteArray(0), ms(start), tls)
            val aus = s.getOutputStream()
            aus.write(anfrage(uri, methode, body, typ))
            body?.let(aus::write)
            aus.flush()
            val ein = s.getInputStream().buffered()
            val status = zeile(ein).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("keine HTTP-Antwort")
            val felder = kopfzeilen(ein)
            val inhalt = if (methode == "HEAD") ByteArray(0) else koerper(ein, felder)
            return Antwort(status, felder, inhalt, ms(start), tls)
        }
    }

    /** The port [uri] names, else its scheme's: ipp(s) 631, https 443, http 80. */
    private fun portVon(uri: URI, sicher: Boolean): Int = when {
        uri.port > 0 -> uri.port
        uri.scheme.startsWith("ipp") -> IPP_PORT
        sicher -> HTTPS_PORT
        else -> HTTP_PORT
    }

    /** The request's head: [methode], the path, Host, no cookie, no credential; with [body] its type and length. */
    private fun anfrage(uri: URI, methode: String, body: ByteArray?, typ: String?): ByteArray {
        val pfad = (uri.rawPath?.ifEmpty { null } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val host = uri.host + if (uri.port > 0) ":${uri.port}" else ""
        val kopf = StringBuilder("$methode $pfad HTTP/1.1\r\nHost: $host\r\n")
        kopf.append("User-Agent: Homes-Messung\r\nAccept: */*\r\nConnection: close\r\n")
        if (body != null) kopf.append("Content-Type: $typ\r\nContent-Length: ${body.size}\r\n")
        kopf.append("\r\n")
        return kopf.toString().toByteArray(Charsets.ISO_8859_1)
    }

    /** The reply's header fields, names lower case, up to the blank line. */
    private fun kopfzeilen(ein: InputStream): Map<String, String> {
        val felder = LinkedHashMap<String, String>()
        while (true) {
            val z = zeile(ein)
            if (z.isEmpty()) break
            val teile = z.split(':', limit = 2)
            felder[teile[0].trim().lowercase()] = teile.getOrElse(1) { "" }.trim()
        }
        return felder
    }

    private const val IPP_PORT = 631
    private const val HTTPS_PORT = 443
    private const val HTTP_PORT = 80

    fun ms(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

    /** One header line, without its CRLF; "" at the blank line or the end. */
    private fun zeile(ein: InputStream): String {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = ein.read()
            if (c == -1 || c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
            if (b.size() > MAX_KOERPER) throw IOException("Kopfzeile zu lang")
        }
        return b.toString("ISO-8859-1")
    }

    /** The body as Content-Length, chunked or to the close says, at most [MAX_KOERPER]. */
    fun koerper(ein: InputStream, felder: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        if (felder["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
            while (out.size() < MAX_KOERPER) {
                val n = zeile(ein).substringBefore(';').trim().toIntOrNull(16) ?: break
                if (n == 0) break
                lesen(ein, out, n)
                zeile(ein)
            }
        } else {
            lesen(ein, out, felder["content-length"]?.toIntOrNull() ?: MAX_KOERPER)
        }
        return out.toByteArray()
    }

    private fun lesen(ein: InputStream, out: ByteArrayOutputStream, n: Int) {
        val buf = ByteArray(4096)
        var rest = minOf(n, MAX_KOERPER - out.size())
        while (rest > 0) {
            val r = ein.read(buf, 0, minOf(buf.size, rest))
            if (r <= 0) break
            out.write(buf, 0, r)
            rest -= r
        }
    }
}
