package cloud.dopp.homes.zeile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import cloud.dopp.homes.HomesConfig
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.sprechen.Sprechen
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.verbindung.Zustand
import cloud.dopp.homes.widget.HomesPages
import cloud.dopp.homes.widget.WidgetActionActivity
import cloud.dopp.homes.widget.WidgetActionReceiver

/**
 * The app's two quiet notifications about the house (the owner, 2026-12-07: „Die App kann jetzt so viel mehr … Das
 * kann mehr oder? Und auch badges am Icon könnten nutzbar sein.“):
 *
 * - **The live one** — the live widgets' foreground notification ([cloud.dopp.homes.realtime.LiveService]) — says
 *   what matters now ([Was] of [LageLeser]'s kept [Lage]): its title the most important thing, its text one or two
 *   facts, expanded up to four lines, at most three buttons (Sprechen, Inbox or Aufträge while they wait, else his
 *   first lamp). Its channel is quiet: low importance, no sound, no vibration, no heads-up, no badge.
 * - **The badge's** — on a channel of its own that shows a badge — only while something waits for him (Inbox
 *   decisions and the cards that ask), with that number ([NotificationCompat.Builder.setNumber]); at 0 it is gone,
 *   and with it the badge. Samsung's One UI shows the number on the icon, Pixel and most others a dot.
 *
 * Both are [NotificationCompat.VISIBILITY_PRIVATE]: a locked phone shows only „Homes · 2 warten auf dich“ (the public
 * version), never a device, an appointment or a card.
 */
object Zeile {

    const val LIVE_ID = 4801
    private const val ZAHL_ID = 4802
    private const val LIVE = "live_widgets_v2"
    private const val ZAHL = "wartet"

    private const val RC_TAP = 0
    private const val RC_SPRECHEN = 1
    private const val RC_INBOX = 2
    private const val RC_AUFTRAEGE = 3
    private const val RC_SCHALTEN = 4
    private const val RC_ZAHL = 5

    /** The live notification for [zustand], the line to Homes. */
    fun live(ctx: Context, zustand: Zustand): Notification {
        kanaele(ctx)
        val was = Was(ctx, LageLeser.lage(ctx), zustand, Sprechen.angeboten(KannStore.kann(ctx)))
        val name = Assistent.name(ctx)
        val am = LageLeser.am(ctx)
        val b = NotificationCompat.Builder(ctx, LIVE)
            .setSmallIcon(R.drawable.ic_stat_homes)
            .setContentTitle(was.titel)
            .setContentText(was.text)
            .setSubText(name)
            .setContentIntent(oeffnen(ctx, was.ziel, RC_TAP))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(oeffentlich(ctx, LIVE, name, was.oeffentlich).setOngoing(true).build())
            .setShowWhen(am > 0)
            .setWhen(if (am > 0) am else System.currentTimeMillis())
        if (was.zeilen.size > 1) {
            b.setStyle(NotificationCompat.InboxStyle().also { s -> was.zeilen.forEach { s.addLine(it) } })
        }
        was.knoepfe.forEach { b.addAction(knopf(ctx, was, it)) }
        return b.build()
    }

