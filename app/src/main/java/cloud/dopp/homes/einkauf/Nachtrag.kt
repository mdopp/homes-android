package cloud.dopp.homes.einkauf

import android.content.Context
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.kann.KannStore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Brings the shopping list and Homes together (owner 2026-12-24): what waits is sent in order, then the lists as they
 * are now are kept. The screen does it at each change; when that did not get through, the app's third background job
 * ([EinkaufWorker]) does it as soon as the phone has a net again, also after the app was killed or the phone restarted.
 * The job runs only while something waits, says nothing and never goes foreground.
 */
object Nachtrag {
    /** How it ended; STUMM: somebody answered, but not as Homes does; ALT: a Homes without the lists for the app. */
    enum class Ende { GUT, KEIN_NETZ, STUMM, ENTKOPPELT, ALT }

    private const val ARBEIT = "einkauf"
    private const val STAPEL = 50
    private const val ZUERST_DER_SCHIRM_S = 15L
    private const val VORHOLEN_MS = 10 * 60_000L

    /** One at a time, screen and job: so nothing overtakes, and an older answer never covers a newer one. */
    @Synchronized
    fun abgleichen(ctx: Context): Ende {
        val base = ServerStore.baseUrl(ctx) ?: return Ende.ENTKOPPELT
        val client = EinkaufClient(base, TokenStore.get(ctx) ?: return Ende.ENTKOPPELT)
        while (true) {
            val stapel = EinkaufStore.wartet(ctx).take(STAPEL)
            val a = if (stapel.isEmpty()) client.lesen() else client.senden(stapel)
            if (ServerStore.baseUrl(ctx) != base) return Ende.ENTKOPPELT // unpaired meanwhile: nothing of it is kept
            EinkaufStore.angekommen(ctx, a)
            val ende = ende(a, stapel)
            if (ende != Ende.GUT || EinkaufStore.wartet(ctx).isEmpty()) return ende
        }
    }

    /** How [a] ended it, [stapel] sent; an answer that names none of them moved nothing. */
    private fun ende(a: EinkaufClient.Antwort, stapel: List<Aenderung>): Ende = when {
        a.code == 0 -> Ende.KEIN_NETZ
        a.code == ENTKOPPELT -> Ende.ENTKOPPELT
        a.code == FEHLT -> Ende.ALT
        a.body == null || (stapel.isNotEmpty() && a.getan.isEmpty() && a.abgelehnt.isEmpty()) -> Ende.STUMM
        else -> Ende.GUT
    }

    /** The job, while something waits; each change starts its time anew, so the screen's own try comes first. */
    fun anstossen(ctx: Context) {
        if (EinkaufStore.wartet(ctx).isEmpty()) return
        val arbeit = OneTimeWorkRequest.Builder(EinkaufWorker::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(ZUERST_DER_SCHIRM_S, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, ZUERST_DER_SCHIRM_S, TimeUnit.SECONDS)
            .build()
        runCatching { WorkManager.getInstance(ctx).enqueueUniqueWork(ARBEIT, ExistingWorkPolicy.REPLACE, arbeit) }
    }

    @Volatile
    private var vorgeholt = 0L

    /** The app opened: the lists fetched for later, when there may be no net, at most every ten minutes. */
    fun vorholen(ctx: Context) {
        if (KannStore.kann(ctx)?.bereiche.orEmpty().none { it.id == KannKey.EINKAUF }) return
        val jetzt = SystemClock.elapsedRealtime()
        if (vorgeholt != 0L && jetzt - vorgeholt < VORHOLEN_MS) return
        vorgeholt = jetzt
        thread(name = "einkauf-vorholen") { abgleichen(ctx) }
    }

    private const val ENTKOPPELT = 401
    private const val FEHLT = 404
}

/** The Einkauf job's one run: what waits goes to Homes; no net or no Homes, and WorkManager tries again later. */
class EinkaufWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        if (EinkaufStore.wartet(applicationContext).isEmpty()) return Result.success()
        return when (Nachtrag.abgleichen(applicationContext)) {
            Nachtrag.Ende.KEIN_NETZ, Nachtrag.Ende.STUMM -> Result.retry()
            else -> Result.success() // done; or it waits for the pairing or the box's update, and the app's next opening asks again
        }
    }
}
