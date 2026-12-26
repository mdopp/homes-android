package cloud.dopp.homes.hoeren.player

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.ServerStore
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Brings the phone's record and Homes' together, and reads the feeds. Blocking. */
object Abgleich {
    private const val ZUGLEICH = 4

    /**
     * Everything afresh: what Homes does not have yet goes first, then the podcasts, their feeds and the books. What is
     * wrong in a sentence for the person; null when all came. What did not come stays as it was. A guest has the podcasts only.
     */
    fun holen(ctx: Context): String? {
        val client = HoerenClient.fuer(ctx) ?: return ctx.getString(R.string.share_not_paired)
        val ablage = Ablage.von(ctx)
        ablage.offen().forEach { (s, _) -> senden(ctx, s.id) }
        val podcasts = client.podcasts()
        if (podcasts is Antwort.Ok) ablage.podcastsVonHomes(podcasts.wert)
        val stumm = feeds(ablage)
        val buecher = if (ServerStore.zuGast(ctx)) null else client.buecher()
        if (buecher is Antwort.Ok) ablage.buecherVonHomes(buecher.wert)
        if (buecher != null) radio(ablage, client)
        Laden.neueste(ctx)
        Laden.aufraeumen(ctx)
        HoerenWidget.neu(ctx)
        return when {
            podcasts !is Antwort.Ok -> warum(ctx, podcasts)
            buecher != null && buecher !is Antwort.Ok -> warum(ctx, buecher)
            stumm.isNotEmpty() -> ctx.getString(R.string.hoeren_feed_stumm, stumm.joinToString(", "))
            else -> null
        }
    }

    /** The house's stations; an older Homes, or one without them, says 404. */
    fun radio(ablage: Ablage, client: HoerenClient) {
        val a = client.radio()
        if (a is Antwort.Ok) ablage.senderVonHomes(a.wert) else if (a is Antwort.Nein && a.code == 404) ablage.senderVonHomes(null)
    }

    /** The names of the podcasts whose feed did not answer. */
    private fun feeds(ablage: Ablage): List<String> {
        val pool = Executors.newFixedThreadPool(ZUGLEICH)
        try {
            val laufen = ablage.podcasts.map { p -> p to pool.submit(Callable { Feed.laden(p.feed, p.titel) }) }
            return laufen.mapNotNull { (p, f) ->
                try {
                    ablage.folgen(f.get())
                    null
                } catch (ignored: ExecutionException) {
                    p.titel
                }
            }
        } finally {
            pool.shutdown()
        }
    }

    /** Tells Homes where [id] stands, and takes over what another phone heard later. */
    fun senden(ctx: Context, id: String) {
        if (ServerStore.zuGast(ctx)) return // how far a guest heard stays on their phone
        val ablage = Ablage.von(ctx)
        val s = ablage.stueck(id) ?: return
        val st = ablage.stelle(id)?.takeIf { it.offen } ?: return
        val a = HoerenClient.fuer(ctx)?.stelle(s, st)
        when {
            a is Antwort.Ok -> ablage.merken(id, if (a.wert.am > st.am) a.wert else st.copy(offen = false))
            // Homes will never take this one (a book gone from the box): asking again changes nothing
            a is Antwort.Nein && a.code in ABGELEHNT -> ablage.merken(id, st.copy(offen = false))
        }
    }

    private val ABGELEHNT = listOf(400, 404)

    /** [s] with its files; a book's are asked for once and kept. */
    fun dateien(ctx: Context, s: Stueck): Antwort<Stueck> {
        val buch = s.buch
        if (buch == null || s.teile.isNotEmpty()) return Antwort.Ok(s)
        val a = HoerenClient.fuer(ctx)?.buch(buch) ?: return Antwort.Nein(0, ctx.getString(R.string.share_not_paired))
        if (a is Antwort.Ok) Ablage.von(ctx).buch(a.wert)
        return a
    }

    /** Why [a] brought nothing, in a sentence. */
    fun warum(ctx: Context, a: Antwort<*>): String = when (a) {
        is Antwort.Nein -> a.satz ?: ctx.getString(R.string.hoeren_homes_weg)
        Antwort.Offline -> ctx.getString(R.string.hoeren_kein_netz)
        else -> ctx.getString(R.string.hoeren_homes_weg)
    }
}
