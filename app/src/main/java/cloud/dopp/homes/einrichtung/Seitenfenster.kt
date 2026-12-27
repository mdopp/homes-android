package cloud.dopp.homes.einrichtung

import android.app.Activity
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
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage

/**
 * Homes' pages as a part of the app (owner 2026-12-24: „Seite ohne Browser leiste … und einen Hinweis wenn mal kein Netz da
 * ist!“). The browser shows them in its own process with its login, without its bar where it can check that Homes' address
 * belongs to this app (a Trusted Web Activity against `/.well-known/assetlinks.json`); where it cannot, or for another
 * address, the same page comes with the bar. Without a net the app says so instead of the browser's error page.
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

    /** [uri] in the browser's window; without a net the app says so, with „Noch einmal versuchen“. */
    fun oeffnen(ctx: Context, uri: Uri) {
        // a screen that stays can ask; a link passing through (a tag, a shortcut) goes to the browser as before
        if (ctx !is AppCompatActivity || !ohneNetz(ctx)) return starten(ctx, uri)
        Frage.ja(ctx, ctx.getString(R.string.wort_kein_netz), ctx.getString(R.string.seite_kein_netz_text), ActionItem(R.string.wort_noch_einmal, ActionTone.PRIMARY, icon = R.drawable.ic_refresh)) { oeffnen(ctx, uri) }
    }

    /** No network at all. A box that is silent is the start screen's line (verbindung/Verbindung.kt): one missed answer is no reason to keep a page shut. */
    private fun ohneNetz(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null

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
