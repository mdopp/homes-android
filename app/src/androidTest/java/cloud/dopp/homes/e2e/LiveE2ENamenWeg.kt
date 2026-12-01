package cloud.dopp.homes.e2e

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.request
import cloud.dopp.homes.realtime.Live
import cloud.dopp.homes.realtime.RealtimeProtocol
import cloud.dopp.homes.sicherung.HandyKontakte
import cloud.dopp.homes.sicherung.HandyKorrektur
import cloud.dopp.homes.sicherung.Kontaktbuch
import cloud.dopp.homes.sicherung.KorrekturJetzt
import cloud.dopp.homes.sicherung.KorrekturenLauf
import cloud.dopp.homes.sicherung.Schritt
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The phone's half of a name's whole way (homes Namen-Entwurf, part 3; owner 2026-11-30 „Mach das“), one step per
 * call, driven by mdopp/homes `e2e/namen` (Playwright, against `cmd/homesdemo -radicale` and a real Radicale) through
 * `am instrument -e schritt … -e fall …`: the real contacts provider and the app's own code for every station that
 * touches a name — „Kontakte übertragen“'s export ([HandyKontakte]) and upload ([SicherungClient.kontakte]), and the
 * correction's run ([KorrekturenLauf] with [HandyKorrektur]) — only the thread and the screen gate of KorrekturJetzt
 * are left out. Each call writes what the phone has then to `files/namen-weg/<fall>.json` for the driver to pull.
 *
 * Steps: `anlegen` (`form`: base64 JSON {roh: [{name: {anzeige, vorname, …}, konto: [typ, name], nur_lesen, firma}]}),
 * `hochladen`, `aendern` (`form`: base64 JSON {roh, werte, firma}: a name row or the company changed as a contacts app
 * does), `korrigieren`, `korrigieren-halb` (a batch the provider refuses halfway), `strom` (the app's live stream for
 * `sekunden`, a `karte` frame answered: „Seite frisch“, owner 2026-12-01), `lesen`, `weg`. `homes` is Homes' address.
 */
@RunWith(AndroidJUnit4::class)
class LiveE2ENamenWeg {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cr = ctx.contentResolver
    private val args = InstrumentationRegistry.getArguments()
    private val fall = args.getString("fall") ?: "fall"
    private val ordner = File(ctx.filesDir, "namen-weg").apply { mkdirs() }
    private val roh = File(ordner, "$fall.roh")

    @Test
    fun schritt() {
        val aus = JSONObject().put("fall", fall).put("schritt", args.getString("schritt"))
        try {
            when (args.getString("schritt")) {
                "anlegen" -> anlegen(form())
                "hochladen" -> aus.put("hochgeladen", hochladen())
                "aendern" -> aendern(form())
                "korrigieren" -> aus.put("lauf", KorrekturenLauf(klient(), HandyKorrektur(ctx)).laufen().name)
                "korrigieren-halb" -> aus.put("lauf", KorrekturenLauf(klient(), Halb(HandyKorrektur(ctx))).laufen().name)
                "strom" -> aus.put("karten", strom(args.getString("sekunden")?.toLongOrNull() ?: STROM_SEKUNDEN))
                "weg" -> weg()
                "lesen" -> Unit
                else -> error("unknown step ${args.getString("schritt")}")
            }
        } catch (e: Exception) {
            aus.put("fehler", e.toString())
        }
        if (roh.exists()) aus.put("stand", stand())
        File(ordner, "$fall.json").writeText(aus.toString(1))
    }

    private fun form(): JSONObject = JSONObject(String(Base64.decode(args.getString("form").orEmpty(), Base64.DEFAULT), Charsets.UTF_8))

    private fun homes() = args.getString("homes") ?: "https://10.0.2.2:8443"

    private fun klient() = SicherungClient(homes(), "demo")

