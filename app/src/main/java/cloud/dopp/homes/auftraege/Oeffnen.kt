package cloud.dopp.homes.auftraege

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import android.widget.TextView
import androidx.core.content.FileProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import java.io.File
import kotlin.concurrent.thread

/**
 * A card's file that is no picture (the owner's field report 2026-12-07: „man kann nichts herunterladen“): a tap
 * fetches it with the device token and hands it on. Text — a log, YAML, JSON, Markdown — opens in a viewer, under
 * its own type, else as `text/plain`; any other file is kept in Downloads first (MediaStore, Android 10 and later)
 * and opened where an app can. Where none can, the share sheet is offered. The bytes pass through `cache/anhang/`
 * only (the file provider's second folder, `res/xml/datei_pfade.xml`), one file per name, replaced at the next tap.
 * The tapped line says what happens: „Lädt …“, then what came of it, or why not in words with the next step.
 */
object Oeffnen {

    /** Where a tapped file stands. */
    sealed class Stand {
        object Ruht : Stand()
        object Laeuft : Stand()

        /** An app shows it; [gespeichert]: it is in Downloads, too. */
        data class Offen(val gespeichert: Boolean) : Stand()

        /** No app opens it: the share sheet is offered for [datei]. */
        data class KeineApp(val datei: File, val mime: String, val gespeichert: Boolean) : Stand()

        /** Not fetched ([antwort], Homes' refusal, too slow or not reached), or not written on the phone (null). */
        data class Fehler(val antwort: Antwort<*>?) : Stand()
    }

    /** Fetched and written, not yet shown. */
    data class Abgelegt(val datei: File, val mime: String, val text: Boolean, val gespeichert: Boolean)

    /** Where the bytes go: the phone ([Telefon]) in the app, fakes in the tests. */
    interface Ziel {
        fun ablegen(name: String, bytes: ByteArray): File?
        fun ansehen(f: File, mime: String): Boolean
        fun speichern(f: File, mime: String): Boolean
    }

    /** Is it text a viewer shows: `text/…`, YAML or JSON by its type, or a text file's ending? */
    fun istText(typ: String, name: String): Boolean {
        val t = basis(typ)
        return t.startsWith("text/") || t in TEXT_TYPEN || TEXT_ENDUNGEN.any { name.endsWith(it, ignoreCase = true) }
    }

    /** The type to open it under: the board's own, without parameters; a text file's ending without one says text. */
    fun mime(typ: String, name: String): String {
        val t = basis(typ)
        return when {
            t.isNotEmpty() && t != OKTETTE -> t
            istText(t, name) -> TEXT_PLAIN
            else -> OKTETTE
        }
    }

    /** A name safe for one file in the cache and in Downloads: no folder, no control character; [ersatz] when blank. */
    fun dateiname(name: String, ersatz: String): String {
        val n = name.substringAfterLast('/').substringAfterLast('\\').filter { it >= ' ' && it != ':' }.trim().trimStart('.')
        return n.ifEmpty { ersatz }.take(MAX_NAME)
    }

    /** Off the main thread: the bytes fetched by [holen], written by [ziel]; not text: also kept in Downloads. */
    fun ablegen(holen: () -> Antwort<Datei>, an: Anhang, ziel: Ziel): Pair<Abgelegt?, Stand.Fehler?> {
        val d = holen()
        if (d !is Antwort.Ok) return null to Stand.Fehler(d)
        val f = ziel.ablegen(dateiname(an.name, an.id), d.wert.bytes) ?: return null to Stand.Fehler(null)
        val mime = mime(d.wert.typ.ifBlank { an.typ }, an.name)
        val text = istText(mime, an.name)
        return Abgelegt(f, mime, text, !text && ziel.speichern(f, mime)) to null
    }

    /** On the main thread: [x] opened in a viewer, text as `text/plain` when its own type has none. */
    fun zeigen(x: Abgelegt, ziel: Ziel): Stand {
        val offen = ziel.ansehen(x.datei, x.mime) || (x.text && x.mime != TEXT_PLAIN && ziel.ansehen(x.datei, TEXT_PLAIN))
        return if (offen) Stand.Offen(x.gespeichert) else Stand.KeineApp(x.datei, x.mime, x.gespeichert)
    }

    /** The tapped line: the file's name and size, then where it stands. */
    fun zeile(ctx: Context, an: Anhang, s: Stand): String {
        val datei = Ansicht.datei(ctx, an)
        val wie = when (s) {
            Stand.Ruht -> ctx.getString(R.string.auftraege_datei_oeffnen)
            Stand.Laeuft -> ctx.getString(R.string.auftraege_datei_laedt)
            is Stand.Offen -> ctx.getString(if (s.gespeichert) R.string.auftraege_datei_in_downloads else R.string.auftraege_datei_offen)
            is Stand.KeineApp -> ctx.getString(if (s.gespeichert) R.string.auftraege_datei_in_downloads else R.string.auftraege_datei_keine_app_kurz)
            is Stand.Fehler -> warum(ctx, s)
        }
        return ctx.getString(R.string.auftraege_anhang_datei_zeile, datei, wie)
    }

