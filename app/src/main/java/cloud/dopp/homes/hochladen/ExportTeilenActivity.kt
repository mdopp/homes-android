package cloud.dopp.homes.hochladen

import android.app.Activity
import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import cloud.dopp.homes.R
import cloud.dopp.homes.archiv.Export
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Teilen
import cloud.dopp.homes.ui.PhotoShare
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import java.io.File
import kotlin.concurrent.thread

/**
 * Share → „Homes“ for every file that is an export (owner, 2026-12-25): songs
 * and albums, a location history, a Facebook or LinkedIn export, a Google
 * Takeout with several of them. The app tells by the entries' names what is in
 * it ([Fund]); one kind goes at once, several are listed and taken by one tap.
 * The files are copied into the app's own storage while the share is open — they
 * are readable only then — and the Hochladen job ([Hochladen]) brings each part
 * where it belongs, with the screen off too, and says what came of it.
 */
class ExportTeilenActivity : Activity() {

    private class Stueck(val datei: File, val name: String, val funde: List<Fund>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ActionDialog.scrim(this)
        val uris = intent?.let(PhotoShare::uris).orEmpty()
        when {
            uris.isEmpty() -> finish()
            ServerStore.baseUrl(this).isNullOrBlank() || TokenStore.get(this).isNullOrBlank() -> sagen(getString(R.string.share_not_paired))
            else -> ansehen(uris)
        }
    }

    private fun ansehen(uris: List<Uri>) {
        val dialog = ActionDialog.show(
            activity = this, title = getString(R.string.export_titel), message = getString(R.string.export_sieht_nach),
            sheet = ActionSheet(emptyList()), onPick = {}, onCancel = {}, footer = null, cancelable = false,
        )
        val app = applicationContext
        thread {
            val kann = KannStore.kann(app)
            var html = false
            val alle = uris.mapIndexedNotNull { i, uri ->
                val datei = Hochladen.kopie(app, contentResolver, uri) ?: return@mapIndexedNotNull null
                val name = name(contentResolver, uri)
                val mime = contentResolver.getType(uri) ?: intent.type
                val funde = Fund.alle(datei, name, mime).filter { Teilen.nimmt(kann, it.ziel) }
                html = html || Export.erkennen(datei) == Export.Erkannt.FacebookHtml
                Stueck(datei, MusikDatei.name(name, mime, i + 1), funde)
            }
            val (gut, fremd) = alle.partition { it.funde.isNotEmpty() }
            fremd.forEach { it.datei.delete() }
            runOnUiThread {
                dialog.dismiss()
                when {
                    isFinishing -> gut.forEach { it.datei.delete() }
                    alle.isEmpty() -> sagen(getString(R.string.export_unlesbar))
                    gut.isEmpty() -> sagen(getString(if (html) R.string.archiv_html else R.string.export_fremd))
                    gut.flatMap { it.funde }.map { it.ziel }.distinct().size == 1 -> nehmen(gut, uris.size)
                    else -> fragen(gut, uris.size)
                }
            }
        }
    }

    /** Several kinds: what was found, taken by one tap; closed, nothing goes and the copies are deleted. */
    private fun fragen(gut: List<Stueck>, geteilt: Int) {
        ActionDialog.show(
            activity = this, title = getString(R.string.export_gefunden), message = worte(gut).joinToString("\n") { "• $it" },
            sheet = ActionSheet(listOf(ActionItem(R.string.export_alles, ActionTone.PRIMARY, icon = R.drawable.ic_ctl_up))),
            onPick = { nehmen(gut, geteilt) },
            onCancel = {
                gut.forEach { it.datei.delete() }
                finish()
            },
        )
    }

    private fun nehmen(gut: List<Stueck>, geteilt: Int) {
        gut.forEach { s -> s.funde.map { it.ziel }.distinct().forEach { Hochladen.anstellen(applicationContext, s.datei, s.name, it) } }
        val fehlen = geteilt - gut.size
        sagen(
            getString(R.string.export_laeuft, worte(gut).joinToString(", ")) +
                if (fehlen > 0) " " + resources.getQuantityString(R.plurals.export_nicht_alle, fehlen, fehlen) else "",
        )
    }

    private fun worte(gut: List<Stueck>) = gut.flatMap { it.funde }.map { it.was }.distinct().sorted().map { getString(wort(it)) }

    @StringRes
    private fun wort(was: Fund.Was) = when (was) {
        Fund.Was.MUSIK -> R.string.export_musik
        Fund.Was.STANDORT -> R.string.export_standort
        Fund.Was.FACEBOOK -> R.string.archiv_facebook
        Fund.Was.FACEBOOK_POST -> R.string.archiv_facebook_post
        Fund.Was.LINKEDIN -> R.string.archiv_linkedin
        Fund.Was.LINKEDIN_POST -> R.string.archiv_linkedin_post
    }

    /** The one dialog with [text]; „Fertig“ closes the share. */
    private fun sagen(text: String) {
        ActionDialog.show(
            activity = this, title = getString(R.string.export_titel), message = text, sheet = ActionSheet(emptyList()),
            onPick = { finish() }, onCancel = { finish() }, footer = getString(R.string.share_done),
        )
    }

    /** The shared file's name as its provider says it. */
    private fun name(resolver: ContentResolver, uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.takeIf { uri.scheme == ContentResolver.SCHEME_FILE }
}
