package cloud.dopp.homes.sicherung

import android.content.OperationApplicationException
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.SicherungClient.Korrektur
import java.io.IOException

/** One data row of one of a contact's raw contacts, the phone's own (`ContactsContract.Data`), by column. */
data class Zeile(val id: Long, val roh: Long, val mime: String, val werte: Map<String, String?>) {
    fun wert(spalte: String): String = werte[spalte]?.trim().orEmpty()
}

/** One write into the phone's contact: a row changed, one added to a raw contact, one taken away. */
sealed class Schritt {
    data class Aendern(val zeile: Long, val werte: Map<String, Any?>) : Schritt()
    data class Neu(val roh: Long, val mime: String, val werte: Map<String, Any?>) : Schritt()
    data class Weg(val zeile: Long) : Schritt()
}

/** The phone's contacts as the correction needs them; on the phone [HandyKorrektur], in the tests a list. */
interface Kontaktbuch {
    /**
     * The rows of the phone's contact [uid] (its lookup key) that the app may
     * write: those of its writable raw contacts, never the Homes account's;
     * null when the phone has no such contact. [name] is the name the link
     * showed, for a contact sent by its id alone.
     */
    fun zeilen(uid: String, name: String): List<Zeile>?

    /**
     * A new contact named [name] that Homes asks for (owner 2026-11-09, a person named in
     * Immich): the rows of a raw contact not made yet ([Korrigieren.NEU]), which [schreiben]
     * makes in the person's own account; null when the phone has a contact of that name.
     */
    fun neu(name: String): List<Zeile>?

    /** [schritte], all or none: an OperationApplicationException when a row changed or went meanwhile, and nothing written. */
    fun schreiben(schritte: List<Schritt>)

    /** The contact [uid]'s card as „Kontakte übertragen“ sends it, for the report after a run (homes Namen-Entwurf 2026-11-30); null none. */
    fun karte(uid: String): String? = null
}

/**
 * Kontakt prüfen lassen (owner 2026-11-07): what the person took on Homes'
 * review of one of their own contacts, as writes into the phone's contact.
 * Each change is written only where the phone still has what the review
 * showed as before: the row of that number, address, e-mail or name, or for
 * a new one none of it yet. A field the phone changed meanwhile is left
 * alone (and so not reported written); one that holds what it should already
 * is reported written with nothing to write, so a report that did not reach
 * Homes is made good by the next run. New rows go into the raw contact
 * that holds the name, else the first writable one. Pure.
 */
object Korrigieren {

    /** The raw contact of a new contact, made by the same write as its rows. */
    const val NEU = Long.MIN_VALUE

    /**
     * The writes for [k] into [zeilen], and the numbers of the changes they carry. A change of
     * a row this plan adds goes into that row's write (a new contact's first and last name).
     */
    fun plan(k: Korrektur, zeilen: List<Zeile>): Pair<List<Schritt>, List<Int>> {
        val ziel = (zeilen.firstOrNull { it.mime == StructuredName.CONTENT_ITEM_TYPE } ?: zeilen.firstOrNull())?.roh
            ?: return emptyList<Schritt>() to emptyList()
        val schritte = ArrayList<Schritt>()
        val geschrieben = ArrayList<Int>()
        val neuBei = HashMap<Long, Int>() // a row this plan adds, by its id in stand: its write
        var stand = zeilen
        for (a in k.aenderungen) {
            val s = schritt(a, stand, ziel) ?: continue
            geschrieben += a.nr
            val w = s.firstOrNull()
            val i = (w as? Schritt.Aendern)?.let { neuBei[it.zeile] }
            if (w is Schritt.Aendern && i != null) {
                schritte[i] = (schritte[i] as Schritt.Neu).let { n -> n.copy(werte = n.werte + w.werte) }
            } else if (w != null) {
                if (w is Schritt.Neu) neuBei[-1L - stand.size] = schritte.size
                schritte += w
            }
            stand = nachher(stand, w)
            for (x in s.drop(1)) { // a whole name: each of the contact's name rows
                schritte += x
                stand = nachher(stand, x)
            }
        }
        return schritte to geschrieben
    }

