package cloud.dopp.homes.auftraege

import android.app.Activity
import android.app.Dialog
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * An attachment shown as the board holds it (laib ADR 0038 §4): a photo or a screenshot as a picture, an SVG (a
 * Mermaid diagram the Werkstatt drew) drawn by Android's WebView from the bytes alone — no script, no file, no
 * network: the app loads nothing from elsewhere. A tap opens it full-screen, to zoom with two fingers.
 */
object Bild {

    /** Is [typ] (or the [name]'s ending) a picture the screen draws? */
    fun istBild(typ: String, name: String): Boolean = istSvg(typ, name) || typ.startsWith(BILD_TYP) ||
        BILDENDUNGEN.any { name.endsWith(it, ignoreCase = true) }

    private fun istSvg(typ: String, name: String): Boolean = typ.startsWith(SVG) || name.endsWith(".svg", ignoreCase = true)

    /** The picture of [d], [hoehe] px at most, for the thread. */
    fun ansicht(a: Activity, d: Datei, name: String, hoehe: Int): android.view.View {
        if (istSvg(d.typ, name)) {
            val web = offlineWeb(a).apply { loadDataWithBaseURL(null, seite(d, SVG, false), TEXT_HTML, UTF8, null) }
            return Deckel(a).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hoehe)
                addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(d.bytes, 0, d.bytes.size, opts)
        var probe = 1
        while (opts.outHeight / probe > hoehe * 2 || opts.outWidth / probe > MAX_BREITE) probe *= 2
        val bmp = BitmapFactory.decodeByteArray(d.bytes, 0, d.bytes.size, BitmapFactory.Options().apply { inSampleSize = probe })
        return ImageView(a).apply {
            adjustViewBounds = true
            maxHeight = hoehe
            scaleType = ImageView.ScaleType.FIT_START
            setImageBitmap(bmp)
            contentDescription = name
        }
    }

    /** [d] full-screen, zoomable; a tap on the back gesture closes it. */
    fun gross(a: Activity, d: Datei, name: String) {
        val typ = if (istSvg(d.typ, name)) SVG else d.typ.ifBlank { BILD_TYP + "png" }
        val web = offlineWeb(a).apply {
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            loadDataWithBaseURL(null, seite(d, typ, true), TEXT_HTML, UTF8, null)
            contentDescription = name
        }
        Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            setContentView(web)
            setOnDismissListener { web.destroy() }
            show()
        }
    }

    /** A WebView that draws only what it is given: no script, no file, no content, no network. */
    private fun offlineWeb(a: Activity) = WebView(a).apply {
        settings.javaScriptEnabled = false
        settings.blockNetworkLoads = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        setBackgroundColor(android.graphics.Color.WHITE)
    }

    private fun seite(d: Datei, typ: String, gross: Boolean): String {
        val b64 = Base64.encodeToString(d.bytes, Base64.NO_WRAP)
        val stil = if (gross) "max-width:100%" else "width:100%;height:100%;object-fit:contain"
        return "<html><body style=\"margin:0;background:#fff\"><img style=\"$stil\" src=\"data:$typ;base64,$b64\"></body></html>"
    }

    /** Over the thread's small SVG: a tap goes to the row (full-screen), not into the WebView. */
    private class Deckel(ctx: android.content.Context) : FrameLayout(ctx) {
        override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = true
    }

    private const val BILD_TYP = "image/"
    private const val SVG = "image/svg+xml"
    private const val TEXT_HTML = "text/html"
    private const val UTF8 = "utf-8"
    private const val MAX_BREITE = 2048
    private val BILDENDUNGEN = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif")
}
