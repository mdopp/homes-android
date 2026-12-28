package cloud.dopp.homes.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.dokumente.DokumenteActivity
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.einrichtung.Bilder
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.energie.EnergieActivity
import cloud.dopp.homes.freund.FotosActivity
import cloud.dopp.homes.freund.OrdnerActivity
import cloud.dopp.homes.hoeren.PlatteActivity
import cloud.dopp.homes.hoeren.SehenActivity
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.Reiter
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.kann.KannBereich
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kontakte.KontakteActivity
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.ZuhauseActivity
import cloud.dopp.homes.notizen.NotizenActivity
import cloud.dopp.homes.standort.StandortStore
import cloud.dopp.homes.teilen.GaesteActivity
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.widget.HomesPages

/**
 * The start screen's tiles (owner 2026-12-23: „eine Startseite, überall gleich“): the areas Homes puts there (`ort` `kachel`), its
 * names, pictures and order, three in a row; what is seldom needed are rows behind the gear (`ort` `zahnrad`, [EinstellungenActivity]).
 * Every tile is the same height and says a line: Homes' where it sends one, else a hint of what is there ([hinweis], owner
 * 2026-12-07). A small green dot marks an area the person has never opened on this phone; the areas there when the grid
 * first drew count as opened.
 */
object Ueberblick {

    /** One tile: its [key] (for „opened“), picture, name, the line of where it stands, what a tap does. */
    class Bereich(val id: String, val key: String, @DrawableRes val bild: Int, val name: String, val stand: String?, val neu: String? = null, val tap: () -> Unit)

    /** Homes' word for the tile „Hören“, and for where its rows are. */
    const val HOEREN = "hoeren"

    /** How many tiles a row holds. */
    private const val SPALTEN = 3

    /** The tile or row [id] names, for its icon on the home screen. */
    fun fuer(a: Activity, id: String?): Bereich? = (bereiche(a, KACHEL) + bereiche(a, HOEREN)).find { it.id == id }

    /** The areas Homes puts at [ort], in its order and words; none before it said what the box can do. */
    fun bereiche(a: Activity, ort: String): List<Bereich> {
        val kann = KannStore.kann(a) ?: return emptyList()
        val e = EinrichtungStore.einrichtung(a)
        val von = e?.bereiche.orEmpty()
        val zeilen = e?.module.orEmpty().associateBy { it.name }
        return kann.bereiche.orEmpty().filter { it.ort == ort }.mapNotNull { b ->
            val zeile = zeilen[b.id]
            val stand = eigenerStand(a, kann, b.id) ?: zeile?.stand ?: von[b.id]?.stand
            // the key the tile had before, so no area opened then is „neu“ again
            val key = when {
                b.id == KannKey.ENERGIE -> b.id
                zeile?.oeffnen == true -> MODUL + b.id
                else -> b.id
            }
            tippen(a, kann, b, zeile?.tippen)?.let { Bereich(b.id, key, Bilder.fuer(b.icon), b.name, stand, zeile?.neu ?: von[b.id]?.neu, it) }
        }
    }

    /** What only this phone knows of an area: Dateien off here, the location not recorded here; null: Homes' line stands. */
    private fun eigenerStand(a: Activity, kann: Kann, id: String): String? = when {
        id == DATEIEN && Laufwerk.angeboten(kann) && !Laufwerk.an(a) -> a.getString(R.string.laufwerk_kachel_aus)
        id == STANDORT && !StandortStore(a).an() -> a.getString(R.string.standort_kachel_aus)
        else -> null
    }

    /** What a tap on [b] does: the app's own screen, the archive, the row's target [ziel] or its page in Homes; null: nothing to open. */
    private fun tippen(a: Activity, kann: Kann, b: KannBereich, ziel: String?): (() -> Unit)? {
        eigenerBildschirm(a, kann, b)?.let { return it }
        if (b.nurTelefon) return null // a screen this app does not have
        val base = ServerStore.baseUrl(a)
        val seite = base?.let { b.pfad?.let { p -> HomesPages.url(it, p) } }
        val url = when {
            b.id == KannKey.ARCHIV -> StartAngebot.archiv(kann, base)
            b.id == KannKey.APPS -> kann.appsUrl ?: seite // Laib's list itself; else Homes' /apps leads there
            b.ort == HOEREN -> seite // Homes' own page, not the service's
            else -> ziel ?: seite
        }
        return url?.let { { Abschnitte.oeffnen(a, it.toUri()) } }
    }