    /** What the phone has instead of a whole name of [k] it cannot write, by the change's number (field bug 2026-11-30). */
    fun abweichend(k: Korrektur, zeilen: List<Zeile>): Map<Int, Korrektur.Name> {
        val ziel = zeilen.firstOrNull()?.roh ?: return emptyMap()
        return k.aenderungen.filter { it.nachherTeile == null }.mapNotNull { a -> GanzerName.amHandy(a, zeilen, ziel)?.let { a.nr to it } }.toMap()
    }

    /** By the change's number, each name 1:1 of [k] not in [geschrieben]: its row as the phone has it (homes Namen-Entwurf 2026-11-30). */
    fun namen(k: Korrektur, zeilen: List<Zeile>, geschrieben: List<Int>): Map<Int, Korrektur.Teile> =
        k.aenderungen.filter { it.nr !in geschrieben }.mapNotNull { a -> EinName.jetzt(a, zeilen)?.let { a.nr to it } }.toMap()

    /** The writes for [a]: one, or for a whole name one per name row; empty when nothing is to write (there already), null when it cannot be. */
    private fun schritt(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? = when (a.art) {
        GanzerName.ART -> if (a.nachherTeile != null) EinName.schritt(a, zeilen, ziel) else GanzerName.schritt(a, zeilen, ziel) // a whole name, all or none (field bug 2026-11-30); 1:1 since Namen-Entwurf 2026-11-30
        "vorname", "nachname" -> name(a, zeilen, ziel) // a correction made before Homes sent whole names
        "telefon" -> wert(a, zeilen, ziel, Feld(Phone.CONTENT_ITEM_TYPE, Phone.NUMBER, gleich = { Vcard.telSchluessel(it) }) { n -> mapOf(Phone.NUMBER to n, Phone.TYPE to telefonTyp(a.nachherArt)) + haupt(a) })
        "mail" -> wert(a, zeilen, ziel, Feld(Email.CONTENT_ITEM_TYPE, Email.ADDRESS, gleich = { it.lowercase() }) { n -> mapOf(Email.ADDRESS to n, Email.TYPE to mailTyp(a.nachherArt)) + haupt(a) })
        "foto" -> foto(a, zeilen, ziel)
        "notiz" -> notiz(a, zeilen, ziel)
        "adresse" -> adresse(a, zeilen, ziel)
        "geburtstag" -> einzeln(a, zeilen, ziel, GEBURTSTAG)
        "firma" -> einzeln(a, zeilen, ziel, FIRMA)
        "position" -> einzeln(a, zeilen, ziel, POSITION)
        "beziehung" -> beziehung(a, zeilen, ziel)
        else -> spitz(a, zeilen, ziel)
    }

    /** A nickname or a gamer tag (owner 2026-11-29); null for a kind this app does not know. */
    private fun spitz(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? = when (a.art) {
        "spitzname" -> wert(a, zeilen, ziel, SPITZNAME)
        "profil" -> wert(a, zeilen, ziel, profil(a.nachherArt.ifEmpty { a.vorherArt }))
        else -> Kennen.schritt(a, zeilen, ziel) // Kennengelernt über, bei, the Zusatz (owner 2026-11-29)
    }

    /** A kind of row: its mime type, the column compared, how two values are one, which rows count, and a new value's columns. */
    private class Feld(
        val mime: String,
        val spalte: String,
        val gleich: (String) -> String = { it },
        val welche: (Zeile) -> Boolean = { true },
        val werte: (String) -> Map<String, Any?>,
    )

    private val GEBURTSTAG = Feld(Event.CONTENT_ITEM_TYPE, Event.START_DATE, welche = { it.typ(Event.TYPE) == Event.TYPE_BIRTHDAY }) {
        mapOf(Event.START_DATE to it, Event.TYPE to Event.TYPE_BIRTHDAY)
    }
    /** A nickname (owner 2026-11-29): one Nickname row each, matched case aside. */
    private val SPITZNAME = Feld(Nickname.CONTENT_ITEM_TYPE, Nickname.NAME, gleich = { it.lowercase() }) { mapOf(Nickname.NAME to it, Nickname.TYPE to Nickname.TYPE_DEFAULT) }

    /** A gamer tag on [plattform] (owner 2026-11-29): an Im row of its own protocol ([ImZeile]), matched by name and platform, case aside. */
    private fun profil(plattform: String) = Feld(
        ImZeile.MIME, ImZeile.NAME, gleich = { it.lowercase() },
        welche = { z -> ImZeile.plattform(z.wert(ImZeile.PROTOKOLL).toIntOrNull(), z.wert(ImZeile.EIGENES)).equals(plattform.trim(), ignoreCase = true) },
    ) { ImZeile.werte(Profil(plattform, it)) }

    private val FIRMA = Feld(Organization.CONTENT_ITEM_TYPE, Organization.COMPANY) { mapOf(Organization.COMPANY to it) }
    private val POSITION = Feld(Organization.CONTENT_ITEM_TYPE, Organization.TITLE) { mapOf(Organization.TITLE to it) }

    private fun Zeile.typ(spalte: String): Int = wert(spalte).toIntOrNull() ?: 0

    /** A first or last name, with the display name made again from both. */
    private fun name(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val vor = a.art == "vorname"
        val spalte = if (vor) StructuredName.GIVEN_NAME else StructuredName.FAMILY_NAME
        val z = zeilen.firstOrNull { it.mime == StructuredName.CONTENT_ITEM_TYPE }
        if (z == null) {
            if (a.vorher.isNotBlank() || a.nachher.isBlank()) return null
            return listOf(Schritt.Neu(ziel, StructuredName.CONTENT_ITEM_TYPE, mapOf(spalte to a.nachher, StructuredName.DISPLAY_NAME to a.nachher)))
        }
        if (z.wert(spalte) == a.nachher.trim()) return emptyList() // written already (a report that did not arrive)
        if (z.wert(spalte) != a.vorher.trim()) return null
        val given = if (vor) a.nachher.trim() else z.wert(StructuredName.GIVEN_NAME)
        val family = if (vor) z.wert(StructuredName.FAMILY_NAME) else a.nachher.trim()
        val anzeige = Kennen.anzeige(given, family, z.wert(StructuredName.SUFFIX)) // with its Zusatz (owner 2026-11-29)
        return listOf(Schritt.Aendern(z.id, mapOf(spalte to a.nachher.trim().ifEmpty { null }, StructuredName.DISPLAY_NAME to anzeige)))
    }

    /** A number or an e-mail address: the row of the value before, by [gleich], or a new row. */
    private fun wert(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long, f: Feld): List<Schritt>? {
        val (mime, spalte, gleich) = Triple(f.mime, f.spalte, f.gleich)
        val werte = f.werte
        val rows = zeilen.filter { it.mime == mime && f.welche(it) }
        val neu = a.nachher.trim()
        if (a.vorher.isBlank()) {
            if (neu.isEmpty()) return null
            return if (rows.any { gleich(it.wert(spalte)) == gleich(neu) }) emptyList() else listOf(Schritt.Neu(ziel, mime, werte(neu)))
        }
        val z = rows.firstOrNull { gleich(it.wert(spalte)) == gleich(a.vorher) }
            ?: return if (neu.isEmpty() || rows.any { gleich(it.wert(spalte)) == gleich(neu) }) emptyList() else null // done already, or changed meanwhile
        if (neu.isEmpty()) return listOf(Schritt.Weg(z.id))
        val w = werte(neu).toMutableMap()
        if (a.nachherArt.isEmpty() || a.nachherArt == a.vorherArt) w.remove(if (mime == Phone.CONTENT_ITEM_TYPE) Phone.TYPE else Email.TYPE) // the kind as the phone had it
        return listOf(Schritt.Aendern(z.id, w))
    }

    /** The main number or e-mail address (owner 2026-11-08): Android's primary flags, only when that changed. */
    private fun haupt(a: Korrektur.Aenderung): Map<String, Any?> {
        if (a.nachherHaupt == a.vorherHaupt) return emptyMap()
        val v = if (a.nachherHaupt) 1 else 0
        return mapOf(ContactsContract.Data.IS_PRIMARY to v, ContactsContract.Data.IS_SUPER_PRIMARY to v)
    }

    /** The contact's own photo (owner 2026-11-08): it replaces the raw contact's picture, or is its first. */
    private fun foto(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val bild = a.bild?.takeIf { it.isNotEmpty() } ?: return null
        val z = zeilen.firstOrNull { it.mime == Photo.CONTENT_ITEM_TYPE && it.roh == ziel } ?: zeilen.firstOrNull { it.mime == Photo.CONTENT_ITEM_TYPE }
        return listOf(if (z == null) Schritt.Neu(ziel, Photo.CONTENT_ITEM_TYPE, mapOf(Photo.PHOTO to bild)) else Schritt.Aendern(z.id, mapOf(Photo.PHOTO to bild)))
    }

    /** The contact's message (owner 2026-11-08), added below the note after an empty line; there already, nothing. */
    private fun notiz(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val neu = a.nachher.trim().ifEmpty { return null }
        val z = zeilen.firstOrNull { it.mime == Note.CONTENT_ITEM_TYPE }
        return when {
            z == null -> listOf(Schritt.Neu(ziel, Note.CONTENT_ITEM_TYPE, mapOf(Note.NOTE to neu)))
            z.wert(Note.NOTE).contains(neu) -> emptyList()
            else -> listOf(Schritt.Aendern(z.id, mapOf(Note.NOTE to (z.wert(Note.NOTE) + "\n\n" + neu).trim())))
        }
    }

    private val TEILE = listOf(StructuredPostal.STREET, StructuredPostal.POSTCODE, StructuredPostal.CITY, StructuredPostal.COUNTRY)

    private fun teile(a: Korrektur.Anschrift): List<String> = listOf(a.strasse, a.plz, a.ort, a.land).map { norm(it) }

    private fun norm(s: String): String = s.trim().split(Regex("\\s+")).joinToString(" ").lowercase()

    /** A postal address, matched by street, code, place and country. */
    private fun adresse(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val postal = zeilen.filter { it.mime == StructuredPostal.CONTENT_ITEM_TYPE }
        fun von(x: Korrektur.Anschrift?) = x?.let { w -> postal.firstOrNull { z -> TEILE.map { norm(z.wert(it)) } == teile(w) } }
        val neu = a.nachherAdresse?.let { n -> TEILE.zip(listOf(n.strasse, n.plz, n.ort, n.land)).toMap<String, Any?>() + (StructuredPostal.FORMATTED_ADDRESS to null) }
        val z = von(a.vorherAdresse)
        return when {
            z != null -> listOf(if (neu == null) Schritt.Weg(z.id) else Schritt.Aendern(z.id, neu))
            neu == null -> if (a.vorherAdresse == null) null else emptyList() // taken away already
            von(a.nachherAdresse) != null -> emptyList() // written already
            a.vorherAdresse != null -> null // changed on the phone meanwhile
            else -> listOf(Schritt.Neu(ziel, StructuredPostal.CONTENT_ITEM_TYPE, neu + (StructuredPostal.TYPE to StructuredPostal.TYPE_HOME)))
        }
    }

    /** A field the contact has once: its row when it holds the value before (none when that is ""). */
    private fun einzeln(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long, f: Feld): List<Schritt>? {
        val z = zeilen.firstOrNull { it.mime == f.mime && f.welche(it) }
        val neu = a.nachher.trim()
        val ist = z?.wert(f.spalte).orEmpty()
        return when {
            ist == neu -> emptyList() // written already, or taken away already
            ist != a.vorher.trim() -> null // changed on the phone meanwhile
            z == null -> listOf(Schritt.Neu(ziel, f.mime, f.werte(neu)))
            neu.isNotEmpty() -> listOf(Schritt.Aendern(z.id, f.werte(neu)))
            f.mime == Organization.CONTENT_ITEM_TYPE -> listOf(Schritt.Aendern(z.id, mapOf(f.spalte to null)))
            else -> listOf(Schritt.Weg(z.id))
        }
    }

    /**
     * A relation (owner 2026-11-09): on this contact the person named nachher is its nachherArt, rows matched by
     * name, case aside. Android has no sibling type: that and the kinds it lacks are TYPE_CUSTOM with a German label;
     * Homes' own word (nachherLabel, owner 2026-11-29: every role, Ex-/Stief-/Halb-, the person's own words) is one too.
     */
    private fun beziehung(a: Korrektur.Aenderung, zeilen: List<Zeile>, ziel: Long): List<Schritt>? {
        val z = if (a.vorher.isBlank()) null else relation(zeilen, a.vorher)
        val neu = a.nachher.trim()
        if (neu.isNotEmpty()) return beziehungSetzen(a, z, relation(zeilen, neu), neu, ziel)
        return when {
            z != null -> listOf(Schritt.Weg(z.id))
            a.vorher.isNotBlank() -> emptyList() // gone already
            else -> null
        }
    }

    /** The steps that make the relation [neu] of [a]'s kind; [z] is the row it was, [da] a row already named [neu]. */
    private fun beziehungSetzen(a: Korrektur.Aenderung, z: Zeile?, da: Zeile?, neu: String, ziel: Long): List<Schritt>? {
        val art = beziehungsArt(a.nachherArt, a.nachherLabel) ?: return null
        val selbe = z == null || z === da
        if (da != null && selbe && gleich(da, art)) return emptyList() // written already
        return when {
            z != null -> listOf(Schritt.Aendern(z.id, mapOf(Relation.NAME to neu) + art))
            da != null && a.vorher.isBlank() -> listOf(Schritt.Aendern(da.id, art))
            else -> listOf(Schritt.Neu(ziel, Relation.CONTENT_ITEM_TYPE, mapOf(Relation.NAME to neu) + art))
        }
    }

    private fun gleich(z: Zeile, art: Map<String, Any?>): Boolean = art.all { (k, v) -> v == null || z.wert(k) == v.toString() }

    private fun relation(zeilen: List<Zeile>, name: String): Zeile? =
        zeilen.firstOrNull { it.mime == Relation.CONTENT_ITEM_TYPE && it.wert(Relation.NAME).equals(name.trim(), ignoreCase = true) }

    /** The Relation row's TYPE and LABEL for a Homes kind or Homes' [label]; null for a kind Android cannot hold. */
    private fun beziehungsArt(art: String, label: String): Map<String, Any?>? {
        if (label.isNotBlank()) return mapOf(Relation.TYPE to Relation.TYPE_CUSTOM, Relation.LABEL to label.trim())
        val typ = BEZIEHUNG[art] ?: Relation.TYPE_CUSTOM.takeIf { art in LABEL } ?: return null
        return mapOf(Relation.TYPE to typ, Relation.LABEL to LABEL[art])
    }

    private val BEZIEHUNG = mapOf("partner" to Relation.TYPE_PARTNER, "eltern" to Relation.TYPE_PARENT, "kind" to Relation.TYPE_CHILD, "freund" to Relation.TYPE_FRIEND, "verwandt" to Relation.TYPE_RELATIVE)
    private val LABEL = mapOf(
        "expartner" to "Ex-Partner/in", "geschwister" to "Geschwister", "grosseltern" to "Großeltern", "enkel" to "Enkel/in", "onkel" to "Onkel/Tante", "neffe" to "Neffe/Nichte",
        "cousin" to "Cousin/Cousine", "schwiegereltern" to "Schwiegereltern", "schwiegerkind" to "Schwiegersohn/-tochter",
        "schwager" to "Schwager/Schwägerin", "kollege" to "Kollege/Kollegin", "nachbar" to "Nachbar/in", "bekannt" to "Bekannte/r",
    )

    /** [zeilen] as [s] leaves them, for the next change of the same correction. */
    private fun nachher(zeilen: List<Zeile>, s: Schritt?): List<Zeile> = when (s) {
        is Schritt.Aendern -> zeilen.map { if (it.id == s.zeile) it.copy(werte = it.werte + s.werte.mapValues { (_, v) -> v?.toString() }) else it }
        is Schritt.Weg -> zeilen.filterNot { it.id == s.zeile }
        is Schritt.Neu -> zeilen + Zeile(-1L - zeilen.size, s.roh, s.mime, s.werte.mapValues { (_, v) -> v?.toString() })
        null -> zeilen
    }

    /** A number's kind as Android's Phone.TYPE. */
    fun telefonTyp(art: String): Int = when (art) {
        "mobil" -> Phone.TYPE_MOBILE
        "privat" -> Phone.TYPE_HOME
        "geschaeftlich" -> Phone.TYPE_WORK
        else -> Phone.TYPE_OTHER
    }

    /** An e-mail address's kind as Android's Email.TYPE. */
    private fun mailTyp(art: String): Int = when (art) {
        "privat" -> Email.TYPE_HOME
        "geschaeftlich" -> Email.TYPE_WORK
        else -> Email.TYPE_OTHER
    }
}

/**
 * The corrections' part of the backup run (owner 2026-11-07): before the
 * contacts go up, the accepted corrections come down, are written into the
 * phone's contacts ([Kontaktbuch]) and reported, so the copy that follows
 * already carries them. A contact the phone does not have is reported with
 * nothing written. Nothing is written without a correction.
 */
class KorrekturenLauf(
    private val client: SicherungClient,
    private val buch: Kontaktbuch,
    private val darf: () -> Boolean = { true },
) {
    /** The corrections the last [laufen] found waiting but could not write: [darf] said no (field bug 2026-11-29). */
    var ohneErlaubnis = 0
        private set

    @Suppress("SwallowedException") // Homes not answering is said by the run's result; the next run asks again
    fun laufen(): Lauf.Ergebnis {
        val alle = try {
            client.korrekturen()
        } catch (e: SicherungClient.Abgelehnt) {
            return if (e.code >= 500) Lauf.Ergebnis.UNERREICHBAR else Lauf.Ergebnis.FERTIG
        } catch (e: IOException) {
            return Lauf.Ergebnis.UNERREICHBAR
        }
        ohneErlaubnis = if (alle.isNotEmpty() && !darf()) alle.size else 0
        if (ohneErlaubnis > 0) return Lauf.Ergebnis.FERTIG
        for (k in alle) {
            try {
                eine(k)
            } catch (e: IOException) {
                return Lauf.Ergebnis.UNERREICHBAR // written and not said: the next run finds each field as written, writes nothing and says so
            }
        }
        return Lauf.Ergebnis.FERTIG
    }

    /**
     * [k] written into the phone's contact and reported; the numbers written. Also „Was teilen?“'s
     * „In meine Kontakte“ (owner feedback 2026-11-28), for the one answer the person just took.
     * Throws an IOException when the report did not reach Homes.
     */
    fun eine(k: Korrektur): List<Int> = synchronized(SCHREIBT) { // the backup, KorrekturJetzt and „In meine Kontakte“: one at a time
        val zeilen = if (k.uid.isEmpty()) buch.neu(k.name) else buch.zeilen(k.uid, k.name)
        val (schritte, geschrieben) = when {
            zeilen != null -> Korrigieren.plan(k, zeilen)
            k.uid.isEmpty() -> emptyList<Schritt>() to k.aenderungen.map { it.nr } // a new contact the phone has already
            else -> emptyList<Schritt>() to emptyList()
        }
        val abweichend = zeilen?.let { Korrigieren.abweichend(k, it) }.orEmpty()
        val gesagt = if (schritte.isEmpty() || alleOderKeine(schritte)) geschrieben else emptyList()
        // a name not written: its row as it is (the rows read before: a refused batch wrote nothing); the card after the run, for Homes' mirror
        val namen = zeilen?.let { Korrigieren.namen(k, it, gesagt) }.orEmpty()
        client.erledigt(k.id, gesagt, abweichend, namen, k.uid.takeIf { it.isNotEmpty() }?.let { buch.karte(it) })
        gesagt
    }

    /** [schritte] written, all or none ([Kontaktbuch.schreiben]): false when the phone refused the batch, so none is. */
    @Suppress("SwallowedException") // said to Homes: nothing of it written, the page offers it again
    private fun alleOderKeine(schritte: List<Schritt>): Boolean = try {
        buch.schreiben(schritte)
        true
    } catch (e: OperationApplicationException) {
        false
    }

    private companion object {
        val SCHREIBT = Any()
    }
}