    private fun warum(ctx: Context, s: Stand.Fehler): String {
        val a = s.antwort ?: return ctx.getString(R.string.auftraege_datei_nicht_abgelegt)
        return if (a is Antwort.Nein && a.code == NICHT_DA) ctx.getString(R.string.auftraege_datei_weg) else AuftraegeActivity.satz(ctx, a)
    }

    /** A file's line in the thread: a tap fetches and opens it; while it runs it says so and takes no second tap. */
    fun knopf(a: AuftraegeActivity, id: String, an: Anhang): TextView = Ansicht.klein(a, zeile(a, an, Stand.Ruht)).apply {
        val pad = a.resources.getDimensionPixelSize(R.dimen.space_xs)
        setPadding(0, pad, 0, pad)
        setBackgroundResource(Ansicht.ripple(a))
        contentDescription = an.name
        setOnClickListener { tippen(a, this, id, an) }
    }

    private fun tippen(a: AuftraegeActivity, v: TextView, id: String, an: Anhang) {
        val c = a.client ?: return
        v.isEnabled = false
        v.text = zeile(a, an, Stand.Laeuft)
        val ziel = Telefon(a)
        thread(name = "auftrag-datei") {
            val (x, fehler) = ablegen({ c.anhang(id, an.id) }, an, ziel)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                val s = x?.let { zeigen(it, ziel) } ?: fehler ?: Stand.Fehler(null)
                v.isEnabled = true
                v.text = zeile(a, an, s)
                if (s is Stand.KeineApp) teilenAnbieten(a, an, s, ziel)
            }
        }
    }

    /** „Keine App kann … öffnen“: Teilen hands it to an app of his choice, Schließen leaves it. */
    private fun teilenAnbieten(a: AuftraegeActivity, an: Anhang, s: Stand.KeineApp, ziel: Telefon) {
        val satz = a.getString(R.string.auftraege_datei_keine_app, an.name) +
            if (s.gespeichert) " " + a.getString(R.string.auftraege_datei_liegt_in_downloads) else ""
        AlertDialog.Builder(a).setMessage(satz)
            .setPositiveButton(R.string.auftraege_datei_teilen) { _, _ -> ziel.teilen(s.datei, s.mime) }
            .setNegativeButton(R.string.auftraege_datei_schliessen, null)
            .show()
    }

    /** The phone: the app's cache, its file provider, Android's viewers, Downloads and the share sheet. */
    class Telefon(private val ctx: Context) : Ziel {

        override fun ablegen(name: String, bytes: ByteArray): File? = runCatching {
            File(File(ctx.cacheDir, ORDNER).apply { mkdirs() }, name).apply { writeBytes(bytes) }
        }.getOrNull()

        private fun uri(f: File) = FileProvider.getUriForFile(ctx, ctx.packageName + AUTHORITY, f)

        override fun ansehen(f: File, mime: String): Boolean = try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(f), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        } catch (ignored: ActivityNotFoundException) {
            false
        }

        /** A copy in Downloads, Android 10 and later (no storage permission); before that, none. */
        override fun speichern(f: File, mime: String): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
            val cr = ctx.contentResolver
            val werte = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val ziel = runCatching { cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, werte) }.getOrNull() ?: return false
            val ok = runCatching { cr.openOutputStream(ziel)?.use { out -> f.inputStream().use { it.copyTo(out) } } != null }.getOrDefault(false)
            if (!ok) {
                runCatching { cr.delete(ziel, null, null) }
                return false
            }
            return runCatching { cr.update(ziel, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0 }.getOrDefault(false)
        }

        fun teilen(f: File, mime: String) {
            val senden = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(senden, ctx.getString(R.string.auftraege_datei_teilen)))
        }
    }

    private const val ORDNER = "anhang"
    private const val AUTHORITY = ".dateien"
    private const val TEXT_PLAIN = "text/plain"
    private const val OKTETTE = "application/octet-stream"
    private const val NICHT_DA = 404
    private const val MAX_NAME = 120
    private val TEXT_TYPEN = setOf("application/yaml", "application/x-yaml", "application/json", "application/xml", "application/toml")
    private val TEXT_ENDUNGEN = listOf(".yaml", ".yml", ".txt", ".json", ".md", ".log", ".csv", ".toml", ".conf", ".ini")

    private fun basis(typ: String) = typ.substringBefore(';').trim().lowercase()
}
