package cloud.dopp.homes.hoeren.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.scale
import cloud.dopp.homes.R
import kotlin.concurrent.thread

/**
 * The widget „Podcasts“ (owner 2026-12-24: „Etwas das ich direkt anklicken und zu den Podcasts komme“): the piece last
 * heard, or the newest episode. A tap opens the list, the round button plays on.
 */
class HoerenWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) = malen(context, goAsync())

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle?) = malen(context, goAsync())

    companion object {
        private const val KANTE = 256
        private const val SCHMAL = 170

        /** What there is to hear changed. */
        fun neu(ctx: Context) = malen(ctx.applicationContext, null)

        private fun malen(ctx: Context, warten: PendingResult?) {
            thread {
                try {
                    val mgr = AppWidgetManager.getInstance(ctx) ?: return@thread
                    val ids = mgr.getAppWidgetIds(ComponentName(ctx, HoerenWidget::class.java))
                    if (ids.isEmpty()) return@thread
                    val ablage = Ablage.von(ctx)
                    val s = was(ablage)
                    val quellen = s?.let { Bilder.quellen(ablage, it) }.orEmpty()
                    // Android waits for a broadcast only seconds: then no picture is fetched
                    val bild = if (warten == null) Bilder.holen(ctx, quellen) else Bilder.vonHier(ctx, quellen)
                    ids.forEach { mgr.updateAppWidget(it, if (mgr.getAppWidgetOptions(it).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, KANTE) < SCHMAL) klein(ctx) else ansicht(ctx, s, bild)) }
                } finally {
                    warten?.finish()
                }
            }
        }

        /** What one goes on with: the last piece until it is heard, else the last begun, else the newest episode. */
        fun was(a: Ablage): Stueck? = a.zuletzt?.let(a::stueck)?.takeIf { a.stelle(it.id)?.fertig != true }
            ?: a.begonnen().firstOrNull()
            ?: a.podcasts.flatMap { it.folgen }.filter { a.stelle(it.id) == null }.maxByOrNull { it.am }

        /** Made small it looks as an app's icon. */
        fun klein(ctx: Context) = RemoteViews(ctx.packageName, R.layout.widget_hoeren_klein).apply { setOnClickPendingIntent(R.id.wh_root, oeffnen(ctx, 0, PlayerListeActivity.intent(ctx))) }

        fun ansicht(ctx: Context, s: Stueck?, bild: Bitmap?): RemoteViews = RemoteViews(ctx.packageName, R.layout.widget_hoeren).apply {
            if (bild == null) setImageViewResource(R.id.wh_bild, R.drawable.widget_hoeren_zeichen) else setImageViewBitmap(R.id.wh_bild, bild.scale(KANTE, KANTE * bild.height / bild.width))
            setTextViewText(R.id.wh_titel, s?.titel ?: ctx.getString(R.string.hoeren_widget))
            setTextViewText(R.id.wh_unten, s?.let { listOfNotNull(Liste.dauer(ctx, Ablage.von(ctx), it), it.von).joinToString(" · ") } ?: ctx.getString(R.string.hoeren_widget_leer))
            setViewVisibility(R.id.wh_spielen, if (s == null) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.wh_root, oeffnen(ctx, 0, PlayerListeActivity.intent(ctx)))
            if (s != null) setOnClickPendingIntent(R.id.wh_spielen, oeffnen(ctx, 1, SpielerActivity.intent(ctx, s.id)))
        }

        private fun oeffnen(ctx: Context, nr: Int, i: Intent): PendingIntent =
            PendingIntent.getActivity(ctx, nr, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
