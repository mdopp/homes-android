package cloud.dopp.homes.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.Art
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MusikActivity
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.HoerenWidget
import cloud.dopp.homes.hoeren.player.SpielerActivity
import cloud.dopp.homes.widget.WidgetPin
import kotlin.concurrent.thread

/**
 * Every tile can become an icon (owner 2026-12-24: „jede Kachel kann zu einem Icon werden, indem man es lange drückt. Als
 * einheitliches pattern.“): held, Android asks whether to put it on the home screen, drawn as Homes' own icon.
 */
object KachelIcon {
    private const val ART = "kachel"

    /** The icon „Weiterhören“: what plays, or played last. */
    const val WEITER = "weiterhoeren"

    /** Before a playlist's id; before none „Dein Mix“. */
    const val MUSIK = "musik/"
    private const val GANZ = 432 // an adaptive icon's 108 dp, at the densest screen
    private const val COVER = 60 // a little over the 72 dp every mask shows
    private const val RAND = 106 // the picture inside what every mask leaves, its line as thick as the launcher icon's

    /** Whether this home screen takes icons from an app. */
    fun geht(ctx: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)

    /** Holding [v] offers [b] for the home screen, there called [name]. */
    fun halten(v: View, b: Ueberblick.Bereich, name: String = b.name) = halten(v) { anheften(v.context, b.id, name, b.bild) }

    /** Holding [v] does [tun], where icons can be put. */
    fun halten(v: View, tun: () -> Unit) {
        if (!geht(v.context)) return
        v.setOnLongClickListener {
            tun()
            true
        }
    }

    /** „Hören & Sehen“ held: which of two (owner 2026-12-24: „eines das direkt in die aktuellen Wiedergaben geht. Und ein generelles“). */
    fun hoeren(ctx: Context, b: Ueberblick.Bereich) {
        val weiter = ctx.getString(R.string.weiterhoeren)
        welches(ctx, weiter to { anheften(ctx, WEITER, weiter, R.drawable.ic_weiterhoeren) }, b.name to { anheften(ctx, b.id, b.name, b.bild) })
    }

    /** „Musik“ held: the page, the mix, or the widget with its buttons (owner 2026-12-25: „die Musik richtig auf den Homescreen bekommen“). */
    fun musik(ctx: Context, b: Ueberblick.Bereich, name: String) {
        val mix = ctx.getString(R.string.musik_mix)
        welches(
            ctx, name to { anheften(ctx, b.id, name, b.bild) }, mix to { musik(ctx, MOrt(Art.PLAYLIST), mix) },
            ctx.getString(R.string.kachel_player) to { WidgetPin.request(ctx, HoerenWidget::class.java) },
        )
    }

    private fun welches(ctx: Context, vararg wahl: Pair<String, () -> Unit>) {
        AlertDialog.Builder(ctx).setTitle(R.string.kachel_welches).setItems(wahl.map { it.first }.toTypedArray()) { _, i -> wahl[i].second() }.show()
    }

    /** „Dein Mix“ or a playlist, held in the music (owner 2026-12-25). */
    fun musik(ctx: Context, o: MOrt, name: String) {
        thread {
            val s = Sammlung.von(ctx)
            val cover = Lieder.bild(s.lieder(o.copy(was = o.was.ifEmpty { s.mix.orEmpty() })))?.let { Bilder.holen(ctx, listOf(it)) }
            anheften(ctx, MUSIK + o.was, name, if (cover == null) bild(ctx, R.drawable.ic_playlist) else ganz(ctx) { it.drawBitmap(cover, null, Rect(COVER, COVER, GANZ - COVER, GANZ - COVER), Paint(Paint.FILTER_BITMAP_FLAG)) })
        }
    }

    private fun anheften(ctx: Context, id: String, name: String, @DrawableRes bild: Int) = anheften(ctx, id, name, bild(ctx, bild))

    private fun anheften(ctx: Context, id: String, name: String, bild: Bitmap) {
        // each its own task, opened anew: a tap never brings back another tile's screen
        val i = Intent(Intent.ACTION_VIEW, Uri.fromParts(ART, id, null), ctx, KachelActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ShortcutManagerCompat.requestPinShortcut(ctx, ShortcutInfoCompat.Builder(ctx, "$ART:$id").setShortLabel(name).setIcon(IconCompat.createWithAdaptiveBitmap(bild)).setIntent(i).build(), null)
    }

    /** The tile's picture in the launcher icon's green on its ground. */
    fun bild(ctx: Context, @DrawableRes bild: Int): Bitmap = ganz(ctx) { c ->
        ContextCompat.getDrawable(ctx, bild)?.mutate()?.apply {
            setTint(ctx.getColor(R.color.terminal_green))
            setBounds(RAND, RAND, GANZ - RAND, GANZ - RAND)
            draw(c)
        }
    }

    private fun ganz(ctx: Context, malen: (Canvas) -> Unit): Bitmap = createBitmap(GANZ, GANZ).applyCanvas {
        drawColor(ctx.getColor(R.color.terminal_ground))
        malen(this)
    }
}

/** A tile's icon was tapped: what a tap on the tile does, over the start screen, where the way back leads. No screen of its own. */
class KachelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.data?.schemeSpecificPart
        startActivity(Intent(this, HomeActivity::class.java))
        when {
            id == KachelIcon.WEITER -> startActivities(SpielerActivity.hinterListe(this))
            id?.startsWith(KachelIcon.MUSIK) == true -> startActivity(MusikActivity.intent(this, MOrt(Art.PLAYLIST, id.removePrefix(KachelIcon.MUSIK))))
            else -> Ueberblick.fuer(this, id)?.tap?.invoke()
        }
        finish()
    }
}