    /**
     * The app's live stream as LiveService holds it ([Live.open], [RealtimeProtocol]), for at most [sekunden]: a `karte`
     * frame — the owner opened the contact's page on Homes (owner 2026-12-01) — answered as the service answers it
     * ([KorrekturJetzt.karteSenden], the export's card); it ends after the first. How many cards went.
     */
    private fun strom(sekunden: Long): Int {
        val gesendet = AtomicInteger()
        val fertig = CountDownLatch(1)
        val k = klient()
        val quelle = Live.open(
            Napi.EVENTS.request(homes(), "demo"),
            object : EventSourceListener() {
                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    val ev = RealtimeProtocol.frame(type, data) as? RealtimeProtocol.KarteEvent ?: return
                    Thread {
                        try {
                            if (KorrekturJetzt.karteSenden(k, HandyKontakte(ctx)::karte, ev.uid)) gesendet.incrementAndGet()
                        } finally {
                            fertig.countDown()
                        }
                    }.start()
                }

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) = fertig.countDown()
            },
        )
        fertig.await(sekunden, TimeUnit.SECONDS)
        quelle.cancel()
        return gesendet.get()
    }

    private fun ids(): List<Long> = roh.readText().split(",").filter { it.isNotBlank() }.map { it.toLong() }

    private fun anlegen(f: JSONObject) {
        if (roh.exists()) weg()
        val liste = f.getJSONArray("roh")
        val ids = (0 until liste.length()).map { neu(liste.getJSONObject(it)) }
        roh.writeText(ids.joinToString(","))
        if (ids.size > 1) {
            val ops = ArrayList<ContentProviderOperation>()
            for (b in ids.drop(1)) {
                ops += ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI)
                    .withValue(ContactsContract.AggregationExceptions.TYPE, ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER)
                    .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, ids[0])
                    .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, b).build()
            }
            cr.applyBatch(ContactsContract.AUTHORITY, ops)
        }
    }

    /** One raw contact: the phone's own, or (konto) an account's as its sync adapter makes it. */
    private fun neu(r: JSONObject): Long {
        val konto = r.optJSONArray("konto")
        val sync = konto != null
        val rohUri = if (sync) ContactsContract.RawContacts.CONTENT_URI.alsSync() else ContactsContract.RawContacts.CONTENT_URI
        val dataUri = if (sync) ContactsContract.Data.CONTENT_URI.alsSync() else ContactsContract.Data.CONTENT_URI
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(rohUri)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, konto?.getString(0))
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, konto?.getString(1))
                .apply { if (r.optBoolean("nur_lesen")) withValue(ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY, 1) }.build(),
        )
        r.optJSONObject("name")?.let { n ->
            ops += ContentProviderOperation.newInsert(dataUri).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .apply { for (k in n.keys()) withValue(SPALTEN.getValue(k), n.getString(k)) }.build()
        }
        r.optString("firma").ifEmpty { null }?.let {
            ops += ContentProviderOperation.newInsert(dataUri).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, it).build()
        }
        // a number, so the contact is the person's own and „Kontakte fragen“ has somewhere to send the link
        ops += ContentProviderOperation.newInsert(dataUri).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, "+49 170 55501${ordner.list()?.size ?: 0}")
            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build()
        return ContentUris.parseId(cr.applyBatch(ContactsContract.AUTHORITY, ops)[0].uri!!)
    }

    /** „Kontakte übertragen“: every contact as the app exports it, sent to Homes' mirror; Homes' counts. */
    private fun hochladen(): JSONObject {
        val f = File(ctx.cacheDir, "namen-weg.vcf")
        HandyKontakte(ctx).exportieren(f)
        val k = try {
            klient().kontakte(f)
        } finally {
            f.delete()
        }
        return JSONObject().put("kontakte", k.kontakte).put("neu", k.neu).put("geaendert", k.geaendert).put("entfernt", k.entfernt)
    }

    /** The person renames the contact on the phone (the conflict: between the link and the decision), or changes its company (`firma`). */
    private fun aendern(f: JSONObject) {
        val roh = ids()[f.optInt("roh")]
        f.optString("firma").ifEmpty { null }?.let { firma ->
            val zeile = zeile(roh, Organization.CONTENT_ITEM_TYPE) ?: error("no company row")
            cr.update(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, zeile), ContentValues().apply { put(Organization.COMPANY, firma) }, null, null)
        }
        val w = f.optJSONObject("werte") ?: return
        val zeile = namensZeile(roh) ?: error("no name row")
        val v = ContentValues()
        for (k in w.keys()) if (w.isNull(k)) v.putNull(SPALTEN.getValue(k)) else v.put(SPALTEN.getValue(k), w.getString(k))
        cr.update(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, zeile), v, null, null)
    }

    private fun weg() {
        for (r in ids()) cr.delete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, r).alsSync(), null, null)
        roh.delete()
    }

    private fun Uri.alsSync(): Uri = buildUpon().appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true").build()

    private fun namensZeile(r: Long): Long? = zeile(r, StructuredName.CONTENT_ITEM_TYPE)

    private fun zeile(r: Long, mime: String): Long? =
        cr.query(
            ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(r.toString(), mime), null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    /** The company of the raw contact [r] (the value conflict's field, owner 2026-12-01); null none. */
    private fun firma(r: Long): String? =
        cr.query(
            ContactsContract.Data.CONTENT_URI, arrayOf(Organization.COMPANY),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(r.toString(), Organization.CONTENT_ITEM_TYPE), null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** What the phone has: the contact (display name, lookup key, whose name it shows), each raw contact's name row, the card it exports. */
    private fun stand(): JSONObject {
        val st = JSONObject()
        val ids = ids()
        val kontaktId = ids.firstOrNull()?.let { r ->
            cr.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.CONTACT_ID), "${ContactsContract.RawContacts._ID} = ?", arrayOf(r.toString()), null)
                ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        }
        var lookup: String? = null
        if (kontaktId != null) {
            cr.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, kontaktId), KONTAKT, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    lookup = c.getString(3)
                    st.put(
                        "kontakt",
                        JSONObject().put("id", kontaktId).put("anzeige", c.getString(0)).put("source", c.getInt(1)).put("name_raw_contact_id", c.getLong(2)).put("lookup", lookup),
                    )
                }
            }
        }
        val rohe = JSONArray()
        val zeilen = ArrayList<String>() // the name rows' ids: the card carries the one it sends (X-HOMES-NAMENSZEILE)
        for (r in ids) {
            val o = JSONObject().put("raw_id", r)
            cr.query(
                ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.ACCOUNT_TYPE), "${ContactsContract.RawContacts._ID} = ?", arrayOf(r.toString()), null,
            )?.use { c -> if (c.moveToFirst()) o.put("konto_typ", c.getString(0) ?: JSONObject.NULL) }
            o.put(
                "nur_lesen",
                cr.query(
                    ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts._ID),
                    "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY} = 1", arrayOf(r.toString()), null,
                )?.use { it.count > 0 } ?: false,
            )
            cr.query(
                ContactsContract.Data.CONTENT_URI, SPALTEN.values.toTypedArray(),
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(r.toString(), StructuredName.CONTENT_ITEM_TYPE), null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val z = JSONObject()
                    for ((j, k) in SPALTEN.keys.withIndex()) z.put(k, if (c.isNull(j)) JSONObject.NULL else c.getString(j))
                    o.put("name", z)
                    zeilen += z.getString("data_id")
                }
            }
            rohe.put(o)
        }
        st.put("roh", rohe)
        ids.firstOrNull()?.let { firma(it) }?.let { st.put("firma", it) }
        lookup?.let { key -> karte(key, kontaktId!!, zeilen)?.let { st.put("karte", it) } }
        return st
    }

    /**
     * The contact's card in the app's export: the one that carries one of its name rows ([zeilen], X-HOMES-NAMENSZEILE) —
     * its UID is the one kept for good, no longer always the lookup key (homes Namen-Entwurf 2026-11-30, rule 4) — else
     * the one of its lookup key or id.
     */
    private fun karte(lookup: String, kontaktId: Long, zeilen: List<String>): String? {
        val f = File(ctx.cacheDir, "namen-weg-lesen.vcf")
        HandyKontakte(ctx).exportieren(f)
        val karten = f.readText().also { f.delete() }.split("END:VCARD").filter { it.contains("BEGIN:VCARD") }
        return (
            karten.firstOrNull { k -> zeilen.any { k.contains("\r\nX-HOMES-NAMENSZEILE:$it;") } }
                ?: karten.firstOrNull { it.contains("\r\nUID:$lookup\r\n") || it.contains("\r\nUID:$kontaktId\r\n") }
            )?.let { it.trim() + "\r\nEND:VCARD\r\n" }
    }

    /** The phone's book, whose provider refuses a write halfway: the real rows, the real batch and one row that went. */
    private class Halb(private val buch: HandyKorrektur) : Kontaktbuch by buch {
        override fun schreiben(schritte: List<Schritt>) = buch.schreiben(schritte + Schritt.Aendern(Long.MAX_VALUE / 2, mapOf(StructuredName.GIVEN_NAME to "X")))
    }

    private companion object {
        const val STROM_SEKUNDEN = 60L
        val SPALTEN = linkedMapOf(
            "anzeige" to StructuredName.DISPLAY_NAME,
            "praefix" to StructuredName.PREFIX,
            "vorname" to StructuredName.GIVEN_NAME,
            "weitere" to StructuredName.MIDDLE_NAME,
            "nachname" to StructuredName.FAMILY_NAME,
            "suffix" to StructuredName.SUFFIX,
            "phon_vorname" to StructuredName.PHONETIC_GIVEN_NAME,
            "phon_weitere" to StructuredName.PHONETIC_MIDDLE_NAME,
            "phon_nachname" to StructuredName.PHONETIC_FAMILY_NAME,
            "data_id" to ContactsContract.Data._ID,
            "data_version" to ContactsContract.Data.DATA_VERSION,
        )
        val KONTAKT = arrayOf(
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.DISPLAY_NAME_SOURCE,
            ContactsContract.Contacts.NAME_RAW_CONTACT_ID,
            ContactsContract.Contacts.LOOKUP_KEY,
        )
    }
}
