package cloud.dopp.homes.hoeren.player

import android.content.Context
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.DortJson
import cloud.dopp.homes.data.Napi.GeholtJson
import cloud.dopp.homes.data.Napi.HoerbuchDateienJson
import cloud.dopp.homes.data.Napi.HoerbuchJson
import cloud.dopp.homes.data.Napi.HoerbuecherJson
import cloud.dopp.homes.data.Napi.HoerenPodcastsJson
import cloud.dopp.homes.data.Napi.HoerenSatzJson
import cloud.dopp.homes.data.Napi.HauslisteJson
import cloud.dopp.homes.data.Napi.LaeuftJson
import cloud.dopp.homes.data.Napi.LautsprecherJson
import cloud.dopp.homes.data.Napi.PartyJson
import cloud.dopp.homes.data.Napi.PodcastFundJson
import cloud.dopp.homes.data.Napi.SenderJson
import cloud.dopp.homes.data.Napi.SprungJson
import cloud.dopp.homes.data.Napi.StelleJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import cloud.dopp.homes.hoeren.musik.Sammlung
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One speaker at home; [weg]: it left the network seconds ago and is most likely back at once. */
data class Box(val id: String, val name: String, val google: Boolean = true, val weg: Boolean = false) {
    companion object {
        /** The speakers of an answer, the one reading for songs, episodes, books and the radio: by the name the household gave (owner 2026-12-27). */
        fun alle(o: JSONObject): List<Box>? = o.optJSONArray(LautsprecherJson.LAUTSPRECHER)?.objekte()?.map {
            Box(it.optString(LautsprecherJson.ENTITY_ID), it.optString(LautsprecherJson.NAME), it.optBoolean(LautsprecherJson.GOOGLE, true), it.optBoolean(LautsprecherJson.WEG))
        }

        /** [alle] the other way, to keep them for the next time. */
        fun alsJson(boxen: List<Box>): JSONObject = JSONObject().put(
            LautsprecherJson.LAUTSPRECHER,
            JSONArray(boxen.map { JSONObject().put(LautsprecherJson.ENTITY_ID, it.id).put(LautsprecherJson.NAME, it.name).put(LautsprecherJson.GOOGLE, it.google) }),
        )
    }
}

/** The party for guests: open or not, when it ends by itself (seconds since 1970, 0: never), what their camera opens. */
data class Party(val an: Boolean, val bis: Long, val link: String?)

/** What Homes knows of the person's listening: their podcasts (without episodes) or books, and where they stopped. */
class Wissen(val podcasts: List<Podcast>, val buecher: List<Stueck>, val stellen: Map<String, Stelle>)

/** A podcast a directory knows: its newest episode came [zuletzt] („2026-12-28“). */
data class PodcastFund(val feed: String, val titel: String, val von: String = "", val bild: String? = null, val folgen: Int = 0, val zuletzt: String = "", val da: Boolean = false)

/** Homes' `/napi/hoeren/…` (docs/CONTRACT.md (x)). Blocking; call it off the main thread. */
class HoerenClient(private val base: String, private val token: String, private val http: OkHttpClient = HTTP) {

    fun podcasts(): Antwort<Wissen> = rufe(Napi.HOEREN_PODCASTS.request(base, token)) { o ->
        val podcasts = o.optJSONArray(HoerenPodcastsJson.PODCASTS) ?: return@rufe null
        val stellen = o.optJSONArray(HoerenPodcastsJson.STELLEN).objekte().associate { s ->
            Stueck.folgeId(s.optString(StelleJson.FEED), s.optString(StelleJson.FOLGE)) to stelleAus(s)
        }
        Wissen(podcasts.objekte().map { Podcast(it.optString(StelleJson.FEED), it.optString(HoerbuchJson.TITEL), emptyList()) }, emptyList(), stellen)
    }

    /** Homes' sentence on what came of it. */
    fun abonnieren(link: String): Antwort<String> = satz(Napi.HOEREN_ABONNIEREN.let { it.request(base, token, body = it.json(link).asBody()) })

