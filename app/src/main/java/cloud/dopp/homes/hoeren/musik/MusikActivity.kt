package cloud.dopp.homes.hoeren.musik

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.PlaylistWort
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.hoeren.player.Ordnung
import cloud.dopp.homes.hoeren.player.Reiter
import cloud.dopp.homes.hoeren.player.Speicher
import cloud.dopp.homes.hoeren.player.SpielerActivity.Companion.zurueckZu
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.padForSystemBars

/**
 * „Musik“ (owner 2026-12-25): the household's collection, each page of it ([MOrt]) one screen of this activity over the
 * last. A tap on a song plays it at once and goes on with the page's others; held, it says what else can be done. The
 * lists stand from the phone, Homes is asked behind them.
 */
@OptIn(UnstableApi::class)
class MusikActivity : MusikSeite() {
    private lateinit var ort: MOrt
    private lateinit var liste: RecyclerView
    private lateinit var stand: TextView
    private val ansicht = Ansicht(this)
    private val geaendert = { zeichnen() }
    private var gezeigt: MOrt? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_musik)
        padForSystemBars(findViewById(R.id.musik_root))
        val was = savedInstanceState ?: intent.extras
        ort = MOrt(Art.entries[was?.getInt(ART) ?: Art.SAMMLUNG.ordinal], was?.getString(WAS).orEmpty())
        stand = findViewById(R.id.musik_stand)
        zurueckZu(Intent(this, HomeActivity::class.java), HoerenActivity.intent(this, Reiter.MUSIK))
        findViewById<Kopf>(R.id.musik_kopf).apply {
            val wort = KOPF[ort.art]
            isVisible = wort != null
            wort?.let { text = getString(it) }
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
        findViewById<View>(R.id.musik_sortieren).setOnClickListener { sortieren() }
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
    }

    override fun onStop() {
        super.onStop()
        sammlung.hoeren.remove(geaendert)
    }

    /** What was done without a net goes to Homes first, then its list comes. */
    private fun holen() {
        if (!sammlung.hat) sagen(getString(R.string.musik_holt))
        fragen({ it.nachreichen(sammlung); it.holen(sammlung) }) { a ->
            findViewById<SwipeRefreshLayout>(R.id.musik_ziehen).isRefreshing = false
            ohneNetz = a == Antwort.Offline
            sagen(if (a is Antwort.Ok) getString(R.string.musik_leer).takeIf { sammlung.lieder.isEmpty() } else if (ohneNetz && sammlung.lieder.isNotEmpty()) null else antwort(a))
            if (a is Antwort.Ok) Vorrat.anstossen(applicationContext)
            zeichnen()
        }
    }

    override fun schein(b: Bitmap?) = Bilder.schein(findViewById(R.id.musik_root), b)

    override fun sagen(satz: String?) {
        stand.text = satz
        stand.isVisible = satz != null
    }

    override fun zeichnen() {
        if (zeichner.isShutdown) return
        val wo = ort
        val spielt = leiste.spielt?.takeIf(Stueck::istMusik)?.removePrefix(Stueck.musikId(""))
        REITER.forEach { (id, t) -> findViewById<View>(id).isSelected = t.name == wo.was }
        findViewById<View>(R.id.musik_sortieren).isVisible = wo.was != Teilung.GENRES.name
        zeichner.execute {
            val zeilen = Seiten(applicationContext, sammlung, spielt, Speicher.von(applicationContext).lieder(), ohneNetz || Lieder.ohneNetz(this)).zeilen(wo)
            runOnUiThread {
                val woanders = gezeigt != wo
                gezeigt = wo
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

    override fun platz() = waehlen(R.string.musik_platz_frage, Vorrat.GRENZEN.map { getString(R.string.musik_gb, it) }, Vorrat.GRENZEN.indexOf(sammlung.grenze)) {
        sammlung.mitGrenze(Vorrat.GRENZEN[it])
        vorrat(false)
    }

    private fun sortieren() = waehlen(R.string.musik_sortieren, Ordnung.entries.map { getString(it.wort) }, sammlung.ordnung.ordinal) { sammlung.mitOrdnung(Ordnung.entries[it]) }

    private fun waehlen(@StringRes titel: Int, worte: List<String>, jetzt: Int, dann: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(titel).setSingleChoiceItems(worte.toTypedArray(), jetzt) { d, i ->
            dann(i)
            d.dismiss()
        }.show()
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
    private fun umbenennen(p: Playlist, neu: String) = fragen({ c -> c.playlist(PlaylistWort.NENNEN, p.id, neu).also { if (it is Antwort.Ok) c.holen(sammlung) } }) { a ->
        if (a is Antwort.Ok) ort = MOrt(Art.PLAYLIST, a.wert)
        sagen(if (a is Antwort.Ok) null else antwort(a))
        zeichnen()
    }

    private fun weg(p: Playlist) = fragen({ c -> c.playlist(PlaylistWort.WEG, p.id).also { if (it is Antwort.Ok) c.holen(sammlung) } }) { a -> if (a is Antwort.Ok) finish() else sagen(antwort(a)) }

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
    private fun still(was: (MusikClient) -> Antwort<*>) = fragen({ c -> was(c).also { c.holen(sammlung) } }) { a -> if (a !is Antwort.Ok) sagen(antwort(a)) }

    companion object {
        private const val ART = "art"
        private const val WAS = "was"
        private const val VIELE = 30

        /** Homes did not answer last. */
        @Volatile private var ohneNetz = false
        private val KOPF = mapOf(Art.SAMMLUNG to R.string.musik_baender_alben, Art.ZULETZT to R.string.musik_zuletzt, Art.PLAYLISTS to R.string.musik_playlists, Art.HANDY to R.string.musik_auf_dem_handy)
        private val REITER = mapOf(R.id.musik_reiter_baender to Teilung.BAENDER, R.id.musik_reiter_alben to Teilung.ALBEN, R.id.musik_reiter_genres to Teilung.GENRES)

        fun intent(ctx: Context, o: MOrt) = Intent(ctx, MusikActivity::class.java).putExtra(ART, o.art.ordinal).putExtra(WAS, o.was)
    }
}
