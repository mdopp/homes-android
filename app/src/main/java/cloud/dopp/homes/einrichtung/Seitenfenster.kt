package cloud.dopp.homes.einrichtung

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import androidx.browser.trusted.TrustedWebActivityIntentBuilder
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.verbindung.Zustand

/**
 * Homes' pages as a part of the app (owner 2026-12-24: „Seite ohne Browser leiste … und einen Hinweis wenn mal kein Netz da
 * ist!“). The browser shows them in its own process with its login, without its bar where it can check that Homes' address
 * belongs to this app (a Trusted Web Activity against `/.well-known/assetlinks.json`); where it cannot, or for another
 * address, the same page comes with the bar. With no way to the box the app says so instead of the browser's error page.
 */
internal object Seitenfenster {

    /** The browser's session, asked for once the app is in front ([bereit]); null: none yet, the page comes with the bar. */
    private var sitzung: CustomTabsSession? = null
    private var gebunden = false

    private val leitung = object : CustomTabsServiceConnection() {
        override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
            client.warmup(0)
            sitzung = client.newSession(null)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            sitzung = null
        }
    }

    /** Ask the person's browser for a session, so the first page already opens without the bar, and faster. */
    fun bereit(ctx: Context) {
        if (gebunden) return
        val app = ctx.applicationContext
        val browser = CustomTabsClient.getPackageName(app, null) ?: return
        gebunden = runCatching { CustomTabsClient.bindCustomTabsService(app, browser, leitung) }.getOrDefault(false)
    }

    /** [uri] in the browser's window; without a way to the box, what is wrong and „Noch einmal versuchen“. */
    fun oeffnen(ctx: Context, uri: Uri) {
        // a screen that stays can ask; a link passing through (a tag, a shortcut) goes to the browser as before
        val fehlt = if (ctx is AppCompatActivity && eigene(ctx, uri)) fehlt(ctx) else null
        if (fehlt != null) sagen(ctx as Activity, fehlt, uri) else starten(ctx, uri)
    }

    /** What stands between the phone and the box: no network at all, or the box silent at the last request; null: nothing known. */
    fun fehlt(ctx: Context): Zustand? = when {
        ctx.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null -> Zustand.KEIN_NETZ
        Verbindung.zustand(ctx) == Zustand.BOX_WEG -> Zustand.BOX_WEG
        else -> null
    }

    private fun sagen(a: Activity, was: Zustand, uri: Uri) {
        val netz = was == Zustand.KEIN_NETZ
        AlertDialog.Builder(a)
            .setTitle(if (netz) R.string.seite_kein_netz else R.string.seite_box_weg)
            .setMessage(if (netz) R.string.seite_kein_netz_text else R.string.seite_box_weg_text)
            // what the app knows of the box may be minutes old: the second try goes there
            .setPositiveButton(R.string.seite_noch_einmal) { _, _ -> if (fehlt(a) == Zustand.KEIN_NETZ) sagen(a, Zustand.KEIN_NETZ, uri) else starten(a, uri) }
            .setNegativeButton(R.string.seite_zu, null)
            .show()
    }

    private fun eigene(ctx: Context, uri: Uri) = uri.scheme == "https" && uri.host == ServerStore.host(ctx)

    private fun starten(ctx: Context, uri: Uri) {
        val farben = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(ctx.getColor(R.color.gestaltung_bg)).setNavigationBarColor(ctx.getColor(R.color.gestaltung_bg)).build()
        val s = sitzung
        if (s != null && ctx is Activity && eigene(ctx, uri)) {
            val ohneLeiste = runCatching { TrustedWebActivityIntentBuilder(uri).setDefaultColorSchemeParams(farben).build(s).launchTrustedWebActivity(ctx) }
            if (ohneLeiste.isSuccess) return
        }
        val tab = CustomTabsIntent.Builder().setDefaultColorSchemeParams(farben).build()
        if (ctx !is Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { tab.launchUrl(ctx, uri) }.isSuccess) return
        if (runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        Toast.makeText(ctx, R.string.home_no_browser, Toast.LENGTH_LONG).show()
    }
}
