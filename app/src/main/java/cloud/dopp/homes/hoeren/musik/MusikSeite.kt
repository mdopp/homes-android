package cloud.dopp.homes.hoeren.musik

import android.content.Intent
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.util.UnstableApi
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.PlaylistWort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.hoeren.MixActivity
import cloud.dopp.homes.hoeren.player.Abgleich
import cloud.dopp.homes.hoeren.player.Aenderung
import cloud.dopp.homes.hoeren.player.Haus
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.hoeren.player.Listentat
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** What songs, albums and playlists do when tapped or held, the same on „Hören“ and on every page of the music. */
@OptIn(UnstableApi::class)
abstract class MusikSeite : AppCompatActivity(), MTaten {
    protected val sammlung: Sammlung by lazy { Sammlung.von(this) }
    private val gast by lazy { ServerStore.zuGast(this) }
    protected lateinit var leiste: LaeuftGerade
    protected val hinten: ExecutorService = Executors.newSingleThreadExecutor()
    protected val zeichner: ExecutorService = Executors.newSingleThreadExecutor()

    protected abstract fun sagen(satz: String?)

    protected abstract fun zeichnen()

    override fun onDestroy() {
        super.onDestroy()
        hinten.shutdown()
        zeichner.shutdown()
    }

    /** Homes' sentence, or why there is none. */
    protected fun antwort(a: Antwort<*>?): String = when (a) {
        null -> getString(R.string.share_not_paired)
        is Antwort.Ok -> a.wert.toString()
        else -> Abgleich.warum(this, a)
    }

    protected fun <T> fragen(was: (MusikClient) -> Antwort<T>, dann: (Antwort<T>?) -> Unit) = hinten.execute {
        val a = MusikClient.fuer(this)?.let(was)
        runOnUiThread { if (!isDestroyed) dann(a) }
    }

    override fun oeffnen(o: MOrt) = startActivity(MusikActivity.intent(this, o))

    override fun entdecken() = startActivity(Intent(this, MixActivity::class.java))

    override fun spielen(ids: List<String>, index: Int, gemischt: Boolean) = leiste.mit {
        val alle = if (gemischt) ids.shuffled() else ids
        val ab = if (alle.size > AM_STUECK) index else 0 // a genre may have thousands
        it.reihe(alle.drop(ab).take(AM_STUECK), index - ab)
    }

    override fun halten(l: Lied) {
        LiedBlatt(this, l.titel, listOf(l.von, l.album).filter { it.isNotEmpty() }.joinToString(" · "), Lieder.bild(l.albumId), sammlung.herz(l.id).takeUnless { gast }) { herz(l.id) }
            .mit(R.drawable.ic_playlist, getString(R.string.musik_als_naechstes)) { dazu(l, false) }
            .mit(R.drawable.ic_ans_ende, getString(R.string.musik_ans_ende)) { dazu(l, true) }
            .mit(R.drawable.ic_band, getString(R.string.musik_zur_band)) { oeffnen(MOrt(Art.BAND, l.band)) }
            .mit(R.drawable.ic_ctl_plus, getString(R.string.musik_zu_playlist)) { zuPlaylist(l) }
            .apply { inRaeume(l) }
            .apply { if (!gast) meins(l) }
            .dialog.show()
    }

    /** What needs the person's own account, or asks for more than a guest has. */
    private fun LiedBlatt.meins(l: Lied) {
        mit(R.drawable.ic_modul_musik, getString(R.string.musik_aus_lied)) { ausLied(l) }
            .mit(R.drawable.ic_laden, getString(if (MOrt(Art.LIED, l.id) in sammlung.fest) R.string.musik_vom_handy else R.string.musik_aufs_handy)) { aufsHandy(MOrt(Art.LIED, l.id)) }
            .mit(R.drawable.ic_nicht, getString(R.string.musik_nicht_mix)) { tun(R.string.musik_nicht_mix_da) { it.nicht(l.id) } }
    }

    /** The song, and after it what goes with it. */
    private fun ausLied(l: Lied) {
        sagen(getString(R.string.musik_mischt))
        fragen({ it.ausLied(l.id) }) { a ->
            sagen(if (a is Antwort.Ok) getString(R.string.musik_mix_da, l.titel) else antwort(a))
            if (a is Antwort.Ok) spielen(a.wert, 0, gemischt = false)
        }
    }

    private fun dazu(l: Lied, amEnde: Boolean) {
        leiste.mit { w -> w.dazu(listOf(l.id), amEnde) { nein -> sagen(nein ?: getString(if (amEnde) R.string.musik_ans_ende_da else R.string.musik_als_naechstes_da, l.titel)) } }
    }

    /** Into the list of every other room that plays songs, whoever laid them on (owner 2026-12-28). */
    private fun LiedBlatt.inRaeume(l: Lied) = leiste.andereListen().forEach { r ->
        mit(R.drawable.ic_lautsprecher, getString(R.string.raum_in_liste, r.box.name)) {
            Haus.aendern(this@MusikSeite, r.box, Aenderung(Listentat.DAZU, lieder = listOf(l.id))) { a -> sagen(Haus.nein(this@MusikSeite, a) ?: getString(R.string.raum_in_liste_da, l.titel, r.box.name)) }
        }
    }

    /** Does it at Homes and says [da], or why not; then the list comes afresh. */
    private fun tun(@StringRes da: Int, was: (MusikClient) -> Antwort<*>) = fragen({ c -> was(c).also { if (it is Antwort.Ok) c.holen(sammlung) } }) { a ->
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

    protected fun vorrat(jetzt: Boolean) {
        hinten.execute { Vorrat.aufraeumen(applicationContext) }
        Vorrat.anstossen(applicationContext, jetzt)
    }

    override fun alsIcon(o: MOrt, name: String) = if (o.art == Art.PODCAST) KachelIcon.podcast(this, o.was) else KachelIcon.musik(this, o, name)

    private fun zuPlaylist(l: Lied) {
        val b = LiedBlatt(this, getString(R.string.musik_zu_playlist), l.titel)
        sammlung.playlists.filter(Playlist::meine).sortedBy { it.name }.forEach { p ->
            b.mit(R.drawable.ic_playlist, p.name) { tun(R.string.musik_playlist_da) { it.playlist(PlaylistWort.DAZU, p.id, lieder = listOf(l.id)) } }
        }
        b.mit(R.drawable.ic_ctl_plus, getString(R.string.musik_playlist_neu)) {
            benennen(R.string.musik_playlist_neu, "") { neu -> tun(R.string.musik_playlist_da) { it.playlist(PlaylistWort.NEU, name = neu, lieder = listOf(l.id)) } }
        }
        b.dialog.show()
    }

    override fun neuePlaylist() = benennen(R.string.musik_playlist_neu, "") { neu -> tun(R.string.musik_playlist_angelegt) { it.playlist(PlaylistWort.NEU, name = neu) } }

    protected fun benennen(@StringRes titel: Int, bisher: String, dann: (String) -> Unit) =
        Frage.wort(this, getString(titel), Frage.Feld(R.string.musik_playlist_name, bisher), ActionItem(R.string.wort_fertig, ActionTone.PRIMARY), dann = dann)

    private companion object {
        const val AM_STUECK = 1000
    }
}
