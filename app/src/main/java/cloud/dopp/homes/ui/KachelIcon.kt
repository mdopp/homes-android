package cloud.dopp.homes.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R

/**
 * Every tile can become an icon (owner 2026-12-24: „jede Kachel kann zu einem Icon werden, indem man es lange drückt. Als
 * einheitliches pattern.“): held, Android asks whether to put it on the home screen, drawn as Homes' own icon.
 */
object KachelIcon {
    private const val ART = "kachel"
    private const val GANZ = 432 // an adaptive icon's 108 dp, at the densest screen
    private const val RAND = 106 // the picture inside what every mask leaves, its line as thick as the launcher icon's

    /** Whether this home screen takes icons from an app. */
    fun geht(ctx: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)

    /** Holding [v] offers [b] for the home screen, there called [name]. */
    fun halten(v: View, b: Ueberblick.Bereich, name: String = b.name) {
        if (!geht(v.context)) return
        v.setOnLongClickListener {
            val ctx = v.context
            // each its own task, opened anew: a tap never brings back another tile's screen
            val i = Intent(Intent.ACTION_VIEW, Uri.fromParts(ART, b.id, null), ctx, KachelActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ShortcutManagerCompat.requestPinShortcut(ctx, ShortcutInfoCompat.Builder(ctx, "$ART:${b.id}").setShortLabel(name).setIcon(IconCompat.createWithAdaptiveBitmap(bild(ctx, b.bild))).setIntent(i).build(), null)
        }
    }

    /** The tile's picture in the launcher icon's green on its ground. */
    fun bild(ctx: Context, @DrawableRes bild: Int): Bitmap = createBitmap(GANZ, GANZ).also { b ->
        b.eraseColor(ctx.getColor(R.color.terminal_ground))
        ContextCompat.getDrawable(ctx, bild)?.mutate()?.apply {
            setTint(ctx.getColor(R.color.terminal_green))
            setBounds(RAND, RAND, GANZ - RAND, GANZ - RAND)
            draw(Canvas(b))
        }
    }
}

/** A tile's icon was tapped: what a tap on the tile does; the start screen when the box no longer has it. No screen of its own. */
class KachelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ueberblick.fuer(this, intent.data?.schemeSpecificPart)?.tap?.invoke() ?: startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }
}
