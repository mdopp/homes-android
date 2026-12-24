package cloud.dopp.homes.laufwerk

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R

/**
 * „Zuhause“ as an app's icon (owner 2026-12-22: „Ich hätte es eher wie ein App-Icon gesehen, ähnlich wie Drive.“): a
 * second launcher icon of this app, an alias of [ZuhauseActivity] that is off in the manifest and on while the feature
 * is ([Laufwerk]). A long press offers the folders. Android puts no app's icon on the home screen for it, so a
 * shortcut that looks like it is offered there.
 */
object ZuhauseIcon {

    private const val PRAEFIX = "zuhause"

    /** The icon's component; its name is part of every home screen that holds it, so it stays. */
    fun alias(ctx: Context) = ComponentName(ctx.packageName, "cloud.dopp.homes.laufwerk.Zuhause")

    /** The folders at home for the icon's long press, in their order; none while switched off. */
    fun ordner(ctx: Context, hoechstens: Int): List<ShortcutInfoCompat> {
        if (!Laufwerk.moeglich() || !Laufwerk.an(ctx)) return emptyList()
        return Laufwerk.ordner(ctx).take(hoechstens).mapIndexed { i, name ->
            bauen(ctx, "$PRAEFIX:$name", name, name).setActivity(alias(ctx)).setRank(i).build()
        }
    }

    /** Whether to offer [id] for the home screen: this one takes shortcuts, and has none of it yet. */
    fun fehlt(ctx: Context, id: String = PRAEFIX): Boolean = Laufwerk.moeglich() && ShortcutManagerCompat.isRequestPinShortcutSupported(ctx) &&
        ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_PINNED).none { it.id == id }

    /** Android asks the person whether to put it on the home screen. */
    fun anheften(ctx: Context) {
        ShortcutManagerCompat.requestPinShortcut(ctx, bauen(ctx, PRAEFIX, ctx.getString(R.string.laufwerk_zuhause), null).build(), null)
    }

    private fun bauen(ctx: Context, id: String, name: String, ordner: String?) =
        ShortcutInfoCompat.Builder(ctx, id).setShortLabel(name).setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_zuhause))
            .setIntent(ZuhauseActivity.intent(ctx, ordner).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
}
