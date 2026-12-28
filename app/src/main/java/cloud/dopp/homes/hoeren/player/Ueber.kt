package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.UeberJson
import cloud.dopp.homes.einrichtung.Abschnitte
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Whom one asks about: a band and an author by the name, a station by its address in the house's list. */
enum class Wer { BAND, AUTOR, SENDER }

/** A few sentences on who that is (owner 2026-12-28), [von] where they stand, [link] the page there. */
data class Ueber(val text: String, val von: String, val link: String?) {
    /** As one text with its source, where there is nothing to unfold. */
    val ganz: String get() = "$text\n\n$von"

    companion object {
        private const val ORDNER = "ueber"
        private const val GILT = 30L * 24 * 60 * 60 * 1000
        private const val NICHTS = 3L * 24 * 60 * 60 * 1000

        /** Shorter ones stand whole: there is no more to read. */
        private const val KURZ = 130
        private const val ZEILEN = 3

        private fun ordner(ctx: Context) = File(ctx.cacheDir, ORDNER)

        private fun datei(ctx: Context, wer: Wer, name: String) =
            File(ordner(ctx), MessageDigest.getInstance("SHA-256").digest("$wer:$name".toByteArray()).joinToString("") { "%02x".format(it) })

        fun aus(o: JSONObject): Ueber? = HomesHttp.text(o, UeberJson.TEXT)?.let { Ueber(it, HomesHttp.text(o, UeberJson.VON).orEmpty(), HomesHttp.text(o, UeberJson.LINK)) }

        /** What the phone knows already; it stands without a net too. */
        fun gemerkt(ctx: Context, wer: Wer, name: String): Ueber? = try {
            datei(ctx, wer, name).takeIf(File::exists)?.let { aus(JSONObject(it.readText())) }
        } catch (ignored: IOException) {
            null
        } catch (ignored: JSONException) {
            null
        }

        /** Asks Homes unless the phone knows it since not too long; whether something else is to be shown now. Blocking. */
        fun holen(ctx: Context, wer: Wer, name: String): Boolean {
            val vorher = gemerkt(ctx, wer, name)
            val f = datei(ctx, wer, name)
            if (name.isBlank() || System.currentTimeMillis() - f.lastModified() < if (vorher == null) NICHTS else GILT) return false
            val o = (HoerenClient.fuer(ctx)?.ueber(wer, name) as? Antwort.Ok)?.wert ?: return false
            merken(ctx, wer, name, o)
            return gemerkt(ctx, wer, name) != vorher
        }

        fun merken(ctx: Context, wer: Wer, name: String, o: JSONObject) = try {
            ordner(ctx).mkdirs()
            datei(ctx, wer, name).writeText(o.toString())
        } catch (ignored: IOException) {
            // no room: asked again the next time
        }

        fun vergessen(ctx: Context) = ordner(ctx).deleteRecursively()

        /** Draws [u] in an item_ueber: its beginning; a tap unfolds it, then the last line leads to the source. */
        fun zeigen(v: View, u: Ueber) {
            val text = v.findViewById<TextView>(R.id.ueber_text)
            val mehr = v.findViewById<TextView>(R.id.ueber_mehr)
            if (text.text != u.text) v.isActivated = u.text.length <= KURZ
            text.text = u.text
            fun stellen() {
                text.maxLines = if (v.isActivated) Int.MAX_VALUE else ZEILEN
                mehr.text = if (v.isActivated) u.von else v.context.getString(R.string.ueber_mehr)
                mehr.isVisible = !v.isActivated || u.von.isNotEmpty()
            }
            fun klappen() {
                v.isActivated = !v.isActivated
                stellen()
            }
            stellen()
            v.setOnClickListener { klappen() }
            mehr.setOnClickListener { if (!v.isActivated) klappen() else u.link?.let { Abschnitte.oeffnen(v.context, it.toUri()) } }
        }
    }
}
