package cloud.dopp.homes.ui

import android.content.Context
import android.os.Build
import android.provider.Settings
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.Ausloeser
import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.konto.HomesKonto
import cloud.dopp.homes.konto.KontoStore
import cloud.dopp.homes.sicherung.SicherungStore

/** What this phone does with the box, as the gear's rows say it ([EinstellungenActivity]): its name, its backups, what is in step. */
object Telefon {

    /** One backup part the person set up: its source, its name, when it last went up (null: not yet). */
    data class Teil(val quelle: Quelle, val name: String, val zuletzt: Long?)

    /** The phone's name as its owner set it, else its model. */
    fun name(ctx: Context): String =
        runCatching { Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** The backup parts set up on this phone: a granted folder, or the calls' switch. */
    fun teile(ctx: Context): List<Teil> {
        val s = SicherungStore(ctx)
        return listOfNotNull(
            Teil(Quelle.WHATSAPP, "WhatsApp", s.uebertragen(Quelle.WHATSAPP)?.first).takeIf { s.ordner(Quelle.WHATSAPP) != null },
            Teil(Quelle.SIGNAL, "Signal", s.uebertragen(Quelle.SIGNAL)?.first).takeIf { s.ordner(Quelle.SIGNAL) != null },
            Teil(Quelle.ANRUFE, "Anrufe", s.uebertragen(Quelle.ANRUFE)?.first).takeIf { s.anrufeAn() },
        )
    }

    /** A part quiet for more than two days ([Jetzt]'s rule): the row turns orange and „Jetzt“ says it. */
    fun ueberfaellig(ctx: Context, jetzt: Long = System.currentTimeMillis()): List<Jetzt.Hinweis> =
        teile(ctx).mapNotNull { Jetzt.sicherung(it.quelle, it.name, it.zuletzt, jetzt) }

    /** „WhatsApp heute 03:11 · Signal noch nie“: each part set up and when it last went up; null without any. */
    fun gesichert(ctx: Context): String? = teile(ctx).joinToString(" · ") { t ->
        t.name + " " + (t.zuletzt?.let { Ausloeser.wann(it) } ?: ctx.getString(R.string.telefon_nie_kurz))
    }.ifEmpty { null }

    /** „Kalender synchron · Kontakte synchron“: the Homes account's parts on and synced once; null for none. */
    fun synchron(ctx: Context): String? {
        val konto = KontoStore(ctx)
        return HomesKonto.Teil.values().filter { HomesKonto.an(ctx, it) && konto.stand(it) != null }
            .joinToString(" · ") {
                ctx.getString(R.string.telefon_synchron, ctx.getString(if (it == HomesKonto.Teil.KALENDER) R.string.telefon_kalender else R.string.telefon_kontakte))
            }.ifEmpty { null }
    }
}
