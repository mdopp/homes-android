package cloud.dopp.homes.auftraege

import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnhangJson
import cloud.dopp.homes.data.Napi.AuftragJson
import cloud.dopp.homes.data.Napi.BriefJson
import cloud.dopp.homes.data.Napi.DiktatJson
import cloud.dopp.homes.data.Napi.JetztJson
import cloud.dopp.homes.data.Napi.KontextJson
import cloud.dopp.homes.data.Napi.ModellJson
import cloud.dopp.homes.data.Napi.SkillKarteJson
import cloud.dopp.homes.data.Napi.VerlaufJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException

/** A card's `kontext`: tokens used of the worker's window, and when Hermes compressed it (null: never). */
data class Kontext(val benutzt: Long, val fenster: Long, val verdichtetUm: String?)

/** A running card's live line: the step its worker is on, when it began and when the run began (ISO 8601, null: unknown). */
data class Jetzt(val text: String, val seit: String?, val schritte: Int, val laufSeit: String?)

/** A card's brief: what its worker gets at „Los“ — what, done when, and what not (the Besprechung, owner 2026-12-05). */
data class Brief(val was: String, val fertigWenn: String, val grenzen: String)

/** One card of the board, as the board says it (laib ADR 0038 §4; Laib's Box-Aufgaben and proposals are not cards, owner 2026-12-06). */
data class Karte(
    val id: String,
    val titel: String,
    val stand: String,
    val art: String,
    val arbeiter: String?,
    val aktualisiert: String,
    val kontext: Kontext?,
    /** The card's model, an id of [AuftraegeClient.modelle] (`claude` the other lane); null before its first run. */
    val modell: String? = null,
    /** Its short name for the chip, as Homes read it from the box's list. */
    val modellName: String? = null,
    /** Its brief while it has one (a card of the Besprechung); null for a card sent off at once. */
    val brief: Brief? = null,
    /** The box's household model is writing its answer in the Besprechung now. */
    val antwortet: Boolean = false,
    /** While it runs: what its worker is doing now; null before its first step and when it does not run. */
    val jetzt: Jetzt? = null,
    val vor: Int = 0, // waiting: the cards ahead of it in its lane; 0 when none, or from an older Homes
    /** The skill it was made from (Bearbeiten, Ausprobieren); null for any other card. */
    val skill: SkillMarke? = null,
    /** A failed card (`blockiert`): its run's one sentence, what happened and what now (laib Ablauf L-158), shown as it is. */
    val grund: String? = null,
    /** The standing card „Wissen“ while it asks nothing (homes, owner 2026-12-22): no question, whatever its `stand` says. */
    val ruht: Boolean = false,
    /** The skills the Werkstatt gave it and those its worker opened, by their titles; null when none were recorded. */
    val anleitungen: Anleitungen? = null,
)

/** What a card's worker had to go by (laib Ablauf L-219): titles for a person, as Homes says them. */
data class Anleitungen(val gegeben: List<String>, val geoeffnet: List<String>)

/** One row of the model sheet, as Homes says it: llama's model or Claude, with one line of what it means. */
data class ModellWahl(val id: String, val name: String, val label: String, val zeile: String, val fenster: Long?, val box: Boolean)

/** The sheet's rows and, when the box's list was not to be had, Homes' sentence why only Claude is there. */
data class Modelle(val wahl: List<ModellWahl>, val hinweis: String?)

/** One file of a thread's entry; its bytes come by [AuftraegeClient.anhang]. */
data class Anhang(val id: String, val name: String, val typ: String, val groesse: Long)

/**
 * One entry of a card's thread: who (`du`, `arbeiter`, `hausmodell`, `bote`, `laib`), when, the text, the files, the
 * choices, and its stable [id] from Homes (`k12` a comment, `l3` a run, `a7` a file; empty from an older Homes).
 */
data class Eintrag(val von: String, val name: String, val zeit: String, val text: String, val anhaenge: List<Anhang>, val wahl: List<String>?, val id: String = "")

