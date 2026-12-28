package cloud.dopp.homes.hoeren.player

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.hoeren.musik.Dazu
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Vorrat
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Keeps on the phone what the person wants there (owner 2026-12-24): what they tapped or began, on any net and at once;
 * the newest episode of a podcast whose switch is on, on an unmetered net only. One worker, never in front: Android may
 * stop it, and it goes on where it stopped.
 */
object Laden {
    private const val JETZT = "hoeren-laden"
    private const val WLAN = "hoeren-wlan"
    private const val NEUE = "hoeren-neue"
    const val NACHSEHEN = "nachsehen"
    const val UNBEKANNT = -1
    private const val STUNDEN = 6L
    private const val WIEDER = 15L

    /** How far a piece is, in percent ([UNBEKANNT]: its size is not known), while it loads; and why it did not come, until it is tried again. */
    val laeuft = ConcurrentHashMap<String, Int>()
    val fehler = ConcurrentHashMap<String, String>()

    /** The person wants [s] here. */
    fun holen(ctx: Context, s: Stueck) {
        if (ServerStore.zuGast(ctx)) return // a guest hears it, and takes nothing along
        fehler.remove(s.id)
        Ablage.von(ctx).wuenschen(s.id, Wunsch.JETZT)
        anstossen(ctx, JETZT, NetworkType.CONNECTED)
    }

    /** The person does not want [s] here any more: its sound goes. Blocking. */
    fun weg(ctx: Context, s: Stueck) {
        Ablage.von(ctx).nichtMehr(s.id)
        fehler.remove(s.id)
        aufraeumen(ctx)
    }

    /** Only what somebody wants here stays: a heard episode deletes itself. Blocking. */
    @OptIn(UnstableApi::class)
    fun aufraeumen(ctx: Context) {
        val ablage = Ablage.von(ctx)
        Bilder.aufraeumen(ctx, ablage)
        val laufend = HoerenDienst.laeuftGerade // its sound stays until the player is done with it
        Speicher.von(ctx).aufraeumen((ablage.wuensche().keys + listOfNotNull(laufend)).mapNotNull(ablage::stueck).flatMap { it.teile }.map { it.key }.toSet())
    }

    /** After the feeds were read, or a switch turned: the newest ones are wanted, and looked for four times a day. */
    fun neueste(ctx: Context) {
        val ablage = Ablage.von(ctx)
        val wm = WorkManager.getInstance(ctx)
        ablage.neuesteFolgen().filter { ablage.gewuenscht(it.id) == null }.forEach { ablage.wuenschen(it.id, Wunsch.WLAN) }
        if (ablage.wuensche().containsValue(Wunsch.WLAN)) anstossen(ctx, WLAN, NetworkType.UNMETERED)
        if (!ablage.irgendeineNeueste()) {
            wm.cancelUniqueWork(NEUE)
            return
        }
        val nachsehen = PeriodicWorkRequest.Builder(LadeWorker::class.java, STUNDEN, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
            .setInputData(workDataOf(NACHSEHEN to true)).build()
        wm.enqueueUniquePeriodicWork(NEUE, ExistingPeriodicWorkPolicy.KEEP, nachsehen)
    }

    private fun anstossen(ctx: Context, name: String, netz: NetworkType) {
        val arbeit = OneTimeWorkRequest.Builder(LadeWorker::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(netz).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, WIEDER, TimeUnit.SECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, arbeit)
    }

    /** The pairing ends: no job, no record and no sound of this person's stays. */
    fun vergessen(ctx: Context) {
        ctx.stopService(HoerenDienst.intent(ctx))
        runCatching { (Vorrat.ARBEITEN + listOf(JETZT, WLAN, NEUE)).forEach { WorkManager.getInstance(ctx).cancelUniqueWork(it) } }
        Ablage.vergessen(ctx)
        Sammlung.vergessen(ctx)
        Wiedergabe.abmelden()
        Haus.abmelden(ctx)
        HoerenActivity.vergessen()
        HoerenWidget.neu(ctx)
        thread {
            Speicher.von(ctx).aufraeumen(emptySet(), musik = false)
            Bilder.vergessen(ctx)
            Dazu.vergessen(ctx)
            Ueber.vergessen(ctx)
        }
    }
}

/** One run: everything wanted on the net there is, one after the other. */
@OptIn(UnstableApi::class)
class LadeWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    private val ablage = Ablage.von(ctx)

