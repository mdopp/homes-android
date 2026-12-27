package cloud.dopp.homes.hoeren

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import androidx.annotation.StringRes
import cloud.dopp.homes.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream

/**
 * What was heard in YouTube Music, out of Google's export (owner 2026-12-25: „Mach erst den YouTube verlauf“): read on the
 * phone, each song once with its channel, how often and when last. Other videos and the file itself stay here.
 */
object Verlauf {
    private const val MUSIK = "YouTube Music"
    private const val ZIP = 0x504b0304
    private val WEBSEITE = Regex("(verlauf|history)[^/]*\\.html$", RegexOption.IGNORE_CASE)

    sealed interface Fund {
        class Lieder(val lieder: JSONArray) : Fund
        class Nichts(@StringRes val warum: Int) : Fund
    }

    private class Lied(var mal: Int, var zuletzt: Long)

    /** Blocking. */
    fun lesen(ctx: Context, uri: Uri): Fund = try {
        ctx.contentResolver.openInputStream(uri)?.buffered()?.use(::lesen) ?: Fund.Nichts(R.string.verlauf_kaputt)
    } catch (ignored: IOException) {
        Fund.Nichts(R.string.verlauf_kaputt)
    } catch (ignored: SecurityException) {
        Fund.Nichts(R.string.verlauf_kaputt)
    }

    @Throws(IOException::class)
    internal fun lesen(ein: BufferedInputStream): Fund {
        ein.mark(4)
        val zip = (0 until 4).fold(0) { a, _ -> (a shl 8) or (ein.read() and 0xff) } == ZIP
        ein.reset()
        val je = LinkedHashMap<Pair<String, String>, Lied>()
        var webseite = false
        if (zip) {
            val z = ZipInputStream(ein)
            generateSequence { z.nextEntry }.map { it.name }.forEach { name ->
                webseite = webseite || WEBSEITE.containsMatchIn(name)
                if (name.endsWith(".json", ignoreCase = true) && name.contains("youtube", ignoreCase = true)) zaehlen(z, je)
            }
        } else {
            zaehlen(ein, je)
        }
        if (je.isEmpty()) return Fund.Nichts(if (webseite) R.string.verlauf_webseite else R.string.verlauf_leer)
        return Fund.Lieder(JSONArray(je.map { (was, l) -> JSONObject().put("Titel", was.first).put("Kanal", was.second).put("Mal", l.mal).put("Zuletzt", l.zuletzt) }))
    }

    /** One of the export's lists; what is none is passed over. [ein] stays open. */
    private fun zaehlen(ein: InputStream, je: MutableMap<Pair<String, String>, Lied>) {
        try {
            val r = JsonReader(ein.reader())
            if (r.peek() != JsonToken.BEGIN_ARRAY) return
            r.beginArray()
            while (r.hasNext()) if (r.peek() == JsonToken.BEGIN_OBJECT) eintrag(r, je) else r.skipValue()
        } catch (ignored: IllegalStateException) {
            return // not the shape of a history
        } catch (ignored: android.util.MalformedJsonException) {
            return
        }
    }

    private fun eintrag(r: JsonReader, je: MutableMap<Pair<String, String>, Lied>) {
        var kopf = ""
        var titel = ""
        var kanal = ""
        var zeit = 0L
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "header" -> kopf = r.wort()
                "title" -> titel = r.wort()
                "time" -> zeit = sekunden(r.wort())
                "subtitles" -> kanal = r.kanal()
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (kopf != MUSIK || titel.isEmpty() || kanal.isEmpty()) return
        val l = je.getOrPut(titel to kanal) { Lied(0, 0) }
        l.mal++
        l.zuletzt = maxOf(l.zuletzt, zeit)
    }

    private fun JsonReader.wort(): String = if (peek() == JsonToken.STRING) nextString() else "".also { skipValue() }

    /** The first subtitle's name. */
    private fun JsonReader.kanal(): String {
        var name = ""
        if (peek() != JsonToken.BEGIN_ARRAY) return name.also { skipValue() }
        beginArray()
        while (hasNext()) {
            beginObject()
            while (hasNext()) if (nextName() == "name" && name.isEmpty()) name = wort() else skipValue()
            endObject()
        }
        endArray()
        return name
    }

    /** „2026-05-01T10:11:12.123Z“ in seconds; 0: no time. */
    private fun sekunden(zeit: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(zeit)?.time?.div(1000) ?: 0
    } catch (ignored: ParseException) {
        0
    }
}
