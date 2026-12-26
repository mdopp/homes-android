package cloud.dopp.homes.hoeren.musik

import android.content.Context
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.hoeren.player.Kapitel
import java.io.File
import java.io.IOException

/** What the player shows of a song beside its name: its loudness over the length ([welle]) and its words ([zeilen]; [text] when they have no times). */
class Dazu(val lied: String, val welle: List<Int> = emptyList(), val zeilen: List<Kapitel> = emptyList(), val text: String = "") {
    companion object {
        private const val ORDNER = "wellen"

        private fun ordner(ctx: Context) = File(ctx.cacheDir, ORDNER)

        /** A song's wave, kept on the phone once seen: it stands without a net too. None where it could not be had. Blocking. */
        fun welle(ctx: Context, lied: String): List<Int> = try {
            val f = File(ordner(ctx).apply { mkdirs() }, lied)
            if (!f.exists()) (MusikClient.fuer(ctx)?.welle(lied) as? Antwort.Ok)?.wert?.let { w -> f.writeBytes(ByteArray(w.size) { w[it].toByte() }) }
            if (f.exists()) f.readBytes().map { it.toInt() } else emptyList()
        } catch (ignored: IOException) {
            emptyList()
        }

        /** Blocking. */
        fun holen(ctx: Context, lied: String): Dazu {
            val welle = welle(ctx, lied)
            val zeilen = (MusikClient.fuer(ctx)?.text(lied) as? Antwort.Ok)?.wert.orEmpty()
            return aus(lied, welle, zeilen)
        }

        /** [zeilen]: a line and when it is sung. */
        fun aus(lied: String, welle: List<Int>, zeilen: List<Pair<Double?, String>>): Dazu {
            val mitZeit = zeilen.isNotEmpty() && zeilen.all { it.first != null }
            return Dazu(lied, welle, if (mitZeit) zeilen.map { Kapitel(it.first!!, it.second) } else emptyList(), if (mitZeit) "" else zeilen.joinToString("\n") { it.second })
        }

        fun vergessen(ctx: Context) = ordner(ctx).deleteRecursively()
    }
}