    /** The app's own screen for [b]; null where the app has none. */
    private fun eigenerBildschirm(a: Activity, kann: Kann, b: KannBereich): (() -> Unit)? {
        if (ServerStore.zuGast(a)) FREUND[b.id]?.let { s -> return { a.startActivity(Intent(a, s)) } }
        if (b.id == DATEIEN && Laufwerk.angeboten(kann)) return { ZuhauseActivity.oeffnen(a) } // the phone's own files app; else Homes' page
        if (b.id == HOEREN) return hoeren(a)
        val i = if (b.id in HOEREN_TEILE) HoerenActivity.intent(a, if (b.id == KannKey.PODCASTS) Reiter.ALLES else Reiter.MUSIK) else SCHIRME[b.id]?.let { Intent(a, it) }
        return i?.let { { a.startActivity(it) } }
    }

    /** „Hören“: the one page where the box has a part of it, else its only row; none (a Homes before them): its page. */
    private fun hoeren(a: Activity): (() -> Unit)? {
        val reihen = bereiche(a, HOEREN)
        return if (reihen.any { it.id in HOEREN_TEILE }) ({ a.startActivity(HoerenActivity.intent(a)) }) else reihen.singleOrNull()?.tap
    }

    /** Draw the grid into [group], [section] gone without a tile; faint while what it shows is the last thing known. */
    fun zeichnen(a: Activity, section: View?, group: ViewGroup?) {
        group ?: return
        val bereiche = bereiche(a, KACHEL)
        val gesehen = gesehen(a, bereiche.map { it.key })
        val neuGesehen = neuGesehen(a)
        group.removeAllViews()
        bereiche.chunked(SPALTEN).forEach { reihe ->
            val zeile = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            // new: never opened here, or Homes says something is new in it that the person has not opened since
            reihe.forEach { b -> zeile.addView(kachel(a, zeile, b, b.key !in gesehen || (b.neu != null && neuGesehen[b.key] != b.neu))) }
            repeat(SPALTEN - reihe.size) { zeile.addView(Space(a), zelle(a)) } // the last row keeps the columns' width
            group.addView(zeile)
        }
        group.alpha = if (Verbindung.stand(a) != null) GRAU else 1f
        section?.isVisible = bereiche.isNotEmpty()
        section?.findViewById<View>(R.id.ueberblick_halten)?.isVisible = KachelIcon.geht(a)
    }

    /** A tile's line while Homes says none (an older Homes, its backend silent): what is there, never an empty tile. */
    private fun hinweis(ctx: Context, key: String): String = ctx.getString(
        when (key.removePrefix(MODUL)) {
            KannKey.AUFTRAEGE -> R.string.hinweis_auftraege
            KannKey.ARCHIV -> R.string.hinweis_archiv
            KannKey.ENERGIE -> R.string.hinweis_energie
            "dokumente" -> R.string.hinweis_dokumente
            STANDORT -> R.string.hinweis_standort
            KannKey.EINKAUF -> R.string.hinweis_einkauf
            "notizen" -> R.string.hinweis_notizen
            KONTAKTE -> R.string.hinweis_kontakte
            KannKey.GAESTE -> R.string.hinweis_gaeste
            HOEREN -> R.string.hinweis_hoeren
            "gesehen" -> R.string.hinweis_sehen
            DATEIEN -> R.string.laufwerk_kachel_an
            else -> R.string.wort_antippen
        },
    )

    /** A guest's „Hören“ says the parts they have, not the household's; a friend's own tiles that they are there from anywhere. */
    private fun teile(a: Activity, b: Bereich): String? = when {
        !ServerStore.zuGast(a) -> null
        b.id == HOEREN -> bereiche(a, HOEREN).joinToString { it.name }
        b.id in FREUND -> a.getString(R.string.hinweis_freund)
        else -> null
    }

