package cloud.dopp.homes.hoeren.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.Id3Decoder
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** A chapter and where it begins, in seconds over the whole piece (owner 2026-12-24: „Und die Kapitel überhaupt“). */
data class Kapitel(val start: Double, val titel: String) {
    fun json(): JSONObject = JSONObject().put(START, start).put(TITEL, titel)

    @OptIn(UnstableApi::class)
    companion object {
        const val START = "start"
        const val TITEL = "titel"
        private const val KOPF = 10
        private const val GRENZE = 16L shl 20
        private const val TEXT = 300
        private const val HOECHSTENS = 500

        /** Within so many seconds after its begin „zurück“ goes to the chapter before. */
        private const val ANFANG = 3.0

        private const val MARKEN = 3
        private val MARKE = Regex("""^\W*(?:\d{1,2}\.\s+)?\W*((?:\d{1,2}:)?\d{1,2}:\d{2})(?!:?\d)(?!\s*Uhr)[\s)\]|:–—-]*(\S.*)$""")

        /** „Rate mal (05:18)“, as the WDR writes them; who made it may stand behind. */
        private val HINTEN = Regex("""^[\s•*–-]*(\S.*?)\s*[(\[]((?:\d{1,2}:)?\d{1,2}:\d{2})[)\]][.\s]*(?:[Vv]on .{1,80})?$""")

        /** So long before the first mark there is a chapter of its own. */
        private const val LANGER_ANFANG = 60.0

        fun aus(o: JSONObject) = Kapitel(o.optDouble(START, 0.0), o.optString(TITEL))

        /** The one [wo] is in; -1 before the first or without any. */
        fun jetzt(ks: List<Kapitel>, wo: Double): Int = ks.indexOfLast { it.start <= wo + 0.5 }

        /** Where a jump from [wo] goes; null when there is no further chapter. */
        fun ziel(ks: List<Kapitel>, wo: Double, vor: Boolean): Double? {
            val i = jetzt(ks, wo)
            if (vor) return ks.getOrNull(i + 1)?.start
            return if (i > 0 && wo - ks[i].start < ANFANG) ks[i - 1].start else ks.getOrNull(i)?.start ?: 0.0
        }

        /** Where the chapter that [wo] is in ends, the last one with the piece ([dauer]); null without chapters. */
        fun ende(ks: List<Kapitel>, wo: Double, dauer: Double): Double? = if (ks.isEmpty()) null else ks.getOrNull(jetzt(ks, wo) + 1)?.start ?: dauer

        /**
         * An episode's chapters: those in its sound file, else the list its feed names, else the
         * time marks in its words. Empty when it has none. Blocking.
         * A book's come from Homes with its files.
         */
        @Throws(IOException::class)
        fun holen(ctx: Context, s: Stueck): List<Kapitel> {
            val speicher = Speicher.von(ctx)
            val ton = s.teile.first()
            val laenge = laenge(speicher.bytes(ton.uri, KOPF.toLong(), ton.key))
            val drin = if (laenge in 1..GRENZE) ausId3(speicher.bytes(ton.uri, laenge, ton.key)) else emptyList()
            return drin.ifEmpty { s.kapitelVon?.let { ausListe(speicher.bytes(it, GRENZE).toString(Charsets.UTF_8)) }.orEmpty() }.ifEmpty { s.marken }
        }

        /** How long the ID3 tag at the file's begin is, with its head; 0 without one. */
        private fun laenge(kopf: ByteArray): Long =
            if (kopf.size < KOPF || kopf.toString(Charsets.ISO_8859_1).take(3) != "ID3") 0 else kopf.drop(6).fold(0L) { n, b -> (n shl 7) or (b.toLong() and 0x7f) } + KOPF

        fun ausId3(b: ByteArray): List<Kapitel> {
            val m = Id3Decoder().decode(b, b.size) ?: return emptyList()
            return ordnen(
                (0 until m.length()).mapNotNull { m.get(it) as? ChapterFrame }.map { c ->
                    val worte = (0 until c.subFrameCount).mapNotNull { c.getSubFrame(it) as? TextInformationFrame }
                    Kapitel(c.startTimeMs / 1000.0, worte.firstOrNull { it.id == "TIT2" }?.values?.firstOrNull().orEmpty())
                },
            )
        }

        /** The JSON a feed's `podcast:chapters` names. */
        fun ausListe(json: String): List<Kapitel> = try {
            ordnen(JSONObject(json).optJSONArray("chapters").objekte().filter { it.optBoolean("toc", true) }.map { Kapitel(it.optDouble("startTime", 0.0), it.optString("title")) })
        } catch (ignored: JSONException) {
            emptyList()
        }

        /**
         * The time marks publishers write into an episode's words, one a line („(12:30) Thema“, „1:02:03 - Thema“, „Thema (12:30)“): of
         * Germany's 150 most heard podcasts one in six does (2026-12-24). Three at least, in their order and within [dauer].
         */
        fun ausText(text: String, dauer: Double): List<Kapitel> {
            val ks = text.lineSequence().mapNotNull(::marke).toList()
            val stimmt = ks.size >= MARKEN && ks.zipWithNext().all { (a, b) -> a.start < b.start } && (dauer == 0.0 || ks.last().start < dauer)
            return if (stimmt) ordnen(if (ks.first().start >= LANGER_ANFANG) ks + Kapitel(0.0, "Anfang") else ks) else emptyList()
        }

        private fun marke(z: String): Kapitel? = MARKE.find(z)?.let { Kapitel(Feed.dauer(it.groupValues[1]), it.groupValues[2]) }
            ?: HINTEN.find(z.trim())?.let { Kapitel(Feed.dauer(it.groupValues[2]), it.groupValues[1]) }

        /** By their begin and with a name; a single one is none. */
        private fun ordnen(ks: List<Kapitel>): List<Kapitel> =
            ks.filter { it.titel.isNotBlank() && it.start >= 0 }.map { it.copy(titel = it.titel.trim().take(TEXT)) }.distinctBy { it.start }.sortedBy { it.start }.take(HOECHSTENS).takeIf { it.size > 1 }.orEmpty()
    }
}
