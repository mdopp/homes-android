package cloud.dopp.homes.neu

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.einrichtung.Seitenfenster
import cloud.dopp.homes.hoeren.player.HoerenDienst
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import java.lang.ref.WeakReference
import kotlin.concurrent.thread

/**
 * „Version 4.1.47 ist da · Aktualisieren“ below the start page's version (owner 2026-12-27: „die App darf sich nicht selbst
 * aktualisieren?“). The box knows the newest release (`/napi/kann`); a tap fetches it, shows how far it is, and Android asks
 * once before it installs. Nothing loads or installs by itself; [Meldung] says it once.
 */
internal class NeueVersion(
    private val a: Activity,
    private val zeile: TextView,
    private val hier: String?,
    private val neue: () -> String? = { neue(a, hier) },
    private val spielt: () -> Boolean = { HoerenDienst.laeuftGerade != null },
) {

    /** The page is in front: the row as it stands, and on with what waited for Android's permission. */
    fun vorne() {
        vorn = WeakReference(this)
        if (lauf == null) Herunterladen.weg(a) // an earlier one's file: installed or left
        val warten = p().getLong(KEY_WARTET, 0L)
        if (warten != 0L) {
            p().edit { remove(KEY_WARTET) }
            if (System.currentTimeMillis() - warten in 0..WARTEZEIT) if (darf()) laden() else lauf = Lauf.Fehler(R.string.neu_darf_nicht)
        }
        zeigen()
    }

    fun weg() {
        if (vorn?.get() === this) vorn = null
    }

    fun zeigen() {
        val v = neue()
        zeile.isVisible = v != null
        v ?: return
        zeile.text = when (val l = lauf) {
            null -> a.getString(R.string.neu_da, v)
            is Lauf.Laedt -> a.getString(R.string.neu_laedt, v, l.prozent)
            is Lauf.Geladen -> a.getString(R.string.neu_geladen, v)
            is Lauf.Fehler -> a.getString(R.string.neu_fehler, a.getString(l.satz))
        }
        zeile.setOnClickListener { tippen(v) }
        zeile.isClickable = lauf !is Lauf.Laedt
    }

    private fun tippen(v: String) {
        when (val l = lauf) {
            is Lauf.Laedt -> Unit
            is Lauf.Geladen -> mitMusik { installieren(l) }
            is Lauf.Fehler -> frage(l.satz, ActionItem(R.string.wort_noch_einmal, ActionTone.PRIMARY), ActionItem(R.string.neu_browser, icon = R.drawable.ic_webseite)) { i ->
                if (i == 0) anfangen() else Seitenfenster.oeffnen(a, Herunterladen.adresse(v).toUri())
            }
            null -> anfangen()
        }
    }

    private fun anfangen() = mitMusik {
        if (darf()) return@mitMusik laden()
        frage(R.string.neu_erlauben, ActionItem(R.string.wort_weiter, ActionTone.PRIMARY)) { erlauben() }
    }

    /** What plays on this phone stops when Android puts the new version in: said before, never done unasked. */
    private fun mitMusik(los: () -> Unit) {
        gesagt = false
        if (!spielt()) return los()
        frage(R.string.neu_musik, ActionItem(R.string.neu_los, ActionTone.PRIMARY)) {
            gesagt = true
            los()
        }
    }

    private fun darf() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || a.packageManager.canRequestPackageInstalls()

    @SuppressLint("InlinedApi") // asked only where [darf] can be false: Android 8 and later
    private fun erlauben() {
        // kept, as some Androids end the app when the switch is turned; written at once for the same reason
        p().edit(commit = true) { putLong(KEY_WARTET, System.currentTimeMillis()) }
        val seite = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${a.packageName}".toUri())
        if (runCatching { a.startActivity(seite) }.isFailure) {
            p().edit { remove(KEY_WARTET) }
            neu(Lauf.Fehler(R.string.neu_darf_nicht))
        }
    }

    private fun laden() {
        val v = neue() ?: return
        val app = a.applicationContext
        neu(Lauf.Laedt(0))
        thread {
            val ende = Herunterladen(app).holen(v) { p -> if (p != (lauf as? Lauf.Laedt)?.prozent) HAUPT.post { if (lauf is Lauf.Laedt) neu(Lauf.Laedt(p)) } }
            HAUPT.post {
                neu(if (ende is Herunterladen.Ende.Da) Lauf.Geladen(ende.datei) else Lauf.Fehler((ende as Herunterladen.Ende.Nicht).satz))
                // away from the page, or music begun meanwhile: the row waits, „Installieren“
                (lauf as? Lauf.Geladen)?.let { l -> vorn?.get()?.takeIf { gesagt || !it.spielt() }?.installieren(l) }
            }
        }
    }

    /** Android's own installer: it shows what comes, asks, and checks the signature once more. */
    @Suppress("DEPRECATION") // its page says „Öffnen“ at the end; a PackageInstaller session ends without a word
    private fun installieren(l: Lauf.Geladen) {
        val offen = l.datei.exists() && runCatching {
            val datei = FileProvider.getUriForFile(a, "${a.packageName}.dateien", l.datei)
            a.startActivity(Intent(Intent.ACTION_INSTALL_PACKAGE, datei).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.isSuccess
        if (!offen) neu(Lauf.Fehler(R.string.neu_geht_nicht))
    }

    private fun frage(satz: Int, vararg wahl: ActionItem, los: (Int) -> Unit) {
        ActionDialog.show(a, a.getString(R.string.neu_titel), a.getString(satz), ActionSheet(wahl.toList()), los, {}, paintScrim = false)
    }

    private fun p() = p(a)

    internal sealed interface Lauf {
        data class Laedt(val prozent: Int) : Lauf
        data class Geladen(val datei: java.io.File) : Lauf
        data class Fehler(val satz: Int) : Lauf
    }

    companion object {
        private const val KEY_WARTET = "wartet_ms"
        private const val KEY_TEST = "testversionen"

        private fun p(ctx: Context) = ctx.getSharedPreferences("homes_neu", Context.MODE_PRIVATE)

        /** The newest one for this phone, newer than [hier]; null: none. */
        fun neue(ctx: Context, hier: String?): String? {
            val kann = KannStore.kann(ctx)
            return Version.neuer(kann?.appTest, hier, test = true).takeIf { test(ctx) } ?: Version.neuer(kann?.appVersion, hier)
        }

        /** Does this phone follow the test versions too (owner 2026-12-27: „zusätzlich zu prod auch dev“)? */
        fun test(ctx: Context): Boolean = p(ctx).getBoolean(KEY_TEST, false)

        fun setzeTest(ctx: Context, an: Boolean) {
            p(ctx).edit { putBoolean(KEY_TEST, an) }
            if (lauf is Lauf.Geladen || lauf is Lauf.Fehler) lauf = null // it was of the other kind
        }

        private const val WARTEZEIT = 10 * 60_000L
        private val HAUPT = Handler(Looper.getMainLooper())

        /** One at a time, whatever becomes of the page meanwhile; the tests set it. */
        internal var lauf: Lauf? = null
        private var vorn: WeakReference<NeueVersion>? = null
        private var gesagt = false // that what plays here stops

        private fun neu(l: Lauf) {
            lauf = l
            vorn?.get()?.zeigen()
        }
    }
}
