package cloud.dopp.homes.unterwegs

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.Base64
import androidx.annotation.RequiresApi
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.unterschrieben
import okhttp3.Request
import okio.Buffer
import java.lang.ref.WeakReference
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Switching from outside with the owner's finger (homes ADR 0009 §8, owner 2026-12-27: „Weg 3“). Homes refuses what the phone
 * asks from outside and hands it an Aufgabe; the phone signs that very request with a key its keystore never gives out, and asks
 * again. [KURZ] opens with the screen lock or a finger and stays open five minutes: lamps, blinds, speakers. [JEDES] wants the
 * finger each time: a door, the garage. Homes says which; Android's own window asks. At home none of this happens.
 */
object Finger {
    /** Who is switched, for the window's title; [still]: nobody is there to be asked (a widget's tap has a screen for it). */
    class Wer(val name: String?, val still: Boolean = false)

    const val KURZ = "homes_unterwegs_kurz"
    const val JEDES = "homes_unterwegs_jedes"
    private const val SPEICHER = "AndroidKeyStore"
    private const val OFFEN_S = 300
    private const val WARTEN_S = 90L
    private const val VORN_MS = 2_000L
    private const val RUHE_MS = 3_000L

    /** What a finger may be asked for: only what a person taps, never what the phone reports by itself (a tag, the charger). */
    private val FRAGT = listOf(
        Napi.HA_CALL, Napi.GERAETE_TUN, Napi.HOEREN_LAUTSPRECHER, Napi.HOEREN_AUF, Napi.HOEREN_HOLEN, Napi.HOEREN_STEUERN,
        Napi.MUSIK_BOXEN, Napi.MUSIK_AUF, Napi.MUSIK_STEUERN, Napi.HOEREN_PARTY, Napi.HOEREN_PARTY_TUN,
    ).map { it.path }.toSet()

    @Volatile
    private var vorn = WeakReference<Activity>(null)
    private var nein = 0L

    /** What signs; a test puts its own. */
    var tresor: Tresor = Keystore

    interface Tresor {
        fun da(): Boolean

        /** Two new keys, their public halves as Homes keeps them. */
        fun neu(): Pair<ByteArray, ByteArray>
        fun weg()

        /** [text] signed with [alias]; asks on [a] where the key wants it; null: not signed. */
        fun unterschreiben(alias: String, text: ByteArray, wer: Wer, a: () -> Activity?): ByteArray?
    }

    fun beobachten(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) {
            vorn = WeakReference(a)
        }

        override fun onActivityPaused(a: Activity) {
            if (vorn.get() === a) vorn = WeakReference(null)
        }

        override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityStopped(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
        override fun onActivityDestroyed(a: Activity) = Unit
    })

    /** Whether this phone can: Android 9, a screen lock, and before Android 11 a fingerprint reader. */
    fun moeglich(ctx: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure &&
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R || ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT))

    /** [r], refused with [aufgabe], signed to be asked again; null: it stays refused. Blocking, off the main thread. */
    fun unterschrieben(r: Request, aufgabe: String, jedes: Boolean): Request? {
        if (r.url.encodedPath !in FRAGT || !tresor.da()) return null
        val wer = r.tag(Wer::class.java) ?: Wer(null)
        val text = text(r, aufgabe).toByteArray()
        val u = synchronized(this) {
            if (SystemClock.elapsedRealtime() - nein < RUHE_MS && nein != 0L) return null // just said no: the rest of the same tap
            val u = tresor.unterschreiben(if (jedes) JEDES else KURZ, text, wer) { if (wer.still) null else vorne() }
            if (u == null && !wer.still) nein = SystemClock.elapsedRealtime()
            u
        } ?: return null
        return r.unterschrieben(aufgabe, Base64.encodeToString(u, Base64.NO_WRAP))
    }

    /** What is signed: this request and no other (Homes' internal/napi/unterwegs.go). */
    fun text(r: Request, aufgabe: String): String {
        val body = Buffer().also { b -> r.body?.writeTo(b) }.readByteArray()
        val h = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
        val ziel = r.url.encodedPath + r.url.encodedQuery?.let { "?$it" }.orEmpty()
        return listOf("homes-unterwegs-1", aufgabe, r.method, ziel, h).joinToString("\n")
    }

    /** The screen in front; one that is just coming up is waited for. */
    private fun vorne(): Activity? {
        val ende = SystemClock.elapsedRealtime() + VORN_MS
        while (vorn.get() == null && SystemClock.elapsedRealtime() < ende) Thread.sleep(50)
        return vorn.get()?.takeIf { !it.isFinishing }
    }

    /** The phone's own keystore. */
    private object Keystore : Tresor {
        private val ks by lazy { KeyStore.getInstance(SPEICHER).apply { load(null) } }

        override fun da(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && runCatching { ks.containsAlias(KURZ) && ks.containsAlias(JEDES) }.getOrDefault(false)

        override fun weg() = listOf(KURZ, JEDES).forEach { a -> runCatching { ks.deleteEntry(a) } }

        override fun neu(): Pair<ByteArray, ByteArray> = schluessel(KURZ, OFFEN_S) to schluessel(JEDES, 0)

        private fun schluessel(alias: String, sekunden: Int): ByteArray {
            val s = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                s.setUserAuthenticationParameters(sekunden, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            } else if (sekunden > 0) {
                @Suppress("DEPRECATION")
                s.setUserAuthenticationValidityDurationSeconds(sekunden)
            }
            val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, SPEICHER)
            g.initialize(s.build())
            return g.generateKeyPair().public.encoded
        }

        override fun unterschreiben(alias: String, text: ByteArray, wer: Wer, a: () -> Activity?): ByteArray? = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
            val key = ks.getKey(alias, null) as PrivateKey
            val s = Signature.getInstance("SHA256withECDSA")
            if (alias == JEDES) {
                s.initSign(key)
                if (!fragen(a() ?: return null, wer, BiometricPrompt.CryptoObject(s))) return null
            } else {
                try {
                    s.initSign(key)
                } catch (ignored: UserNotAuthenticatedException) {
                    if (!fragen(a() ?: return null, wer, null)) return null
                    s.initSign(key)
                }
            }
            s.update(text)
            s.sign()
        }.getOrNull()

        /** Android's own window; whether the person confirmed. */
        @RequiresApi(Build.VERSION_CODES.P)
        private fun fragen(a: Activity, wer: Wer, was: BiometricPrompt.CryptoObject?): Boolean {
            val fertig = CountDownLatch(1)
            val aus = CancellationSignal()
            var ja = false
            val antwort = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult?) {
                    ja = true
                    fertig.countDown()
                }

                override fun onAuthenticationError(code: Int, wort: CharSequence?) = fertig.countDown()
            }
            a.runOnUiThread {
                val b = BiometricPrompt.Builder(a).setTitle(wer.name ?: a.getString(R.string.finger_titel)).setDescription(a.getString(R.string.finger_frage))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                } else {
                    b.setNegativeButton(a.getString(R.string.finger_nein), a.mainExecutor) { _, _ -> fertig.countDown() }
                }
                runCatching { if (was != null) b.build().authenticate(was, aus, a.mainExecutor, antwort) else b.build().authenticate(aus, a.mainExecutor, antwort) }
                    .onFailure { fertig.countDown() }
            }
            if (!fertig.await(WARTEN_S, TimeUnit.SECONDS)) aus.cancel()
            return ja
        }
    }
}
