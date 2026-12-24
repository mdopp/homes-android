package cloud.dopp.homes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Finishing what `requestPinAppWidget` starts (#105).
 *
 * The in-app offer places the device widget with `requestPinAppWidget`. Its
 * **third** argument is the `successCallback` — the only channel through which
 * the app ever learns the `appWidgetId` the host just assigned. Most hosts do
 * not start the provider's `configure` activity for a pinned instance: they
 * place the widget and are done. So the callback [nudge]s the fresh, unbound
 * instance into a redraw, which shows its "einrichten" state and the tap into
 * its picker, instead of an empty frame until the next refresh.
 *
 * It is only nudged, **not** pushed into its config screen — a host that *does*
 * run the config activity would then be showing one in its own task while we
 * open a second in ours, and backing out of a first placement answers
 * `RESULT_CANCELED`, which costs the user the widget.
 */
object WidgetPin {

    private const val ACTION_PINNED = "cloud.dopp.homes.widget.PINNED"
    const val EXTRA_PROVIDER = "cloud.dopp.homes.widget.PIN_PROVIDER"

    /** Ask the host to place [provider], with the callback that finishes the job; false: before Android 8, or a host that cannot. */
    fun request(ctx: Context, provider: Class<*>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val mgr = AppWidgetManager.getInstance(ctx)?.takeIf { it.isRequestPinAppWidgetSupported } ?: return false
        val component = ComponentName(ctx, provider)
        return mgr.requestPinAppWidget(component, null, callback(ctx, component))
    }

    /** The intent the host completes with `EXTRA_APPWIDGET_ID` and sends back. */
    private fun pinIntent(ctx: Context, provider: ComponentName): Intent =
        Intent(ctx, WidgetPinReceiver::class.java)
            .setAction(ACTION_PINNED)
            .putExtra(EXTRA_PROVIDER, provider.className)

    /**
     * Make a just-placed instance draw itself now — an explicit `APPWIDGET_UPDATE`
     * to its own provider, so an unbound tile shows its "einrichten" state (and its
     * tap into configuration) instead of an empty frame until the next refresh.
     */
    fun nudge(ctx: Context, appWidgetId: Int, providerClass: String?) {
        val cls = providerClass?.ifBlank { null } ?: return
        val i = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
            .setComponent(ComponentName(ctx.packageName, cls))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(appWidgetId))
        runCatching { ctx.sendBroadcast(i) }
    }

    private fun callback(ctx: Context, provider: ComponentName): PendingIntent {
        // MUTABLE is not a detail here: the host fills the freshly assigned
        // EXTRA_APPWIDGET_ID into this very intent, and an immutable one would
        // arrive without it.
        val mutable =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            ctx, 700_000 + (provider.className.hashCode() and 0xFFF), pinIntent(ctx, provider),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
    }
}

/**
 * The `successCallback` receiver (#105). It runs with our identity (the host only
 * fires our own [PendingIntent]), so it is not exported.
 */
class WidgetPinReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        // No id means no widget to draw; a config activity that already bound it draws it itself.
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        if (WidgetStore.entityId(context, appWidgetId) != null) return
        WidgetPin.nudge(context.applicationContext, appWidgetId, intent.getStringExtra(WidgetPin.EXTRA_PROVIDER))
    }
}
