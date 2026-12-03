package cloud.dopp.homes.messen

import android.content.Context
import androidx.annotation.VisibleForTesting
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * The phone's measuring for the Werkstatt (homes ADR 0006 §2): one kind, one target, each step with its own timeout.
 * Blocking; [MessungFrage] runs it off the main thread under its total limit. [ctx] is for what only Android says
 * (the network, mDNS); [box] the paired address' host, whose domain counts as the house (§3).
 */
class Messgeraet(
    private val ctx: Context?,
    private val box: String?,
    /** The tests' server on loopback; the phone never measures itself (§3). */
    @get:VisibleForTesting internal val selbstErlaubt: Boolean = false,
) {

    /** [m] measured, or why not — never a thrown error. */
    fun messen(m: Messung): Ergebnis {
        if (!selbstErlaubt) Ziel.pruefen(m)?.let { return Ergebnis.nicht(it) }
        return try {
            when (m.art) {
                Art.PING -> ping(m)
                Art.TCP -> tcp(m)
                Art.DNS -> dns(m)
                Art.HTTP -> http(m)
                Art.IPP -> ipp(m)
                Art.MDNS -> Netz.mdns(requireNotNull(ctx), m)
                Art.NETINFO -> Netz.info(requireNotNull(ctx))
            }
        } catch (e: IOException) {
            Ergebnis.nicht(grund(e))
        }
    }

    /** [host]'s addresses by the phone's resolver; refused when one is the phone itself. */
    private fun aufloesen(host: String): List<InetAddress> {
        val a = InetAddress.getAllByName(host.removePrefix("[").removeSuffix("]")).toList()
        if (!selbstErlaubt && a.any(Ziel::verboten)) throw IOException(SELBST)
        return a
    }

    private fun ping(m: Messung): Ergebnis {
        val ziel = aufloesen(m.ziel).first()
        val adresse = ziel.hostAddress.orEmpty()
        icmp(adresse)?.let { ms ->
            return Ergebnis(true, "antwortet auf Ping in $ms ms", ms, daten = JSONObject().put(WEG, "icmp").put(ADRESSE, adresse).put(MS, ms))
        }
        val ports = m.port?.let { listOf(it) } ?: listOf(HTTPS, HTTP)
        for (p in ports) {
            val ms = klopfen(ziel, p) ?: continue
            return Ergebnis(
                true, "antwortet auf Port $p in $ms ms (Ping ging nicht)", ms,
                daten = JSONObject().put(WEG, "tcp:$p").put(ADRESSE, adresse).put(MS, ms),
            )
        }
        return Ergebnis.nicht("antwortet weder auf Ping noch auf Port ${ports.joinToString(", ")}", daten = JSONObject().put(ADRESSE, adresse))
    }

    /** One echo through the system's `ping` (an unprivileged ICMP datagram socket): its time, or null without an answer. */
    @Suppress("SwallowedException") // no ping on this phone, or none came back: the TCP connect answers instead
    private fun icmp(adresse: String): Long? = try {
        val start = System.nanoTime()
        val p = ProcessBuilder("ping", "-c", "1", "-W", "3", adresse).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        if (p.waitFor() != 0) null else ZEIT.find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.toLong() ?: Http1.ms(start)
    } catch (e: IOException) {
        null
    }

    /** A TCP connect: its time; a refusal answers too (the host is there), only silence is null. */
    @Suppress("SwallowedException") // silence is the answer
    private fun klopfen(a: InetAddress, port: Int): Long? {
        val start = System.nanoTime()
        return try {
            Socket().use { it.connect(InetSocketAddress(a, port), Http1.WARTEN_MS) }
            Http1.ms(start)
        } catch (e: ConnectException) {
            Http1.ms(start)
        } catch (e: IOException) {
            null
        }
    }

    private fun tcp(m: Messung): Ergebnis {
        val host = m.ziel.removePrefix("[").removeSuffix("]")
        val a = aufloesen(host).first()
        val port = requireNotNull(m.port)
        val start = System.nanoTime()
        val s = Socket().apply { soTimeout = Http1.WARTEN_MS; connect(InetSocketAddress(a, port), Http1.WARTEN_MS) }
        val ms = Http1.ms(start)
        val daten = JSONObject().put(ADRESSE, a.hostAddress).put(MS, ms)
        if (!m.tls) {
            s.close()
            return Ergebnis(true, "verbunden in $ms ms", ms, daten = daten)
        }
        val (ssl, t) = s.use { Http1.tls(it, host, port) }
        ssl.close()
        tlsDaten(daten, t)
        val wie = if (t.vertraut) "${t.protokoll}, Zertifikat gültig bis ${tag(t.gueltigBis)}" else t.fehler
        return Ergebnis(true, "verbunden in $ms ms, $wie", ms, t.fehler, daten)
    }

    private fun tlsDaten(d: JSONObject, t: Http1.Tls) {
        d.put("protokoll", t.protokoll).put("subjekt", t.subjekt).put("aussteller", t.aussteller)
            .put("gueltig_bis", t.gueltigBis?.let { tag(it) }).put("vertraut", t.vertraut).put("vertrauensfehler", t.fehler)
    }

    @Suppress("SwallowedException") // a name that does not resolve is the answer
    private fun dns(m: Messung): Ergebnis {
        val start = System.nanoTime()
        val daten = Netz.resolver(ctx).put("antwortete", "unbekannt")
        return try {
            val a = InetAddress.getAllByName(m.ziel).map { it.hostAddress.orEmpty() }
            val ms = Http1.ms(start)
            daten.put("adressen", JSONArray(a)).put(MS, ms)
            Ergebnis(true, "aufgelöst in $ms ms: ${a.take(3).joinToString(", ")}", ms, daten = daten)
        } catch (e: UnknownHostException) {
            Ergebnis.nicht("Der Name wird nicht aufgelöst (${e.javaClass.simpleName}).", Http1.ms(start), daten)
        }
    }

    private fun http(m: Messung): Ergebnis {
        var uri = URI(m.ziel)
        val kette = JSONArray()
        var gesamt = 0L
        var hinweis = ""
        lateinit var a: Http1.Antwort
        while (true) {
            aufloesen(uri.host)
            a = Http1.abrufen(uri, if (m.kopf) "HEAD" else "GET")
            gesamt += a.ms
            val t = a.tls
            if (t != null && !t.vertraut) return Ergebnis.nicht(t.fehler.orEmpty(), gesamt, JSONObject().put(KETTE, kette))
            kette.put(JSONObject().put("url", uri.toString()).put("status", a.status))
            val weiter = weiter(uri, a) ?: break
            hinweis = nichtVerfolgt(weiter, kette.length())
            if (hinweis.isNotEmpty()) break
            uri = weiter
        }
        return Ergebnis(true, httpSatz(a.status, gesamt, kette.length() - 1, hinweis), gesamt, daten = httpDaten(a, kette, gesamt, uri, m.kopf))
    }

    /** What an HTTP measurement keeps: status, chain, time, server, type, TLS; the body's first 2 KB only from the house. */
    private fun httpDaten(a: Http1.Antwort, kette: JSONArray, gesamt: Long, uri: URI, kopf: Boolean): JSONObject {
        val daten = JSONObject().put("status", a.status).put(KETTE, kette).put(MS, gesamt)
            .put("server", a.kopf["server"]).put("typ", a.kopf["content-type"])
        a.tls?.let { tlsDaten(daten, it) }
        if (!kopf && Ziel.istLan(uri.host, aufloesen(uri.host), box)) {
            daten.put("koerper", String(a.koerper.copyOf(minOf(a.koerper.size, KOERPER_LAN)), Charsets.UTF_8))
        }
        return daten
    }

    /** „HTTP 200 in 120 ms nach 1 Weiterleitung (…)“. */
    private fun httpSatz(status: Int, ms: Long, weiter: Int, hinweis: String): String {
        val nach = when {
            weiter == 1 -> " nach 1 Weiterleitung"
            weiter > 1 -> " nach $weiter Weiterleitungen"
            else -> ""
        }
        return "HTTP $status in $ms ms$nach" + if (hinweis.isEmpty()) "" else " ($hinweis)"
    }

    /** Where a 3xx of [a] points, resolved against [uri]; null for any other answer. */
    private fun weiter(uri: URI, a: Http1.Antwort): URI? =
        a.kopf["location"]?.takeIf { a.status in REDIRECT }?.let { runCatching { uri.resolve(it) }.getOrNull() }

    /** Why a redirect to [weiter] is not followed after [schon] steps (§3: only http(s), at most five), or "". */
    private fun nichtVerfolgt(weiter: URI, schon: Int): String = when {
        weiter.scheme?.lowercase() !in setOf("http", "https") -> "eine Weiterleitung nach ${weiter.scheme}: nicht verfolgt"
        schon > MAX_WEITER -> "mehr als $MAX_WEITER Weiterleitungen"
        selbstErlaubt -> ""
        else -> Ziel.host(weiter.host.orEmpty()).orEmpty()
    }

    private fun ipp(m: Messung): Ergebnis {
        val uri = URI(m.ziel)
        aufloesen(uri.host)
        val a = Http1.abrufen(uri, "POST", Ipp.anfrage(m.ziel), Ipp.TYP)
        a.tls?.takeIf { !it.vertraut }?.let { return Ergebnis.nicht(it.fehler.orEmpty(), a.ms) }
        if (a.status != HTTP_OK) return Ergebnis.nicht("Der Drucker antwortet mit HTTP ${a.status}.", a.ms)
        val r = Ipp.lesen(a.koerper)?.takeIf { it.erfolg } ?: return Ergebnis.nicht("Die Antwort ist kein gültiges IPP.", a.ms)
        val zustand = Ipp.zustand(r.zahlen("printer-state").firstOrNull())
        val gruende = r.texte("printer-state-reasons").filter { it != "none" }
        val namen = r.texte("marker-names")
        val farben = r.texte("marker-colors")
        val staende = r.zahlen("marker-levels")
        val marker = JSONArray(
            namen.indices.map { i -> JSONObject().put("name", namen[i]).put("farbe", farben.getOrNull(i)).put("stand", staende.getOrNull(i)) },
        )
        val daten = JSONObject().put("zustand", zustand).put("gruende", JSONArray(gruende)).put("meldung", r.text("printer-state-message"))
            .put("modell", r.text("printer-make-and-model")).put("marker", marker).put(MS, a.ms)
        val stand = namen.indices.take(4).joinToString("") { i -> staende.getOrNull(i)?.let { " · ${namen[i]} $it %" }.orEmpty() }
        val warum = if (gruende.isEmpty()) "" else " (${gruende.joinToString(", ")})"
        return Ergebnis(true, "Drucker $zustand$warum$stand", a.ms, daten = daten)
    }

    companion object {
        private const val WEG = "weg"
        private const val ADRESSE = "adresse"
        private const val MS = "ms"
        private const val KETTE = "kette"
        private const val HTTPS = 443
        private const val HTTP = 80
        private const val HTTP_OK = 200
        private const val MAX_WEITER = 5
        private const val KOERPER_LAN = 2048
        private const val SELBST = "Der Name zeigt auf das Telefon selbst oder auf keine einzelne Adresse."
        private val REDIRECT = 300..399
        private val ZEIT = Regex("""time[=<]([0-9.]+) ?ms""")

        private fun tag(ms: Long?): String = ms?.let { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(it)) } ?: "?"

        /** An error in plain German, never its stack. */
        fun grund(e: IOException): String = when (e) {
            is UnknownHostException -> "Der Name wird nicht aufgelöst."
            is ConnectException -> "Die Verbindung wird abgelehnt."
            is SocketTimeoutException -> "Keine Antwort nach 5 Sekunden."
            is NoRouteToHostException -> "Kein Weg ins Netz des Ziels."
            is SSLException -> "TLS ist fehlgeschlagen."
            else -> if (e.message == SELBST) SELBST else "Netzfehler (${e.javaClass.simpleName})."
        }
    }
}
