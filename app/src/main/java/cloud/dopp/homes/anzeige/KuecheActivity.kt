package cloud.dopp.homes.anzeige

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.neu.NeueVersion
import cloud.dopp.homes.neu.Version
import cloud.dopp.homes.ui.HomeActivity
import java.util.Calendar
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The kitchen's display (homes#637; owner 2026-12-28: „Always on? Full Screen? Helligkeit über Präsenz und Uhrzeit“): the
 * whole screen, always on, for whoever stands before it. It asks Homes every few seconds; between the answers its timers go
 * on by themselves, and ring here.
 */
class KuecheActivity : AppCompatActivity() {
    private val main = Handler(Looper.getMainLooper())
    private val holen = Executors.newSingleThreadExecutor()
    private val horcht = Executors.newSingleThreadExecutor()
    private val lauscht = AtomicBoolean()
    private var sichtbar = false
    private var stand = 0L
    private var hoert = false
    private lateinit var bild: KuecheBild
    private lateinit var kinder: KinderBild
    private var lage: Lage? = null
    private var fragtSeit = 0L
    private var cover: String? = null
    private var akkuAm = -AKKU_MS
    private var beruehrt = -WACH_MS
    private var jemandAm = 0L
    private var klingel: MediaPlayer? = null
    private var runde = 0

