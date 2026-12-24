package cloud.dopp.homes.hoeren.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R

/**
 * „Hören“, the podcasts and audiobooks, as an app's icon beside Homes and „Zuhause“ (owner 2026-12-24: „Die sehen auch
 * sehr unterschiedlich aus.“, „es sind nicht nur Podcasts!“): the launcher draws it as every app's, which a widget cannot copy. Its alias is off in the manifest
 * and on once the list was opened here. In a task of its own, or a tap would only bring Homes back as it was left.
 */
class PodcastsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(PlayerListeActivity.intent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    companion object {
        /** Its shortcut on the home screen. */
        const val ID = "hoeren"

        /** Android asks the person whether to put it on the home screen, as for „Zuhause“. */
        fun anheften(ctx: Context) = ShortcutManagerCompat.requestPinShortcut(
            ctx,
            ShortcutInfoCompat.Builder(ctx, ID).setShortLabel(ctx.getString(R.string.hoeren_widget)).setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_podcasts))
                .setIntent(PlayerListeActivity.intent(ctx).setAction(Intent.ACTION_VIEW)).build(),
            null,
        )

        /** The icon's component; its name is part of every home screen that holds it, so it stays. */
        fun symbol(ctx: Context) = ComponentName(ctx.packageName, "cloud.dopp.homes.hoeren.player.Podcasts")

        fun zeigen(ctx: Context) =
            ctx.packageManager.setComponentEnabledSetting(symbol(ctx), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
    }
}
