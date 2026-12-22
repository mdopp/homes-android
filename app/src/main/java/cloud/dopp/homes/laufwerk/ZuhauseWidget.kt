package cloud.dopp.homes.laufwerk

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import cloud.dopp.homes.R
import cloud.dopp.homes.widget.WidgetPin

/**
 * The widget „Zuhause“ (owner 2026-12-22: „einfach ein Widget, und beim Einschalten darauf hinweisen“): the folders at
 * home, each a tap to Android's file browser there ([ZuhauseActivity]). It shows the folders the person has, as the
 * file browser listed them last; off, one line that leads to the switch. It asks nobody anything.
 */
class ZuhauseWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) = ids.forEach { mgr.updateAppWidget(it, bauen(context)) }

    companion object {
        private val FELDER = listOf(R.id.z_1, R.id.z_2, R.id.z_3, R.id.z_4)
        private const val CODE = 910_000

        /** The widget as it stands now. */
        fun bauen(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_zuhause)
            val ordner = if (Laufwerk.an(ctx)) Laufwerk.ordner(ctx) else emptyList()
            FELDER.forEachIndexed { i, feld ->
                val name = ordner.getOrNull(i)
                v.setViewVisibility(feld, if (name == null) View.GONE else View.VISIBLE)
                if (name != null) {
                    v.setTextViewText(feld, name.removePrefix("Mein ").replaceFirstChar(Char::uppercase)) // „Bisheriger Ordner“: half a widget is narrow
                    v.setOnClickPendingIntent(feld, tippen(ctx, i, name))
                }
            }
            v.setViewVisibility(R.id.z_zeile_2, if (ordner.size > 2) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.z_aus, if (ordner.isEmpty()) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(R.id.z_aus, tippen(ctx, FELDER.size, null))
            return v
        }

        private fun tippen(ctx: Context, i: Int, ordner: String?): PendingIntent =
            PendingIntent.getActivity(ctx, CODE + i, ZuhauseActivity.intent(ctx, ordner), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** Every placed one drawn again: switched on or off, or other folders. */
        fun zeichnen(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            runCatching { mgr.updateAppWidget(ComponentName(ctx, ZuhauseWidget::class.java), bauen(ctx)) }
        }

        /** None is on the home screen, and this one takes a widget an app offers. */
        fun fehlt(ctx: Context): Boolean {
            val mgr = AppWidgetManager.getInstance(ctx)
            val placed = mgr?.getAppWidgetIds(ComponentName(ctx, ZuhauseWidget::class.java))?.isNotEmpty() == true
            return Laufwerk.moeglich() && !placed && mgr?.isRequestPinAppWidgetSupported == true
        }

        /** Android asks the person whether to put it on the home screen. */
        fun anbieten(ctx: Context) {
            AppWidgetManager.getInstance(ctx)?.let { WidgetPin.request(ctx, it, ZuhauseWidget::class.java) }
        }
    }
}
