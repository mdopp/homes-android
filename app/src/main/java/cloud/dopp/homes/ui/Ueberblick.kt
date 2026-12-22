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
import cloud.dopp.homes.ausloeser.AusloeserActivity
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.einrichtung.Bilder
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.kann.KannBereich
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.kann.hat
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.ZuhauseActivity
import cloud.dopp.homes.teilen.AustauschActivity
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.widget.HomesPages

/**
 * „Alles auf einen Blick“ (the owner, 2026-11-27): one grid of tiles, three
 * in a row, for every area the person can open — the modules Homes lists
 * under „Öffnen“ (Dokumente, Zeitleiste, Musik, Rezepte, …, each with the
 * line Homes says where it stands), Energie (Homes' page, the house's power
 * and today's yield as its line, [EnergieKachel]), Auslöser and Dein Archiv as the box
 * offers them, the Aufträge on an admin's phone, „Kontakt teilen“ (the phone's own, always); Homes itself is the head's „Homes →“
 * (owner 2026-12-07, a tile before; no „Dokumente-Adresse“ tile: Homes' Dokumente page copies it, owner 2026-11-28). Each only while
 * it is there, as the rows were. Every tile is the same height and says a line: Homes' where it sends one, else a hint of
 * what is there ([hinweis], owner 2026-12-07). A small green dot
 * marks an area the person has never opened on this phone; the areas there
 * when the grid first drew count as opened.
 */
object Ueberblick {

    /** One tile: its [key] (for „opened“), picture, name, the line of where it stands, what a tap does. */
    class Bereich(val key: String, @DrawableRes val bild: Int, val name: String, val stand: String?, val neu: String? = null, val tap: () -> Unit)

    /** How many tiles a row holds. */
    private const val SPALTEN = 3

    /** The areas, in the order the grid shows them: Homes' list where it sends one (homes ADR 0001 §13), else the app's own. */
    private fun bereiche(a: Activity): List<Bereich> {
        val kann = KannStore.kann(a)
        return (kann?.bereiche?.let { katalog(a, kann, it) } ?: eigene(a, kann)) + listOfNotNull(zuhause(a, kann))
    }

    /** „Meine Dateien“ zu Hause (owner's field test 2026-12-22), the phone's own, while the box has the network drive; off, it leads to the switch. */
    private fun zuhause(a: Activity, kann: Kann?): Bereich? {
        if (!Laufwerk.moeglich() || kann?.module.orEmpty().none { it.name == "netzlaufwerk" && it.an }) return null
        val stand = a.getString(if (Laufwerk.an(a)) R.string.laufwerk_kachel_an else R.string.laufwerk_kachel_aus)
        return Bereich("zuhause", R.drawable.ic_modul_netzlaufwerk, a.getString(R.string.laufwerk_kurz), stand) { ZuhauseActivity.oeffnen(a) }
    }

    /**
     * The areas Homes lists for the app (`app`), in Homes' order and words: each opens its row's `ziel` or its page in
     * Homes; Dein Archiv the archive itself; a screen of the app's own its activity, and one this app does not know is
     * left out. The lines come from `/napi/einrichtung` by id — Energie's too, the web tile's (owner 2026-12-06: „Die
     * Energie Kachel gerne zurück.“), under the key it had before. Sprechen is no tile (owner 2026-12-07: „so wenig
     * dahinter“): it is the head's mic; Homes itself the head's link (owner 2026-12-07).
     */
    private fun katalog(a: Activity, kann: Kann, katalog: List<KannBereich>): List<Bereich> {
        val e = EinrichtungStore.einrichtung(a)
        val von = e?.bereiche.orEmpty()
        val zeilen = e?.module.orEmpty().associateBy { it.name }
        return katalog.filter { it.app && it.id != SPRECHEN && it.id != HOMES }.mapNotNull { b ->
            val zeile = zeilen[b.id]
            val stand = zeile?.stand ?: von[b.id]?.stand
            val neu = zeile?.neu ?: von[b.id]?.neu
            // the key the tile had in the app's own list, so no area opened before is „neu“ again
            val key = when {
                b.id == TEILEN_ID -> TEILEN
                b.id == KannKey.ENERGIE -> b.id
                zeile?.oeffnen == true -> MODUL + b.id
                else -> b.id
            }
            tippen(a, kann, b, zeile?.tippen)?.let { Bereich(key, Bilder.fuer(b.icon), b.name, stand, neu, it) }
        }
    }