    /** Podcasts by their name, the fitting ones first. */
    fun podcastsSuchen(was: String): Antwort<List<PodcastFund>> =
        rufe(Napi.HOEREN_PODCAST_SUCHE.let { it.request(base, token, it.target(was)) }) { o -> o.optJSONArray(PodcastFundJson.TREFFER)?.objekte()?.map(::fundAus) }

    fun beenden(feed: String): Antwort<String> = satz(Napi.HOEREN_BEENDEN.let { it.request(base, token, body = it.json(feed).asBody()) })

    /** Tells Homes where [s] stopped; the answer is what stands, which may be a later one of another phone. */
    fun stelle(s: Stueck, st: Stelle): Antwort<Stelle> {
        val e = Napi.HOEREN_STELLE
        val body = e.json(s.feed, s.folge, s.buch, s.titel, st.sekunden, st.dauer, st.fertig, st.am)
        return rufe(e.request(base, token, body = body.asBody())) { o -> o.optJSONObject(StelleJson.STELLE)?.let(::stelleAus) }
    }

    fun buecher(): Antwort<Wissen> = rufe(Napi.HOEREN_BUECHER.request(base, token)) { o ->
        val alle = o.optJSONArray(HoerbuecherJson.BUECHER)?.objekte() ?: return@rufe null
        val stellen = alle.mapNotNull { b -> b.optJSONObject(StelleJson.STELLE)?.let { Stueck.buchId(b.optString(HoerbuchJson.ID)) to stelleAus(it) } }
        Wissen(emptyList(), alle.map(::buchAus), stellen.toMap())
    }

    /** The book with its files. */
    fun buch(id: String): Antwort<Stueck> = rufe(Napi.HOEREN_BUCH.with(id).request(base, token)) { o ->
        val b = buchAus(o)
        val teile = o.optJSONArray(HoerbuchDateienJson.DATEIEN).objekte().map { d ->
            val datei = d.optString(HoerbuchJson.ID)
            Teil(b.id + "/" + datei, Napi.HOEREN_DATEI.with(id, datei).path, d.optDouble(StelleJson.DAUER, 0.0), d.optLong(HoerbuchDateienJson.GROESSE))
        }
        if (teile.isEmpty()) null else b.copy(teile = teile, kapitel = o.optJSONArray(HoerbuchDateienJson.KAPITEL).objekte().map(Kapitel::aus))
    }

    /** Empty when Homes knows nothing certain. */
    fun ueber(wer: Wer, name: String): Antwort<JSONObject> {
        fun nur(w: Wer) = name.takeIf { w == wer }
        return rufe(Napi.HOEREN_UEBER.let { it.request(base, token, it.target(nur(Wer.BAND), nur(Wer.AUTOR), nur(Wer.SENDER))) }) { it }
    }

    fun lautsprecher(): Antwort<List<Box>> = rufe(Napi.HOEREN_LAUTSPRECHER.request(base, token), Box::alle)

    /** [s] on [box] from [sekunden] on, with the words Google shows there: whether it went there ([Napi.SPRUNG_JA], [Napi.SPRUNG_NEIN] or that it does not say). */
    fun aufLautsprecher(box: String, s: Stueck, sekunden: Double): Antwort<String> {
        val e = Napi.HOEREN_AUF
        return rufe(e.request(base, token, body = e.json(box, s.adresse, sekunden, s.titel, s.von, s.bild.orEmpty()).asBody())) { HomesHttp.text(it, SprungJson.SPRUNG) }
    }

    /** Stops [url] on [box]: how far it was, NaN when it does not say. */
    fun holen(box: String, url: String): Antwort<Double> {
        val e = Napi.HOEREN_HOLEN
        return rufe(e.request(base, token, body = e.json(box, url).asBody())) { it.optDouble(GeholtJson.SEKUNDEN) }
    }

