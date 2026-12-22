package cloud.dopp.homes.laufwerk

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.LaufwerkJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.teilen.Tresor
import org.json.JSONObject

/**
 * „Meine Dateien zu Hause“ (owner 2026-12-22): the box's network drive in Android's file picker and Files app. Off until
 * the person switches it on; then Homes gives this phone an account of its own, kept encrypted ([Tresor]), and
 * [ZuhauseProvider] is there. Homes ends the account with the phone's pairing.
 */
object Laufwerk {

    private const val NAME = "laufwerk"
    private const val ANGEBOTEN = "angeboten"
    private var verbindung: Verbindung? = null

    /** The provider hands out files through a proxy descriptor, and the SMB library needs Android 8 too. */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.O)
    fun moeglich(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    fun an(ctx: Context): Boolean = Tresor.lesen(ctx, NAME) != null

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** Whether „Auf den Startbildschirm“ was tapped: it is offered once. */
    fun angeboten(ctx: Context): Boolean = p(ctx).getBoolean(ANGEBOTEN, false)

    fun angeboten(ctx: Context, ja: Boolean) = p(ctx).edit { putBoolean(ANGEBOTEN, ja) }

    /** Asks Homes for the account, tries it, and shows „Zuhause“; the sentence when it did not come. Blocking. */
    fun einschalten(ctx: Context): String? {
        val fehler = erneuern(ctx) ?: runCatching { nutzen(ctx) { it.hat(Pfad.SHARES.first()) } }.exceptionOrNull()?.let { satz(ctx, it) }
        if (fehler != null) ausschalten(ctx) else zeigen(ctx, true)
        return fehler
    }

    /** Forgets the account on this phone; Homes ends it on the box when the phone is removed there. */
    fun ausschalten(ctx: Context) {
        Tresor.schreiben(ctx, NAME, null)
        setzen(null)
        zeigen(ctx, false)
    }

    /** A new account from Homes in the old one's place; null when it came, else why not. */
    private fun erneuern(ctx: Context): String? {
        val base = ServerStore.baseUrl(ctx)?.trimEnd('/')
        val token = TokenStore.get(ctx)
        if (base == null || token == null) return ctx.getString(R.string.laufwerk_entkoppelt)
        return when (val a = LaufwerkClient(base, token).holen()) {
            is LaufwerkClient.Antwort.Da -> null.also { merken(ctx, a.zugang) }
            LaufwerkClient.Antwort.Draussen -> ctx.getString(R.string.laufwerk_draussen)
            LaufwerkClient.Antwort.Entkoppelt -> ctx.getString(R.string.laufwerk_entkoppelt)
            LaufwerkClient.Antwort.Offline -> ctx.getString(R.string.laufwerk_homes_weg)
            is LaufwerkClient.Antwort.Nein -> a.satz ?: ctx.getString(R.string.laufwerk_noch_nicht)
        }
    }

    @VisibleForTesting
    fun merken(ctx: Context, z: Zugang) {
        val o = JSONObject().put(LaufwerkJson.SERVER, z.server).put(LaufwerkJson.BENUTZER, z.benutzer).put(LaufwerkJson.PASSWORT, z.passwort)
        Tresor.schreiben(ctx, NAME, o.toString())
        setzen(null)
    }

    /**
     * [tun] on the connection. An account the box does not take any more is asked for again once: the drive was set up
     * anew, or the password was renewed. A phone that is removed gets none.
     */
    fun <T> nutzen(ctx: Context, tun: (Verbindung) -> T): T = try {
        tun(offen(ctx))
    } catch (e: LaufwerkFehler) {
        if (e.art != LaufwerkFehler.Art.ABGELEHNT || erneuern(ctx) != null) throw e
        tun(offen(ctx))
    }

    @Synchronized
    private fun offen(ctx: Context): Verbindung = verbindung ?: run {
        val z = LaufwerkClient.zugangAus(Tresor.lesen(ctx, NAME)) ?: throw LaufwerkFehler(LaufwerkFehler.Art.ABGELEHNT)
        Verbindung(z).also { verbindung = it }
    }

    @VisibleForTesting
    @Synchronized
    fun setzen(neu: Verbindung?) {
        verbindung?.let { alt -> runCatching { alt.close() } }
        verbindung = neu
    }

    private fun zeigen(ctx: Context, an: Boolean) {
        if (!moeglich()) return
        val wie = if (an) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        ctx.packageManager.setComponentEnabledSetting(ComponentName(ctx, ZuhauseProvider::class.java), wie, PackageManager.DONT_KILL_APP)
        ctx.contentResolver.notifyChange(DocumentsContract.buildRootsUri(autoritaet(ctx)), null)
    }

    fun autoritaet(ctx: Context) = ctx.packageName + ".zuhause"

    /** What a failure is called for the person. */
    fun satz(ctx: Context, e: Throwable): String {
        // the kind alone: a message of the library names the file
        Log.w("Zuhause", "${(e as? LaufwerkFehler)?.art} ${generateSequence(e.cause) { it.cause }.joinToString(" < ") { it.javaClass.simpleName }}")
        return ctx.getString(satz((e as? LaufwerkFehler)?.art))
    }

    @StringRes
    private fun satz(art: LaufwerkFehler.Art?): Int = when (art) {
        LaufwerkFehler.Art.NICHT_DA -> R.string.laufwerk_draussen
        LaufwerkFehler.Art.ABGELEHNT -> R.string.laufwerk_abgelehnt
        LaufwerkFehler.Art.FEHLT -> R.string.laufwerk_fehlt
        LaufwerkFehler.Art.VERBOTEN -> R.string.laufwerk_verboten
        LaufwerkFehler.Art.VOLL -> R.string.laufwerk_voll
        LaufwerkFehler.Art.KAPUTT, null -> R.string.laufwerk_kaputt
    }
}
