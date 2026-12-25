package cloud.dopp.homes.hoeren.musik

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.PlaylistWort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.hoeren.player.Abgleich
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.hoeren.player.Ordnung
import cloud.dopp.homes.hoeren.player.Speicher
import cloud.dopp.homes.hoeren.player.SpielerActivity.Companion.zurueckZu
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.ui.padForSystemBars
import cloud.dopp.homes.widget.HomesPages
import java.util.concurrent.Executors

/**
 * „Musik“ (owner 2026-12-25): the household's collection, each page of it ([MOrt]) one screen of this activity over the
 * last. A tap on a song plays it at once and goes on with the page's others; held, it says what else can be done. The
 * lists stand from the phone, Homes is asked behind them.
 */
@OptIn(UnstableApi::class)
class MusikActivity : AppCompatActivity(), MTaten {
    private lateinit var sammlung: Sammlung
    private lateinit var ort: MOrt
    private lateinit var leiste: LaeuftGerade
    private lateinit var liste: RecyclerView
    private lateinit var suche: EditText
    private lateinit var stand: TextView
    private val ansicht = Ansicht(this)
    private val hinten = Executors.newSingleThreadExecutor()
    private val zeichner = Executors.newSingleThreadExecutor()
    private val geaendert = { zeichnen() }
    private var gezeigt: Pair<MOrt, String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_musik)
        padForSystemBars(findViewById(R.id.musik_root))
        zurueckZu(Intent(this, HomeActivity::class.java))
        sammlung = Sammlung.von(this)
        val was = savedInstanceState ?: intent.extras
        ort = MOrt(Art.entries[was?.getInt(ART) ?: 0], was?.getString(WAS).orEmpty())
        stand = findViewById(R.id.musik_stand)
        suche = findViewById(R.id.musik_suche)
        suche.isVisible = ort.art == Art.START
        suche.doAfterTextChanged { zeichnen() }
        findViewById<TextView>(R.id.musik_kopf).apply {
            val wort = KOPF[ort.art]
            isVisible = wort != null
            wort?.let(::setText)
        }
        findViewById<SwipeRefreshLayout>(R.id.musik_ziehen).apply {
            setColorSchemeResources(R.color.gestaltung_accent)
            setProgressBackgroundColorSchemeResource(R.color.gestaltung_card)
            setOnRefreshListener { holen() }
        }
        liste = findViewById(R.id.musik_liste)
        liste.layoutManager = LinearLayoutManager(this)
        liste.adapter = ansicht
        liste.itemAnimator = null
        griff.attachToRecyclerView(liste)
        findViewById<View>(R.id.musik_reiter).isVisible = ort.art == Art.SAMMLUNG
        REITER.forEach { (id, t) -> findViewById<View>(id).setOnClickListener { ort = MOrt(Art.SAMMLUNG, t.name); zeichnen() } }
        leiste = LaeuftGerade(this) { zeichnen() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(ART, ort.art.ordinal)
        outState.putString(WAS, ort.was)
    }

    override fun onStart() {
        super.onStart()
        sammlung.hoeren.add(geaendert)
        zeichnen()
        if (ort.art == Art.START) holen()
    }

    override fun onStop() {
        super.onStop()
        sammlung.hoeren.remove(geaendert)
    }

    override fun onDestroy() {
        super.onDestroy()
        hinten.shutdown()
        zeichner.shutdown()
    }

    /** What was done without a net goes to Homes first, then its list comes. */
    private fun holen() {
        if (!sammlung.hat) sagen(getString(R.string.musik_holt))
        bitten({ it.nachreichen(sammlung); it.holen(sammlung) }) { a ->
            findViewById<SwipeRefreshLayout>(R.id.musik_ziehen).isRefreshing = false
            ohneNetz = a == Antwort.Offline
            sagen(if (a is Antwort.Ok) getString(R.string.musik_leer).takeIf { sammlung.lieder.isEmpty() } else if (ohneNetz && sammlung.lieder.isNotEmpty()) null else antwort(a))
            if (a is Antwort.Ok) Vorrat.anstossen(applicationContext)
            zeichnen()
        }
    }

    private fun antwort(a: Antwort<*>?): String = if (a == null) getString(R.string.share_not_paired) else Abgleich.warum(this, a)

    private fun sagen(satz: String?) {
        stand.text = satz
        stand.isVisible = satz != null
    }

    private fun <T> bitten(was: (MusikClient) -> Antwort<T>, dann: (Antwort<T>?) -> Unit) = hinten.execute {
        val a = MusikClient.fuer(this)?.let(was)
        runOnUiThread { if (!isDestroyed) dann(a) }
    }

    private fun zeichnen() {
        if (zeichner.isShutdown) return
        val wo = ort
        val worte = suche.text.toString()
        val spielt = leiste.spielt?.takeIf(Stueck::istMusik)?.removePrefix(Stueck.musikId(""))
        REITER.forEach { (id, t) -> findViewById<View>(id).isSelected = t.name == wo.was }
        zeichner.execute {
            val zeilen = Seiten(applicationContext, sammlung, spielt, Speicher.von(applicationContext).lieder(), ohneNetz || Lieder.ohneNetz(this)).zeilen(wo, worte)
            runOnUiThread {
                val woanders = gezeigt != wo to worte
                gezeigt = wo to worte
                ansicht.submitList(zeilen) { if (woanders) liste.scrollToPosition(0) }
                buchstaben(if (wo.art == Art.SAMMLUNG && (sammlung.ordnung == Ordnung.NAME || wo.was == Teilung.GENRES.name)) zeilen else emptyList())
            }
        }
    }

    /** The letters at the edge of a long list: a finger on them goes there. */
    private fun buchstaben(zeilen: List<MZeile>) {
        val leiste = findViewById<LinearLayout>(R.id.musik_buchstaben)
        val wo = zeilen.withIndex().filter { it.value is MZeile.Eintrag }.groupBy({ (_, z) -> Sammlung.sortiert((z as MZeile.Eintrag).titel).firstOrNull()?.takeIf(Char::isLetter)?.uppercaseChar() ?: '#' }, { it.index }).mapValues { it.value.first() }
        leiste.isVisible = zeilen.size >= VIELE
        if (leiste.tag == wo.keys) return
        leiste.tag = wo.keys
        leiste.removeAllViews()
        wo.keys.forEach { b -> leiste.addView(TextView(this, null, 0, R.style.Text_Homes_Label).apply { text = b.toString(); gravity = android.view.Gravity.CENTER }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)) }
        @Suppress("ClickableViewAccessibility") // with a screen reader the list itself is gone through
        leiste.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) return@setOnTouchListener true
            val i = (e.y / v.height * wo.size).toInt().coerceIn(0, wo.size - 1)
            (liste.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(wo.values.elementAt(i), 0)
            true
        }
    }

    override fun oeffnen(o: MOrt) = startActivity(intent(this, o))

    override fun entdecken() {
        ServerStore.baseUrl(this)?.let { Abschnitte.oeffnen(this, HomesPages.url(it, HomesPages.MUSIK_FUER_DICH).toUri()) }
    }

    override fun spielen(ids: List<String>, index: Int, gemischt: Boolean) = leiste.mit {
        val alle = if (gemischt) ids.shuffled() else ids
        val ab = if (alle.size > AM_STUECK) index else 0 // a genre may have thousands
        it.reihe(alle.drop(ab).take(AM_STUECK), index - ab)
    }

    override fun halten(l: Lied) {
        LiedBlatt(this, l.titel, listOf(l.von, l.album).filter { it.isNotEmpty() }.joinToString(" · "), Lieder.bild(l.albumId), sammlung.herz(l.id)) { herz(l.id) }
            .mit(R.drawable.ic_playlist, getString(R.string.musik_als_naechstes)) { dazu(l, false) }
            .mit(R.drawable.ic_ans_ende, getString(R.string.musik_ans_ende)) { dazu(l, true) }
            .mit(R.drawable.ic_ctl_plus, getString(R.string.musik_zu_playlist)) { zuPlaylist(l) }
            .mit(R.drawable.ic_laden, getString(if (MOrt(Art.LIED, l.id) in sammlung.fest) R.string.musik_vom_handy else R.string.musik_aufs_handy)) { aufsHandy(MOrt(Art.LIED, l.id)) }
            .mit(R.drawable.ic_band, getString(R.string.musik_zur_band)) { oeffnen(MOrt(Art.BAND, l.band)) }
            .mit(R.drawable.ic_nicht, getString(R.string.musik_nicht_mix)) { tun(R.string.musik_nicht_mix_da) { it.nicht(l.id) } }
            .dialog.show()
    }

    private fun dazu(l: Lied, amEnde: Boolean) {
        leiste.mit { w -> sagen(if (w.dazu(listOf(l.id), amEnde)) getString(if (amEnde) R.string.musik_ans_ende_da else R.string.musik_als_naechstes_da, l.titel) else getString(R.string.musik_nur_handy)) }
    }

    /** Does it at Homes and says [da], or why not; then the list comes afresh. */
    private fun tun(@StringRes da: Int, was: (MusikClient) -> Antwort<*>) = bitten({ c -> was(c).also { if (it is Antwort.Ok) c.holen(sammlung) } }) { a ->
        sagen(if (a is Antwort.Ok) getString(da) else antwort(a))
        zeichnen()
    }

    override fun herz(id: String) {
        sammlung.mitHerz(id, !sammlung.herz(id))
        hinten.execute { MusikClient.fuer(this)?.nachreichen(sammlung) }
        Vorrat.anstossen(applicationContext)
    }

    /** Its songs stay on the phone from now on, or no longer. */
    override fun aufsHandy(o: MOrt) {
        val an = o !in sammlung.fest
        sammlung.mitFest(o, an)
        sagen(getString(if (!an) R.string.musik_nicht_fest else if (Vorrat.passt(sammlung, o)) R.string.musik_kommt else R.string.musik_passt_nicht))
        vorrat(an)
    }

    private fun vorrat(jetzt: Boolean) {
        hinten.execute { Vorrat.aufraeumen(applicationContext) }
        Vorrat.anstossen(applicationContext, jetzt)
    }

    override fun platz() = waehlen(R.string.musik_platz_frage, Vorrat.GRENZEN.map { getString(R.string.musik_gb, it) }, Vorrat.GRENZEN.indexOf(sammlung.grenze)) {
        sammlung.mitGrenze(Vorrat.GRENZEN[it])
        vorrat(false)
    }

    override fun sortieren() = waehlen(R.string.musik_sortieren, Ordnung.entries.map { getString(it.wort) }, sammlung.ordnung.ordinal) { sammlung.mitOrdnung(Ordnung.entries[it]) }

    private fun waehlen(@StringRes titel: Int, worte: List<String>, jetzt: Int, dann: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(titel).setSingleChoiceItems(worte.toTypedArray(), jetzt) { d, i ->
            dann(i)
            d.dismiss()
        }.show()
    }

    override fun alsIcon(o: MOrt, name: String) {
        if (KachelIcon.geht(this)) KachelIcon.musik(this, o, name)
    }

    private fun zuPlaylist(l: Lied) {
        val meine = sammlung.playlists.filter(Playlist::meine).sortedBy { it.name }
        AlertDialog.Builder(this).setTitle(R.string.musik_zu_playlist)
            .setItems((meine.map { it.name } + getString(R.string.musik_playlist_neu)).toTypedArray()) { _, i ->
                val p = meine.getOrNull(i) ?: return@setItems benennen(R.string.musik_playlist_neu, "") { neu -> tun(R.string.musik_playlist_da) { it.playlist(PlaylistWort.NEU, name = neu, lieder = listOf(l.id)) } }
                tun(R.string.musik_playlist_da) { it.playlist(PlaylistWort.DAZU, p.id, lieder = listOf(l.id)) }
            }.show()
    }

    override fun neuePlaylist() = benennen(R.string.musik_playlist_neu, "") { neu -> tun(R.string.musik_playlist_angelegt) { it.playlist(PlaylistWort.NEU, name = neu) } }

    private fun benennen(@StringRes titel: Int, bisher: String, dann: (String) -> Unit) {
        val v = layoutInflater.inflate(R.layout.dialog_playlist, null)
        val feld = v.findViewById<EditText>(R.id.musik_name).apply { setText(bisher) }
        AlertDialog.Builder(this).setTitle(titel).setView(v)
            .setPositiveButton(R.string.musik_name_fertig) { _, _ -> feld.text.toString().trim().ifEmpty { null }?.let(dann) }
            .setNegativeButton(R.string.hoeren_nein, null).show()
    }

    override fun aendern(p: Playlist) {
        AlertDialog.Builder(this).setTitle(p.name).setItems(arrayOf(getString(R.string.musik_umbenennen), getString(R.string.hoeren_weg))) { _, i ->
            if (i == 0) {
                benennen(R.string.musik_umbenennen, p.name) { neu -> umbenennen(p, neu) }
            } else {
                AlertDialog.Builder(this).setMessage(getString(R.string.musik_playlist_weg_frage, p.name))
                    .setPositiveButton(R.string.hoeren_weg) { _, _ -> weg(p) }.setNegativeButton(R.string.hoeren_nein, null).show()
            }
        }.show()
    }

    /** With a new name Homes' playlist has a new id: the page follows it. */
    private fun umbenennen(p: Playlist, neu: String) = bitten({ c -> c.playlist(PlaylistWort.NENNEN, p.id, neu).also { if (it is Antwort.Ok) c.holen(sammlung) } }) { a ->
        if (a is Antwort.Ok) ort = MOrt(Art.PLAYLIST, a.wert)
        sagen(if (a is Antwort.Ok) null else antwort(a))
        zeichnen()
    }

    private fun weg(p: Playlist) = bitten({ c -> c.playlist(PlaylistWort.WEG, p.id).also { if (it is Antwort.Ok) c.holen(sammlung) } }) { a -> if (a is Antwort.Ok) finish() else sagen(antwort(a)) }

    override fun wuenschen(was: String) {
        sagen(getString(R.string.musik_wuenscht))
        bitten({ it.wuenschen(was) }) { a -> sagen(if (a is Antwort.Ok) a.wert else antwort(a)) }
    }

    // --- one's own playlist: moved by the handle, swiped out ---

    override fun ziehen(v: RecyclerView.ViewHolder) = griff.startDrag(v)

    private val griff = ItemTouchHelper(Griff(ansicht, object : Griff.Auf {
        override fun geschoben(z: MZeile.Reihe, nach: Int) = sammlung.mitPlaylist(ort.was, z.ids.toMutableList().apply { add(nach, removeAt(z.index)) })

        override fun abgelegt(z: MZeile.Reihe) {
            val nach = sammlung.playlist(ort.was)?.lieder?.indexOf(z.lied.id) ?: return
            still { it.playlist(PlaylistWort.SCHIEBEN, ort.was, lied = z.lied.id, nach = nach) }
        }

        override fun raus(z: MZeile.Reihe) {
            sammlung.mitPlaylist(ort.was, z.ids - z.lied.id)
            sagen(getString(R.string.musik_raus, z.lied.titel))
            still { it.playlist(PlaylistWort.RAUS, ort.was, lied = z.lied.id) }
        }
    }))

    /** Shown already; refused, Homes' list stands again. */
    private fun still(was: (MusikClient) -> Antwort<*>) = bitten({ c -> was(c).also { c.holen(sammlung) } }) { a -> if (a !is Antwort.Ok) sagen(antwort(a)) }

    companion object {
        private const val ART = "art"
        private const val WAS = "was"
        private const val VIELE = 30
        private const val AM_STUECK = 1000

        /** Homes did not answer last. */
        @Volatile private var ohneNetz = false
        private val KOPF = mapOf(Art.START to R.string.musik, Art.SAMMLUNG to R.string.musik_baender_alben, Art.ZULETZT to R.string.musik_zuletzt, Art.PLAYLISTS to R.string.musik_playlists, Art.HANDY to R.string.musik_auf_dem_handy)
        private val REITER = mapOf(R.id.musik_reiter_baender to Teilung.BAENDER, R.id.musik_reiter_alben to Teilung.ALBEN, R.id.musik_reiter_genres to Teilung.GENRES)

        fun intent(ctx: Context, o: MOrt = MOrt(Art.START)) = Intent(ctx, MusikActivity::class.java).putExtra(ART, o.art.ordinal).putExtra(WAS, o.was)
    }
}