    private fun zelle(ctx: Context) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        val m = ctx.resources.getDimensionPixelSize(R.dimen.bereich_abstand)
        setMargins(m, m, m, m)
    }

    private fun kachel(a: Activity, zeile: ViewGroup, b: Bereich, neu: Boolean): View =
        a.layoutInflater.inflate(R.layout.item_bereich, zeile, false).apply {
            layoutParams = zelle(a)
            findViewById<ImageView>(R.id.bereich_bild).run {
                setImageResource(b.bild)
                imageTintList = a.getColorStateList(KachelIcon.farbe(b.id))
            }
            findViewById<TextView>(R.id.bereich_name).text = b.name
            // once, while new: what is new („neu: Tags benennen …“), else its line
            val stand = if (neu) {
                b.neu?.let { a.getString(R.string.bereich_neu_was, it) } ?: b.stand ?: a.getString(R.string.bereich_neu)
            } else {
                b.stand
            }
            findViewById<TextView>(R.id.bereich_stand).text = teile(a, b) ?: stand ?: hinweis(a, b.key)
            findViewById<TextView>(R.id.bereich_neu).isVisible = neu
            setOnClickListener {
                geoeffnet(a, b.key, b.neu)
                b.tap()
            }
            when {
                b.id == HOEREN && bereiche(a, HOEREN).any { it.id == KannKey.PODCASTS } -> KachelIcon.halten(this) { KachelIcon.hoeren(a, b) }
                else -> KachelIcon.halten(this, b)
            }
        }

    // --- opened on this phone -----------------------------------------------------------

    private const val PREFS = "start_bereiche"

    /** What a friend has besides (homes ADR 0012). */
    private val FREUND = mapOf(KannKey.FREUND_ORDNER to OrdnerActivity::class.java, KannKey.FREUND_FOTOS to FotosActivity::class.java)
    private val SCHIRME = mapOf(
        KannKey.EINKAUF to EinkaufActivity::class.java, KannKey.AUFTRAEGE to AuftraegeActivity::class.java, KONTAKTE to KontakteActivity::class.java,
        "gesehen" to SehenActivity::class.java, "notizen" to NotizenActivity::class.java, "dokumente" to DokumenteActivity::class.java,
        KannKey.GAESTE to GaesteActivity::class.java, KannKey.ENERGIE to EnergieActivity::class.java, KannKey.PLATTE to PlatteActivity::class.java, KannKey.DISCOGS to PlatteActivity::class.java,
    )
    private val HOEREN_TEILE = setOf(KannKey.PODCASTS, KannKey.MUSIK, KannKey.MUSIK_FUER_DICH, KannKey.RADIO)
    private const val ANGEFANGEN = "angefangen"
    private const val MODUL = "modul:"
    const val DATEIEN = "netzlaufwerk"
    private const val STANDORT = "standort"
    private const val KONTAKTE = "kontakte"
    private const val KACHEL = "kachel" // Homes' word for a tile of Start
    private const val NEU = "neu:"
    private const val GRAU = 0.45f

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The areas opened (or there at the first draw); the first draw marks [jetzt] all as opened. */
    fun gesehen(ctx: Context, jetzt: List<String>): Set<String> {
        val p = p(ctx)
        if (!p.getBoolean(ANGEFANGEN, false)) {
            p.edit {
                putBoolean(ANGEFANGEN, true)
                jetzt.forEach { putBoolean(it, true) }
            }
            return jetzt.toSet()
        }
        return jetzt.filter { p.getBoolean(it, false) }.toSet()
    }

    /** Opened: no dot, and what Homes said is new in it is seen. */
    private fun geoeffnet(ctx: Context, key: String, neu: String?) = p(ctx).edit {
        putBoolean(key, true)
        neu?.let { putString(NEU + key, it) }
    }

    /** What is new that the person has seen, by area. */
    private fun neuGesehen(ctx: Context): Map<String, String> =
        p(ctx).all.mapNotNull { (k, v) -> if (k.startsWith(NEU) && v is String) k.removePrefix(NEU) to v else null }.toMap()
}
