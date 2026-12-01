package cloud.dopp.homes.teilen

import android.graphics.Bitmap
import android.graphics.Color
import android.nfc.NdefMessage
import android.provider.ContactsContract.CommonDataKinds
import cloud.dopp.homes.ausloeser.WlanTag
import cloud.dopp.homes.sicherung.ImZeile
import cloud.dopp.homes.sicherung.Profil
import cloud.dopp.homes.sicherung.Vcard
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * „Meine Kontaktdaten“ (owner 2026-11-28): the person's own contact as a
 * vCard 3.0 with the fields they ticked, shared as one NDEF MIME record
 * `text/vcard`; and for an iPhone, which reads no WLAN record, the same as a
 * QR code — the contact as vCard, a WLAN as `WIFI:`.
 */
object Visitenkarte {

    enum class Feld { NAME, MOBIL, TELEFON, MAIL, ADRESSE, GEBURTSTAG, FIRMA, SPITZNAMEN, PROFILE }

    /** The fields a card need not have: no „Visitenkarte bearbeiten“ for them. */
    val FREIWILLIG = setOf(Feld.SPITZNAMEN, Feld.PROFILE)

    /**
     * What a contact has, each field one value or none; its nicknames and gamer tags (owner 2026-11-29)
     * all, as one value each: one a line, a tag `<platform>\t<name>` ([anzeige] says them as text).
     */
    data class Kontakt(
        val name: String?,
        val telefon: String?,
        val mail: String?,
        val adresse: String?,
        val firma: String?,
        val mobil: String? = null,
        val geburtstag: String? = null,
        val spitznamen: List<String> = emptyList(),
        val profile: List<Profil> = emptyList(),
    ) {
        /** Each field's value, by [Feld]. */
        fun wert(f: Feld): String? = when (f) {
            Feld.NAME -> name
            Feld.MOBIL -> mobil
            Feld.TELEFON -> telefon
            Feld.MAIL -> mail
            Feld.ADRESSE -> adresse
            Feld.GEBURTSTAG -> geburtstag
            Feld.FIRMA -> firma
            Feld.SPITZNAMEN -> spitznamen.joinToString("\n").ifEmpty { null }
            Feld.PROFILE -> profile.joinToString("\n") { it.plattform + "\t" + it.name }.ifEmpty { null }
        }
    }

    /** One data row of a contact: its mimetype, DATA1, DATA2 (a phone's or an event's type), and an Im row's DATA5 and DATA6 (its protocol). */
    data class Zeile(val mime: String, val wert: String, val art: Int = 0, val protokoll: Int? = null, val eigenes: String? = null)

    /** A field's value as its line says it: the nicknames and tags one after the other, „Steam: tom_88“. */
    fun anzeige(f: Feld, w: String): String = when (f) {
        Feld.SPITZNAMEN -> w.lines().joinToString(", ")
        Feld.PROFILE -> profile(w).joinToString(", ") { if (it.plattform.isEmpty()) it.name else it.plattform + ": " + it.name }
        else -> w
    }

    /** The tags of a [Feld.PROFILE] value. */
    fun profile(w: String): List<Profil> = w.lines().filter { it.isNotBlank() }.map { Profil(it.substringBefore('\t', "").trim(), it.substringAfter('\t').trim()) }

    const val MIME = "text/vcard"