    override fun doWork(): Result = synchronized(EINER) {
        if (inputData.getBoolean(Laden.NACHSEHEN, false)) Abgleich.holen(applicationContext)
        var nochmal = false
        while (!isStopped) {
            val s = naechstes() ?: break
            nochmal = !laden(s) || nochmal
        }
        Laden.laeuft.clear()
        if (isStopped || (nochmal && runAttemptCount < VERSUCHE)) Result.retry() else Result.success()
    }

    /** What is wanted, not here and not failed in this run; on a metered net only what the person asked for. */
    private fun naechstes(): Stueck? {
        val teuer = applicationContext.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
        return ablage.wuensche().filterValues { it == Wunsch.JETZT || !teuer }.keys
            .filter { it !in versucht }.mapNotNull(ablage::stueck).firstOrNull { !Speicher.von(applicationContext).ganz(it) }
    }

    private val versucht = HashSet<String>()

    /** False: worth another run. */
    private fun laden(wunsch: Stueck): Boolean {
        versucht += wunsch.id
        val speicher = Speicher.von(applicationContext)
        try {
            val s = mitDateien(wunsch) ?: return false
            Laden.fehler.remove(s.id)
            s.teile.forEach { t ->
                repeat(NACHFASSEN) {
                    if (!speicher.ganz(t)) speicher.laden(s, t) { weiter(s, it) }
                }
            }
            if (s.buch != null) Ueber.holen(applicationContext, Wer.AUTOR, s.von) // to read on the way, too
            return speicher.ganz(s)
        } catch (ignored: InterruptedIOException) {
            // stopped, taken back by the person, or a line too slow: the next run goes on from here
            return ablage.gewuenscht(wunsch.id) == null
        } catch (e: IOException) {
            val warum = warum(e)
            Laden.fehler[wunsch.id] = applicationContext.getString(warum)
            return warum != R.string.hoeren_laden_fehler // gone, or no room: trying again changes nothing
        } finally {
            Laden.laeuft.remove(wunsch.id)
        }
    }

    private fun weiter(s: Stueck, prozent: Int?): Boolean {
        Laden.laeuft[s.id] = prozent ?: Laden.UNBEKANNT
        return !isStopped && ablage.gewuenscht(s.id) != null
    }

    /** A book's files are asked for the first time it is wanted. */
    private fun mitDateien(s: Stueck): Stueck? {
        if (s.teile.isNotEmpty()) return s
        val a = Abgleich.dateien(applicationContext, s)
        if (a is Antwort.Ok) return a.wert
        Laden.fehler[s.id] = Abgleich.warum(applicationContext, a)
        return null
    }

    @SuppressLint("UsableSpace") // only to say why it failed, never to decide what is loaded
    private fun warum(e: IOException): Int {
        val code = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        return when {
            code == HttpURLConnection.HTTP_NOT_FOUND || code == HttpURLConnection.HTTP_GONE -> R.string.hoeren_gibt_es_nicht
            applicationContext.filesDir.usableSpace < PLATZ -> R.string.hoeren_kein_platz
            else -> R.string.hoeren_laden_fehler
        }
    }

    private companion object {
        /** Two jobs may be due at once; the second finds everything done. */
        val EINER = Any()
        const val VERSUCHE = 20
        const val NACHFASSEN = 3
        const val PLATZ = 20L * 1024 * 1024
    }
}
