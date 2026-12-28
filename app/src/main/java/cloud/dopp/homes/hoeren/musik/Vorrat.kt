package cloud.dopp.homes.hoeren.musik

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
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
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.hoeren.player.HoerenDienst
import cloud.dopp.homes.hoeren.player.Speicher
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.hoeren.player.Ueber
import cloud.dopp.homes.hoeren.player.Wer
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The music on the phone (owner 2026-12-25): what the person put there, then „Dein Mix“, the favourites and what was
 * heard last, as far as the room goes they gave it. On an unmetered net by itself; what they tapped on any net, there
 * in the small file.
 */
object Vorrat {
    private const val JETZT = "musik-jetzt"
    private const val WLAN = "musik-wlan"
    private const val IMMER = "musik-immer"
    val ARBEITEN = listOf(JETZT, WLAN, IMMER)
    const val NACHSEHEN = "nachsehen"
    const val GB = 1_000_000_000L
    val GRENZEN = listOf(0, 1, 2, 5, 10, 20, 50)
    private const val STUNDEN = 12L
    private const val WIEDER = 30L
    private const val ALBEN = 10
    private const val JE_SEKUNDE = 40_000 // bytes

    private fun bytes(l: Lied) = (l.dauer * JE_SEKUNDE).toLong()

    /** What is to be on the phone, the most wanted first; together never more than the room there is. */
    fun gewollt(s: Sammlung): List<Lied> {
        var platz = s.grenze * GB
        val alle = s.fest.flatMap(s::lieder) + s.lieder(s.playlist(s.mix)?.lieder.orEmpty()) + s.lieblinge() + s.zuletzt(ALBEN).flatMap { it.first.lieder }
        return alle.distinctBy { it.id }.filter { l -> (bytes(l) <= platz).also { if (it) platz -= bytes(l) } }
    }

    /** All songs of [o] find room. */
    fun passt(s: Sammlung, o: MOrt) = gewollt(s).map { it.id }.containsAll(s.lieder(o).map { it.id })

    /** Looks for what is missing; [jetzt]: the person tapped, on any net. Twice a day by itself. */
    fun anstossen(ctx: Context, jetzt: Boolean = false) {
        if (ServerStore.zuGast(ctx)) return // a guest hears it, and takes nothing along
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniqueWork(if (jetzt) JETZT else WLAN, if (jetzt) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, OneTimeWorkRequest.Builder(VorratWorker::class.java).setConstraints(netz(jetzt)).setBackoffCriteria(BackoffPolicy.LINEAR, WIEDER, TimeUnit.SECONDS).build())
        wm.enqueueUniquePeriodicWork(IMMER, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequest.Builder(VorratWorker::class.java, STUNDEN, TimeUnit.HOURS).setConstraints(netz(false)).setInputData(workDataOf(NACHSEHEN to true)).build())
    }

    private fun netz(jedes: Boolean) = Constraints.Builder().setRequiredNetworkType(if (jedes) NetworkType.CONNECTED else NetworkType.UNMETERED).build()

    /** Only what is wanted stays, and the song that plays. Blocking. */
    @OptIn(UnstableApi::class)
    fun aufraeumen(ctx: Context) {
        val s = Sammlung.von(ctx)
        if (s.lieder.isEmpty()) return // the list did not come yet
        Speicher.von(ctx).liederWeg((gewollt(s).map { it.id } + listOfNotNull(HoerenDienst.laeuftGerade?.removePrefix(Stueck.musikId("")))).toSet())
        s.neu()
    }
}

/** One run: one song after the other until everything wanted is here. */
@OptIn(UnstableApi::class)
class VorratWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    @SuppressLint("UsableSpace") // the phone's last room is not for music
    override fun doWork(): Result = synchronized(Vorrat) {
        val ctx = applicationContext
        val s = Sammlung.von(ctx)
        if (inputData.getBoolean(Vorrat.NACHSEHEN, false)) MusikClient.fuer(ctx)?.run {
            nachreichen(s)
            holen(s)
        }
        Vorrat.aufraeumen(ctx)
        val versucht = HashSet<String>()
        var fehlt = false
        while (!isStopped && ctx.filesDir.usableSpace > RESERVE) {
            val teuer = Lieder.teuer(ctx)
            val da = Speicher.von(ctx).lieder().keys
            val fest = if (teuer) s.fest.flatMap(s::lieder).map { it.id }.toSet() else null
            val l = Vorrat.gewollt(s).firstOrNull { it.id !in da && it.id !in versucht && fest?.contains(it.id) != false } ?: break
            versucht += l.id
            fehlt = !laden(l, teuer) || fehlt
            s.neu()
        }
        baender(s)
        if (isStopped || (fehlt && runAttemptCount < VERSUCHE)) Result.retry() else Result.success()
    }

    /** Who the bands on the phone are goes along with their songs (owner 2026-12-28). */
    private fun baender(s: Sammlung) {
        val da = Speicher.von(applicationContext).lieder().keys
        s.lieder.filter { it.id in da }.map { it.band }.distinct().forEach { if (!isStopped) Ueber.holen(applicationContext, Wer.BAND, it) }
    }

    private fun laden(l: Lied, teuer: Boolean): Boolean = try {
        val ganz = Lieder.teil(l)
        Dazu.welle(applicationContext, l.id)
        Speicher.von(applicationContext).laden(Lieder.stueck(l), Lieder.klein(ganz).takeIf { teuer } ?: ganz) { !isStopped }
        true
    } catch (ignored: IOException) {
        false // stopped or no line: the next run goes on from here
    }

    private companion object {
        const val VERSUCHE = 10
        const val RESERVE = 500_000_000L
    }
}
