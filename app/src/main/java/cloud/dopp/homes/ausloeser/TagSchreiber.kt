package cloud.dopp.homes.ausloeser

import android.app.Activity
import android.content.Context
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Parcelable
import cloud.dopp.homes.R
import java.io.IOException

/**
 * Writes Homes' URI onto an NFC tag (homes ADR 0004 §1): one NDEF URI record,
 * nothing else on it. While the Auslöser screen is in front the phone reads in
 * reader mode (§2: a blank tag is offered there), so a tag held to it opens
 * nothing: written while the screen waits for one, else only looked at.
 * Every tag is read first ([TagBefund]): a blank one is written; one that
 * holds something only when the person said yes to losing it ([erlauben],
 * after „Der Inhalt geht verloren.“ or „Ja, leerer Aufkleber“); a card with
 * data of its own never ([Ergebnis.EigeneDaten]).
 */
interface TagSchreiber {

    /** What a write came to. */
    sealed class Ergebnis {
        object Fertig : Ergebnis()
        data class Fehler(val satz: String) : Ergebnis()

        /** Looked at, not waited for: nothing on it yet. */
        object Leer : Ergebnis()

        /** A card with data of its own (an access, bank or transit card): never written or formatted. */
        class EigeneDaten(val karte: Karte) : Ergebnis()

        /** No NDEF and its memory not readable without keys: only after „Ja, leerer Aufkleber“ ([erlauben] for [id]). */
        class Unklar(val karte: Karte, val id: ByteArray?) : Ergebnis()

        /** The read failed, the tag moved: „Tag nicht lesbar – halte ihn ruhig noch einmal ans Telefon.“ */
        object Unlesbar : Ergebnis()

        /** Something is on it: [nachricht], read and not written over; [id] the tag's own, for [erlauben]. */
        class Gelesen(val nachricht: NdefMessage, val id: ByteArray?) : Ergebnis()
    }

    enum class Bereit { KEIN_NFC, AUS, JA }

    /** Whether the phone has NFC, and it is on. */
    fun bereit(ctx: Context): Bereit

    /** Why no tag can be written now ([bereit]), in German; null when one can. */
    fun warum(ctx: Context): String? = when (bereit(ctx)) {
        Bereit.KEIN_NFC -> ctx.getString(R.string.ausloeser_kein_nfc)
        Bereit.AUS -> ctx.getString(R.string.ausloeser_nfc_aus)
        Bereit.JA -> null
    }

    /**
     * While [activity] is in front, each tag held to the phone: [uri] asked when it comes, written onto it when
     * there is one, else the tag only looked at; [ergebnis] on a binder thread.
     */
    fun an(activity: Activity, uri: () -> String?, ergebnis: (Ergebnis) -> Unit)

    /** Stop reading tags. */
    fun aus(activity: Activity)

    /**
     * Write [uri] onto [tag], a blank tag Android handed over ([LeerTagActivity]) and may still hold; null when
     * this writer cannot (the person holds it to the phone again, as for any new tag). Blocking.
     */
    fun direkt(tag: Parcelable, uri: String): Ergebnis? = null

    /**
     * Instead of [an] until [an] or [aus] again: the next tag held to the phone gets [nachricht] (a WLAN tag's
     * one record); a tag too small for it is said by [zuKlein] (needed, there bytes). A writer that cannot: nothing.
     */
    fun anNachricht(activity: Activity, nachricht: NdefMessage, zuKlein: (Int, Int) -> String, ergebnis: (Ergebnis) -> Unit) = Unit

    /**
     * The person said yes to losing what is on the tag [id] („Überschreiben“): the next write may go onto it,
     * once. Null takes it back. A writer that never reads: nothing.
     */
    fun erlauben(id: ByteArray?) = Unit

    companion object {
        /**
         * May a write go onto the tag [id], read as [e]: a blank one; one with NDEF content or of unclear memory
         * only when it is the one the person said yes for; a card with data of its own, or one not read, never.
         */
        fun darf(e: Ergebnis, id: ByteArray?, erlaubt: ByteArray?): Boolean = when (e) {
            Ergebnis.Leer -> true
            is Ergebnis.Gelesen, is Ergebnis.Unklar -> erlaubt != null && id?.contentEquals(erlaubt) == true
            else -> false
        }

        /** Blank: one Ndef can format ([formatierbar]), or an Ndef tag whose message is none or empty records only. */
        fun leer(formatierbar: Boolean, ndef: Boolean, nachricht: NdefMessage?): Boolean =
            formatierbar || ndef && nachricht?.records.orEmpty().all { it.tnf == NdefRecord.TNF_EMPTY }
    }
}

/** The phone's own NFC. */
object NfcSchreiber : TagSchreiber {

    private const val ZU_FRUEH = "Der Tag war zu früh weg. Halte ihn noch einmal ans Telefon, bis „fertig“ dasteht."
    private const val SCHREIBGESCHUETZT = "Dieser Tag ist schreibgeschützt. Nimm einen anderen."
    private const val ZU_KLEIN = "Auf diesen Tag passt die Adresse nicht. Nimm einen mit mehr Speicher, etwa einen NTAG215."
    private const val NICHT_BESCHREIBBAR = "Der Tag ließ sich nicht beschreiben. Versuch es noch einmal oder nimm einen anderen."
    private const val KEIN_NDEF = "Diesen Tag kann das Telefon nicht beschreiben. Nimm einen NTAG-Aufkleber."

