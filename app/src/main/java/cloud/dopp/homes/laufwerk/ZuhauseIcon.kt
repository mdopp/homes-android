package cloud.dopp.homes.laufwerk

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.KachelIcon

/**
 * „Zuhause“ on the home screen (owner 2026-12-22: „Ich hätte es eher wie ein App-Icon gesehen, ähnlich wie Drive.“):
 * the icon the tile Dateien gives when held, and that is offered right after the switch.
 */
object ZuhauseIcon {

    const val ID = "zuhause"

    /** Whether to offer it for the home screen: this one takes shortcuts, and has none of ours yet. */
    fun fehlt(ctx: Context): Boolean = Laufwerk.moeglich() && ShortcutManagerCompat.isRequestPinShortcutSupported(ctx) &&
        ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_PINNED).none { it.id == ID }

    /** Android asks the person whether to put it on the home screen. */
    fun anheften(ctx: Context) {
        val i = ZuhauseActivity.intent(ctx).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val s = ShortcutInfoCompat.Builder(ctx, ID).setShortLabel(ctx.getString(R.string.laufwerk_zuhause))
            .setIcon(IconCompat.createWithAdaptiveBitmap(KachelIcon.bild(ctx, R.drawable.ic_zuhause, R.color.bereich_papier))).setIntent(i)
        ShortcutManagerCompat.requestPinShortcut(ctx, s.build(), null)
    }
}
