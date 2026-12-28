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

/**
 * A few sentences on who that is (owner 2026-12-28), [von] where they stand, [link] the page there. The phone keeps them for
 * good and has them at once; those older than three days are asked for anew beside that („Dann ist immer sofort etwas da“).
 */
data class Ueber(val text: String, val von: String, val link: String?) {
    companion object {
        private const val ORDNER = "ueber"
        private const val TAG = 24L * 60 * 60 * 1000
        private const val GILT = 3 * TAG
        private const val NICHTS = TAG

        /** Shorter ones stand whole: there is no more to read. */
        private const val KURZ = 130
        private const val ZEILEN = 3

        private fun ordner(ctx: Context) = File(ctx.filesDir, ORDNER) // not the cache: it belongs to what was loaded for on the way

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
            if (vorher != null && aus(o) == null) f.setLastModified(System.currentTimeMillis()) else merken(ctx, wer, name, o)
            return gemerkt(ctx, wer, name) != vorher
        }

        fun merken(ctx: Context, wer: Wer, name: String, o: JSONObject) = try {
            ordner(ctx).mkdirs()
            datei(ctx, wer, name).writeText(o.toString())
        } catch (ignored: IOException) {
            // no room: asked again the next time
        }

        fun vergessen(ctx: Context) = ordner(ctx).deleteRecursively()

        /** Draws [u] in an item_ueber: its beginning, which a tap unfolds, and always the way to the source. */
        fun zeigen(v: View, u: Ueber) {
            val text = v.findViewById<TextView>(R.id.ueber_text)
            val mehr = v.findViewById<TextView>(R.id.ueber_mehr)
            if (text.text != u.text) v.isActivated = u.text.length <= KURZ
            text.text = u.text
            fun stellen() {
                text.maxLines = if (v.isActivated) Int.MAX_VALUE else ZEILEN
                mehr.isVisible = !v.isActivated
            }
            fun klappen() {
                v.isActivated = !v.isActivated
                stellen()
            }
            stellen()
            v.setOnClickListener { klappen() }
            mehr.setOnClickListener { klappen() }
            quelle(v.findViewById(R.id.ueber_quelle), u)
        }

        /** The line that names where it stands and leads there; without a page only its name. */
        fun quelle(v: TextView, u: Ueber?) {
            v.isVisible = !u?.von.isNullOrEmpty()
            v.text = u?.von
            val seite = u?.link?.toUri()
            v.setCompoundDrawablesRelativeWithIntrinsicBounds(if (seite == null) 0 else R.drawable.ic_webseite, 0, 0, 0)
            v.setOnClickListener(seite?.let { s -> View.OnClickListener { Abschnitte.oeffnen(v.context, s) } })
            v.isClickable = seite != null
        }
    }
}
