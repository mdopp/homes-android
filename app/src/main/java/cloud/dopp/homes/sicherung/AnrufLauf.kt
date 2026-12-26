package cloud.dopp.homes.sicherung

import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.data.SicherungClient
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The phone's calls as SyncTech XML ([AnrufXml]). On the phone it is [HandyTelefon]; in the tests a list. */
interface Telefon {
    /**
     * The calls from the mark [seit] on, [seit] included, into [datei]; null
     * (and no file) when there is none. Included, so a call of the same
     * millisecond as the last one sent is not missed; the boundary call goes
     * again, and the archive's msgvault import keeps one of each (stable IDs).
     */
    fun anrufe(datei: File, seit: Long): Auszug?
}

/** A written file: the largest date in it, and how many calls are newer than the mark; [neu] 0: only the boundary call again, nothing is sent. */
data class Auszug(val marke: Long, val neu: Int)

/**
 * The high-water mark, the largest date sent (ms), and which file under way
 * will move it: it moves only once its file is whole on the box.
 */
interface Marken {
    /** The largest date that reached the box, 0 before the first run. */
    fun marke(): Long

    /** The mark is now [wert]: only once its file is whole on the box. */
    fun setzeMarke(wert: Long)

    /** What the file [name] carries once it is on the box; null when it is not under way. */
    fun ausstehend(name: String): Auszug?

    /** [name] is under way with [was]; null forgets it. Kept at once: it must survive a killed process. */
    fun merkeAusstehend(name: String, was: Auszug?)

    /** The last transfer: when, and how many calls reached the box. */
    fun merkeLetzte(zeit: Long, anrufe: Int)
}

/**
 * „Anrufe übertragen“ (laib ADR 0029), in the daily run: the calls from the
 * mark on (see [Telefon]), as SyncTech XML, age-encrypted on the
 * phone to the person's archive key (`GET /napi/sicherung/schluessel`), then
 * uploaded as `quelle` `sms` through the same resumable upload as the
 * messengers' backups. The plaintext lives in the app's cache only while it
 * is encrypted, and is deleted then; the encrypted file stays until it is
 * whole on the box, and the next run goes on with it before it writes anew.
 * The first run takes everything. No SMS: Google Play Protect blocks an app
 * from outside a store that may read them (owner 2026-12-26: „Dann ohne sms“).
 */
