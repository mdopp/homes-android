package cloud.dopp.homes.widget

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.einrichtung.Seitenfenster
import cloud.dopp.homes.ui.HomeActivity

/**
 * An address of Homes out of a message (owner 2026-12-27: a link from Signal opens the app): `https://<Homes>/<page>`, or
 * `cloud.dopp.homes://seite/<page>` from Homes' own „In der App öffnen“, to the app's screen for it ([HomesPages.eigener]).
 * `hcauth://auth/prod?…` is where the maker of an oven or a dishwasher sends a sign-in begun in Homes Setup (owner 2027-01-02):
 * the browser gets Homes Setup with it behind the „#“, which no server sees; only the sign-in that waits there takes it.
 * It opens and does nothing; what has no screen here, or a phone that is not paired, gets the start screen.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = ServerStore.baseUrl(this)?.takeIf { !ServerStore.zuGast(this) }
        if (box != null && intent.data?.scheme == ANMELDUNG) {
            Seitenfenster.oeffnen(this, HomesPages.url(box, HomesPages.SETUP + "#" + Uri.encode(intent.dataString)).toUri())
            return finish()
        }
        val pfad = intent.data?.let { u -> HomesPages.page(u.encodedPath)?.plus(u.encodedQuery?.let { "?$it" }.orEmpty()) }
        val ziel = box?.takeIf { pfad != null }?.let { HomesPages.eigener(this, HomesPages.url(it, pfad!!).toUri()) }
        startActivity(ziel ?: Intent(this, HomeActivity::class.java))
        finish()
    }

    private companion object { const val ANMELDUNG = "hcauth" }
}
