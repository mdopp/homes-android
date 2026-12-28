package cloud.dopp.homes.freund

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.view.View
import android.view.ViewGroup
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.FreundFotosJson
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import org.json.JSONObject

/** „Fotos“ for a friend (homes ADR 0012 §5): the three steps to Immich's own app, which backs the phone up. The address is the friend's key, so it is not kept here. */
class FotosActivity : Blatt(R.string.freund_fotos, "freund-fotos", Napi.FREUND_FOTOS) {
    override fun behalten(o: JSONObject): Boolean = false

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val adresse = HomesHttp.text(o, FreundFotosJson.ADRESSE) ?: return
        zeile(inhalt, null, getString(R.string.freund_fotos_wozu))
        val k = karte(inhalt, null)
        zeile(k, getString(R.string.freund_fotos_laden), getString(R.string.freund_fotos_laden_mehr)).run {
            findViewById<View>(R.id.zeile_weiter).isVisible = true
            setOnClickListener { laden() }
        }
        zeile(k, getString(R.string.freund_fotos_adresse), getString(R.string.freund_fotos_adresse_mehr)).setOnClickListener { kopieren(adresse) }
        zeile(k, getString(R.string.freund_fotos_anmelden), getString(R.string.freund_fotos_anmelden_mehr))
        zeile(inhalt, null, getString(R.string.freund_fotos_geheim))
    }

    private fun laden() = try {
        startActivity(Intent(Intent.ACTION_VIEW, "market://details".toUri().buildUpon().appendQueryParameter("id", IMMICH).build()))
    } catch (ignored: ActivityNotFoundException) {
        leiste.sagen(getString(R.string.freund_fotos_kein_laden))
    }

    private fun kopieren(adresse: String) {
        val clip = ClipData.newPlainText(getString(R.string.freund_fotos), adresse)
        // not shown in Android's preview
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) clip.description.extras = PersistableBundle().apply { putBoolean(SENSIBEL, true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        leiste.sagen(getString(R.string.freund_fotos_kopiert))
    }

    private companion object {
        const val IMMICH = "app.alextran.immich"

        /** ClipDescription.EXTRA_IS_SENSITIVE, which has its name only since Android 13. */
        const val SENSIBEL = "android.content.extra.IS_SENSITIVE"
    }
}
