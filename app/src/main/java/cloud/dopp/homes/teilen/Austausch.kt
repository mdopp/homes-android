package cloud.dopp.homes.teilen

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.WlanTag
import cloud.dopp.homes.data.Napi.TeilenKarte
import cloud.dopp.homes.data.Napi.TeilenWlan
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.TokenStore
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * „Kontakt austauschen“ (owner approved 2026-11-28): one session at a time on
 * this phone, held in memory ([jetzt]); „Bei Berührung Kontakt austauschen“
 * (on by default — the link alone shows only the first name), and which of
 * the card's fields are switched on, remembered per field on this phone. What is released is built here: exactly the switched fields.
 */
object Austausch {

    /** A session: its id on Homes, the link the other phone opens, until when (RFC 3339, as Homes sent it). */
    class Sitzung(val id: String, val link: String, val bis: String?)

    /** The session going on; null: none. Gone with the process, as Homes' is with its restart. */
    @Volatile
    var jetzt: Sitzung? = null

    /** „Teilen“ was tapped, on this phone and in this app: what is switched on is released without another tap. Taken by the screen once. */
    @Volatile
    var getippt = false

    /** „Teilen“ (owner 2026-12-26: the tap is the release). No other app can say it was tapped: it is no extra. */
    fun teilen(a: Activity) {
        getippt = true
        a.startActivity(Intent(a, AustauschActivity::class.java))
    }

    /** A touch's session is being started ([Teilen]); cleared on the main thread once Homes answered. */
    @Volatile
    var startet = false

    /** Why the last touch's session did not start, for the „Was teilen?“ it opened; null: it did. */
    @Volatile
    var gescheitert: AustauschClient.Antwort? = null

    /** „Was teilen?“ waiting for a touch's session, told on the main thread when Homes answered. */
    var wennGestartet: ((AustauschClient.Antwort) -> Unit)? = null

    /** A session whose time is up is none (field failure 2026-11-28: a stale one must not block the next touch). */
    fun aufraeumen(ms: Long = System.currentTimeMillis()) {
        if (jetzt?.let { AustauschActivity.abgelaufen(it.bis, ms) } == true) jetzt = null
    }

    /** The line to Homes; replaced in tests. */
    @VisibleForTesting
    var http: OkHttpClient? = null

    private const val PREFS = "austausch"
    private const val BERUEHRUNG = "bei_beruehrung"
    private const val FELD = "feld_"
    private const val EINTRAGEN = "form_an"
    private const val WLAN = "wlan_an"

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun beiBeruehrung(ctx: Context): Boolean = p(ctx).getBoolean(BERUEHRUNG, true)

    fun setzeBeiBeruehrung(ctx: Context, an: Boolean) = p(ctx).edit { putBoolean(BERUEHRUNG, an) }

    /** Whether [f] is shared, as chosen last; before a choice only the name. */
    fun feldAn(ctx: Context, f: Visitenkarte.Feld): Boolean = p(ctx).getBoolean(FELD + f.name, f == Visitenkarte.Feld.NAME)

    fun setzeFeld(ctx: Context, f: Visitenkarte.Feld, an: Boolean) = p(ctx).edit { putBoolean(FELD + f.name, an) }

    /** Each field as its chip and the live line name it. */
    val KURZ = mapOf(
        Visitenkarte.Feld.NAME to R.string.austausch_feld_name, Visitenkarte.Feld.MOBIL to R.string.austausch_feld_mobil,
        Visitenkarte.Feld.TELEFON to R.string.austausch_feld_telefon, Visitenkarte.Feld.MAIL to R.string.austausch_feld_mail,
        Visitenkarte.Feld.ADRESSE to R.string.austausch_feld_adresse, Visitenkarte.Feld.GEBURTSTAG to R.string.austausch_feld_geburtstag,
        Visitenkarte.Feld.FIRMA to R.string.austausch_feld_firma, Visitenkarte.Feld.SPITZNAMEN to R.string.austausch_feld_spitznamen,
        Visitenkarte.Feld.PROFILE to R.string.austausch_feld_profile,
    )
    /** What „Teilen“ shows, in one line: the first name always, then what is switched on of the card, the guest Wi-Fi. */
    fun sichtbar(ctx: Context): String {
        val (_, felder) = karte(ctx)
        val an = Visitenkarte.Feld.entries.filter { it in felder && feldAn(ctx, it) }.map(KURZ::getValue)
        val netz = R.string.austausch_feld_wlan.takeIf { wlanAn(ctx) && Behalten.gastWlan(ctx) != null }
        return (listOf(R.string.austausch_feld_vorname) + an + listOfNotNull(netz)).joinToString(", ") { ctx.getString(it) }
    }

