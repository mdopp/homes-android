package cloud.dopp.homes.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.get
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.hoeren.musik.Art
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MusikActivity
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.HoerenWidget
import cloud.dopp.homes.hoeren.player.RaumActivity
import cloud.dopp.homes.hoeren.player.Reiter
import cloud.dopp.homes.hoeren.player.SpielerActivity
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.WidgetPin
import kotlin.concurrent.thread

/**
 * Every tile can become an icon (owner 2026-12-24: „jede Kachel kann zu einem Icon werden, indem man es lange drückt. Als
 * einheitliches pattern.“): held, Android asks whether to put it on the home screen, drawn as Homes' own icon in its
 * area's colour, its line glowing (owner 2026-12-25: „das cooperate Design behalten aber etwas weniger langweilig“).
 */
object KachelIcon {
    private const val ART = "kachel"

    /** The icon „Weiterhören“: what plays, or played last. */
    const val WEITER = "weiterhoeren"

    /** Before a playlist's id; before none „Dein Mix“. */
    const val MUSIK = "musik/"
    const val ALBUM = "album/"
    const val SENDER = "sender/"

    /** Before a podcast's feed: its newest episode. */
    const val PODCAST = "podcast/"
    /** Before a speaker's id: what plays there. */
    internal const val RAUM = "raum/"

    /** Before a part of „Hören“ by its name. */
    private const val TEIL = "teil/"
    private const val FARBIG = "farbig4"

    /** What „Dateien“ was on the home screen until 2026-12-26 (owner: „immer die gleichen Icons und Namen“). */
    private const val ZUHAUSE = "zuhause"
    private const val GANZ = 432 // an adaptive icon's 108 dp, at the densest screen
    private const val COVER = 60 // a little over the 72 dp every mask shows
    private const val LOGO = 96
    private const val RAND = 106 // the picture inside what every mask leaves, its line as thick as the launcher icon's
    private const val SCHEIN = 9f
    private const val VOLL = 255
    private const val GLEICH = 24 // edges this near to each other are one colour

