package cloud.dopp.homes.hoeren.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.scale
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MusikActivity
import kotlin.concurrent.thread

/**
 * The widget „Podcasts“ (owner 2026-12-24: „Etwas das ich direkt anklicken und zu den Podcasts komme“): the piece last
 * heard, or the newest episode. A tap opens the list, the round button plays on or pauses; songs have their neighbours
 * beside it where there is room (owner's sketch 2026-12-25).
 */
class HoerenWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) = malen(context, goAsync())

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, neu: Bundle) = malen(context, goAsync())

    companion object {
        private const val KANTE = 256
        private const val BREIT = 250 // dp: three buttons and still a title

        /** What there is to hear changed. */
        fun neu(ctx: Context) = malen(ctx.applicationContext, null)

        private fun malen(ctx: Context, warten: PendingResult?) {
            thread {
                try {
                    val mgr = AppWidgetManager.getInstance(ctx) ?: return@thread
                    val ids = mgr.getAppWidgetIds(ComponentName(ctx, HoerenWidget::class.java))
                    if (ids.isEmpty()) return@thread
                    val ablage = Ablage.von(ctx)
                    val s = ablage.zuletzt?.takeIf(Stueck::istMusik)?.let { Lieder.finden(ctx, it) } ?: was(ablage)
                    val quellen = s?.let { Bilder.quellen(ablage, it) }.orEmpty()
                    // Android waits for a broadcast only seconds: then no picture is fetched
                    val bild = if (warten == null) Bilder.holen(ctx, quellen) else Bilder.vonHier(ctx, quellen)
                    ids.forEach { mgr.updateAppWidget(it, ansicht(ctx, s, bild, mgr.getAppWidgetOptions(it).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= BREIT)) }
                } finally {
                    warten?.finish()
                }
            }
        }

        /** What one goes on with: the last piece until it is heard, else the last begun, else the newest episode. */
        fun was(a: Ablage): Stueck? = a.zuletzt?.let(a::stueck)?.takeIf { a.stelle(it.id)?.fertig != true }
            ?: a.begonnen().firstOrNull()
            ?: a.podcasts.flatMap { it.folgen }.filter { a.neu(it.id) }.maxByOrNull { it.am }

        fun ansicht(ctx: Context, s: Stueck?, bild: Bitmap?, breit: Boolean = false): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_hoeren).apply {
            if (bild == null) setImageViewResource(R.id.wh_bild, R.drawable.widget_hoeren_zeichen) else setImageViewBitmap(R.id.wh_bild, bild.scale(KANTE, KANTE * bild.height / bild.width))
            setTextViewText(R.id.wh_titel, s?.titel ?: ctx.getString(R.string.hoeren_widget))
            setTextViewText(R.id.wh_unten, s?.let { listOfNotNull(if (it.musik == null) Liste.dauer(ctx, Ablage.von(ctx), it) else null, it.von).joinToString(" · ") } ?: ctx.getString(R.string.hoeren_widget_leer))
            setViewVisibility(R.id.wh_spielen, if (s == null) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.wh_root, oeffnen(ctx, 0, if (s?.musik == null) PlayerListeActivity.intent(ctx) else MusikActivity.intent(ctx)))
            if (s != null) knoepfe(ctx, s, breit)
        }

        private fun RemoteViews.knoepfe(ctx: Context, s: Stueck, breit: Boolean) {
            val laut = HoerenDienst.spielt || Ablage.von(ctx).auf?.first == s.id
            setImageViewResource(R.id.wh_spielen, if (laut) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            setContentDescription(R.id.wh_spielen, ctx.getString(if (laut) R.string.hoeren_pause else R.string.hoeren_abspielen))
            listOf(R.id.wh_zurueck, R.id.wh_vor).forEach { setViewVisibility(it, if (breit && s.musik != null) View.VISIBLE else View.GONE) }
            TASTEN.forEach { (id, was) -> setOnClickPendingIntent(id, HoerenTaste.auf(ctx, s, was)) }
        }

        private val TASTEN = mapOf(R.id.wh_zurueck to Befehl.ZURUECK, R.id.wh_spielen to Befehl.PAUSE, R.id.wh_vor to Befehl.VOR)

        private fun oeffnen(ctx: Context, nr: Int, i: Intent): PendingIntent =
            PendingIntent.getActivity(ctx, nr, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** A button of the widget, without a screen: the piece plays on or pauses, or its neighbour comes. */
class HoerenTaste : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val s = intent.getStringExtra(ID)?.let { Lieder.finden(app, it) } ?: return
        val warten = goAsync()
        val w = Wiedergabe(app) {}
        w.mit { if (intent.action == Befehl.PAUSE.name) w.pause(s) else w.lied(intent.action == Befehl.VOR.name) }
        Handler(Looper.getMainLooper()).postDelayed({
            w.trennen()
            w.ende()
            HoerenWidget.neu(app)
            warten.finish()
        }, LANG)
    }

    companion object {
        private const val ID = "id"
        private const val LANG = 4_000L // until the player holds itself, or the speaker answered

        fun auf(ctx: Context, s: Stueck, was: Befehl): PendingIntent =
            PendingIntent.getBroadcast(ctx, was.ordinal, Intent(ctx, HoerenTaste::class.java).setAction(was.name).putExtra(ID, s.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
