package cloud.dopp.homes.ui

import android.app.Activity
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.Bild
import cloud.dopp.homes.auftraege.Datei
import cloud.dopp.homes.data.ApiClient
import kotlin.concurrent.thread

/**
 * A robot vacuum's map in its sheet (owner 2026-12-16: „In der App gibt es keine Karte? Also für Robert“): Homes'
 * picture of it (`/napi/geraet/karte`, SVG for an Ecovacs, PNG allowed) inline, full width. It is drawn by [Bild], as
 * the Aufträge draw a picture: an SVG by Android's WebView from the bytes alone (no script, no file, no network), a
 * PNG as a bitmap; the app carries no SVG library and needs none. A tap opens it full-screen, to zoom with two fingers.
 *
 * [ansicht] stays the same view across the sheet's redraws, so a picture is not drawn again for nothing. [fuer] loads
 * the picture once for a [stand] (the `v` of Homes' path: a new picture, a new value) and again only when it changes.
 * While the first one loads „Karte wird geladen …“; failed, a sentence and the map on Homes (an older picture stays);
 * without a map, Homes' „noch keine Karte“.
 */
internal class SaugerKarte(
    private val activity: Activity,
    private val ctx: Context,
    private val holen: (entityId: String, stand: String) -> ApiClient.Karte,
    private val aufHomes: () -> Unit,
) {
    val ansicht = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    /** The stand shown or loading; null when none is (none yet, or the last one failed: the next look tries again). */
    private var stand: String? = null
    private var bild: View? = null

    /** The map of [entityId] (its sheet's [name]) at [neu]; null: it has none. */
    fun fuer(entityId: String, name: String, neu: String?) {
        if (neu == null) {
            stand = null
            bild = null
            zeigen(ctx.getString(R.string.sauger_keine_karte, name))
            return
        }
        if (neu == stand) return
        stand = neu
        if (bild == null) zeigen(ctx.getString(R.string.sauger_karte_laedt))
        thread {
            val k = runCatching { holen(entityId, neu) }.getOrDefault(ApiClient.Karte.Fehlt)
            activity.runOnUiThread { if (stand == neu) geholt(k, name) }
        }
    }

    private fun geholt(k: ApiClient.Karte, name: String) {
        when (k) {
            is ApiClient.Karte.Bild -> {
                val d = Datei(k.bytes, k.typ)
                val breite = ctx.resources.displayMetrics.widthPixels - 2 * ctx.resources.getDimensionPixelSize(R.dimen.space_lg)
                bild = Bild.ansicht(activity, d, name, breite, ctx.resources.displayMetrics.heightPixels * 2 / 3).apply {
                    contentDescription = ctx.getString(R.string.sauger_karte_von, name)
                    setOnClickListener { Bild.gross(activity, d, ctx.getString(R.string.sauger_karte_von, name)) }
                }
                zeigen(null)
            }
            ApiClient.Karte.Keine -> {
                bild = null
                zeigen(ctx.getString(R.string.sauger_keine_karte, name))
            }
            ApiClient.Karte.Fehlt -> {
                stand = null
                zeigen(ctx.getString(R.string.sauger_karte_fehlt), homes = true)
            }
        }
    }

    /** The picture if there is one, then [satz]; [homes]: the way to the map on Homes. */
    private fun zeigen(satz: String?, homes: Boolean = false) {
        ansicht.removeAllViews()
        bild?.let { ansicht.addView(it) }
        satz?.let { ansicht.addView(TextView(ctx, null, 0, R.style.Text_Homes_Body).apply { text = it }) }
        if (homes) {
            ansicht.addView(
                Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0).apply {
                    text = ctx.getString(R.string.sauger_karte)
                    setOnClickListener { aufHomes() }
                },
            )
        }
    }
}
