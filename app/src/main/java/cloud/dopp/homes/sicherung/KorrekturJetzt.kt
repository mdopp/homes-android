package cloud.dopp.homes.sicherung

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import cloud.dopp.homes.data.ScreenGate
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.TokenStore
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The corrections the person took on Homes, written now (field bug 2026-11-29: a name taken on
 * the page stayed as it was on the phone; they came down only in the backup run, which runs only
 * with the contacts' backup on, at night, while charging). Every pending one of this person's,
 * through the one writer ([KorrekturenLauf], [HandyKorrektur]), independent of Daten sichern:
 *
 * - when the app's screen comes to the front ([Anlass.VORNE]) and when the live stream opens
 *   ([Anlass.STROM]), at most every [PAUSE_MS];
 * - at once on the stream's `korrektur` frame ([Anlass.FRAME]: Homes says one was taken) and
 *   after a decision in the app ([Anlass.ENTSCHIEDEN], „In meine Kontakte“).
 *
 * No job, worker, alarm or service of its own (ManifestTest: two jobs, and only these): one thread
 * while the app's process runs and the screen is on ([ScreenGate]). Without the permission to read
 * and change contacts nothing is written and nothing dropped: the count waits ([ohneErlaubnis]) for
 * the start screen's one line („Jetzt“), whose tap asks for it and runs again. The backup's own
 * run stays; a field written already is reported with nothing written.
 */
object KorrekturJetzt {

    /** What started a run. */
    enum class Anlass { VORNE, STROM, FRAME, ENTSCHIEDEN }

    /** The front and the stream ask at most this often; a frame and a decision always. */
    private const val PAUSE_MS = 5 * 60 * 1000L

    private const val PREFS = "korrektur_jetzt"
    private const val OHNE = "ohne_erlaubnis"

    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "korrektur-jetzt").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val wartet = AtomicBoolean(false)

    @Volatile
    private var zuletzt: Long? = null

    /** Where a run goes: the one thread; the tests run it in place. */
    @VisibleForTesting
    internal var ausfuehren: (Runnable) -> Unit = { faden.execute(it) }

    /** Homes, by its address and the device's token; the tests' a local one. */
    @VisibleForTesting
    internal var klient: (String, String) -> SicherungClient = { base, token -> SicherungClient(base, token) }

    /** The phone's contacts; the tests' a list. */
    @VisibleForTesting
    internal var buch: (Context) -> Kontaktbuch = { HandyKorrektur(it) }

    /** One contact's card as the export has it; the tests' a map. */
    @VisibleForTesting
    internal var karten: (Context) -> (String) -> String? = { c -> HandyKontakte(c)::karte }

    /** Told on the main thread after each run (the start screen draws „Jetzt“ again). */
    @Volatile
    var danach: (() -> Unit)? = null

    /** A run for [anlass]: one waits at most, a second ask while it waits adds none. */
    fun anstossen(ctx: Context, anlass: Anlass) {
        val app = ctx.applicationContext
        val jetzt = SystemClock.elapsedRealtime()
        val leise = anlass == Anlass.VORNE || anlass == Anlass.STROM
        if (leise && zuletzt?.let { jetzt - it < PAUSE_MS } == true) return
        if (!wartet.compareAndSet(false, true)) return
        zuletzt = jetzt
        ausfuehren(
            Runnable {
                wartet.set(false)
                laufen(app)
                main.post { danach?.invoke() }
            },
        )
    }

    /**
     * The card of [uid] as the phone has it now, to Homes (owner 2026-12-01): the stream's `karte` frame — the person
     * opened that contact's page on Homes, which follows it. On the one thread; without the permission to read contacts,
     * or with the screen off, nothing goes (the page says how old its card is).
     */
    fun karte(ctx: Context, uid: String) {
        val app = ctx.applicationContext
        ausfuehren(Runnable { karteSenden(app, uid) })
    }

    /** [uid]'s card through [client], as [karte] reads it („Kontakte übertragen“'s export); false when the phone has no such contact. Throws an IOException. */
    fun karteSenden(client: SicherungClient, karte: (String) -> String?, uid: String): Boolean {
        val k = karte(uid) ?: return false
        client.karte(k)
        return true
    }

    @Suppress("SwallowedException") // Homes not reached: the page says how old its card is
    private fun karteSenden(ctx: Context, uid: String) {
        val base = ServerStore.baseUrl(ctx)
        val token = TokenStore.get(ctx)
        if (base == null || token.isNullOrBlank() || !ScreenGate.open(ctx)) return
        try {
            karteSenden(klient(base, token), karten(ctx), uid)
        } catch (e: IOException) {
            return
        }
    }

    /** How many taken corrections wait for the permission to change contacts; 0 none. */
    fun ohneErlaubnis(ctx: Context): Int =
        if (Erlaubnis.hat(ctx, Erlaubnis.KONTAKTE_SCHALTER)) 0 else p(ctx).getInt(OHNE, 0)

    /** The run: fetch what waits, write it with the permission, else keep its count. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // a provider that threw: nothing written, the next ask tries again
    private fun laufen(ctx: Context): Lauf.Ergebnis {
        val base = ServerStore.baseUrl(ctx)
        val token = TokenStore.get(ctx)
        if (base == null || token.isNullOrBlank() || !ScreenGate.open(ctx)) return Lauf.Ergebnis.FERTIG
        val lauf = KorrekturenLauf(klient(base, token), buch(ctx)) { Erlaubnis.hat(ctx, Erlaubnis.KONTAKTE_SCHALTER) }
        return try {
            lauf.laufen().also { p(ctx).edit { putInt(OHNE, lauf.ohneErlaubnis) } }
        } catch (e: RuntimeException) {
            zuletzt = null
            Lauf.Ergebnis.FERTIG
        }
    }

    /** Forget the pause and the tests' seams. */
    @VisibleForTesting
    internal fun vergiss() {
        zuletzt = null
        wartet.set(false)
        ausfuehren = { faden.execute(it) }
        klient = { base, token -> SicherungClient(base, token) }
        buch = { HandyKorrektur(it) }
        karten = { c -> HandyKontakte(c)::karte }
    }

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
