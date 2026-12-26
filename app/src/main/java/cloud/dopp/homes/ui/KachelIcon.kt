package cloud.dopp.homes.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.hoeren.musik.Art
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MusikActivity
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.HoerenWidget
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.Reiter
import cloud.dopp.homes.hoeren.player.SpielerActivity
import cloud.dopp.homes.hoeren.player.Stueck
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
    const val ALBUM = "album/"
    const val SENDER = "sender/"
    private const val GANZ = 432 // an adaptive icon's 108 dp, at the densest screen
    private const val COVER = 60 // a little over the 72 dp every mask shows
    private const val LOGO = 96
    private const val RAND = 106 // the picture inside what every mask leaves, its line as thick as the launcher icon's

    /** Whether this home screen takes icons from an app. */
    fun geht(ctx: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)

    /** Holding [v] offers [b] for the home screen. */
    fun halten(v: View, b: Ueberblick.Bereich) = halten(v) { anheften(v.context, b.id, b.name, b.bild) }

    /** Holding [v] does [tun], where icons can be put. */
    fun halten(v: View, tun: () -> Unit) {
        if (!geht(v.context)) return
        v.setOnLongClickListener {
            tun()
            true
        }
    }

    /** „Hören“ held: what plays, the music, the page, or the widget with its buttons (owner 2026-12-25: „alle drei verschiedenen“). */
    fun hoeren(ctx: Activity, b: Ueberblick.Bereich) {
        fun icon(id: String, name: String, @DrawableRes bild: Int) = name to { anheften(ctx, id, name, bild) }
        val musik = Ueberblick.bereiche(ctx, Ueberblick.HOEREN).firstOrNull { it.id == KannKey.MUSIK_FUER_DICH }?.let { icon(it.id, ctx.getString(R.string.musik), it.bild) }
        val seiten = listOfNotNull(icon(WEITER, ctx.getString(R.string.weiterhoeren), R.drawable.ic_weiterhoeren), musik, icon(b.id, b.name, b.bild))
        welches(ctx, seiten + (ctx.getString(R.string.kachel_player) to { WidgetPin.request(ctx, HoerenWidget::class.java) }))
    }

    private fun welches(ctx: Context, wahl: List<Pair<String, () -> Unit>>) {
        AlertDialog.Builder(ctx).setTitle(R.string.kachel_welches).setItems(wahl.map { it.first }.toTypedArray()) { _, i -> wahl[i].second() }.show()
    }

    /** „Dein Mix“, a playlist or an album, held in the music (owner 2026-12-25). */
    fun musik(ctx: Context, o: MOrt, name: String) = cover(ctx, (if (o.art == Art.ALBUM) ALBUM else MUSIK) + o.was, name, R.drawable.ic_playlist, COVER) {
        val s = Sammlung.von(ctx)
        listOfNotNull(if (o.art == Art.ALBUM) Lieder.bild(o.was) else Lieder.bild(s.lieder(o.copy(was = o.was.ifEmpty { s.mix.orEmpty() }))))
    }

    /** A station held in the list; its logo whole inside every mask. */
    fun sender(ctx: Context, s: Stueck) = cover(ctx, SENDER + s.id, s.titel, R.drawable.ic_lautsprecher, LOGO) { Bilder.quellen(Ablage.von(ctx), s) }

    /** An icon that looks like what it opens; [zeichen] where no picture is to be had. */
    private fun cover(ctx: Context, id: String, name: String, @DrawableRes zeichen: Int, rand: Int, quellen: () -> List<String>) {
        if (!geht(ctx)) return
        thread {
            val b = Bilder.holen(ctx, quellen()) ?: return@thread anheften(ctx, id, name, zeichen)
            val k = (GANZ / 2f - rand) / maxOf(b.width, b.height)
            val wo = RectF(GANZ / 2f - k * b.width, GANZ / 2f - k * b.height, GANZ / 2f + k * b.width, GANZ / 2f + k * b.height)
            anheften(ctx, id, name, ganz(ctx) { it.drawBitmap(b, null, wo, Paint(Paint.FILTER_BITMAP_FLAG)) })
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
            id?.startsWith(KachelIcon.MUSIK) == true -> startActivities(arrayOf(HoerenActivity.intent(this, Reiter.MUSIK), MusikActivity.intent(this, MOrt(Art.PLAYLIST, id.removePrefix(KachelIcon.MUSIK)))))
            id?.startsWith(KachelIcon.ALBUM) == true -> startActivities(arrayOf(HoerenActivity.intent(this, Reiter.MUSIK), MusikActivity.intent(this, MOrt(Art.ALBUM, id.removePrefix(KachelIcon.ALBUM)))))
            id?.startsWith(KachelIcon.SENDER) == true -> startActivities(arrayOf(HoerenActivity.intent(this, Reiter.RADIO), SpielerActivity.intent(this, id.removePrefix(KachelIcon.SENDER))))
            else -> Ueberblick.fuer(this, id)?.tap?.invoke()
        }
        finish()
    }
}
