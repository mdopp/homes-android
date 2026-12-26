package cloud.dopp.homes.sicherung

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.data.SicherungClient

/**
 * Daten sichern's own prefs (#194): the granted folders, the backup sent
 * last per source, each source's last word and when a file last arrived, and
 * the ids of unfinished uploads; the two switches for contacts and for
 * calls, the high-water mark of the calls, and the contacts' last
 * result (laib ADR 0029). Plain prefs: nothing here is a secret, and the app
 * never stores a messenger's key; the archive key is a public one, asked anew
 * each run.
 */
class SicherungStore(ctx: Context) : Gedaechtnis, Marken, Kontaktgedaechtnis {

    private val p: SharedPreferences = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The folder granted for [quelle] (a tree URI), or null. */
    fun ordner(quelle: Quelle): Uri? = p.getString(ORDNER + quelle.wire, null)?.let(Uri::parse)

    fun setzeOrdner(quelle: Quelle, baum: Uri) {
        p.edit().putString(ORDNER + quelle.wire, baum.toString()).remove(MELDUNG + quelle.wire).apply()
    }

    override fun gesendet(quelle: Quelle): Gesendet? = Gesendet.aus(p.getString(GESENDET + quelle.wire, null))

    override fun merkeGesendet(quelle: Quelle, g: Gesendet) {
        p.edit().putString(GESENDET + quelle.wire, g.zeile()).apply()
    }

    override fun merkeUebertragen(quelle: Quelle, zeit: Long, dateien: Int) {
        p.edit().putLong(UEBERTRAGEN + quelle.wire, zeit).putInt(UEBERTRAGEN_DATEIEN + quelle.wire, dateien).apply()
    }

    /** When a file of [quelle] last reached the box whole, and how many in that run; null when never. */
    fun uebertragen(quelle: Quelle): Pair<Long, Int>? {
        val zeit = p.getLong(UEBERTRAGEN + quelle.wire, 0L).takeIf { it > 0 } ?: return null
        return zeit to p.getInt(UEBERTRAGEN_DATEIEN + quelle.wire, 0)
    }

    override fun melde(quelle: Quelle, meldung: Meldung) {
        p.edit().putString(MELDUNG + quelle.wire, meldung.text()).apply()
    }

    /** [quelle]'s last word, or null before the first run. */
    fun meldung(quelle: Quelle): Meldung? = Meldung.aus(p.getString(MELDUNG + quelle.wire, null))

    override fun upload(quelle: Quelle, pfad: String): String? = p.getString(upload(quelle.wire, pfad), null)

    override fun merkeUpload(quelle: Quelle, pfad: String, zeile: String) {
        // commit, not apply: the id must outlive a process killed right after the upload began
        p.edit().putString(upload(quelle.wire, pfad), zeile).commit()
    }

    override fun vergissUpload(quelle: Quelle, pfad: String) {
        p.edit().remove(upload(quelle.wire, pfad)).apply()
    }

    private fun upload(quelle: String, pfad: String) = "$UPLOAD$quelle|$pfad"

    // --- contacts and calls (laib ADR 0029) ---------------------------------

    /** „Kontakte übertragen“: off until the person turns it on. */
    fun kontakteAn(): Boolean = p.getBoolean(KONTAKTE_AN, false)

    fun setzeKontakteAn(an: Boolean) {
        p.edit().putBoolean(KONTAKTE_AN, an).remove(KONTAKTE_MELDUNG).apply()
    }

    /** „Anrufe übertragen“: off until the person turns it on. */
    fun anrufeAn(): Boolean = p.getBoolean(ANRUFE_AN, false)

    fun setzeAnrufeAn(an: Boolean) {
        p.edit().putBoolean(ANRUFE_AN, an).remove(MELDUNG + Quelle.ANRUFE.wire).apply()
    }

