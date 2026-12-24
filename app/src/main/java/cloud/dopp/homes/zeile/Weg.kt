package cloud.dopp.homes.zeile

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.edit

/**
 * What a device wants, put away by the person (owner 2026-12-24: „Meldungen wie ‚Schwarz ist fast leer‘ wegdrücken
 * können“), by its words and for both places that say it: the start screen's hint and the live notification. Each message
 * on its own, so „nicht erreichbar“ in between brings nothing back. Ink running low stays away a month, anything else a day.
 */
class Weg : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra(TEXT)?.let { tun(context, it) }
    }

    companion object {
        private const val TEXT = "text"
        private const val RC = 6
        private const val TAG_MS = 24 * 60 * 60 * 1000L

        private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("weggedrueckt", Context.MODE_PRIVATE)

        fun tun(ctx: Context, text: String, jetzt: Long = System.currentTimeMillis()) {
            p(ctx).edit { putLong(text, jetzt + if ("leer" in text) 30 * TAG_MS else TAG_MS) }
            LageLeser.gesagt(ctx)
        }

        /** The messages put away and not due again. */
        fun texte(ctx: Context, jetzt: Long = System.currentTimeMillis()): Set<String> = p(ctx).all.filterValues { it is Long && it > jetzt }.keys

        /** The notification's „Ausblenden“ for [text]. */
        fun intent(ctx: Context, text: String): PendingIntent = PendingIntent.getBroadcast(
            ctx, RC, Intent(ctx, Weg::class.java).putExtra(TEXT, text), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
