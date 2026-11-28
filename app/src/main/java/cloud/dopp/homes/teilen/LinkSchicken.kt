package cloud.dopp.homes.teilen

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.teilen.EinladenClient.Ausgang
import kotlin.concurrent.thread

/**
 * „Link schicken“ and the launcher's „Kontaktdaten erfragen“ (owner 2026-11-28: „… einfach vom Telefon aus dieses
 * Formular zu verschicken. Intuitiv und leicht zu finden und zu nutzen.“): Homes makes the one-time link of its
 * form ([EinladenClient]), Android's share sheet sends it in one friendly sentence with the card's first name, and
 * what came of it is said ([Stand]): sent once an app was picked in the sheet, else not sent. One per screen, made
 * with it (it registers for the sheet's result).
 */
class LinkSchicken(private val activity: ComponentActivity, private val zeigen: (Stand) -> Unit) {

    sealed class Stand {
        object Laeuft : Stand()
        object Verschickt : Stand()
        object NichtVerschickt : Stand()
        data class Fehler(val satz: String) : Stand()
    }

    /** Back from the sheet: told a moment later, so the picked app's broadcast is surely in. */
    private val starter = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Handler(Looper.getMainLooper()).postDelayed({
            abmelden(activity)
            if (!activity.isDestroyed) zeigen(if (gewaehlt) Stand.Verschickt else Stand.NichtVerschickt)
        }, NACHHER_MS)
    }

    /** The tap: „Macht den Link …“ at once, then the sheet, or why not. */
    fun los() {
        val c = Austausch.einladen(activity) ?: return zeigen(Stand.Fehler(activity.getString(R.string.share_not_paired)))
        zeigen(Stand.Laeuft)
        val vorname = Austausch.karte(activity).first
        thread(name = "link-schicken") {
            val a = c.einladen()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (a is Ausgang.Link) blatt(nachricht(activity, vorname, a.link)) else zeigen(Stand.Fehler(satz(activity, a)))
            }
        }
    }

    /** The share sheet with [text]; a picked app is heard by a receiver of this app's own, while the sheet is open. */
    private fun blatt(text: String) {
        abmelden(activity)
        gewaehlt = false
        val e = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                gewaehlt = true
            }
        }
        val app = activity.applicationContext
        ContextCompat.registerReceiver(app, e, IntentFilter(GEWAEHLT), ContextCompat.RECEIVER_NOT_EXPORTED)
        empfaenger = e
        val pi = PendingIntent.getBroadcast(app, 0, Intent(GEWAEHLT).setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE)
        val senden = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try {
            starter.launch(Intent.createChooser(senden, activity.getString(R.string.link_blatt), pi.intentSender))
        } catch (ignored: ActivityNotFoundException) {
            abmelden(activity)
            zeigen(Stand.Fehler(activity.getString(R.string.link_keine_app)))
        }
    }

    companion object {
        /** The picked app's broadcast, to this app alone. */
        private const val GEWAEHLT = "cloud.dopp.homes.teilen.LINK_GEWAEHLT"

        /** How long after the sheet closed what came of it is said. */
        const val NACHHER_MS = 400L

        /** No such route: the box runs without Kontakte (homes ADR 0001). */
        private const val HTTP_404 = 404

        /** Whether an app was picked in the open sheet; process-wide, so a recreated screen still knows. */
        @Volatile
        private var gewaehlt = false
        private var empfaenger: BroadcastReceiver? = null

        /** The launcher's „Kontaktdaten erfragen“, a dynamic shortcut at [rank] (the last, owner 2026-11-28). */
        fun verknuepfung(ctx: Context, rank: Int): ShortcutInfoCompat =
            ShortcutInfoCompat.Builder(ctx, VERKNUEPFUNG).setShortLabel(ctx.getString(R.string.kurz_erfragen))
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_shortcut_erfragen)).setRank(rank)
                .setIntent(Intent(ctx, LinkSchickenActivity::class.java).setAction(LINK_SCHICKEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build()

        /** The shortcut's id and its intent's action. */
        const val VERKNUEPFUNG = "kontaktdaten_erfragen"
        private const val LINK_SCHICKEN = "cloud.dopp.homes.teilen.LINK_SCHICKEN"

        /** Whether the share sheet is open. */
        val offen: Boolean get() = empfaenger != null

        private fun abmelden(ctx: Context) {
            empfaenger?.let { e -> runCatching { ctx.applicationContext.unregisterReceiver(e) } }
            empfaenger = null
        }

        /** The sentence the link goes in: with the card's first name when there is one. */
        fun nachricht(ctx: Context, vorname: String?, link: String): String =
            vorname?.takeIf { it.isNotBlank() }?.let { ctx.getString(R.string.link_text_name, it.trim(), link) }
                ?: ctx.getString(R.string.link_text, link)

        /** What a [stand] says on the screen, in one line; null while running (the button says it). */
        fun zeile(ctx: Context, stand: Stand): String? = when (stand) {
            Stand.Laeuft -> null
            Stand.Verschickt -> ctx.getString(R.string.link_verschickt)
            Stand.NichtVerschickt -> ctx.getString(R.string.link_nicht_verschickt)
            is Stand.Fehler -> stand.satz
        }

        private fun satz(ctx: Context, a: Ausgang): String = when (a) {
            is Ausgang.Abgelehnt -> a.satz ?: if (a.code == HTTP_404) ctx.getString(R.string.link_aus) else ctx.getString(R.string.einladen_unlesbar, a.code)
            Ausgang.NichtGekoppelt -> ctx.getString(R.string.share_not_paired)
            Ausgang.Zeit -> ctx.getString(R.string.einladen_zeit)
            Ausgang.Offline -> ctx.getString(R.string.einladen_offline)
            is Ausgang.Link -> ctx.getString(R.string.einladen_unlesbar, 0)
        }
    }
}
