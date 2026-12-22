package cloud.dopp.homes.verbindung

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.zeile.LageLeser

/**
 * How long the box has not answered, from the misses alone (epoch ms). [seit] the first miss, [reihe] the first of the
 * run of tries that goes on now, [zuletzt] the last, [zahl] the tries in that run, [gemeldet] said to the person.
 */
private data class Ausfall(val seit: Long = 0L, val reihe: Long = 0L, val zuletzt: Long = 0L, val zahl: Int = 0, val gemeldet: Boolean = false) {

    /** One more try at [jetzt] that nobody answered. */
    fun verpasst(jetzt: Long): Ausfall = when {
        gemeldet -> this
        // the first, or so long nothing was tried that the last one says nothing about now (or the clock was set back)
        zahl == 0 || jetzt - zuletzt !in 0..VERGESSEN_MS -> Ausfall(jetzt, jetzt, jetzt, 1)
        // nothing was tried in between: the outage may be the same, but this run has to show it by itself
        jetzt - zuletzt > LUECKE_MS -> copy(reihe = jetzt, zuletzt = jetzt, zahl = 1)
        else -> copy(zuletzt = jetzt, zahl = zahl + 1)
    }

    /** To be said now: longer than a planned restart takes, and not one unlucky try. */
    val faellig: Boolean get() = !gemeldet && zahl >= 2 && zuletzt - seit >= NEUSTART_MS && zuletzt - reihe >= PROBE_MS

    companion object {
        /** A planned restart, of a service or the whole box, is over by then. */
        const val NEUSTART_MS = 15L * 60_000L

        /** The tries of one run span at least this: a network just switched is no outage. */
        const val PROBE_MS = 60_000L

        /** Android's and the stream's own retries come closer than this. */
        const val LUECKE_MS = 20L * 60_000L

        /** Two hourly syncs. */
        const val VERGESSEN_MS = 2L * 60L * 60_000L
    }
}

/**
 * „Die Box ist seit 14:10 nicht erreichbar.“ (the owner, 2026-12-22): his phone notices when the box is down, which the
 * box itself cannot say. It asks nothing on its own — no job, alarm, service or request: every contact the app has anyway
 * ([Verbindung]: the live stream and its retries, the widgets' reads, the Homes account's hourly sync, which Android
 * repeats by itself when it failed, also with the screen off) is a sign of life and forgets the outage; the misses are
 * counted ([Ausfall]). Any answer over HTTP is one, also a refusal or the proxy's 502: then the box is there.
 *
 * Admins only (Homes sends `wartet` to them alone, [LageLeser]), on by default, a switch under „Dieses Telefon“. A miss
 * while the phone's own network has no internet Android could confirm counts nothing. Said once per outage, quietly; gone
 * by itself with the next contact.
 */
object BoxWeg {

    private const val PREFS = "homes_box_weg"
    private const val AUS = "aus"
    private const val SEIT = "seit"
    private const val REIHE = "reihe"
    private const val ZULETZT = "zuletzt"
    private const val ZAHL = "zahl"
    private const val GEMELDET = "gemeldet"
    private const val KANAL = "box"
    private const val ID = 4803

    /** The clock and the phone's own internet. Replaced in tests. */
    @VisibleForTesting
    @Volatile
    var uhr: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    @Volatile
    var internet: (Context) -> Boolean = ::bestaetigt

    private fun p(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether this phone's person is an admin, as Homes last said. */
    fun moeglich(ctx: Context): Boolean = LageLeser.lage(ctx).wartet != null

    fun an(ctx: Context): Boolean = !p(ctx).getBoolean(AUS, false)

    fun schalten(ctx: Context, an: Boolean) {
        vergessen(ctx)
        p(ctx).edit { putBoolean(AUS, !an) }
    }

    /** The box answered: nothing is wrong, and nothing is said any more. */
    @Synchronized
    fun da(ctx: Context) {
        if (p(ctx).getInt(ZAHL, 0) > 0) vergessen(ctx)
    }

    /** A try nobody answered. */
    @Synchronized
    fun verpasst(ctx: Context) {
        if (!an(ctx) || !moeglich(ctx) || !internet(ctx)) return
        val p = p(ctx)
        val a = Ausfall(p.getLong(SEIT, 0L), p.getLong(REIHE, 0L), p.getLong(ZULETZT, 0L), p.getInt(ZAHL, 0), p.getBoolean(GEMELDET, false))
            .verpasst(uhr())
        if (a.faellig) melden(ctx, a.seit)
        p.edit {
            putLong(SEIT, a.seit).putLong(REIHE, a.reihe).putLong(ZULETZT, a.zuletzt).putInt(ZAHL, a.zahl)
                .putBoolean(GEMELDET, a.gemeldet || a.faellig)
        }
    }

    /** Forget the outage and take its notification away; the switch stays. */
    @Synchronized
    fun vergessen(ctx: Context) {
        p(ctx).edit { listOf(SEIT, REIHE, ZULETZT, ZAHL, GEMELDET).forEach(::remove) }
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    }

    private fun melden(ctx: Context, seit: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(KANAL, ctx.getString(R.string.box_weg_kanal), NotificationManager.IMPORTANCE_LOW))
        }
        val pruefen = ctx.getString(R.string.box_weg_pruefen)
        val n = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(R.drawable.ic_stat_homes)
            .setContentTitle(ctx.getString(R.string.box_weg_seit, Verbindung.zeit(seit, uhr())))
            .setContentText(pruefen)
            .setStyle(NotificationCompat.BigTextStyle().bigText(pruefen))
            .setContentIntent(PendingIntent.getActivity(ctx, ID, Intent(ctx, HomeActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        runCatching { nm.notify(ID, n) }
    }

    /** Android reached the internet over the network the phone uses now; unknown is no. */
    private fun bestaetigt(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