    /** Something to back up: a granted folder, or the contacts' or the calls' switch on. */
    fun etwasAn(): Boolean = Lauf.QUELLEN.any { ordner(it) != null } || kontakteAn() || anrufeAn()

    override fun marke(): Long = p.getLong(MARKE, 0L)

    override fun setzeMarke(wert: Long) {
        p.edit().putLong(MARKE, wert).commit()
    }

    override fun ausstehend(name: String): Auszug? =
        p.getString(AUSSTEHEND + name, null)?.let { Auszug(anrufe(it), anrufe(p.getString(ZAHLEN + name, null)).toInt()) }

    override fun merkeAusstehend(name: String, was: Auszug?) {
        // commit, not apply: a file on its way must still be known after the process was killed
        val e = p.edit()
        if (was == null) {
            e.remove(AUSSTEHEND + name).remove(ZAHLEN + name)
        } else {
            e.putString(AUSSTEHEND + name, "$ANRUFE${was.marke}").putString(ZAHLEN + name, "$ANRUFE${was.neu}")
        }
        e.commit()
    }

    override fun merkeLetzte(zeit: Long, anrufe: Int) {
        p.edit().putString(LETZTE, "$zeit|$ANRUFE$anrufe").apply()
    }

    /** The last transfer of calls: when, and how many; null when never. */
    fun letzte(): Pair<Long, Int>? {
        val t = p.getString(LETZTE, null) ?: return null
        return (t.substringBefore('|').toLongOrNull() ?: return null) to anrufe(t.substringAfter('|')).toInt()
    }

    override fun meldeKontakte(meldung: Meldung) {
        p.edit().putString(KONTAKTE_MELDUNG, meldung.text()).apply()
    }

    /** The contacts' last word, or null before the first run. */
    fun kontakteMeldung(): Meldung? = Meldung.aus(p.getString(KONTAKTE_MELDUNG, null))

    override fun merkeKontakte(zeit: Long, ergebnis: SicherungClient.Kontakte) {
        val e = ergebnis
        p.edit().putString(KONTAKTE_ERGEBNIS, "$zeit|${e.kontakte}|${e.neu}|${e.geaendert}|${e.entfernt}").apply()
    }

    /** When Homes last mirrored the contacts, and what it came to; null when never. */
    fun kontakte(): Pair<Long, SicherungClient.Kontakte>? {
        val t = p.getString(KONTAKTE_ERGEBNIS, null)?.split('|')?.map { it.toLongOrNull() } ?: return null
        if (t.size != 5 || t.any { it == null }) return null
        return t[0]!! to SicherungClient.Kontakte(t[1]!!.toInt(), t[2]!!.toInt(), t[3]!!.toInt(), t[4]!!.toInt())
    }

    companion object {
        /** The calls' number in a kept line `anrufe=…`; 0 where it has none, as an older app's line of SMS (`sms=…;mms=…`). */
        private fun anrufe(zeile: String?): Long =
            zeile?.split(';')?.firstOrNull { it.startsWith(ANRUFE) }?.removePrefix(ANRUFE)?.toLongOrNull() ?: 0L

        private const val ANRUFE = "anrufe="
        private const val KONTAKTE_AN = "kontakte_an"
        private const val ANRUFE_AN = "sms_an" // its name since it stood for SMS too
        private const val MARKE = "marke.anrufe"
        private const val AUSSTEHEND = "ausstehend."
        private const val ZAHLEN = "zahlen."
        private const val LETZTE = "letzte"
        private const val KONTAKTE_MELDUNG = "kontakte_meldung"
        private const val KONTAKTE_ERGEBNIS = "kontakte_ergebnis"

        private const val PREFS = "homes_sicherung"
        private const val ORDNER = "ordner."
        private const val GESENDET = "gesendet."
        private const val UEBERTRAGEN = "uebertragen."
        private const val UEBERTRAGEN_DATEIEN = "uebertragen_dateien."
        private const val MELDUNG = "meldung."
        private const val UPLOAD = "upload."
    }
}
