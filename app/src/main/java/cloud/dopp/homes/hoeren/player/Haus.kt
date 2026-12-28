package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.Lied
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** What plays in a room; [ANDERE] is another app's: it can be paused, but has no list here and does not move. */
enum class Art { MUSIK, FOLGE, RADIO, BUCH, ANDERE }

/** What one speaker plays, as Homes told it at [am]: the same for every phone. [lied]: it, in the phone's collection; [wer] laid it on, [seit] when; [schlaf] as in [Dort]. */
data class Raum(
    val box: Box, val art: Art, val titel: String, val von: String, val bild: String?, val wer: String?, val spielt: Boolean, val springt: Boolean,
    val sekunden: Double, val dauer: Double, val laut: Double?, val schlaf: Int?, val seit: Long, val liste: Boolean, val umzug: Boolean, val lied: Lied?,
    val am: Long = SystemClock.elapsedRealtime(),
) {
    val musik: Boolean get() = art == Art.MUSIK

    fun wo(): Double = if (spielt) sekunden + (SystemClock.elapsedRealtime() - am) / 1000.0 else sekunden

    /** As the player draws it. */
    fun stueck(): Stueck = lied?.let(Lieder::stueck) ?: when (art) {
        Art.MUSIK -> Stueck(Stueck.musikId(""), titel, von, dauer, 0, emptyList(), bild = bild)
        Art.RADIO -> Stueck.radio(box.id, titel, bild, null, von.ifEmpty { null })
        else -> Stueck(box.id, titel, von, dauer, 0, emptyList(), bild = bild)
    }

    fun stand(ctx: Context): Spielstand = stueck().let { s ->
        Spielstand(s, wo(), dauer, spielt, box = box, bild = listOfNotNull(s.bild), springt = springt, laut = laut, schlaf = schlaf?.let { Schlafuhr.wort(ctx, it) }, wer = wer, umzug = umzug, liste = liste)
    }

    /** How it will be after [was]: a tap shows at once. */
    fun nach(was: Befehl, wert: Double): Raum = copy(sekunden = wo(), am = SystemClock.elapsedRealtime()).run {
        when (was) {
            Befehl.PAUSE -> copy(spielt = false)
            Befehl.WEITER -> copy(spielt = true)
            Befehl.SPRINGEN -> copy(sekunden = wert)
            Befehl.LAUT -> copy(laut = wert)
            Befehl.SCHLAF -> copy(schlaf = (wert * 60).toInt().takeIf { it > 0 })
            Befehl.SCHLAFBIS -> copy(schlaf = Schlafuhr.NACH_DIESEM)
            else -> this
        }
    }
}

/** A room's list: the song at [stelle] plays. */
data class Hausliste(val stelle: Int, val lieder: List<Eintrag>) {
    data class Eintrag(val id: String, val titel: String, val von: String, val dauer: Double, val wer: String?)
}

/** What is done to a room's list: songs to its end or next, one taken out, one moved. */
enum class Listentat { DAZU, DANACH, WEG, SCHIEBEN }

data class Aenderung(val was: Listentat, val id: String? = null, val um: Int? = null, val lieder: List<String>? = null)

/** What plays on the speakers at home, for everybody of the household to see and to steer (owner 2026-12-28). Homes keeps it; here is what it last said. On the main thread, asked behind it. */
object Haus {
    /** The rooms where something plays or is paused, the playing ones first; none outside the house. */
    var raeume: List<Raum> = emptyList()
        private set
    private val main = Handler(Looper.getMainLooper())
    private val arbeiter = Executors.newCachedThreadPool()

    /** Weak: a screen that never says goodbye is not kept; each holds its own listener. */
    private val hoerer: MutableSet<() -> Unit> = Collections.newSetFromMap(WeakHashMap())
    private var gefragt = 0L

    /** Counts the looks and orders; an answer to one before [gilt] is old. */
    private var frage = 0
    private var gilt = 0

    fun kann(ctx: Context): Boolean = !ServerStore.zuGast(ctx) && KannStore.kann(ctx)?.nennt(Liste.MEHR, KannKey.LAEUFT) == true

    fun raum(id: String?): Raum? = raeume.firstOrNull { it.box.id == id }

    fun hoeren(h: () -> Unit) = hoerer.add(h)

    fun nichtHoeren(h: () -> Unit) = hoerer.remove(h)

    /** Asks Homes, unless it said it less than [alt] ms ago. */
    fun lesen(ctx: Context, alt: Long = 0) {
        val jetzt = SystemClock.elapsedRealtime()
        if (!kann(ctx) || (gefragt > 0 && jetzt - gefragt < alt)) return
        gefragt = jetzt
        val meine = ++frage
        hinten(ctx, { it.laeuft(Sammlung.von(ctx)) }) { a ->
            if (meine <= gilt || a == Antwort.Zeit) return@hinten
            gilt = meine
            neu(ctx, (a as? Antwort.Ok)?.wert.orEmpty(), sofort = a !is Antwort.Ok)
        }
    }

    /** [was] with what plays in the room [r]; [sagt] why not, or null. */
    fun steuern(ctx: Context, r: Raum, was: Befehl, wert: Double = 0.0, sagt: (String?) -> Unit = {}) {
        neu(ctx, raeume.map { if (it.box.id == r.box.id) it.nach(was, wert) else it })
        tun(ctx, { it.laeuftTun(r.box.id, was, wert) }) { a -> sagt(nein(ctx, a)) }
    }

    fun pause(ctx: Context, r: Raum, sagt: (String?) -> Unit = {}) = steuern(ctx, r, if (r.spielt) Befehl.PAUSE else Befehl.WEITER, sagt = sagt)

    /** What plays on [von] goes on [nach], with its list and place, for everybody. */
    fun umziehen(ctx: Context, von: Box, nach: Box, sagt: (String?) -> Unit) = tun(ctx, { it.umziehen(von.id, nach.id) }) { a -> sagt(nein(ctx, a)) }

    fun liste(ctx: Context, box: Box, dann: (Antwort<Hausliste>) -> Unit) = hinten(ctx, { it.hausliste(box.id) }, dann)

    fun aendern(ctx: Context, box: Box, was: Aenderung, dann: (Antwort<Hausliste>) -> Unit) = tun(ctx, { it.hauslisteTun(box.id, was) }, dann)

    fun nein(ctx: Context, a: Antwort<*>): String? = if (a is Antwort.Ok) null else Abgleich.warum(ctx, a)

    private fun <T> tun(ctx: Context, was: (HoerenClient) -> Antwort<T>, dann: (Antwort<T>) -> Unit) {
        gilt = ++frage // what was asked before knows nothing of it
        hinten(ctx, was) { a ->
            gilt = ++frage
            lesen(ctx)
            dann(a)
        }
    }

    private fun <T> hinten(ctx: Context, was: (HoerenClient) -> Antwort<T>, dann: (Antwort<T>) -> Unit) {
        val app = ctx.applicationContext
        arbeiter.execute {
            val a = HoerenClient.fuer(app)?.let(was) ?: Antwort.Nein(0, app.getString(R.string.share_not_paired))
            main.post { dann(a) }
        }
    }

    private fun neu(ctx: Context, r: List<Raum>, sofort: Boolean = false) {
        raeume = r
        Raumboxen.zeigen(ctx.applicationContext, r, sofort)
        hoerer.toList().forEach { it() }
    }

    /** The pairing ends. */
    fun abmelden(ctx: Context) {
        gilt = ++frage
        gefragt = 0
        neu(ctx, emptyList(), sofort = true)
    }
}
