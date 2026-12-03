package cloud.dopp.homes.messen

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ScreenGate
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.teilen.Vorne
import java.util.Collections
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Das Telefon misst für die Werkstatt (owner 2026-12-03, homes ADR 0006 §5): what waits for this phone is fetched on
 * the stream's `messung` frame, when the stream opens and when the app comes to the front; its person is asked —
 * on the app's screen when one is in front, else by this one notification (channel `messung`) — and only her yes
 * measures. During her 10 minutes („Für 10 Minuten alle Messungen erlauben“) it measures without asking and still
 * shows what it found. No job, alarm or service of its own: threads while the app's process runs and the screen is on.
 */
object MessungFrage {

    /** The whole measurement at most (§2: each step has its own 5 s; mDNS browses 5 s and resolves). */
    private const val GESAMT_S = 20L

    private const val KANAL = "messung"

    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "messung").apply { isDaemon = true } }
    private val messer = Executors.newCachedThreadPool { r -> Thread(r, "messung-misst").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** The requests asked about in this process, so a second fetch does not ask again. */
    private val gefragt: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** Where a fetch or a run goes: the one thread; the tests run it in place. */
    @VisibleForTesting
    internal var ausfuehren: (Runnable) -> Unit = { faden.execute(it) }

    /** Homes, by its address and the device's token; the tests' a local one. */
    @VisibleForTesting
    internal var klient: (String, String) -> MessenClient = { base, token -> MessenClient(base, token) }

    /** The measuring; the tests' a fixed answer. */
    @VisibleForTesting
    internal var messen: (Context, Messung) -> Ergebnis = { ctx, m -> Messgeraet(ctx, ServerStore.host(ctx)).messen(m) }

    /** Where a run stands, each said on the screen or in the notification. */
    sealed class Stand {
        object Misst : Stand()
        data class Gemessen(val e: Ergebnis, val gesendet: Boolean) : Stand()
        object Abgelehnt : Stand()
        object ZuViele : Stand()

        /** Homes refused the answer ([satz] its sentence; null: taken or expired) or was not reached. */
        data class Fehler(val satz: String?, val offline: Boolean = false, val zeit: Boolean = false) : Stand()
    }

    /** Fetch what waits and ask about each new one; nothing without a pairing or with the screen off. */
    fun holen(ctx: Context) {
        val app = ctx.applicationContext
        ausfuehren(Runnable { holenJetzt(app) })
    }

    private fun holenJetzt(ctx: Context) {
        val base = ServerStore.baseUrl(ctx)
        val token = TokenStore.get(ctx)
        if (base == null || token.isNullOrBlank() || !ScreenGate.open(ctx)) return
        val offen = klient(base, token).offen() ?: return
        for (m in offen) {
            if (!gefragt.add(m.id)) continue
            if (Freigabe.alleErlaubt(ctx, System.currentTimeMillis())) {
                val s = durchfuehren(ctx, m, erlaubt = true) {}
                main.post { melden(ctx, m, zeile(ctx, s)) }
            } else {
                main.post { fragen(ctx, m) }
            }
        }
    }

    /** On the screen in front, else the notification. */
    private fun fragen(ctx: Context, m: Messung) {
        val vorne = Vorne.aktivitaet()
        if (vorne != null) vorne.startActivity(MessungActivity.intent(vorne, m)) else melden(ctx, m, null)
    }

    /**
     * The answer to Homes, then with a yes the measurement under [GESAMT_S] and its result; blocking, off the main
     * thread. [schritt] hears [Stand.Misst] before it measures.
     */
    fun durchfuehren(ctx: Context, m: Messung, erlaubt: Boolean, schritt: (Stand) -> Unit): Stand {
        val base = ServerStore.baseUrl(ctx)
        val token = TokenStore.get(ctx)
        if (base == null || token.isNullOrBlank()) return Stand.Fehler(null, offline = true)
        val k = klient(base, token)
        when (val a = k.antworten(m.id, erlaubt)) {
            MessenClient.Antwort.Ok -> Unit
            MessenClient.Antwort.Offline -> return Stand.Fehler(null, offline = true)
            MessenClient.Antwort.Zeit -> return Stand.Fehler(null, zeit = true)
            is MessenClient.Antwort.Abgelehnt -> return Stand.Fehler(a.satz)
        }
        if (!erlaubt) return Stand.Abgelehnt
        if (!Freigabe.zaehlen(ctx, System.currentTimeMillis())) {
            k.ergebnis(m.id, Ergebnis.nicht(ctx.getString(R.string.messung_zu_viele)))
            return Stand.ZuViele
        }
        schritt(Stand.Misst)
        val e = mitZeit(ctx, m)
        return Stand.Gemessen(e, k.ergebnis(m.id, e) == MessenClient.Antwort.Ok)
    }

    @Suppress("SwallowedException") // a measurement that did not end in time is its answer
    private fun mitZeit(ctx: Context, m: Messung): Ergebnis {
        val f = messer.submit<Ergebnis> { messen(ctx, m) }
        return try {
            f.get(GESAMT_S, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            f.cancel(true)
            Ergebnis.nicht("Keine Antwort nach $GESAMT_S Sekunden.", TimeUnit.SECONDS.toMillis(GESAMT_S))
        } catch (e: ExecutionException) {
            Ergebnis.nicht("Die Messung ist abgebrochen (${e.cause?.javaClass?.simpleName}).")
        }
    }

    /** A run's end in one German line. */
    fun zeile(ctx: Context, s: Stand): String = when (s) {
        Stand.Misst -> ctx.getString(R.string.messung_laeuft)
        Stand.Abgelehnt -> ctx.getString(R.string.messung_abgelehnt)
        Stand.ZuViele -> ctx.getString(R.string.messung_zu_viele)
        is Stand.Gemessen -> ctx.getString(if (s.e.ok) R.string.messung_gemessen else R.string.messung_nicht, s.e.zusammenfassung) +
            if (s.gesendet) "" else " " + ctx.getString(R.string.messung_ungesendet)
        is Stand.Fehler -> when {
            s.offline -> ctx.getString(R.string.messung_offline)
            s.zeit -> ctx.getString(R.string.messung_zeit)
            else -> s.satz ?: ctx.getString(R.string.messung_vorbei)
        }
    }

    /**
     * The one notification of a request: with [ergebnis] null the question („Erlauben“ / „Ablehnen“, a tap opens the
     * screen with the 10 minutes too), else what came of it.
     */
    fun melden(ctx: Context, m: Messung, ergebnis: String?) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(KANAL, ctx.getString(R.string.messung_kanal), NotificationManager.IMPORTANCE_HIGH))
        }
        fun weg(code: Int, antwort: String?) = PendingIntent.getActivity(
            ctx, m.id.hashCode() * 3 + code, MessungActivity.intent(ctx, m, antwort),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, KANAL)
            .setSmallIcon(R.drawable.ic_stat_homes)
            .setContentTitle(ctx.getString(R.string.messung_frage))
            .setContentText(ergebnis ?: m.beschreibung)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(m.beschreibung, ergebnis).joinToString("\n")))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
        if (ergebnis == null) {
            b.setContentIntent(weg(0, null))
                .addAction(0, ctx.getString(R.string.messung_erlauben), weg(1, MessungActivity.ERLAUBEN))
                .addAction(0, ctx.getString(R.string.messung_ablehnen), weg(2, MessungActivity.ABLEHNEN))
            if (m.bisMs > 0) b.setTimeoutAfter(maxOf(1L, m.bisMs - System.currentTimeMillis()))
        }
        runCatching { nm.notify(m.id.hashCode(), b.build()) } // no permission (Android 13+): nothing shows, the request expires
    }

    /** The question's notification goes: answered on the screen. */
    fun wegMelden(ctx: Context, m: Messung) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(m.id.hashCode()) }
    }

    /** Forget what was asked: the tests. */
    @VisibleForTesting
    internal fun vergiss() = gefragt.clear()
}
