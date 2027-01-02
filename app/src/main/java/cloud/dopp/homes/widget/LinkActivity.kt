package cloud.dopp.homes.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.ui.HomeActivity

/**
 * An address of Homes out of a message (owner 2026-12-27: a link from Signal opens the app): `https://<Homes>/<page>`, or
 * `cloud.dopp.homes://seite/<page>` from Homes' own „In der App öffnen“, to the app's screen for it ([HomesPages.eigener]).
 * It opens and does nothing; what has no screen here, or a phone that is not paired, gets the start screen.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pfad = intent.data?.let { u -> HomesPages.page(u.encodedPath)?.plus(u.encodedQuery?.let { "?$it" }.orEmpty()) }
        val ziel = ServerStore.baseUrl(this)?.takeIf { pfad != null && !ServerStore.zuGast(this) }?.let { HomesPages.eigener(this, HomesPages.url(it, pfad!!).toUri()) }
        startActivity(ziel ?: Intent(this, HomeActivity::class.java))
        finish()
    }
}
