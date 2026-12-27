package cloud.dopp.homes.archiv

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A Facebook or LinkedIn export for the person's archive (owner, 2026-11-11;
 * its messages 2026-12-25), told by its structure, never read further. A ZIP
 * by its entries' names: Facebook's friends list
 * (`connections/friends/your_friends.json`, 2024;
 * `friends_and_followers/friends.json`, 2022; `friends/friends.json` before)
 * and threads (`messages/…/message_1.json`), LinkedIn's `Connections.csv` and
 * `messages.csv`; a single file by its first bytes. Only those entries and the
 * one with the person's own name go on, no picture and nothing else: the
 * archive reads them (archiv `sozial.go`), the app and Homes never do.
 */
object Export {

    /** The two exports, as their name in the archive's inbox and the file's ending. */
    enum class Art(val wire: String, val endung: String) { FACEBOOK("facebook", "json"), LINKEDIN("linkedin", "csv") }

    sealed class Erkannt {
        /** An export of [art] with the friends ([leute]) or messages ([post]); [eintraege] of the ZIP that go, none: the file is it. */
        data class Ja(val art: Art, val eintraege: List<String>, val leute: Boolean = true, val post: Boolean = false) : Erkannt() {
            val endung get() = if (eintraege.isEmpty()) art.endung else "zip"
        }

        /** Facebook's export in its HTML format: the archive reads only JSON. */
        object FacebookHtml : Erkannt()

        /** Anything else. */
        object Fremd : Erkannt()
    }

    private val FREUNDE = listOf("connections/friends/your_friends.", "friends_and_followers/friends.", "friends/friends.", "friends/your_friends.")
    private const val KOPF = 64 * 1024

    /** Is [eintrag] (a ZIP entry's name) Facebook's friends list as [endung]? */
    private fun freunde(eintrag: String, endung: String): Boolean {
        val n = eintrag.lowercase(Locale.ROOT)
        return FREUNDE.any { n == it + endung || n.endsWith("/$it$endung") }
    }

    fun erkennen(datei: File): Erkannt {
        val namen = runCatching { ZipFile(datei).use { z -> z.entries().toList().map { it.name } } }.getOrNull()
            ?: return einzeln(datei)
        return ausZip(namen, Art.FACEBOOK, { freunde(it, "json") }, { FADEN.containsMatchIn(it) }, { it.endsWith("profile_information/profile_information.json") })
            ?: ausZip(namen, Art.LINKEDIN, { heisst(it, "Connections.csv") }, { heisst(it, "messages.csv") }, { heisst(it, "Profile.csv") })
            ?: if (namen.any { freunde(it, "html") || it.endsWith("/message_1.html") }) Erkannt.FacebookHtml else Erkannt.Fremd
    }

    private val FADEN = Regex("(^|/)messages/[^/]+/[^/]+/message_\\d+\\.json$")

    private fun heisst(eintrag: String, name: String) = eintrag.substringAfterLast('/').equals(name, ignoreCase = true)

    private fun ausZip(namen: List<String>, art: Art, leute: (String) -> Boolean, post: (String) -> Boolean, ich: (String) -> Boolean): Erkannt.Ja? {
        val l = namen.filter(leute)
        val p = namen.filter(post)
        return if (l.isEmpty() && p.isEmpty()) null else Erkannt.Ja(art, l + p + namen.filter(ich), l.isNotEmpty(), p.isNotEmpty())
    }

    /** A single file: Facebook's friends JSON, or a CSV with one of LinkedIn's headers in its first lines. */
    private fun einzeln(datei: File): Erkannt {
        val kopf = runCatching { datei.inputStream().use { it.readNBytesCompat(KOPF) } }.getOrNull() ?: return Erkannt.Fremd
        val text = String(kopf, Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        return when {
            text.startsWith("{") && (text.contains("\"friends_v2\"") || text.contains("\"friends\"")) -> Erkannt.Ja(Art.FACEBOOK, emptyList())
            text.lineSequence().take(KOPFZEILEN).any { it.contains("First Name") && it.contains("Last Name") } -> Erkannt.Ja(Art.LINKEDIN, emptyList())
            text.startsWith("CONVERSATION ID,") -> Erkannt.Ja(Art.LINKEDIN, emptyList(), leute = false, post = true)
            else -> Erkannt.Fremd
        }
    }

    private const val KOPFZEILEN = 20

    /** What of [datei] goes to the archive, written to [aus]: the file itself, or a ZIP of [ja]'s entries. */
    fun packen(datei: File, ja: Erkannt.Ja, aus: OutputStream) {
        if (ja.eintraege.isEmpty()) return datei.inputStream().use { it.copyTo(aus) }.let {}
        ZipFile(datei).use { ein ->
            val z = ZipOutputStream(aus)
            ja.eintraege.distinct().forEach { name ->
                z.putNextEntry(ZipEntry(name))
                ein.getInputStream(ein.getEntry(name)).use { it.copyTo(z) }
                z.closeEntry()
            }
            z.finish()
        }
    }

    private fun InputStream.readNBytesCompat(n: Int): ByteArray {
        val b = ByteArray(n)
        var da = 0
        while (da < n) {
            val r = read(b, da, n - da)
            if (r < 0) break
            da += r
        }
        return b.copyOf(da)
    }
}
