package cloud.dopp.homes.messen

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiInfo
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What only Android says about the phone's network (homes ADR 0006 §2): `netinfo` from ConnectivityManager and
 * LinkProperties, the resolvers for `dns`, and `mdns` by NsdManager. No permission of its own: the SSID only where
 * Android shows it without one, else „nicht erlaubt“.
 */
object Netz {

    private const val SUCHEN_S = 5L
    private const val AUFLOESEN_S = 2L
    private const val MAX_DIENSTE = 10
    private const val UNBEKANNT = "unbekannt"
    private const val ADRESSEN = "adressen"
    private const val UNBEKANNTE_SSID = "<unknown ssid>" // WifiManager.UNKNOWN_SSID, a constant only from Android 11

    private fun aktiv(ctx: Context): Triple<ConnectivityManager, NetworkCapabilities?, LinkProperties?>? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val n = cm.activeNetwork ?: return null
        return Triple(cm, cm.getNetworkCapabilities(n), cm.getLinkProperties(n))
    }

    /** The phone's resolvers and private DNS, for `dns`'s `server` and `privat_dns`. */
    fun resolver(ctx: Context?): JSONObject {
        val lp = ctx?.let(::aktiv)?.third
        return JSONObject().put("server", JSONArray(lp?.dnsServers.orEmpty().map { it.hostAddress })).put("privat_dns", privatDns(lp))
    }

    private fun privatDns(lp: LinkProperties?): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return UNBEKANNT
        if (lp == null) return UNBEKANNT
        return if (lp.isPrivateDnsActive) lp.privateDnsServerName ?: "automatisch" else "aus"
    }

    /** `netinfo`: the phone's own network as it is now. */
    fun info(ctx: Context): Ergebnis {
        val (cm, caps, lp) = aktiv(ctx) ?: return Ergebnis.nicht("Das Telefon ist mit keinem Netz verbunden.")
        val transport = when {
            caps == null -> UNBEKANNT
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wlan"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobil"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> UNBEKANNT
        }
        val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true ||
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == false
        val geprueft = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val dns = privatDns(lp)
        val daten = JSONObject().put("transport", transport).put("ssid", ssid(caps))
            .put(ADRESSEN, JSONArray(lp?.linkAddresses.orEmpty().map { it.toString() }))
            .put("gateway", lp?.routes.orEmpty().firstOrNull { it.isDefaultRoute && it.gateway != null }?.gateway?.hostAddress)
            .put("dns", JSONArray(lp?.dnsServers.orEmpty().map { it.hostAddress })).put("privat_dns", dns)
            .put("vpn", vpn).put("getaktet", cm.isActiveNetworkMetered).put("geprueft", geprueft)
        val satz = listOf(
            if (transport == "wlan") "WLAN" else transport,
            if (geprueft) "Internet geprüft" else "Internet nicht bestätigt",
            "privates DNS $dns",
            if (vpn) "VPN an" else "kein VPN",
        ).joinToString(" · ")
        return Ergebnis(true, satz, 0, daten = daten)
    }

    /** The Wi-Fi's name where Android shows it to the app without a permission of its own; else „nicht erlaubt“. */
    private fun ssid(caps: NetworkCapabilities?): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "nicht erlaubt"
        val s = (caps?.transportInfo as? WifiInfo)?.ssid
        return s?.takeIf { it.isNotBlank() && it != UNBEKANNTE_SSID }?.trim('"') ?: "nicht erlaubt"
    }

    /** `mdns`: a `.local` name resolved, or a service type browsed for [SUCHEN_S] s and each found resolved. */
    fun mdns(ctx: Context, m: Messung): Ergebnis {
        val typ = Ziel.dienst(m.ziel) ?: return name(m.ziel)
        val nsd = ctx.getSystemService(NsdManager::class.java) ?: return Ergebnis.nicht("Dieses Telefon kann nicht nach Diensten suchen.")
        val start = System.nanoTime()
        val gefunden = suchen(nsd, typ)
        val dienste = JSONArray(gefunden.take(MAX_DIENSTE).mapNotNull { aufloesen(nsd, it) })
        val ms = Http1.ms(start)
        val daten = JSONObject().put("dienste", dienste).put("ms", ms)
        return if (dienste.length() == 0) {
            Ergebnis(false, "keinen Dienst $typ gefunden in $SUCHEN_S s", ms, "Kein Gerät hat sich gemeldet.", daten)
        } else {
            Ergebnis(true, "${dienste.length()} Dienst${if (dienste.length() > 1) "e" else ""} $typ gefunden", ms, daten = daten)
        }
    }

    @Suppress("SwallowedException") // a name that does not resolve is the answer
    private fun name(n: String): Ergebnis {
        val start = System.nanoTime()
        return try {
            val a = InetAddress.getAllByName(n).map { it.hostAddress.orEmpty() }
            val ms = Http1.ms(start)
            Ergebnis(true, "aufgelöst in $ms ms: ${a.joinToString(", ")}", ms, daten = JSONObject().put(ADRESSEN, JSONArray(a)).put("ms", ms))
        } catch (e: UnknownHostException) {
            Ergebnis.nicht("$n wird auf diesem Telefon nicht aufgelöst.", Http1.ms(start))
        }
    }

    private fun suchen(nsd: NsdManager, typ: String): List<NsdServiceInfo> {
        val funde = mutableListOf<NsdServiceInfo>()
        val hoert = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                synchronized(funde) { funde += info }
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        nsd.discoverServices(typ, NsdManager.PROTOCOL_DNS_SD, hoert)
        Thread.sleep(TimeUnit.SECONDS.toMillis(SUCHEN_S))
        runCatching { nsd.stopServiceDiscovery(hoert) }
        return synchronized(funde) { funde.distinctBy { it.serviceName } }
    }

    /** One found service resolved, one at a time (Android before 14 resolves only one at once); null when it did not. */
    @Suppress("DEPRECATION") // resolveService and host: the one way down to Android 6; their successors are Android 14's
    private fun aufloesen(nsd: NsdManager, info: NsdServiceInfo): JSONObject? {
        val fertig = CountDownLatch(1)
        var aus: NsdServiceInfo? = null
        nsd.resolveService(
            info,
            object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = fertig.countDown()
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    aus = serviceInfo
                    fertig.countDown()
                }
            },
        )
        if (!fertig.await(AUFLOESEN_S, TimeUnit.SECONDS)) return null
        val r = aus ?: return null
        val txt = JSONObject()
        r.attributes.forEach { (k, v) -> txt.put(k, v?.toString(Charsets.UTF_8) ?: "") }
        val adresse = r.host?.hostAddress
        return JSONObject().put("name", r.serviceName).put("host", adresse).put(ADRESSEN, JSONArray(listOfNotNull(adresse)))
            .put("port", r.port).put("txt", txt)
    }
}