    /** Whether the guest Wi-Fi goes along, as chosen last; off before. */
    fun wlanAn(ctx: Context): Boolean = p(ctx).getBoolean(WLAN, false)

    fun setzeWlan(ctx: Context, an: Boolean) = p(ctx).edit { putBoolean(WLAN, an) }

    /** The client for the paired Homes; null while not paired. */
    fun client(ctx: Context): AustauschClient? {
        val base = ServerStore.baseUrl(ctx)?.takeIf { it.isNotBlank() } ?: return null
        val token = TokenStore.get(ctx)?.takeIf { it.isNotBlank() } ?: return null
        return http?.let { AustauschClient(base, token, it) } ?: AustauschClient(base, token)
    }

    /** The client of „Link schicken“ ([LinkSchicken]); null while not paired. */
    fun einladen(ctx: Context): EinladenClient? {
        val base = ServerStore.baseUrl(ctx)?.takeIf { it.isNotBlank() } ?: return null
        val token = TokenStore.get(ctx)?.takeIf { it.isNotBlank() } ?: return null
        return http?.let { EinladenClient(base, token, it) } ?: EinladenClient(base, token)
    }

    /** The client the phone's contacts are reported through („In meine Kontakte“, [Ankunft]); null while not paired. */
    fun sicherung(ctx: Context): SicherungClient? {
        val base = ServerStore.baseUrl(ctx)?.takeIf { it.isNotBlank() } ?: return null
        val token = TokenStore.get(ctx)?.takeIf { it.isNotBlank() } ?: return null
        return http?.let { SicherungClient(base, token, it) } ?: SicherungClient(base, token)
    }

    /** Whether „Seine Kontaktdaten eintragen lassen“ is on (owner feedback 2026-11-28: on by default, remembered). */
    fun eintragenAn(ctx: Context): Boolean = p(ctx).getBoolean(EINTRAGEN, true)

    fun setzeEintragen(ctx: Context, an: Boolean) = p(ctx).edit { putBoolean(EINTRAGEN, an) }

    /** The first name and fields of „Meine Visitenkarte“; null and none while it is not set. */
    fun karte(ctx: Context): Pair<String?, Map<Visitenkarte.Feld, String>> =
        Behalten.visitenkarte(ctx)?.let(Visitenkarte::lesen) ?: (null to emptyMap())

    /** A birthday as Homes takes it: `YYYY-MM-DD` or `--MM-DD`; else none. */
    private val GEBURTSTAG = Regex("""(\d{4}|-)-\d{2}-\d{2}""")

    /** The `karte` of exactly [an]'s fields of [felder]; null when none is switched on. */
    fun karteJson(felder: Map<Visitenkarte.Feld, String>, an: Set<Visitenkarte.Feld>): JSONObject? {
        val o = JSONObject()
        felder.filterKeys { it in an }.forEach { (f, w) ->
            when (f) {
                Visitenkarte.Feld.NAME -> o.put(TeilenKarte.NAME, w)
                Visitenkarte.Feld.MOBIL -> o.put(TeilenKarte.MOBIL, w)
                Visitenkarte.Feld.TELEFON -> o.put(TeilenKarte.TELEFON, w)
                Visitenkarte.Feld.MAIL -> o.put(TeilenKarte.MAIL, w)
                Visitenkarte.Feld.ADRESSE -> o.put(TeilenKarte.ADRESSE, w)
                Visitenkarte.Feld.GEBURTSTAG -> if (GEBURTSTAG.matches(w)) o.put(TeilenKarte.GEBURTSTAG, w)
                Visitenkarte.Feld.FIRMA -> o.put(TeilenKarte.FIRMA, w)
                Visitenkarte.Feld.SPITZNAMEN -> o.put(TeilenKarte.SPITZNAMEN, JSONArray(w.lines().filter { it.isNotBlank() }))
                Visitenkarte.Feld.PROFILE -> o.put(
                    TeilenKarte.PROFILE,
                    JSONArray(Visitenkarte.profile(w).map { JSONObject().put(TeilenKarte.PLATTFORM, it.plattform).put(TeilenKarte.PROFIL_NAME, it.name) }),
                )
            }
        }
        return o.takeIf { it.length() > 0 }
    }

    /** The guest Wi-Fi as `wlan`. */
    fun wlanJson(n: WlanTag.Netz): JSONObject = JSONObject().put(TeilenWlan.SSID, n.ssid).apply {
        if (n.schutz == WlanTag.Schutz.OFFEN) put(TeilenWlan.OFFEN, true) else put(TeilenWlan.KENNWORT, n.passwort)
    }
}
