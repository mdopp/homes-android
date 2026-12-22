package cloud.dopp.homes.laufwerk

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R

/**
 * „Meine Dateien zu Hause“, the way in (owner's field test 2026-12-22, a Samsung: „Eigene Dateien“ does not show
 * „Zuhause“, and nobody should have to know where Android hides it). Without a screen of its own: it opens Android's
 * file browser at „Zuhause“, which every phone with Android 8 has, though most hide it; where that is refused, Android's
 * file picker there, and the picked file in its app. While switched off it leads to the switch.
 */
class ZuhauseActivity : ComponentActivity() {

    private val waehlen = registerForActivityResult(object : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent = beiZuhause(context, super.createIntent(context, input))
    }) { datei ->
        datei?.let(::ansehen)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // the picker is still open above
        when {
            !Laufwerk.an(this) -> startActivity(Intent(this, LaufwerkActivity::class.java))
            !stoebern(this) -> return waehlen.launch(arrayOf("*/*"))
        }
        finish()
    }

    private fun ansehen(datei: Uri) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(datei, contentResolver.getType(datei))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(i)
        } catch (ignored: ActivityNotFoundException) {
            Toast.makeText(this, R.string.laufwerk_keine_app, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val KURZ = "zuhause"

        /** Android's own file browser: Google's build of it (Samsung, Pixel), and AOSP's (GrapheneOS). */
        private val BROWSER = listOf("com.google.android.documentsui", "com.android.documentsui")

        /** Opens the file browser at „Zuhause“; false when this phone has none that takes it. */
        fun stoebern(ctx: Context): Boolean = BROWSER.any { paket ->
            val i = Intent(Intent.ACTION_VIEW).setPackage(paket)
                .setDataAndType(DocumentsContract.buildRootUri(Laufwerk.autoritaet(ctx), Pfad.WURZEL), DocumentsContract.Root.MIME_TYPE_ITEM)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                ctx.startActivity(i)
                true
            } catch (ignored: ActivityNotFoundException) {
                false
            } catch (ignored: SecurityException) {
                false
            }
        }

        /** The file picker [i], opened at „Zuhause“. */
        fun beiZuhause(ctx: Context, i: Intent): Intent =
            i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(Laufwerk.autoritaet(ctx), Pfad.WURZEL))

        private fun intent(ctx: Context) = Intent(ctx, ZuhauseActivity::class.java).setAction(Intent.ACTION_VIEW)

        fun oeffnen(ctx: Context) = ctx.startActivity(intent(ctx))

        /** Asks the launcher to put „Meine Dateien“ on the home screen; Android asks the person. */
        fun anheften(ctx: Context) {
            val s = ShortcutInfoCompat.Builder(ctx, KURZ).setShortLabel(ctx.getString(R.string.laufwerk_kurz))
                .setLongLabel(ctx.getString(R.string.laufwerk_titel))
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_shortcut_zuhause)).setIntent(intent(ctx)).build()
            ShortcutManagerCompat.requestPinShortcut(ctx, s, null)
        }
    }
}
