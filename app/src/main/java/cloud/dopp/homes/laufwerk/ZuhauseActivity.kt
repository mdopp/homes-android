package cloud.dopp.homes.laufwerk

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import cloud.dopp.homes.R

/**
 * „Meine Dateien zu Hause“, the way in (owner's field test 2026-12-22, a Samsung: „Eigene Dateien“ does not show
 * „Zuhause“, and nobody should have to know where Android hides it): the start screen's tile, the switch's button and the
 * icon „Zuhause“ ([ZuhauseIcon]). Without a screen of its own: it opens Android's file browser, at the folder asked for
 * ([EXTRA_ORDNER]) or at „Zuhause“; every phone with Android 8 has it, though most hide it. Where that is refused,
 * Android's file picker there, and the picked file in its app. While switched off it leads to the switch.
 */
@SuppressLint("InlinedApi") // names of Android 8, plain text to an older one, where nothing leads here ([Laufwerk.moeglich])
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
            !stoebern(this, intent.getStringExtra(EXTRA_ORDNER)) -> return waehlen.launch(arrayOf("*/*"))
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
        private const val EXTRA_ORDNER = "ordner"

        /** Android's own file browser: Google's build of it (Samsung, Pixel), and AOSP's (GrapheneOS). */
        private val BROWSER = listOf("com.google.android.documentsui", "com.android.documentsui")

        /** Opens the file browser at the folder [ordner], or, where it takes no folder, at „Zuhause“; false when this phone has none. */
        fun stoebern(ctx: Context, ordner: String? = null): Boolean {
            val a = Laufwerk.autoritaet(ctx)
            val ziele = listOfNotNull(
                ordner?.let { DocumentsContract.buildDocumentUri(a, it) to DocumentsContract.Document.MIME_TYPE_DIR },
                DocumentsContract.buildRootUri(a, Pfad.WURZEL) to DocumentsContract.Root.MIME_TYPE_ITEM,
            )
            return ziele.any { (uri, typ) -> BROWSER.any { starten(ctx, Intent(Intent.ACTION_VIEW).setPackage(it).setDataAndType(uri, typ)) } }
        }

        private fun starten(ctx: Context, i: Intent): Boolean = try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            true
        } catch (ignored: ActivityNotFoundException) {
            false
        } catch (ignored: SecurityException) {
            false
        }

        /** The file picker [i], opened at „Zuhause“. */
        fun beiZuhause(ctx: Context, i: Intent): Intent =
            i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildRootUri(Laufwerk.autoritaet(ctx), Pfad.WURZEL))

        fun intent(ctx: Context, ordner: String? = null): Intent = Intent(ctx, ZuhauseActivity::class.java).putExtra(EXTRA_ORDNER, ordner)

        fun oeffnen(ctx: Context) = ctx.startActivity(intent(ctx))
    }
}
