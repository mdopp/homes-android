package cloud.dopp.homes.seite

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

/**
 * Reads a shared web page on the phone (Teilen → Homes, owner 2026-12-08): an off-screen WebView — the phone's own
 * browser engine, with its cookies, so a site that turns the box away (mobile.de's 403) lets it through — loads the
 * page into [wurzel], invisible, and `assets/seite_lesen.js` reads it once it has settled. A page with too little
 * text is photographed whole instead; a page refused (an HTTP error, a bot check), broken, or not loaded within
 * 25 s ([LADEN_MS]) leaves only its link. [fertig] is called once, on the main thread. Says each step through [schritt].
 */
class SeitenLeser(private val a: Activity, private val wurzel: ViewGroup) {

    /** The step it is on, for the sheet's line. */
    enum class Schritt { LAEDT, LIEST, FOTO }

    var schritt: (Schritt) -> Unit = {}
    private var web: WebView? = null
    private val uhr = Handler(Looper.getMainLooper())
    private var url = ""
    private var fertig: ((Gelesen) -> Unit)? = null
    private var status = 0
    private var kaputt = false
    private var zeitUm = false
    private var versuche = 0
    private val lies = Runnable { lesen() }
    private val zeit = Runnable {
        zeitUm = true
        lesen()
    }
    private val schluss = Runnable { sagen(Gelesen.NurLink(url, true)) }

    /** The browser's own User-Agent, for the pictures' requests ([Bilder]). */
    val userAgent: String get() = web?.settings?.userAgentString.orEmpty()

    @SuppressLint("SetJavaScriptEnabled")
    fun lesen(adresse: String, fertig: (Gelesen) -> Unit) {
        url = adresse
        this.fertig = fertig
        runCatching { WebView.enableSlowWholeDocumentDraw() } // the whole page in a picture; only before the first WebView
        val w = runCatching { WebView(a) }.getOrNull() ?: return sagen(Gelesen.NurLink(url, false))
        web = w
        w.alpha = 0f
        wurzel.addView(w, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = Client()
        schritt(Schritt.LAEDT)
        uhr.postDelayed(zeit, LADEN_MS)
        uhr.postDelayed(schluss, ENDE_MS)
        w.loadUrl(adresse)
    }

    /** Stops everything; the WebView goes. Call it when the screen goes. */
    fun ende() {
        fertig = null
        uhr.removeCallbacksAndMessages(null)
        web?.let {
            wurzel.removeView(it)
            it.stopLoading()
            it.destroy()
        }
        web = null
    }

    private inner class Client : WebViewClient() {
        override fun onPageStarted(view: WebView, adresse: String, bild: Bitmap?) {
            status = 0
            kaputt = false
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) status = response.statusCode
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) kaputt = true
        }

        /** Within the WebView, only the web: an app's link (intent:, market:) is not followed. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.url.scheme !in setOf("http", "https")

        /** A page that settles: read it [RUHE_MS] after its last load (a bot check reloads it). */
        override fun onPageFinished(view: WebView, adresse: String) {
            if (fertig == null || zeitUm) return
            uhr.removeCallbacks(lies)
            uhr.postDelayed(lies, RUHE_MS)
        }
    }

    private fun lesen() {
        val w = web ?: return
        if (fertig == null) return
        if (kaputt || status >= HTTP_FEHLER) return sagen(Gelesen.NurLink(url, false))
        schritt(Schritt.LIEST)
        val skript = a.assets.open(SKRIPT).bufferedReader().use { it.readText() }
        w.evaluateJavascript(skript) { json -> gelesen(Seite.aus(json, url)) }
    }

    private fun gelesen(seite: Seite?) {
        if (fertig == null) return
        when {
            seite != null && !seite.duenn -> sagen(Gelesen.Text(seite))
            seite?.gesperrt == true -> sagen(Gelesen.NurLink(url, false))
            !zeitUm && ++versuche < VERSUCHE -> uhr.postDelayed(lies, RUHE_MS) // still drawing: once more
            else -> foto(seite?.titel)
        }
    }

    /** The whole page in one picture: the WebView as tall as its page (at most [MAX_FOTO]), drawn, as JPEG. */
    private fun foto(titel: String?) {
        val w = web ?: return
        schritt(Schritt.FOTO)
        uhr.removeCallbacks(zeit)
        val hoch = (w.contentHeight * a.resources.displayMetrics.density).toInt().coerceIn(w.height.coerceAtLeast(1), MAX_FOTO)
        w.layoutParams = w.layoutParams.apply { height = hoch }
        uhr.postDelayed({ zeichnen(w, titel) }, FOTO_MS)
    }

    private fun zeichnen(w: WebView, titel: String?) {
        if (fertig == null) return
        val mass = (BREITE.toFloat() / w.width.coerceAtLeast(1)).coerceAtMost(1f)
        val bild = runCatching {
            createBitmap((w.width * mass).toInt().coerceAtLeast(1), (w.height * mass).toInt().coerceAtLeast(1)).also {
                val c = Canvas(it)
                c.scale(mass, mass)
                w.draw(c)
            }
        }.getOrNull()
        thread(name = "seite-foto") {
            val jpeg = bild?.takeUnless { leer(it) }?.let { b ->
                ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, JPEG_GUETE, it) }.toByteArray()
            }
            bild?.recycle()
            a.runOnUiThread { sagen(if (jpeg != null) Gelesen.Foto(url, titel?.ifBlank { null }, jpeg) else Gelesen.NurLink(url, zeitUm)) }
        }
    }

    private fun sagen(g: Gelesen) {
        val f = fertig ?: return
        fertig = null
        uhr.removeCallbacksAndMessages(null)
        f(g)
    }

    companion object {
        private const val SKRIPT = "seite_lesen.js"
        private const val LADEN_MS = 25_000L
        private const val ENDE_MS = 40_000L
        private const val RUHE_MS = 1_500L
        private const val FOTO_MS = 800L
        private const val VERSUCHE = 3
        private const val HTTP_FEHLER = 400
        private const val MAX_FOTO = 12_000
        private const val BREITE = 720
        private const val JPEG_GUETE = 80
        private const val PROBEN = 12

        /** A picture of one colour only (a WebView that drew nothing) is no picture. */
        fun leer(b: Bitmap): Boolean {
            val erste = b[0, 0]
            for (i in 0 until PROBEN) {
                for (j in 0 until PROBEN) {
                    if (b[i * (b.width - 1) / (PROBEN - 1), j * (b.height - 1) / (PROBEN - 1)] != erste) return false
                }
            }
            return true
        }
    }
}