    /** Whether this home screen takes icons from an app; a guest's would outlast the visit. */
    fun geht(ctx: Context) = !ServerStore.zuGast(ctx) && ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)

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

    /** The tile [id] offered unasked, once it does something: not to who has its icon. */
    fun anbieten(a: Activity, id: String) {
        if (geht(a) && ShortcutManagerCompat.getShortcuts(a, ShortcutManagerCompat.FLAG_MATCH_PINNED).none { it.id == "$ART:$id" || it.id == ZUHAUSE }) {
            Ueberblick.fuer(a, id)?.let { anheften(a, id, it.name, it.bild) }
        }
    }

    /** „Hören“ held: what plays, the music, the page, or the widget with its buttons (owner 2026-12-25: „alle drei verschiedenen“). */
    fun hoeren(ctx: Activity, b: Ueberblick.Bereich) {
        fun icon(id: String, name: String, @DrawableRes bild: Int) = name to { anheften(ctx, id, name, bild) }
        val musik = Ueberblick.bereiche(ctx, Ueberblick.HOEREN).firstOrNull { it.id == KannKey.MUSIK_FUER_DICH }?.let { icon(it.id, ctx.getString(R.string.musik), it.bild) }
        val seiten = listOfNotNull(icon(WEITER, ctx.getString(R.string.weiterhoeren), R.drawable.ic_weiterhoeren), musik, icon(b.id, b.name, b.bild))
        welches(ctx, seiten + (ctx.getString(R.string.kachel_player) to { WidgetPin.request(ctx, HoerenWidget::class.java) }))
    }

    private fun welches(a: Activity, wahl: List<Pair<String, () -> Unit>>) = Frage.wahl(a, R.string.kachel_welches, wahl.map { it.first }) { wahl[it].second() }

    /** „Dein Mix“, a playlist or an album, held in the music (owner 2026-12-25). */
    fun musik(ctx: Context, o: MOrt, name: String) = cover(ctx, (if (o.art == Art.ALBUM) ALBUM else MUSIK) + o.was, name, R.drawable.ic_playlist, COVER) {
        val s = Sammlung.von(ctx)
        listOfNotNull(if (o.art == Art.ALBUM) Lieder.bild(o.was) else Lieder.bild(s.lieder(o.copy(was = o.was.ifEmpty { s.mix.orEmpty() }))))
    }

    /** A station held in the list; its logo whole inside every mask. */
    fun sender(ctx: Context, s: Stueck) = cover(ctx, SENDER + s.id, s.titel, R.drawable.ic_lautsprecher, LOGO) { Bilder.quellen(Ablage.von(ctx), s) }

    /** A podcast: its icon plays the newest episode (owner 2026-12-26: „direkt in die neueste Folge“). */
    fun podcast(ctx: Context, feed: String) = Ablage.von(ctx).podcasts.firstOrNull { it.feed == feed }?.let { p -> cover(ctx, PODCAST + feed, p.titel, R.drawable.ic_modul_podcasts, COVER) { Bilder.quellen(p) } } ?: Unit

    /** An icon that looks like what it opens; [zeichen] where no picture is to be had. */
    private fun cover(ctx: Context, id: String, name: String, @DrawableRes zeichen: Int, rand: Int, quellen: () -> List<String>) {
        if (!geht(ctx)) return
        thread {
            val b = Bilder.holen(ctx, quellen()) ?: return@thread anheften(ctx, id, name, zeichen)
            anheften(ctx, id, name, cover(ctx, b, rand))
        }
    }

    /** [b] on its own edge's colour, so that no frame of ours shows around it (owner 2026-12-26: „ein kleiner Rahmen um das Logo“); one whose edges differ fills the icon. */
    fun cover(ctx: Context, b: Bitmap, rand: Int): Bitmap {
        val kanten = listOf(b[b.width / 2, 0], b[b.width / 2, b.height - 1], b[0, b.height / 2], b[b.width - 1, b.height / 2])
        val deckt = kanten.all { Color.alpha(it) == VOLL }
        val eins = deckt && listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).all { f -> kanten.maxOf(f) - kanten.minOf(f) <= GLEICH }
        val k = (GANZ / 2f - if (deckt && !eins) minOf(rand, COVER) else rand) / maxOf(b.width, b.height)
        val wo = RectF(GANZ / 2f - k * b.width, GANZ / 2f - k * b.height, GANZ / 2f + k * b.width, GANZ / 2f + k * b.height)
        return ganz(ctx) {
            if (eins) it.drawColor(kanten[0])
            it.drawBitmap(b, null, wo, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun anheften(ctx: Context, id: String, name: String, @DrawableRes bild: Int) = anheften(ctx, id, name, bild(ctx, bild, farbe(id)))

    private fun anheften(ctx: Context, id: String, name: String, bild: Bitmap) {
        ShortcutManagerCompat.requestPinShortcut(ctx, ShortcutInfoCompat.Builder(ctx, "$ART:$id").setShortLabel(name).setIcon(IconCompat.createWithAdaptiveBitmap(bild)).setIntent(intent(ctx, id)).build(), null)
    }

    /** What a notice's or a widget's tap opens, as an icon does: the app's own screens, wherever they stand, do not lie below it (owner 2026-12-28). */
    fun auf(ctx: Context, id: String): PendingIntent = PendingIntent.getActivity(ctx, 0, intent(ctx, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun raum(ctx: Context, box: String) = auf(ctx, RAUM + box)

    fun teil(ctx: Context, r: Reiter) = auf(ctx, TEIL + r.name)

    /** The screens behind [id], the upper last; empty: a tile's own. */
    fun schirme(ctx: Context, id: String): Array<Intent> {
        fun was(vor: String) = id.takeIf { it.startsWith(vor) }?.removePrefix(vor)
        was(MUSIK)?.let { return arrayOf(MusikActivity.intent(ctx, MOrt(Art.PLAYLIST, it))) }
        was(ALBUM)?.let { return arrayOf(MusikActivity.intent(ctx, MOrt(Art.ALBUM, it))) }
        was(TEIL)?.let { t -> return arrayOf(HoerenActivity.intent(ctx, Reiter.entries.firstOrNull { it.name == t } ?: Reiter.ALLES)) }
        was(SENDER)?.let { return arrayOf(HoerenActivity.intent(ctx, Reiter.RADIO), SpielerActivity.intent(ctx, it)) }
        was(PODCAST)?.let { return arrayOf(HoerenActivity.podcast(ctx, it), SpielerActivity.neueste(ctx, it)) }
        was(RAUM)?.let { return arrayOf(HoerenActivity.intent(ctx), RaumActivity.intent(ctx, it)) }
        return if (id == WEITER) SpielerActivity.hinterListe(ctx) else emptyArray()
    }

    /** Each its own task, opened anew: a tap never brings back another tile's screen. */
    internal fun intent(ctx: Context, id: String) = Intent(Intent.ACTION_VIEW, Uri.fromParts(ART, id, null), ctx, KachelActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    /** The colour of the area [id], or of what an icon [id] opens in it. */
    @ColorRes
    fun farbe(id: String): Int = when (id) {
        "gesehen" -> R.color.bereich_sehen
        "netzlaufwerk", "dokumente", "notizen", KannKey.ARCHIV, KannKey.FREUND_ORDNER -> R.color.bereich_papier
        KannKey.EINKAUF -> R.color.bereich_einkauf
        "kontakte", "standort", KannKey.GAESTE -> R.color.bereich_menschen
        KannKey.ENERGIE, KannKey.AUFTRAEGE -> R.color.bereich_haus
        else -> R.color.bereich_hoeren // the page, its parts, a playlist, an album, a station
    }

    /** The tile's picture as an icon: its line in [farbe], with a narrow glow, on the launcher icon's own ground (owner 2026-12-26: the tinted one was „etwas blurry“). */
    fun bild(ctx: Context, @DrawableRes bild: Int, @ColorRes farbe: Int): Bitmap = ganz(ctx) { c ->
        val nacht = Configuration(ctx.resources.configuration).apply { uiMode = Configuration.UI_MODE_NIGHT_YES }
        val f = ctx.createConfigurationContext(nacht).getColor(farbe) // the ground is dark in both themes
        val linie = createBitmap(GANZ, GANZ).applyCanvas {
            ContextCompat.getDrawable(ctx, bild)?.mutate()?.apply {
                setTint(f)
                setBounds(RAND, RAND, GANZ - RAND, GANZ - RAND)
                draw(this@applyCanvas)
            }
        }
        val wo = IntArray(2)
        val schein = linie.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(SCHEIN, BlurMaskFilter.Blur.NORMAL) }, wo)
        c.drawBitmap(schein, wo[0].toFloat(), wo[1].toFloat(), Paint().apply { color = ColorUtils.setAlphaComponent(f, 110) })
        c.drawBitmap(linie, 0f, 0f, null)
    }

    /** The icons already on the home screen take their colour too, once, „Zuhause“ its tile's name and picture; those with a cover have their own. */
    fun faerben(a: Activity) {
        val p = a.getSharedPreferences(ART, Context.MODE_PRIVATE)
        if (p.getBoolean(FARBIG, false) || KannStore.kann(a) == null) return
        p.edit { putBoolean(FARBIG, true) }
        val da = ShortcutManagerCompat.getShortcuts(a, ShortcutManagerCompat.FLAG_MATCH_PINNED)
        thread {
            val ablage = Ablage.von(a)
            val sender = da.mapNotNull { s ->
                val b = ablage.sender?.firstOrNull { "$ART:$SENDER${it.id}" == s.id }?.let { Bilder.holen(a, Bilder.quellen(ablage, it)) }
                b?.let { ShortcutInfoCompat.Builder(a, s.id).setShortLabel(s.shortLabel).setIntents(s.intents).setIcon(IconCompat.createWithAdaptiveBitmap(cover(a, it, LOGO))).build() }
            }
            if (sender.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(a, sender)
        }
        val neu = da.mapNotNull { s ->
            val alt = s.id == ZUHAUSE
            val id = if (alt) Ueberblick.DATEIEN else s.id.removePrefix("$ART:")
            val b = Ueberblick.fuer(a, id)
            val bild = if (id == WEITER) R.drawable.ic_weiterhoeren else b?.bild
            bild?.let { ShortcutInfoCompat.Builder(a, s.id).setShortLabel(b?.name?.takeIf { alt } ?: s.shortLabel).setIntents(if (alt) arrayOf(intent(a, id)) else s.intents).setIcon(IconCompat.createWithAdaptiveBitmap(bild(a, it, farbe(id)))).build() }
        }
        if (neu.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(a, neu)
    }

    private fun ganz(ctx: Context, malen: (Canvas) -> Unit): Bitmap = createBitmap(GANZ, GANZ).applyCanvas {
        drawColor(ctx.getColor(R.color.terminal_ground))
        malen(this)
    }
}

/**
 * A tile's icon was tapped: what a tap on the tile does, and back leads to the home screen it came from (owner 2026-12-28);
 * from a player first down to „Hören“. No screen of its own.
 */
class KachelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.data?.schemeSpecificPart
        val schirme = id?.let { KachelIcon.schirme(this, it) }.orEmpty()
        val kachel = Ueberblick.fuer(this, id)
        when {
            schirme.isNotEmpty() -> startActivities(schirme)
            kachel != null -> {
                Kopf.kommtVonAussen()
                kachel.tap()
            }
            else -> startActivity(Intent(this, HomeActivity::class.java)) // the box has it no more
        }
        finish()
    }
}