    /** Every kind of tag a sticker is; the platform's NDEF check stays, it gives Ndef and what is on the tag. */
    private const val ARTEN = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
        NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V

    override fun bereit(ctx: Context): TagSchreiber.Bereit {
        val nfc = NfcAdapter.getDefaultAdapter(ctx) ?: return TagSchreiber.Bereit.KEIN_NFC
        return if (nfc.isEnabled) TagSchreiber.Bereit.JA else TagSchreiber.Bereit.AUS
    }

    /** The tag the person said yes for; written once, then forgotten (also when the screen goes). */
    @Volatile
    private var erlaubt: ByteArray? = null

    override fun erlauben(id: ByteArray?) {
        erlaubt = id?.copyOf()
    }

    override fun an(activity: Activity, uri: () -> String?, ergebnis: (TagSchreiber.Ergebnis) -> Unit) {
        val nfc = NfcAdapter.getDefaultAdapter(activity) ?: return
        nfc.enableReaderMode(activity, { tag -> ergebnis(lesenOder(tag) { u -> uri()?.let { schreiben(tag, it) } ?: u }) }, ARTEN, null)
    }

    /** The tag read first ([TagBefund]); written by [schreibe] only where [TagSchreiber.darf] allows, else what it is. */
    private fun lesenOder(tag: Tag, schreibe: (TagSchreiber.Ergebnis) -> TagSchreiber.Ergebnis): TagSchreiber.Ergebnis {
        val e = ansehen(tag)
        return if (TagSchreiber.darf(e, tag.id, erlaubt)) schreibe(e) else e
    }

    private fun ansehen(tag: Tag): TagSchreiber.Ergebnis = TagBefund.einordnen(TagLeser.befund(tag), tag.id)

    /** A blank tag Android handed over: read again first, written only while it is blank. */
    override fun direkt(tag: Parcelable, uri: String): TagSchreiber.Ergebnis? =
        (tag as? Tag)?.takeIf { ansehen(it) == TagSchreiber.Ergebnis.Leer }?.let { schreiben(it, uri) }

    override fun anNachricht(activity: Activity, nachricht: NdefMessage, zuKlein: (Int, Int) -> String, ergebnis: (TagSchreiber.Ergebnis) -> Unit) {
        val nfc = NfcAdapter.getDefaultAdapter(activity) ?: return
        nfc.enableReaderMode(activity, { tag -> ergebnis(lesenOder(tag) { schreiben(tag, nachricht, zuKlein) }) }, ARTEN, null)
    }

    override fun aus(activity: Activity) {
        erlaubt = null
        runCatching { NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity) }
    }

    /** [uri] as the tag's one record. */
    private fun schreiben(tag: Tag, uri: String): TagSchreiber.Ergebnis =
        schreiben(tag, NdefMessage(arrayOf(NdefRecord.createUri(uri)))) { _, _ -> ZU_KLEIN }

    /** [nachricht] as all that is on the tag. */
    private fun schreiben(tag: Tag, nachricht: NdefMessage, zuKlein: (Int, Int) -> String): TagSchreiber.Ergebnis {
        val ndef = Ndef.get(tag)
        val e = if (ndef == null) formatieren(tag, nachricht) else versuche { ndef.use { beschreibe(it, nachricht, zuKlein) } }
        return e.also { if (it == TagSchreiber.Ergebnis.Fertig) erlaubt = null }
    }

    private fun beschreibe(ndef: Ndef, nachricht: NdefMessage, zuKlein: (Int, Int) -> String): TagSchreiber.Ergebnis {
        ndef.connect()
        if (!ndef.isWritable) return TagSchreiber.Ergebnis.Fehler(SCHREIBGESCHUETZT)
        if (ndef.maxSize < nachricht.byteArrayLength) return TagSchreiber.Ergebnis.Fehler(zuKlein(nachricht.byteArrayLength, ndef.maxSize))
        ndef.writeNdefMessage(nachricht)
        return TagSchreiber.Ergebnis.Fertig
    }

    /** A blank tag that has no NDEF yet: formatted with the record. */
    private fun formatieren(tag: Tag, nachricht: NdefMessage): TagSchreiber.Ergebnis {
        val leer = NdefFormatable.get(tag) ?: return TagSchreiber.Ergebnis.Fehler(KEIN_NDEF)
        return versuche {
            leer.use {
                it.connect()
                it.format(nachricht)
                TagSchreiber.Ergebnis.Fertig
            }
        }
    }

    /** The tag's failures in words: gone too early (lost, out of date), or it refused the record. */
    @Suppress("SwallowedException") // the sentence is the outcome
    private fun versuche(schreibe: () -> TagSchreiber.Ergebnis): TagSchreiber.Ergebnis = try {
        schreibe()
    } catch (e: IOException) {
        TagSchreiber.Ergebnis.Fehler(ZU_FRUEH)
    } catch (e: SecurityException) {
        TagSchreiber.Ergebnis.Fehler(ZU_FRUEH)
    } catch (e: FormatException) {
        TagSchreiber.Ergebnis.Fehler(NICHT_BESCHREIBBAR)
    }
}