class AnrufLauf(
    private val client: SicherungClient,
    private val gedaechtnis: Gedaechtnis,
    private val marken: Marken,
    private val telefon: Telefon,
    /** The app's own folder for the files under way (in the cache). */
    private val ordner: File,
    private val halt: () -> Boolean = { false },
    private val melde: (Fortschritt) -> Unit = {},
    private val uhr: () -> Long = System::currentTimeMillis,
    teil: Int = Uploader.TEIL,
) {
    private val q = Quelle.ANRUFE
    private val uploader = Uploader(client, gedaechtnis, teil)
    private var gesendet = 0

    /** The calls that reached the box in this run. */
    private var uebertragen = 0

    fun laufen(): Lauf.Ergebnis {
        ordner.mkdirs()
        gesendet = 0
        uebertragen = 0
        // a plaintext left by a killed run never goes anywhere
        ordner.listFiles()?.filter { !it.name.endsWith(ENDUNG) }?.forEach { it.delete() }
        // first the files under way: their mark must move before anything new is read
        val unterwegs = ordner.listFiles()?.filter { it.name.endsWith(ENDUNG) }?.sortedBy { it.name }.orEmpty()
        for (f in unterwegs) {
            if (marken.ausstehend(f.name) == null) {
                f.delete() // written, but never noted: written again from the mark
                continue
            }
            senden(f)?.let { return it }
        }
        var neu: File? = null
        var ohneErlaubnis = false
        try {
            neu = schreiben()
        } catch (e: SecurityException) {
            ohneErlaubnis = true
        } catch (e: Ende) {
            return e.ergebnis
        } catch (e: IOException) {
            gedaechtnis.melde(q, Meldung(uhr(), Meldung.Art.SPAETER, Lauf.SPAETER))
            return Lauf.Ergebnis.WEITER
        } finally {
            ordner.listFiles()?.filter { !it.name.endsWith(ENDUNG) }?.forEach { it.delete() }
        }
        neu?.let(::senden)?.let { return it }
        merkeGesendet()
        gedaechtnis.melde(q, if (ohneErlaubnis) Meldung(uhr(), Meldung.Art.KEINE, KEINE_ERLAUBNIS) else Meldung(uhr(), Meldung.Art.OK))
        return Lauf.Ergebnis.FERTIG
    }

    /** The calls since the mark, encrypted and noted as under way; null when none is new. The caller deletes the plaintext. */
    private fun schreiben(): File? {
        val name = "$ANRUFE-${stempel(uhr())}.xml"
        val xml = File(ordner, name)
        val auszug = telefon.anrufe(xml, marken.marke())?.takeIf { it.neu > 0 } ?: return null
        val an = archivSchluessel()
        val tmp = File(ordner, "$name.tmp")
        FileInputStream(xml).use { ein -> FileOutputStream(tmp).use { aus -> Age.verschluesseln(an, ein, aus) } }
        val ziel = File(ordner, name + ENDUNG)
        if (!tmp.renameTo(ziel)) throw IOException("rename")
        marken.merkeAusstehend(ziel.name, auszug)
        return ziel
    }

    private class Ende(val ergebnis: Lauf.Ergebnis) : Exception()

    /** The archive key; when Homes has none its sentence is said, and the run ends. */
    private fun archivSchluessel(): ByteArray = try {
        Age.empfaenger(client.schluessel())
    } catch (e: SicherungClient.Abgelehnt) {
        when {
            e.code == 429 -> throw Ende(spaeter(Lauf.BESCHAEFTIGT, Lauf.Ergebnis.BESCHAEFTIGT))
            e.code >= 500 && e.code != 503 -> throw Ende(spaeter(Lauf.UNERREICHBAR, Lauf.Ergebnis.UNERREICHBAR))
            else -> {
                val satz = if (e.code == 401) Lauf.NICHT_GEKOPPELT else e.satz ?: KEIN_SCHLUESSEL
                throw Ende(homes(satz))
            }
        }
    } catch (e: IllegalArgumentException) {
        throw Ende(homes(KEIN_SCHLUESSEL))
    } catch (e: IOException) {
        throw Ende(spaeter(Lauf.UNERREICHBAR, Lauf.Ergebnis.UNERREICHBAR))
    }

    /** One encrypted file to the box; on success the mark moves and it is deleted. Null: go on. */
    private fun senden(f: File): Lauf.Ergebnis? {
        val d = Datei(f.name, f.length(), f.lastModified())
        val a = uploader.hochladen(q, Eigener(ordner), d, d.pfad, halt) { n -> melde(Fortschritt(q, d.name, 0, 1, n, d.groesse)) }
        return when (a) {
            Uploader.Ausgang.Fertig -> {
                marken.ausstehend(f.name)?.let {
                    if (it.marke > marken.marke()) marken.setzeMarke(it.marke) // a file of an older run never moves it back
                    uebertragen += it.neu
                }
                marken.merkeAusstehend(f.name, null)
                f.delete()
                gesendet++
                null
            }
            Uploader.Ausgang.Angehalten, Uploader.Ausgang.Veraendert, Uploader.Ausgang.Rest -> spaeter(Lauf.SPAETER, Lauf.Ergebnis.WEITER)
            is Uploader.Ausgang.Voll -> homes(a.satz)
            is Uploader.Ausgang.Fehler -> when {
                a.code in Lauf.HOMES_NEIN -> homes(Lauf.satzFuer(a.code, a.satz))
                a.code == 429 -> spaeter(Lauf.BESCHAEFTIGT, Lauf.Ergebnis.BESCHAEFTIGT)
                a.code == 0 || a.code >= 500 -> spaeter(Lauf.UNERREICHBAR, Lauf.Ergebnis.UNERREICHBAR)
                a.code == 404 || a.code == 409 -> spaeter(Lauf.SPAETER, Lauf.Ergebnis.WEITER)
                else -> spaeter(a.satz ?: "Homes hat „${d.name}“ nicht angenommen (${a.code}); die App versucht es beim nächsten Mal wieder.", Lauf.Ergebnis.WEITER)
            }
        }
    }

    /** What this run brought to the box, for the screen: the files, and the calls. */
    private fun merkeGesendet() {
        if (gesendet == 0) return
        val jetzt = uhr()
        gedaechtnis.merkeUebertragen(q, jetzt, gesendet)
        marken.merkeLetzte(jetzt, uebertragen)
    }

    private fun homes(satz: String): Lauf.Ergebnis {
        merkeGesendet()
        gedaechtnis.melde(q, Meldung(uhr(), Meldung.Art.HOMES, satz))
        return Lauf.Ergebnis.HALT
    }

    private fun spaeter(satz: String, e: Lauf.Ergebnis): Lauf.Ergebnis {
        merkeGesendet()
        gedaechtnis.melde(q, Meldung(uhr(), Meldung.Art.SPAETER, satz))
        return e
    }

    /** The app's own folder as an [Ordner], for the [Uploader]. */
    private class Eigener(private val wurzel: File) : Ordner {
        override fun dateien(unter: String, tief: Boolean): List<Datei>? =
            wurzel.listFiles()?.filter { it.isFile }?.map { Datei(it.name, it.length(), it.lastModified()) }

        override fun oeffnen(pfad: String, ab: Long): InputStream {
            val f = File(wurzel, pfad)
            if (!f.isFile) throw FileNotFoundException(pfad)
            return FileInputStream(f).also { it.channel.position(ab) }
        }
    }

    companion object {
        const val ENDUNG = ".age"
        /** The folder of the files under way, as it has always been called: one of an older app is sent on. */
        const val ORDNER = "sms"
        const val ANRUFE = "anrufe"

        const val KEIN_SCHLUESSEL =
            "Auf der Box gibt es noch keinen Schlüssel für dein Archiv: frag die Person, die sich um die Box kümmert."
        const val KEINE_ERLAUBNIS =
            "Die App darf die Anrufliste nicht mehr lesen: schalte bei „Anrufe“ den Schalter noch einmal ein."

        /** `20261102T031245Z`: when the file was written, in UTC. */
        fun stempel(ms: Long): String =
            SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
    }
}