    /** A network came (back), also right after the start: what was asked before it is lost. */
    private val netz = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post { if (sichtbar) aufwachen() }
        }
    }

    internal val hier by lazy { runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() }

    /** A display follows every version: it is nobody's phone, and only a tap installs. */
    private fun neuer() = Version.neuer(lage?.app, hier, test = true)
    private val neu by lazy { NeueVersion(this, bild.neu, hier, ::neuer) { false } }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(Configuration().apply { fontScale = newBase.resources.configuration.fontScale * Schrift.lesen(newBase).mal })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES // bright white all evening would light the room
        super.onCreate(savedInstanceState)
        if (!Display.da(this)) return keins()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bild = KuecheBild(this, ::tun, ::abmelden, ::holen)
        setContentView(bild.wurzel)
        kinder = KinderBild(findViewById(R.id.kueche_kinder), ::tipp)
        onBackPressedDispatcher.addCallback(this) { bild.zurueck() } // it is the start screen: there is nothing behind it
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onResume() {
        super.onResume()
        if (::bild.isInitialized) neu.vorne()
    }

    override fun onPause() {
        if (::bild.isInitialized) neu.weg()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        sichtbar = true
        if (isFinishing) return
        aufwachen()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(netz) }
    }

    /** Asks Homes at once and on new connections. */
    private fun aufwachen() {
        runde++
        Display.frisch()
        gleich()
    }

    private fun gleich() {
        fragtSeit = 0
        main.removeCallbacks(takt)
        main.post(takt)
    }

    override fun onStop() {
        sichtbar = false
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netz) }
        main.removeCallbacksAndMessages(null)
        fragtSeit = 0
        klingeln(false)
        super.onStop()
    }

    override fun onDestroy() {
        holen.shutdown()
        horcht.shutdownNow()
        super.onDestroy()
    }

    /** The first touch of a dark display only wakes it: nothing is ticked off by accident. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val dunkel = ::bild.isInitialized && bild.licht == Licht.NACHT
        if (e.actionMasked == MotionEvent.ACTION_DOWN) beruehrt = SystemClock.elapsedRealtime()
        if (!dunkel) return super.dispatchTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            zeichnen()
            gleich()
        }
        return true
    }

    private val stumm = Stumm()

    private val takt = object : Runnable {
        override fun run() {
            zeichnen()
            val jetzt = SystemClock.elapsedRealtime()
            if (fragtSeit == 0L || jetzt - fragtSeit >= if (hoert) RUHIG_MS else FRAGEN_MS) {
                lauschen()
                fragtSeit = jetzt
                val akku = if (jetzt - akkuAm >= AKKU_MS) akku() else null
                if (akku != null) {
                    akkuAm = jetzt
                    bild.akku(akku)
                }
                fragen { if (akku == null) Display.lesen(this@KuecheActivity) else Display.tun(this@KuecheActivity, "akku", prozent = akku) }
            }
            main.postDelayed(this, SEKUNDE_MS - System.currentTimeMillis() % SEKUNDE_MS)
        }
    }

    /**
     * Homes says at once when something is new: a timer set by voice, another song, the weather somebody asked for. One wait at
     * a time, only while the page is seen; as long as it works the page is asked for less often.
     */
    private fun lauschen() {
        if (!sichtbar || !lauscht.compareAndSet(false, true)) return
        val meine = runde
        horcht.execute {
            val neu = Display.warten(this, stand)
            lauscht.set(false)
            main.post {
                hoert = neu != null
                if (!sichtbar || neu == null && meine == runde) return@post
                if (neu != null && neu != stand) {
                    stand = neu
                    gleich()
                }
                lauschen()
            }
        }
    }

    private fun zeichnen() {
        val jetzt = SystemClock.elapsedRealtime()
        val timer = lage?.timer(jetzt).orEmpty()
        val ruhe = jetzt - beruehrt
        bild.menue.gezeigt(jetzt)
        if (ruhe >= bild.menue.bleibt) bild.menue.zu()
        if (lage?.jemand == true) jemandAm = jetzt
        val jemand = lage?.jemand?.let { it || jetzt - jemandAm < GEGANGEN_MS }
        val l = Licht.jetzt(Calendar.getInstance()[Calendar.HOUR_OF_DAY], jemand, lage?.licht == true, timer.isNotEmpty() || bild.menue.offen || ruhe < WACH_MS)
        if (window.attributes.screenBrightness != l.wert) window.attributes = window.attributes.apply { screenBrightness = l.wert }
        bild.zeichnen(lage, timer, l)
        klingeln(timer.any { !it.stimme && !it.steht && it.rest <= 0 && it.rest > -KLINGELN_MS })
    }

    private fun tun(tun: String, id: String?, name: String?, sekunden: Int?) = fragen(vonHand = true) { Display.tun(this, tun, id, name, sekunden) }

    /** [f] off the main thread; its answer drawn. What somebody tapped says when it failed, a round of its own only how old the page is. */
    private fun fragen(vonHand: Boolean = false, f: () -> Display.Antwort) {
        val meine = runde
        holen.execute {
            val a = f()
            val b = if (a.kinder) Display.bild(this) else null
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (a.weg) return@post abmelden()
                if (a.seite == null && !vonHand && meine != runde) return@post // it was given up for a newer one
                a.seite?.let { o -> lage = Lage(o, SystemClock.elapsedRealtime()).also { bild.menue.zeigen(it.wetterBis) } }
                if (a.seite != null) kinder.zeigen(a.kinder, b)
                neu.zeigen()
                val gut = a.seite != null
                if (!gut) hoert = false // asks again soon
                val seit = stumm.seit(gut, System.currentTimeMillis())
                bild.stand(gut, a.satz ?: if (vonHand) getString(R.string.anzeige_nicht) else getString(R.string.anzeige_offline, seit))
                zeichnen()
                cover()
            }
        }
    }

    /** The cover of what plays here, once for each. */
    private fun cover() {
        val will = lage?.laeuft?.cover
        if (will == cover) return
        cover = will
        bild.hoeren.cover(null)
        if (will != null) holen.execute {
            val b = Display.cover(this)
            main.post { if (!isDestroyed && will == cover) bild.hoeren.cover(b) }
        }
    }

    private fun tipp(x: Int, y: Int) = holen.execute {
        val b = Display.bild(this, x to y)
        main.post { if (!isDestroyed && b != null) kinder.zeigen(true, b) }
    }

    private fun holen(was: Holt) = holen.execute {
        val da: () -> Unit = when (was) {
            Holt.REZEPTE -> Display.rezepte(this).let { { bild.menue.rezepte(it) } }
            Holt.HOEREN -> Display.hoeren(this).let { { bild.menue.hoeren(it) } }
            Holt.FOLGE -> Display.folge(this).let { { bild.menue.folge(it) } }
            Holt.WETTER -> Display.wetter(this).let { { bild.menue.wetter(it) } }
            Holt.VORRAT -> Display.vorrat(this).let { { bild.menue.vorrat(it) } }
        }
        main.post { if (!isDestroyed) da() }
    }

    private fun abmelden() {
        Display.vergessen(this)
        keins()
    }

    private fun keins() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    /** The battery in percent, for the plug Homes switches. */
    private fun akku(): Int? {
        val i = ContextCompat.registerReceiver(this, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED) ?: return null
        val voll = i.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
        return if (voll > 0) i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * HUNDERT / voll else null
    }

    private fun klingeln(an: Boolean) {
        if (an == (klingel != null)) return
        if (!an) {
            klingel?.release()
            klingel = null
            return
        }
        klingel = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(this@KuecheActivity, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                isLooping = true
                prepare()
                start()
            }
        }.getOrNull()
    }

    private companion object {
        const val SEKUNDE_MS = 1_000L
        const val FRAGEN_MS = 8_000L
        const val RUHIG_MS = 20_000L
        const val WACH_MS = 60_000L
        const val GEGANGEN_MS = 5 * 60_000L
        const val AKKU_MS = 5 * 60_000L
        const val KLINGELN_MS = 5 * 60_000L
        const val HUNDERT = 100
    }
}