    /** The badge: posted with [lage]'s number while something waits for him, gone at 0. */
    fun zahl(ctx: Context, lage: Lage) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val was = Was(ctx, lage.copy(kaputt = emptyList()), null, sprechen = false) // its tap: where what waits is
        if (was.zahl <= 0) {
            runCatching { nm.cancel(ZAHL_ID) }
            return
        }
        kanaele(ctx)
        val name = Assistent.name(ctx)
        val n = oeffentlich(ctx, ZAHL, name, was.oeffentlich)
            .setNumber(was.zahl)
            .setContentIntent(oeffnen(ctx, was.ziel, RC_ZAHL))
            .setAutoCancel(false)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(oeffentlich(ctx, ZAHL, name, was.oeffentlich).setNumber(was.zahl).build())
            .build()
        runCatching { nm.notify(ZAHL_ID, n) }
    }

    /** Both gone (the live service stopped: the badge stays, it is no part of it). */
    fun weg(ctx: Context) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(LIVE_ID) }
    }

    /** A plain quiet notification on [kanal]: the name as its title, [text] its line. */
    private fun oeffentlich(ctx: Context, kanal: String, name: String, text: String) = NotificationCompat.Builder(ctx, kanal)
        .setSmallIcon(R.drawable.ic_stat_homes)
        .setContentTitle(name)
        .setContentText(text)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setPriority(NotificationCompat.PRIORITY_LOW)

    private fun knopf(ctx: Context, was: Was, k: Was.Knopf): NotificationCompat.Action = when (k) {
        Was.Knopf.Sprechen -> NotificationCompat.Action(
            0, ctx.getString(R.string.zeile_sprechen),
            PendingIntent.getActivity(ctx, RC_SPRECHEN, HomeActivity.sprechen(ctx), FLAGS),
        )
        is Was.Knopf.Inbox -> NotificationCompat.Action(0, ctx.getString(R.string.zeile_inbox), oeffnen(ctx, Was.Ziel.Inbox(k.url), RC_INBOX))
        Was.Knopf.Auftraege -> NotificationCompat.Action(0, ctx.getString(R.string.zeile_auftraege), oeffnen(ctx, Was.Ziel.Auftraege(null), RC_AUFTRAEGE))
        // the app-icon shortcut's own way (#97): an activity, so behind the device lock, never a trampoline
        is Was.Knopf.Schalten -> NotificationCompat.Action(
            0, was.schaltenWort(k.s),
            PendingIntent.getActivity(
                ctx, RC_SCHALTEN,
                Intent(ctx, WidgetActionActivity::class.java).setAction(Intent.ACTION_VIEW)
                    .putExtra(WidgetActionReceiver.EXTRA_ENTITY, k.s.entityId)
                    .putExtra(WidgetActionActivity.EXTRA_SHORTCUT_TOGGLE, true)
                    .putExtra(WidgetActionActivity.EXTRA_NAME, k.s.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                FLAGS,
            ),
        )
    }

    /** Where a tap on [ziel] leads: a Homes page or Laib's Inbox in the browser, the Aufträge, else the app. */
    internal fun intent(ctx: Context, ziel: Was.Ziel): Intent = when (ziel) {
        is Was.Ziel.Seite -> HomesPages.page(ziel.seite)?.let { HomesPages.intent(ctx, it) } ?: app(ctx)
        is Was.Ziel.Inbox -> if (ziel.url.startsWith("https://")) {
            Intent(Intent.ACTION_VIEW, ziel.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            app(ctx)
        }
        is Was.Ziel.Auftraege -> Intent(ctx, AuftraegeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also { i ->
            ziel.id?.let { i.data = (HomesConfig.SCHEME + "://auftrag/" + Uri.encode(it)).toUri() }
        }
        Was.Ziel.App -> app(ctx)
    }

    private fun app(ctx: Context) = Intent(ctx, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun oeffnen(ctx: Context, ziel: Was.Ziel, rc: Int): PendingIntent = PendingIntent.getActivity(ctx, rc, intent(ctx, ziel), FLAGS)

    /** The two channels; a channel's importance and badge are fixed once it is made. */
    private fun kanaele(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(LIVE) == null) {
            runCatching { nm.deleteNotificationChannel("live_widgets") } // v1 showed a badge; a channel is fixed once made
        }
        // made, or its name and words brought up to date (Android keeps the user's settings)
        nm.createNotificationChannel(
            NotificationChannel(LIVE, ctx.getString(R.string.live_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.live_channel_desc)
                setShowBadge(false) // the number is the badge channel's: the live line always being there would always badge
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(ZAHL, ctx.getString(R.string.zeile_zahl_kanal), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.zeile_zahl_kanal_desc)
                setShowBadge(true)
                enableVibration(false)
                setSound(null, null)
            },
        )
    }

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}