/** A card with its thread. */
data class Verlauf(val karte: Karte, val eintraege: List<Eintrag>)

/** An attachment's bytes and the type the board gave it. */
class Datei(val bytes: ByteArray, val typ: String)

/**
 * Homes' `/napi/auftraege` (homes `internal/napi/auftraege.go`): the board passed through, an admin's device only.
 * The app keeps no state of a card and decides nothing (ADR 0038 §4): it shows what the board says and sends what
 * its person typed, tapped, shared, drew or said. Blocking; call it off the main thread.
 */
class AuftraegeClient(
    private val base: String,
    private val token: String,
    private val http: OkHttpClient = HTTP,
    private val langsam: OkHttpClient = LANGSAM,
) {

    /** What came of a call: its value, Homes' sentence why not, no answer in time, or Homes not reached. */
    sealed class Antwort<out T> {
        data class Ok<T>(val wert: T) : Antwort<T>()
        data class Nein(val code: Int, val satz: String?) : Antwort<Nothing>()
        object Zeit : Antwort<Nothing>()
        object Offline : Antwort<Nothing>()

        /** [weiter] with the value, or this refusal as it is. */
        fun <U> dann(weiter: (T) -> Antwort<U>): Antwort<U> = when (this) {
            is Ok -> weiter(wert)
            is Nein -> this
            Zeit -> Zeit
            Offline -> Offline
        }
    }

    /** Hears the body of a good answer of [liste] ([VORRAT_LISTE]), [skills] ([VORRAT_SKILLS]) and [zeige], to keep it
     *  ([cloud.dopp.homes.data.Vorrat]): the screen draws it at once the next time it opens. */
    var merke: ((String, String) -> Unit)? = null

    fun liste(): Antwort<List<Karte>> = rufeMerken(VORRAT_LISTE, Napi.AUFTRAEGE.request(base, token)) { o -> kartenAus(o) }

    private fun <T> rufeMerken(name: String, r: Request, aus: (JSONObject?) -> T?): Antwort<T> =
        HomesHttp.rufe(http, r, Antwort.Zeit, Antwort.Offline) { code, body ->
            antwortAus(code, body, aus).also { if (it is Antwort.Ok && body != null) merke?.invoke(name, body) }
        }

    fun zeige(id: String): Antwort<Verlauf> = rufeMerken(vorratKarte(id), Napi.AUFTRAG.with(id).request(base, token)) { o -> verlaufAus(o) }

    /** A new card: the board's id. It starts in the Besprechung; [sofort] sends it to its worker at once; [still] files
     *  it with its brief only, no line and no answer yet (a share: its files first, then its line by [nachricht]). */
    fun neu(titel: String, text: String, sofort: Boolean = false, still: Boolean = false): Antwort<String> {
        val e = Napi.AUFTRAG_NEU
        return rufe(http, e.request(base, token, body = e.json(titel, text, sofort.takeIf { it }, still.takeIf { it }).asBody())) { o ->
            HomesHttp.text(o, AuftragJson.ID)
        }
    }

    /** „Mit der Box besprechen“ (laib#1429): the card for Laib's Inbox entry [inbox], new or the one it has; its id. */
    fun besprechen(inbox: Int): Antwort<String> {
        val e = Napi.AUFTRAG_BESPRECHEN
        return rufe(http, e.request(base, token, body = e.json(inbox).asBody())) { o -> HomesHttp.text(o, AuftragJson.ID) }
    }

    /** „Los“: the card leaves the Besprechung for its worker, with its brief. */
    fun los(id: String): Antwort<Unit> = ohneKoerper(Napi.AUFTRAG_LOS.with(id))

    /** „Anhalten“: the card back into the Besprechung, its worker stopped. */
    fun anhalten(id: String): Antwort<Unit> = ohneKoerper(Napi.AUFTRAG_ANHALTEN.with(id))

    /** „Wegräumen“: the card archived (a running one is Homes' 409 in words). */
    fun wegraeumen(id: String): Antwort<Unit> = rufe(http, Napi.AUFTRAG_WEGRAEUMEN.with(id).request(base, token)) { }

    /** His brief, as he changed it. */
    fun brief(id: String, b: Brief): Antwort<Unit> {
        val e = Napi.AUFTRAG_BRIEF.with(id)
        return rufe(http, e.request(base, token, body = e.json(b.was, b.fertigWenn, b.grenzen).asBody())) { }
    }

    private fun ohneKoerper(e: Napi.Endpoint): Antwort<Unit> = rufe(http, e.request(base, token, body = e.json().asBody())) { }

    /** His message ([text]) or a choice he tapped ([wahl]), exactly one of them. */
    fun nachricht(id: String, text: String?, wahl: String?): Antwort<Unit> {
        val e = Napi.AUFTRAG_NACHRICHT.with(id)
        return rufe(http, e.request(base, token, body = e.json(text, wahl).asBody())) { }
    }

    /** Every skill of the box, as Homes says them (laib ADR 0039 §6). */
    fun skills(): Antwort<List<Skill>> = rufeMerken(VORRAT_SKILLS, Napi.SKILLS.request(base, token)) { o -> Skills.skillsAus(o) }

    /** „Bearbeiten“: the new card's id; [probe] the trial's card it comes from. */
    fun skillBearbeiten(name: String, probe: String?): Antwort<String> = skillKarte(Napi.SKILL_BEARBEITEN.with(name), probe)

    /** „Ausprobieren“: the trial's new card. */
    fun skillAusprobieren(name: String): Antwort<String> = skillKarte(Napi.SKILL_AUSPROBIEREN.with(name))

    /** „Neuer Skill“: the interview's new card. */
    fun skillNeu(): Antwort<String> = skillKarte(Napi.SKILL_NEU)

    private fun skillKarte(e: Napi.Endpoint, vararg felder: Any?): Antwort<String> =
        rufe(http, e.request(base, token, body = e.json(*felder).asBody())) { o -> HomesHttp.text(o, SkillKarteJson.ID) }

    /** The models a card may work on: the box's llama's and Claude, as Homes lists them. */
    fun modelle(): Antwort<Modelle> = rufe(http, Napi.AUFTRAG_MODELLE.request(base, token)) { o -> modelleAus(o) }

    /** The card to model [m]; Homes' sentence of what that means, when it says one. */
    fun modell(id: String, m: String): Antwort<String?> {
        val e = Napi.AUFTRAG_MODELL.with(id)
        return rufe(http, e.request(base, token, body = e.json(m).asBody())) { o -> HomesHttp.text(o, AuftragJson.MESSAGE) }
    }

    /** A file onto the card, multipart as Homes reads it. */
    fun anhaengen(id: String, name: String, typ: String, bytes: ByteArray): Antwort<Unit> {
        val e = Napi.AUFTRAG_ANHAENGEN.with(id)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart(e.body.first(), name, bytes.toRequestBody((typ.toMediaTypeOrNull() ?: OCTETS)))
            .build()
        return rufe(langsam, e.request(base, token, body = body)) { }
    }

    /** One attachment's bytes, as the board holds it. */
    fun anhang(id: String, aid: String): Antwort<Datei> = holen(Napi.AUFTRAG_ANHANG.with(id, aid).request(base, token))

    /** A recording (a 16-bit mono WAV, held in memory only) to the box's Whisper; the words. */
    fun diktat(wav: ByteArray): Antwort<String> {
        val req = Napi.AUFTRAG_DIKTAT.request(base, token, body = wav.toRequestBody(Napi.WAV.toMediaType()))
        return rufe(langsam, req) { o -> HomesHttp.text(o, DiktatJson.TEXT) }
    }

    private fun holen(r: Request): Antwort<Datei> = try {
        langsam.newCall(r).execute().use { res ->
            val typ = res.body?.contentType()?.toString().orEmpty()
            val bytes = res.body?.bytes() ?: ByteArray(0)
            if (res.isSuccessful) {
                Antwort.Ok(Datei(bytes, typ))
            } else {
                Antwort.Nein(res.code, HomesHttp.satz(String(bytes), AuftragJson.FEHLER))
            }
        }
    } catch (ignored: InterruptedIOException) {
        Antwort.Zeit
    } catch (ignored: IOException) {
        Antwort.Offline
    }

    companion object {
        const val VORRAT_LISTE = "kartenliste"
        const val VORRAT_SKILLS = "skillliste"

        /** A card's chat as kept, by its id (the board's ids are file-safe: [AuftraegeActivity.idAus]). */
        fun vorratKarte(id: String) = "karte-$id"
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 35, write = 15) }

        /** Attachments up to 25 MB and the dictation: Homes waits 30 s for Laib, 90 s for Whisper. */
        private val LANGSAM: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 100, write = 120) }
        private val OCTETS = "application/octet-stream".toMediaType()

        /** [r] read by [aus] on a 2xx; Homes' sentence (`fehler`) on anything else. */
        private fun <T> rufe(http: OkHttpClient, r: Request, aus: (JSONObject?) -> T?): Antwort<T> =
            HomesHttp.rufe(http, r, Antwort.Zeit, Antwort.Offline) { code, body -> antwortAus(code, body, aus) }

        fun <T> antwortAus(code: Int, body: String?, aus: (JSONObject?) -> T?): Antwort<T> {
            val o = HomesHttp.json(body)
            if (code !in 200..299) return Antwort.Nein(code, HomesHttp.text(o, AuftragJson.FEHLER))
            val wert = aus(o) ?: return Antwort.Nein(code, HomesHttp.text(o, AuftragJson.FEHLER))
            return Antwort.Ok(wert)
        }

        /** The list: a card without an id is left out. */
        fun kartenAus(o: JSONObject?): List<Karte>? {
            val list = o?.optJSONArray(AuftragJson.KARTEN) ?: return null
            return (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::karteAus) }
        }

        fun karteAus(o: JSONObject): Karte? {
            val id = HomesHttp.text(o, AuftragJson.ID) ?: return null
            return Karte(
                id = id,
                titel = HomesHttp.text(o, AuftragJson.TITEL) ?: id,
                stand = HomesHttp.text(o, AuftragJson.STAND).orEmpty(),
                art = HomesHttp.text(o, AuftragJson.ART) ?: Napi.Brett.AUFTRAG,
                arbeiter = HomesHttp.text(o, AuftragJson.ARBEITER),
                aktualisiert = HomesHttp.text(o, AuftragJson.AKTUALISIERT).orEmpty(),
                kontext = o.optJSONObject(AuftragJson.KONTEXT)?.let(::kontextAus),
                modell = HomesHttp.text(o, AuftragJson.MODELL),
                modellName = HomesHttp.text(o, AuftragJson.MODELL_NAME),
                brief = o.optJSONObject(AuftragJson.BRIEF)?.let(::briefAus),
                antwortet = o.optBoolean(AuftragJson.ANTWORTET, false),
                jetzt = o.optJSONObject(AuftragJson.JETZT)?.let(::jetztAus),
                vor = o.optInt(AuftragJson.VOR, 0).coerceAtLeast(0),
                skill = Skills.markeAus(o.optJSONObject(AuftragJson.SKILL)),
                grund = HomesHttp.text(o, AuftragJson.GRUND)?.takeIf { it.isNotBlank() },
                ruht = o.optBoolean(AuftragJson.RUHT, false),
                anleitungen = o.optJSONObject(AuftragJson.SKILLS)?.let(::anleitungenAus),
            )
        }

        private fun anleitungenAus(o: JSONObject): Anleitungen? {
            fun titel(feld: String) = o.optJSONArray(feld)?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
            return Anleitungen(titel(AuftragJson.GEGEBEN), titel(AuftragJson.GEOEFFNET)).takeIf { it.gegeben.isNotEmpty() || it.geoeffnet.isNotEmpty() }
        }

        /** A line without its text is none. */
        private fun jetztAus(o: JSONObject): Jetzt? {
            val text = HomesHttp.text(o, JetztJson.TEXT)?.takeIf { it.isNotBlank() } ?: return null
            return Jetzt(text, HomesHttp.text(o, JetztJson.SEIT), o.optInt(JetztJson.SCHRITTE, 0), HomesHttp.text(o, JetztJson.LAUF_SEIT))
        }

        /** A brief without its „was“ is none. */
        private fun briefAus(o: JSONObject): Brief? {
            val was = HomesHttp.text(o, BriefJson.WAS)?.takeIf { it.isNotBlank() } ?: return null
            return Brief(was, HomesHttp.text(o, BriefJson.FERTIG_WENN).orEmpty(), HomesHttp.text(o, BriefJson.GRENZEN).orEmpty())
        }

        /** The sheet's rows; a row without an id or a name is left out. */
        fun modelleAus(o: JSONObject?): Modelle? {
            val list = o?.optJSONArray(ModellJson.MODELLE) ?: return null
            val wahl = (0 until list.length()).mapNotNull { i ->
                val m = list.optJSONObject(i) ?: return@mapNotNull null
                val id = HomesHttp.text(m, ModellJson.ID) ?: return@mapNotNull null
                val name = HomesHttp.text(m, ModellJson.NAME) ?: id
                ModellWahl(
                    id = id,
                    name = name,
                    label = HomesHttp.text(m, ModellJson.LABEL) ?: name,
                    zeile = HomesHttp.text(m, ModellJson.ZEILE).orEmpty(),
                    fenster = m.optLong(ModellJson.FENSTER, 0L).takeIf { it > 0L },
                    box = m.optBoolean(ModellJson.BOX, false),
                )
            }
            return Modelle(wahl, HomesHttp.text(o, ModellJson.HINWEIS))
        }

        private fun kontextAus(o: JSONObject): Kontext? {
            val fenster = o.optLong(KontextJson.FENSTER, 0L)
            if (fenster <= 0L) return null
            return Kontext(o.optLong(KontextJson.BENUTZT, 0L), fenster, HomesHttp.text(o, KontextJson.VERDICHTET_UM))
        }

        /** One card with its thread. */
        fun verlaufAus(o: JSONObject?): Verlauf? {
            val karte = o?.let(::karteAus) ?: return null
            val list = o.optJSONArray(AuftragJson.VERLAUF) ?: JSONArray()
            return Verlauf(karte, (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::eintragAus) })
        }

        private fun eintragAus(o: JSONObject): Eintrag {
            val anh = o.optJSONArray(VerlaufJson.ANHAENGE) ?: JSONArray()
            val wahl = o.optJSONArray(VerlaufJson.WAHL)?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }
            return Eintrag(
                von = HomesHttp.text(o, VerlaufJson.VON).orEmpty(),
                name = HomesHttp.text(o, VerlaufJson.NAME).orEmpty(),
                zeit = HomesHttp.text(o, VerlaufJson.ZEIT).orEmpty(),
                text = o.optString(VerlaufJson.TEXT).takeUnless { o.isNull(VerlaufJson.TEXT) }.orEmpty(),
                anhaenge = (0 until anh.length()).mapNotNull { i -> anh.optJSONObject(i)?.let(::anhangAus) },
                wahl = wahl?.takeIf { it.isNotEmpty() },
                id = HomesHttp.text(o, VerlaufJson.ID).orEmpty(),
            )
        }

        private fun anhangAus(o: JSONObject): Anhang? {
            val id = HomesHttp.text(o, AnhangJson.ID) ?: return null
            return Anhang(id, HomesHttp.text(o, AnhangJson.NAME) ?: id, HomesHttp.text(o, AnhangJson.TYP).orEmpty(), o.optLong(AnhangJson.GROESSE, 0L))
        }
    }
}