    /** What a tap on [b] does: the app's own screen, the archive, the row's target [ziel] or its page in Homes; null: nothing to open. */
    private fun tippen(a: Activity, kann: Kann, b: KannBereich, ziel: String?): (() -> Unit)? {
        val base = ServerStore.baseUrl(a)
        val url = when {
            b.nurTelefon -> return eigenerBildschirm(b.id)?.let { c -> { a.startActivity(Intent(a, c)) } }
            b.id == KannKey.ARCHIV -> StartAngebot.archiv(kann, base)
            b.id == KannKey.APPS -> kann.appsUrl ?: base?.let { b.pfad?.let { p -> HomesPages.url(it, p) } } // Laib's list itself; else Homes' /apps leads there
            else -> ziel ?: base?.let { b.pfad?.let { p -> HomesPages.url(it, p) } }
        }
        return url?.let { { Abschnitte.oeffnen(a, it.toUri()) } }
    }

    /** The app's own screen for an area Homes marks `nur_telefon`; null for one this app does not have. */
    private fun eigenerBildschirm(id: String): Class<out Activity>? = when (id) {
        KannKey.AUSLOESER -> AusloeserActivity::class.java
        KannKey.AUFTRAEGE -> AuftraegeActivity::class.java
        TEILEN_ID -> AustauschActivity::class.java
        else -> null
    }

    /** The areas as the app listed them before Homes sent its list: against an older Homes. */
    private fun eigene(a: Activity, kann: Kann?): List<Bereich> {
        val e = EinrichtungStore.einrichtung(a)
        val base = ServerStore.baseUrl(a)
        // each area's line and what is new, as Homes says them (`bereiche`, homes-android#290)
        val von = e?.bereiche.orEmpty()
        val module = e?.oeffnen.orEmpty().filter { it.name != SPRECHEN }.map { m ->
            Bereich(MODUL + m.name, Bilder.fuer(m.icon), m.titel, m.stand ?: von[m.name]?.stand, m.neu ?: von[m.name]?.neu) {
                m.tippen?.let { Abschnitte.oeffnen(a, it.toUri()) }
            }
        }
        val au = von[KannKey.AUSLOESER]
        val ausloeser = Bereich(KannKey.AUSLOESER, R.drawable.ic_ausloeser, a.getString(R.string.ausloeser_title), au?.stand, au?.neu) {
            a.startActivity(Intent(a, AusloeserActivity::class.java))
        }.takeIf { kann.hat(Liste.MEHR, KannKey.AUSLOESER) }
        // the Aufträge (laib ADR 0038 §4): only on a phone Homes names them for, an admin's
        val auftraege = Bereich(KannKey.AUFTRAEGE, R.drawable.ic_modul_werkstatt, a.getString(R.string.auftraege_titel), von[KannKey.AUFTRAEGE]?.stand) {
            a.startActivity(Intent(a, AuftraegeActivity::class.java))
        }.takeIf { kann?.nennt(Liste.MEHR, KannKey.AUFTRAEGE) == true }
        val ar = von[KannKey.ARCHIV]
        val archiv = StartAngebot.archiv(kann, base)?.let { url ->
            Bereich(KannKey.ARCHIV, R.drawable.ic_archiv, a.getString(R.string.archiv_title), ar?.stand, ar?.neu) { Abschnitte.oeffnen(a, url.toUri()) }
        }
        // the energy as a link (owner 2026-11-28, the widget gone): Homes' Energie page, the widget's numbers as its
        // line; only while the box says it has the energy (unknown: no link to a page that may not be there)
        val energie = base?.takeIf { energie(kann) }?.let { HomesPages.url(it, HomesPages.ENERGIE) }?.let { url ->
            Bereich(KannKey.ENERGIE, R.drawable.ic_bolt, a.getString(R.string.bereich_energie), EnergieKachel.gemerkt(a)) { Abschnitte.oeffnen(a, url.toUri()) }
        }
        // „Kontakt teilen“ (owner feedback 2026-11-28: the one entry, the list „Teilen“ gone; 2026-12-07 its short name): „Was teilen?“ at once
        val teilen = Bereich(TEILEN, R.drawable.ic_modul_kontakte, a.getString(R.string.bereich_austausch), null) { a.startActivity(Intent(a, AustauschActivity::class.java)) }
        return module + listOfNotNull(energie, ausloeser, auftraege, teilen, archiv)
    }