    /** One order ([was], [wert]) to what Homes started on [box], and how it stands there then. */
    fun steuern(box: String, url: String, was: Befehl, wert: Double): Antwort<Dort> {
        val e = Napi.HOEREN_STEUERN
        return rufe(e.request(base, token, body = e.json(box, url, was.name.lowercase(Locale.ROOT), wert).asBody())) { o ->
            val zahl = { k: String -> o.optDouble(k).takeUnless { it.isNaN() } }
            if (!o.has(DortJson.DA)) null else Dort(o.optBoolean(DortJson.DA), o.optBoolean(DortJson.SPIELT), o.optBoolean(DortJson.SPRINGT), zahl(DortJson.SEKUNDEN), zahl(DortJson.LAUT), schlaf = zahl(DortJson.SCHLAF)?.toInt())
        }
    }

    /** What plays in every room; a song is looked up in [s], for its picture. */
    fun laeuft(s: Sammlung): Antwort<List<Raum>> = rufe(Napi.HOEREN_LAEUFT.request(base, token)) { o ->
        o.optJSONArray(LaeuftJson.RAEUME)?.objekte()?.map { r ->
            val zahl = { k: String -> r.optDouble(k).takeUnless { it.isNaN() } }
            val art = Art.entries.firstOrNull { it.name.equals(r.optString(LaeuftJson.ART), ignoreCase = true) } ?: Art.ANDERE
            val (titel, von) = r.optString(LaeuftJson.TITEL) to r.optString(LaeuftJson.VON)
            Raum(
                Box(r.optString(LaeuftJson.ENTITY_ID), r.optString(LaeuftJson.NAME), r.optBoolean(LaeuftJson.GOOGLE)), art, titel, von, HomesHttp.text(r, LaeuftJson.BILD), HomesHttp.text(r, LaeuftJson.WER),
                r.optBoolean(LaeuftJson.SPIELT), r.optBoolean(LaeuftJson.SPRINGT), zahl(LaeuftJson.SEKUNDEN) ?: 0.0, zahl(LaeuftJson.DAUER) ?: 0.0, zahl(LaeuftJson.LAUT), zahl(LaeuftJson.SCHLAF)?.toInt(),
                r.optLong(LaeuftJson.SEIT), r.optBoolean(LaeuftJson.LISTE), r.optBoolean(LaeuftJson.UMZUG), if (art == Art.MUSIK) s.finden(titel, von) else null,
            )
        }
    }

    fun laeuftTun(box: String, was: Befehl, wert: Double): Antwort<Boolean> =
        Napi.HOEREN_LAEUFT_TUN.let { e -> rufe(e.request(base, token, body = e.json(box, was.name.lowercase(Locale.ROOT), wert).asBody())) { true } }

    fun umziehen(von: String, nach: String): Antwort<Boolean> = Napi.HOEREN_UMZIEHEN.let { e -> rufe(e.request(base, token, body = e.json(von, nach).asBody())) { true } }

    fun hausliste(box: String): Antwort<Hausliste> = rufe(Napi.HOEREN_LISTE.let { it.request(base, token, it.target(box)) }, ::listeAus)

    fun hauslisteTun(box: String, was: Aenderung): Antwort<Hausliste> =
        Napi.HOEREN_LISTE_TUN.let { e -> rufe(e.request(base, token, body = was.run { e.json(box, this.was.name.lowercase(Locale.ROOT), id, um, lieder?.let(::JSONArray)) }.asBody()), ::listeAus) }

    private fun listeAus(o: JSONObject) = Hausliste(
        o.optInt(HauslisteJson.STELLE),
        o.optJSONArray(HauslisteJson.LIEDER).objekte().map { Hausliste.Eintrag(it.optString(HauslisteJson.ID), it.optString(HauslisteJson.TITEL), it.optString(HauslisteJson.VON), it.optDouble(HauslisteJson.DAUER, 0.0), HomesHttp.text(it, HauslisteJson.WER)) },
    )

    fun party(): Antwort<Party> = rufe(Napi.HOEREN_PARTY.request(base, token), ::partyAus)