    /** A contact from its data rows, the first of each kind: a mobile number apart from the others, the birthday. */
    fun kontakt(zeilen: List<Zeile>): Kontakt {
        fun erstes(mime: String, art: (Int) -> Boolean = { true }) = zeilen.firstOrNull { it.mime == mime && it.wert.isNotBlank() && art(it.art) }?.wert
        val tel = CommonDataKinds.Phone.CONTENT_ITEM_TYPE
        return Kontakt(
            erstes(CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE), erstes(tel) { it != CommonDataKinds.Phone.TYPE_MOBILE },
            erstes(CommonDataKinds.Email.CONTENT_ITEM_TYPE), erstes(CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE),
            erstes(CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
            mobil = erstes(tel) { it == CommonDataKinds.Phone.TYPE_MOBILE },
            geburtstag = erstes(CommonDataKinds.Event.CONTENT_ITEM_TYPE) { it == CommonDataKinds.Event.TYPE_BIRTHDAY },
            spitznamen = zeilen.filter { it.mime == CommonDataKinds.Nickname.CONTENT_ITEM_TYPE && it.wert.isNotBlank() }.map { it.wert.trim() }.distinctBy { it.lowercase() },
            profile = zeilen.filter { it.mime == ImZeile.MIME && it.wert.isNotBlank() }.map { Profil(ImZeile.plattform(it.protokoll, it.eigenes), it.wert.trim()) },
        )
    }

    /** The vCard of [k] with only the fields in [felder]; its FN is the name, or the first field there is. */
    fun vcard(k: Kontakt, felder: Set<Feld>): String {
        fun hat(f: Feld) = k.wert(f)?.trim()?.takeIf { f in felder && it.isNotEmpty() }
        val name = hat(Feld.NAME)
        val zeilen = mutableListOf("BEGIN:VCARD", "VERSION:3.0")
        zeilen += "FN:" + esc(name ?: hat(Feld.FIRMA).orEmpty())
        name?.let { zeilen += "N:;;;;" } // a name is one unit (homes Namen-Entwurf 2026-11-30): never split at a space; the receiver reads FN
        hat(Feld.MOBIL)?.let { zeilen += "TEL;TYPE=CELL:" + esc(it) }
        hat(Feld.TELEFON)?.let { zeilen += "TEL;TYPE=VOICE:" + esc(it) }
        hat(Feld.MAIL)?.let { zeilen += "EMAIL;TYPE=INTERNET:" + esc(it) }
        hat(Feld.ADRESSE)?.let { zeilen += "ADR;TYPE=HOME:;;" + esc(it.replace('\n', ' ')) + ";;;;" }
        hat(Feld.GEBURTSTAG)?.let { zeilen += "BDAY:$it" }
        hat(Feld.FIRMA)?.let { zeilen += "ORG:" + esc(it) }
        if (Feld.SPITZNAMEN in felder) Vcard.spitznamen(k.spitznamen)?.let { zeilen += it }
        if (Feld.PROFILE in felder) zeilen += k.profile.mapNotNull(Vcard::profil)
        zeilen += "END:VCARD"
        return zeilen.joinToString("\r\n") + "\r\n"
    }

    /**
     * What a card written by [vcard] holds, for „Kontakt austauschen“: the first name apart ([Feld.NAME] is the
     * whole name), each field unescaped; an older card's one TEL;TYPE=CELL is the mobile number.
     */
    fun lesen(vcard: String): Pair<String?, Map<Feld, String>> {
        val out = mutableMapOf<Feld, String>()
        var vorname: String? = null
        vcard.split("\r\n", "\n").forEach { z -> feld(z.substringBefore(':'), z.substringAfter(':', ""), out)?.let { vorname = it } }
        if (vorname == null && !vcard.contains("\nN:")) out.remove(Feld.NAME) // FN is the firm's: no name
        return (vorname ?: out[Feld.NAME]?.substringBefore(' ')) to out.filterValues { it.isNotBlank() }
    }

    /** A WLAN as the camera app of an iPhone reads it. */
    fun wifi(n: WlanTag.Netz): String =
        if (n.schutz == WlanTag.Schutz.OFFEN) "WIFI:T:nopass;S:${qr(n.ssid)};;" else "WIFI:T:WPA;S:${qr(n.ssid)};P:${qr(n.passwort)};;"

    /** A kept tag's QR code: its WLAN as `WIFI:`, a card as its vCard, a link as itself; null when it has none. */
    fun qrText(n: NdefMessage): String? {
        val r = n.records.firstOrNull() ?: return null
        return when (r.toMimeType()) {
            WlanTag.MIME -> WlanTag.lesen(r.payload)?.let(::wifi)
            MIME -> String(r.payload, Charsets.UTF_8)
            else -> r.toUri()?.toString()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        }
    }

    /** [text] as a QR code, black on white, [px] square. */
    fun qrBild(text: String, px: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 1))
        val pixel = IntArray(px * px) { i -> if (m.get(i % px, i / px)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixel, px, px, Bitmap.Config.ARGB_8888)
    }

    /** One line of a card into [out]; the first name, from N, as the answer. */
    private fun feld(kopf: String, wert: String, out: MutableMap<Feld, String>): String? {
        when {
            kopf == "N" -> return unesc(wert.split(';').getOrNull(1).orEmpty()).ifBlank { null }
            kopf == "FN" -> unesc(wert).ifBlank { null }?.let { out[Feld.NAME] = it }
            kopf == "TEL;TYPE=CELL" -> out[Feld.MOBIL] = unesc(wert)
            kopf.startsWith("TEL") -> out[Feld.TELEFON] = unesc(wert)
            kopf.startsWith("EMAIL") -> out[Feld.MAIL] = unesc(wert)
            kopf.startsWith("ADR") -> out[Feld.ADRESSE] = unesc(wert.split(';').getOrNull(2).orEmpty())
            kopf == "BDAY" -> out[Feld.GEBURTSTAG] = wert
            kopf == "ORG" -> out[Feld.FIRMA] = unesc(wert)
            else -> spitz(kopf, wert, out)
        }
        return null
    }

    /** A NICKNAME or X-SOCIALPROFILE line into [out] (owner 2026-11-29); any other is none of the card's. */
    private fun spitz(kopf: String, wert: String, out: MutableMap<Feld, String>) {
        if (kopf == "NICKNAME") out[Feld.SPITZNAMEN] = liste(wert).joinToString("\n")
        if (kopf.startsWith("X-SOCIALPROFILE")) out[Feld.PROFILE] = listOfNotNull(out[Feld.PROFILE], plattform(kopf) + "\t" + unesc(wert)).joinToString("\n")
    }

    /** A list value's items (NICKNAME), split at the unescaped commas, each unescaped. */
    private fun liste(wert: String): List<String> = wert.split(Regex("""(?<!\\),""")).map { unesc(it).trim() }.filter { it.isNotEmpty() }

    /** An X-SOCIALPROFILE's TYPE, as [Vcard.profil] writes it. */
    private fun plattform(kopf: String): String = kopf.split(';').drop(1).firstOrNull { it.startsWith("TYPE=", ignoreCase = true) }?.substringAfter('=').orEmpty()

    private fun unesc(s: String) = s.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun esc(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")

    private fun qr(s: String) = s.replace(Regex("""([\\;,:"])"""), """\\$1""")
}