    /** The box has the energy (`widgets` `energie`, the energie module on); false while unknown. */
    fun energie(kann: Kann?): Boolean = kann != null && kann.hat(Liste.WIDGETS, KannKey.ENERGIE)

    /** Draw the grid into [group], [section] gone without a tile; faint while what it shows is the last thing known. */
    fun zeichnen(a: Activity, section: View?, group: ViewGroup?) {
        group ?: return
        val bereiche = bereiche(a)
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
        // „Homes →“: Homes' own start page in the browser, while the app knows Homes' address
        val homes = ServerStore.baseUrl(a)?.let { HomesPages.url(it, HomesPages.START) }
        section?.findViewById<View>(R.id.ueberblick_homes)?.apply {
            isVisible = homes != null
            setOnClickListener { homes?.let { Abschnitte.oeffnen(a, it.toUri()) } }
        }
    }

    /** A tile's line while Homes says none (an older Homes, its backend silent): what is there, never an empty tile. */
    private fun hinweis(ctx: Context, key: String): String = ctx.getString(
        when (key.removePrefix(MODUL)) {
            KannKey.AUFTRAEGE -> R.string.hinweis_auftraege
            TEILEN, TEILEN_ID -> R.string.hinweis_austausch
            KannKey.ARCHIV -> R.string.hinweis_archiv
            KannKey.AUSLOESER -> R.string.hinweis_ausloeser
            KannKey.ENERGIE -> R.string.hinweis_energie
            "dokumente" -> R.string.hinweis_dokumente
            KannKey.MUSIK -> R.string.hinweis_musik
            "standort", KannKey.STANDORTVERLAUF -> R.string.hinweis_standort
            "rezepte" -> R.string.hinweis_rezepte
            KannKey.APPS -> R.string.hinweis_apps
            else -> R.string.hinweis_seite
        },
    )

    private fun zelle(ctx: Context) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        val m = ctx.resources.getDimensionPixelSize(R.dimen.bereich_abstand)
        setMargins(m, m, m, m)
    }

    private fun kachel(a: Activity, zeile: ViewGroup, b: Bereich, neu: Boolean): View =
        a.layoutInflater.inflate(R.layout.item_bereich, zeile, false).apply {
            layoutParams = zelle(a)
            findViewById<ImageView>(R.id.bereich_bild).setImageResource(b.bild)
            findViewById<TextView>(R.id.bereich_name).text = b.name
            // once, while new: what is new („neu: Tags benennen …“), else its line
            val stand = if (neu) {
                b.neu?.let { a.getString(R.string.bereich_neu_was, it) } ?: b.stand ?: a.getString(R.string.bereich_neu)
            } else {
                b.stand
            }
            findViewById<TextView>(R.id.bereich_stand).text = stand ?: hinweis(a, b.key)
            findViewById<TextView>(R.id.bereich_neu).isVisible = neu
            setOnClickListener {
                geoeffnet(a, b.key, b.neu)
                b.tap()
            }
        }

    // --- opened on this phone -----------------------------------------------------------

    private const val PREFS = "start_bereiche"
    private const val ANGEFANGEN = "angefangen"
    private const val MODUL = "modul:"
    private const val HOMES = "homes" // Homes itself: the head's „Homes →“, no tile (owner 2026-12-07)
    private const val TEILEN = "teilen"
    private const val TEILEN_ID = "austausch" // the contact exchange's id in Homes' list
    private const val SPRECHEN = "sprechen" // no tile: the head's mic (owner 2026-12-07)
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
