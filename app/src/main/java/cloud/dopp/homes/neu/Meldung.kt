package cloud.dopp.homes.neu

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import cloud.dopp.homes.R
import cloud.dopp.homes.teilen.Vorne
import cloud.dopp.homes.ui.HomeActivity

/**
 * „Version 4.1.48 ist da“ as a notification (owner 2026-12-27: „die Box macht es und schickt eine Push Nachricht“): the box
 * sees the release and says so on the live stream, the app asks what it is, and says each version once. With the app in front
 * its row says it. A tap opens the app, where the row updates.
 */
internal object Meldung {
    private const val KANAL = "neue_version"
    const val ID = 4810
    private const val GESAGT = "gesagt"

    fun sagen(ctx: Context, hier: String? = hier(ctx)) {
        val p = ctx.getSharedPreferences("homes_neu", Context.MODE_PRIVATE)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val v = NeueVersion.neue(ctx, hier) ?: return nm.cancel(ID) // installed meanwhile
        if (p.getString(GESAGT, null) == v) return
        p.edit { putString(GESAGT, v) }
        if (Vorne.aktivitaet() is HomeActivity) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(KANAL, ctx.getString(R.string.neu_kanal), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val hin = PendingIntent.getActivity(ctx, ID, Intent(ctx, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val m = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(R.drawable.ic_stat_homes)
            .setContentTitle(ctx.getString(R.string.neu_meldung, v))
            .setContentText(ctx.getString(R.string.neu_meldung_was))
            .setContentIntent(hin)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
        runCatching { nm.notify(ID, m.build()) } // not allowed (Android 13+): the row on the start page says it
    }

    private fun hier(ctx: Context): String? = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
}