    /** Opens it, or closes it, which throws every guest out. */
    fun party(an: Boolean): Antwort<Party> = Napi.HOEREN_PARTY_TUN.let { rufe(it.request(base, token, body = it.json(an).asBody()), ::partyAus) }

    private fun partyAus(o: JSONObject) = if (o.has(PartyJson.AN)) Party(o.optBoolean(PartyJson.AN), o.optLong(PartyJson.BIS), HomesHttp.text(o, PartyJson.LINK)) else null

    /** The house's radio stations. */
    fun radio(): Antwort<List<Stueck>> = rufe(Napi.HOEREN_RADIO.request(base, token)) { o -> o.optJSONArray(SenderJson.SENDER)?.objekte()?.map(::senderAus) }

    /** Stations found by a name or behind a link; true: in the house's list already. */
    fun senderSuchen(was: String): Antwort<List<Pair<Stueck, Boolean>>> =
        rufe(Napi.HOEREN_RADIO_SUCHE.let { it.request(base, token, it.target(was)) }) { o -> o.optJSONArray(SenderJson.SENDER)?.objekte()?.map { senderAus(it) to it.optBoolean(SenderJson.DA) } }

    fun senderDazu(s: Stueck): Antwort<String> = satz(Napi.HOEREN_RADIO_DAZU.let { it.request(base, token, body = it.json(s.radio, s.titel, s.bild, s.sagtRadio.ifEmpty { null }).asBody()) })

    fun senderWeg(s: Stueck): Antwort<Boolean> = rufe(Napi.HOEREN_RADIO_WEG.let { it.request(base, token, body = it.json(s.radio).asBody()) }) { true }

    private fun satz(r: Request): Antwort<String> = rufe(r) { HomesHttp.text(it, HoerenSatzJson.SATZ) }

    private fun <T> rufe(r: Request, aus: (JSONObject) -> T?): Antwort<T> = AuftraegeClient.rufe(http, r) { o -> o?.let(aus) }

    companion object {
        /** A new podcast is read by Homes and Audiobookshelf first, a speaker asked until it plays: up to a minute. */
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 65) }

        /** The client of the paired Homes; null when the phone is not paired. */
        fun fuer(ctx: Context): HoerenClient? {
            val base = ServerStore.baseUrl(ctx) ?: return null
            return TokenStore.get(ctx)?.let { HoerenClient(base, it) }
        }

        private fun senderAus(o: JSONObject) =
            Stueck.radio(o.optString(SenderJson.URL), o.optString(SenderJson.NAME), HomesHttp.text(o, SenderJson.BILD), HomesHttp.text(o, SenderJson.STROM), HomesHttp.text(o, SenderJson.TEXT), HomesHttp.text(o, SenderJson.WEB))

        private fun fundAus(o: JSONObject) = PodcastFund(
            o.optString(PodcastFundJson.FEED), o.optString(PodcastFundJson.TITEL), HomesHttp.text(o, PodcastFundJson.VON).orEmpty(), HomesHttp.text(o, PodcastFundJson.BILD)?.let { Napi.HOEREN_FUND_BILD.target(it) },
            o.optInt(PodcastFundJson.FOLGEN), HomesHttp.text(o, PodcastFundJson.ZULETZT).orEmpty(), o.optBoolean(PodcastFundJson.DA),
        )

        private fun stelleAus(o: JSONObject) =
            Stelle(o.optDouble(StelleJson.SEKUNDEN, 0.0), o.optDouble(StelleJson.DAUER, 0.0), o.optBoolean(StelleJson.FERTIG), o.optLong(StelleJson.AM))

        private fun buchAus(o: JSONObject) = Stueck(
            Stueck.buchId(o.optString(HoerbuchJson.ID)), o.optString(HoerbuchJson.TITEL), o.optString(HoerbuchJson.AUTOR), o.optDouble(StelleJson.DAUER, 0.0), o.optLong(HoerbuchJson.DAZU), emptyList(),
        )
    }
}
