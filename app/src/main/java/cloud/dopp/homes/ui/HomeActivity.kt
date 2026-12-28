package cloud.dopp.homes.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.annotation.StringRes
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.kann.hat
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.R
import cloud.dopp.homes.anzeige.Display
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.BoxApiClient
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.PairLinks
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einkauf.Nachtrag
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.kann.KannLeser
import cloud.dopp.homes.kann.StartReihe
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.LaufwerkActivity
import cloud.dopp.homes.neu.NeueVersion
import cloud.dopp.homes.realtime.Live
import cloud.dopp.homes.sicherung.Erlaubnis
import cloud.dopp.homes.sicherung.KorrekturJetzt
import cloud.dopp.homes.sprechen.Sprechen
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.AppShortcuts
import cloud.dopp.homes.widget.DeviceTaps
import cloud.dopp.homes.widget.HomesPages
import cloud.dopp.homes.widget.WidgetPin
import cloud.dopp.homes.widget.WidgetTypes
import cloud.dopp.homes.zeile.Weg
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlin.concurrent.thread

/**
 * The app's one screen (#176, laib ADR 0022 §1): pairing, then the widgets.
 *
 * **Pairing.** The person enters Homes' address; the app opens
 * `<homes>/pair-device` in a Custom Tab, where their Authelia session is; they
 * confirm; Homes redirects to `cloud.dopp.homes://pair#code=…`, which
 * lands back here. Homes' device page also shows a QR code
 * (`cloud.dopp.homes://setup?server=…&code=…`), scanned in-app — it has no
 * intent filter, so no web page can point the app at a foreign server.
 *
 * Nothing is stored behind the person's back ([Pairing]): a pair link counts
 * only while a pairing started here is pending, a link or a scanned code asks
 * first in a dialog naming the host, the token comes from that Homes alone, for
 * the code and the app's secret (homes ADR 0011), an http address is refused with a
 * message, and a token that cannot be saved is said so.
 *
 * **Paired** (owner 2026-11-27: „nothing hidden; every area speaks only as
 * loud as it matters now“). The head — the app's icon, the assistant's name,
 * at its top end the mic while Homes offers Sprechen ([Sprechen], owner 2026-12-07),
 * the claim. „Jetzt“: at most two hints while something wants attention
 * ([Jetzt]), gone without one. „Deine Geräte“: the favourites as tiles
 * ([FavoritenAnsicht]), always in the order they were pinned, „Alle →“
 * in the head. „Für dich“ in one row. „Alles auf einen Blick“: every
 * area as a tile ([Ueberblick]); what the box lacks, quiet, below it.
 * Behind the gear ([EinstellungenActivity]): backups, the Homes account, what
 * the phone reports and shares, the pairing. Last the row that
 * asks for the battery exemption, while it is missing.
 */
class HomeActivity : AppCompatActivity() {

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { handleScanned(it) }
    }

    /** Taken corrections wait for the contacts' permission (field bug 2026-11-29): asked on the „Jetzt“ line's tap. */
    private val kontakteLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { erteilt ->
        if (erteilt.values.all { it }) {
            KorrekturJetzt.anstossen(this, KorrekturJetzt.Anlass.ENTSCHIEDEN)
        } else if (Erlaubnis.KONTAKTE_SCHALTER.none { shouldShowRequestPermissionRationale(it) }) {
            toast(getString(R.string.korrektur_erlaubnis_einstellungen))
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
        } else {
            toast(getString(R.string.korrektur_erlaubnis_nein))
        }
    }

    /** Android 13+: the live widgets' notification shows only with this permission. */
    private val notifyLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** The head's mic, which listens in place (owner 2026-12-07: the „Sprechen“ tile gone). */
    private val sprechen = Sprechen(this)

    /** What a tile's taps do, the same as on „Alle Geräte“. */
    private val bedienung = Bedienung(this, ::openHomes)

    @Volatile
    private var devicesLoading = false

    /** The favorites drawn last; null until the first read or the cache. */
    private var devices: List<Card>? = null

    /** The last read failed and nothing was ever read: say so instead of an empty card. */
    private var devicesFailed = false

    /** A device tap finished (WidgetActionReceiver, WidgetActionActivity): read the favorites again. */
    private val tapDone = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refreshDevices()
        }
    }

    /** What the box can do changed (homes ADR 0001): Start's order, the widget list and Mehr draw again. */
    private val kannNeu = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!drin()) return
            ordnen()
            renderWidgetTypes()
            neueVersion.zeigen()
        }
    }
    private val neueVersion by lazy { NeueVersion(this, findViewById(R.id.home_neu), version()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Display.da(this)) { // the kitchen's tablet: nobody's phone (homes#637)
            startActivity(Display.intent(this))
            return finish()
        }
        setContentView(R.layout.activity_home)
        Kopf.marke(findViewById(R.id.assistent_icon))
        findViewById<Button>(R.id.connect_btn).setOnClickListener { onConnect() }
        findViewById<View>(R.id.ohne_code).setOnClickListener { adresse(true) }
        findViewById<Button>(R.id.qr_scan_btn).setOnClickListener { startScan() }
        findViewById<Button>(R.id.gast_btn).setOnClickListener { startActivity(GastActivity.intent(this)) }
        if (savedInstanceState == null && intent.data == null) zuGast()
        findViewById<View>(R.id.zahnrad).setOnClickListener { startActivity(Intent(this, EinstellungenActivity::class.java)) }
        // The live row (owner 2026-11-03; no switch since 2026-11-08): there while the exemption is missing, a tap asks for it,
        // and for the live widgets' notification: asked where it is needed, not at the pairing (gestaltung ADR 0003 §3).
        val onLiveRow = View.OnClickListener { requestExemption(); askToNotify() }
        findViewById<View>(R.id.live_row).setOnClickListener(onLiveRow)
        findViewById<TextView>(R.id.live_battery).setOnClickListener(onLiveRow)
        cloud.dopp.homes.verbindung.Verbindung.zeigen(this, findViewById(R.id.verbindung)) { unpair() }
        sprechen.binden(findViewById(R.id.sprechen_mikro), findViewById(R.id.sprechen_zeile))
        Abschnitte.zeigen(this) // Öffnen and Für dich, from /napi/einrichtung (owner, 2026-11-04)
        cloud.dopp.homes.hochladen.Stand.zeigen(this, findViewById(R.id.hochladen_zeile)) // uploads, as their notification says
        padForSystemBars(findViewById(R.id.home_rand))
        findViewById<View>(R.id.laeuft).run { // a card here, not the foot of a screen
            setBackgroundResource(R.drawable.card_homes)
            clipToOutline = true
        }
        LaeuftGerade(this)
        handleDeepLink(intent)
        entkoppeln(intent)
        render()
    }

    /** A guest's phone starts at the guest's page. */
    private fun zuGast() {
        if (!drin() && Gast.bei(this) != null) startActivity(GastActivity.intent(this))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
        entkoppeln(intent)
        render()
    }

    /** „Kopplung aufheben“ on „Dieses Telefon“ (owner 2026-11-27): the unpairing stays here, as it was. */
    private fun entkoppeln(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_DISPLAY, false) == true) {
            intent.removeExtra(EXTRA_DISPLAY)
            displayWerden()
        }
        if (intent?.getBooleanExtra(EXTRA_ENTKOPPELN, false) != true) return
        intent.removeExtra(EXTRA_ENTKOPPELN)
        unpair()
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(this, tapDone, IntentFilter(DeviceTaps.ACTION_DONE), ContextCompat.RECEIVER_NOT_EXPORTED)
        ContextCompat.registerReceiver(this, kannNeu, IntentFilter(KannLeser.ACTION_GEAENDERT), ContextCompat.RECEIVER_NOT_EXPORTED)
        render()
        if (drin()) refreshDevices()
        KannLeser.lesen(this) // what the box can do, at most once a minute
        claim()
        neueVersion.vorne()
        cloud.dopp.homes.hochladen.Hochladen.anstossen(applicationContext) // files wait: Android 15 gives the job new hours now
        Nachtrag.anstossen(applicationContext) // changes to the list that wait
        if (paired()) Nachtrag.vorholen(applicationContext) // the list, there later without a net
        // The app-icon long-press menu (#97): picks up a widget removed while away.
        if (paired()) AppShortcuts.refreshAsync(applicationContext)
        // The app's screen may start the live service (Android 12+): placed widgets, the switch, the pairing.
        Live.ensure(applicationContext)
        // corrections taken on Homes: written now, not at the next backup (field bug 2026-11-29)
        KorrekturJetzt.danach = { if (!isFinishing && paired()) renderJetzt() }
        if (paired()) KorrekturJetzt.anstossen(this, KorrekturJetzt.Anlass.VORNE)
        if (paired()) cloud.dopp.homes.messen.MessungFrage.holen(this) // a measurement for the Werkstatt waits (homes ADR 0006)
        if (paired() && Sprechen.angeboten(KannStore.kann(this))) sprechen.fortsetzen() // a question still running, or its answer once
        cloud.dopp.homes.zeile.LageLeser.holen(this, immer = true) // back from Laib's page a decision is gone at once (owner 2026-12-24)
    }

    /** Away from the screen, the mic stops listening: nothing records behind his back. */
    override fun onStop() {
        sprechen.weg()
        super.onStop()
    }

    override fun onPause() {
        neueVersion.weg()
        KorrekturJetzt.danach = null
        runCatching { unregisterReceiver(tapDone) }
        runCatching { unregisterReceiver(kannNeu) }
        super.onPause()
    }

    private fun paired() = ServerStore.isConfigured(this) && TokenStore.isPaired(this)

    /** Paired, or a guest a host let in: the page is the same, with what Homes says this phone may have. */
    private fun drin() = ServerStore.isConfigured(this) && TokenStore.drin(this)

    /** targetSdk 35 is edge-to-edge: keep the content below the status bar and above the navigation bar. */

    /** The claim under the logo (owner 2026-11-27): „Deinem Zuhause geht es gut.“ only while Homes says so, else neutral. */
    private fun claim() {
        val app = applicationContext
        thread { val gut = BoxApiClient(app).gut(); runOnUiThread { if (!isFinishing) findViewById<TextView>(R.id.home_claim).setText(if (gut) R.string.home_claim_gut else R.string.home_claim) } }
    }

    /** Without a code: Homes' address, typed; a tap opens it. */
    private fun adresse(offen: Boolean) {
        findViewById<View>(R.id.adresse_section).isVisible = offen
        findViewById<View>(R.id.ohne_code).isVisible = !offen
    }

    private fun version(): String? = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()

    /** „Version 4.1.21 · gekoppelt mit www.dopp.cloud“, or „… · nicht gekoppelt“: the start screen's last line. */
    private fun renderVersion(connected: Boolean) {
        val version = version() ?: "?"
        val gast = connected && !paired()
        val zeile = findViewById<TextView>(R.id.home_version)
        zeile.text = when {
            gast -> getString(R.string.home_version_gast, version, ServerStore.host(this) ?: "")
            connected -> getString(R.string.home_version_gekoppelt, version, ServerStore.host(this) ?: "")
            else -> getString(R.string.home_version_ungekoppelt, version)
        }
        // a guest has no gear: the way out is here
        zeile.setOnClickListener(if (gast) View.OnClickListener { gastWege() } else null)
        zeile.isClickable = gast
        findViewById<TextView>(R.id.devices_hint).setText(if (gast) R.string.home_devices_hint_gast else R.string.home_devices_hint)
    }

    private fun render() {
        val connected = drin()
        findViewById<View>(R.id.connect_section).visibility = if (connected) View.GONE else View.VISIBLE
        findViewById<View>(R.id.connected_section).visibility = if (connected) View.VISIBLE else View.GONE
        adresse(ServerStore.isConfigured(this) || findViewById<View>(R.id.adresse_section).isVisible) // half paired: the address is known
        val url = findViewById<EditText>(R.id.server_url)
        if (url.text.isNullOrBlank()) ServerStore.baseUrl(this)?.let { url.setText(it) }
        findViewById<TextView>(R.id.connect_hint).text =
            if (ServerStore.isConfigured(this) && !TokenStore.drin(this)) {
                getString(R.string.home_reconnect, ServerStore.host(this) ?: "")
            } else {
                getString(R.string.home_connect_hint)
            }
        renderAssistent()
        renderVersion(connected)
        mikro()
        findViewById<Button>(R.id.gast_btn).apply {
            isVisible = Gast.bei(this@HomeActivity) != null
            text = getString(R.string.gast_bei, Gast.bei(this@HomeActivity))
        }
        val zahnrad = findViewById<View>(R.id.zahnrad)
        zahnrad.isVisible = paired()
        if (!connected) return
        // „Widgets aktuell halten“: the row and its card are there only while the battery exemption is missing.
        listOf(R.id.live_row, R.id.widgets_card).forEach { findViewById<View>(it).isVisible = paired() && !Live.exempt(this) }
        ordnen()
        renderDevices()
        zahnrad.isActivated = Telefon.ueberfaellig(this).isNotEmpty() // orange: a backup is overdue
        renderWidgetTypes()
        refreshAssistent()
    }

    /** Start's sections in Homes' order (GET /napi/start, [StartReihe]), in the places they hold between the rows above and below. */
    private fun ordnen() {
        val ids = mapOf(
            "jetzt" to R.id.jetzt_section, "geraete" to R.id.geraete_section, "aufgaben" to R.id.aufgaben_section,
            "bereiche" to R.id.ueberblick_section,
        )
        val group = findViewById<ViewGroup>(R.id.connected_section)
        val views = StartReihe.reihe(this).mapNotNull { ids[it]?.let { id -> findViewById<View>(id) } }
        val plaetze = views.map { group.indexOfChild(it) }.sorted()
        if (views.map { group.indexOfChild(it) } == plaetze) return
        views.forEach { group.removeView(it) }
        plaetze.zip(views).forEach { (i, v) -> group.addView(v, i) }
    }

    // --- the assistant's name -----------------------------------------------

    private fun renderAssistent() {
        findViewById<TextView>(R.id.assistent_name).text = Assistent.name(this)
    }

    /** Ask Homes for the assistant's name; redraw when it changed. */
    private fun refreshAssistent() {
        thread {
            val fresh = runCatching { BoxApiClient(applicationContext).getAssistent() }.getOrNull() ?: return@thread
            if (!Assistent.save(applicationContext, fresh)) return@thread
            // the share sheet's target carries the name (#188)
            runCatching { AppShortcuts.refresh(applicationContext) }
            runOnUiThread { if (!isFinishing) renderAssistent() }
        }
    }

    // --- the devices (owner, 2026-11-02) --------------------------------------

    /** The favorites as tiles ([FavoritenAnsicht], owner 2026-11-04); „Alle →“ in the head. The list read last draws at once. */
    private fun renderDevices() {
        val shown = devices ?: StartDevices.load(this).also { devices = it }
        val group = findViewById<ViewGroup>(R.id.devices_group)
        group.removeAllViews()
        findViewById<View>(R.id.devices_all).setOnClickListener { startActivity(Intent(this, RaeumeActivity::class.java)) }
        val ansicht = bedienung.ansicht { c -> bedienung.halten(c, true) { keinFavorit(c) } }
        when {
            shown == null && devicesFailed -> group.addView(note(getString(R.string.home_devices_unreadable)))
            shown == null -> group.addView(note(getString(R.string.wort_laedt)))
            shown.isEmpty() -> group.addView(if (asked().getBoolean(KEY_SPAETER, false)) note(getString(R.string.home_devices_none)) else aussuchen(group))
            else -> ansicht.kacheln(group, shown) // always in the order they were pinned (owner 2026-12-26: „diese Reihenfolge sollte fix sein. Sonst klickt man schnell das falsche“)
        }
        // a robot vacuum turns „keine Antwort seit …“ when its time passes, also without a new read (owner 2026-12-17)
        group.removeCallbacks(stilleZeichnen)
        GeraetWorte.naechsteStille(shown.orEmpty(), System.currentTimeMillis())?.let { group.postDelayed(stilleZeichnen, it + 1_000) }
        renderJetzt()
        bedienung.neu(shown.orEmpty())
    }

    /** The first step, with its button (gestaltung ADR 0003 §4): pick the devices that shall stand here; „Später“ leaves the hint. */
    private fun aussuchen(group: ViewGroup): View = layoutInflater.inflate(R.layout.start_aussuchen, group, false).apply {
        findViewById<View>(R.id.aussuchen).setOnClickListener { startActivity(RaeumeActivity.aussuchen(this@HomeActivity)) }
        findViewById<View>(R.id.aussuchen_spaeter).setOnClickListener {
            asked().edit().putBoolean(KEY_SPAETER, true).apply()
            renderDevices()
        }
    }

    /** Gone from the start screen at once; back, with a word, when Homes did not take it. */
    private fun keinFavorit(card: Card) {
        devices = devices?.minus(card)
        renderDevices()
        thread {
            val gut = ApiClient(applicationContext).favorit(card.entityId, false)
            runOnUiThread {
                if (!gut) toast(getString(R.string.favorit_nicht))
                refreshDevices()
            }
        }
    }

    private fun asked() = getSharedPreferences(PREFS_ASKED, MODE_PRIVATE)

    private val stilleZeichnen = Runnable { renderDevices() }

    /** Read the favorites from Homes, keep them, draw them; a failed read keeps what is shown. */
    private fun refreshDevices() {
        if (devicesLoading) return
        devicesLoading = true
        val app = applicationContext
        thread {
            val fresh = runCatching { ApiClient(app).favoritesBody() }.getOrNull()
            val parsed = fresh?.let { ApiClient.parseFavorites(it) }
            if (fresh != null && parsed != null) StartDevices.save(app, fresh)
            runOnUiThread {
                devicesLoading = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (parsed != null) {
                    devices = parsed
                    devicesFailed = false
                } else {
                    devicesFailed = true
                }
                if (drin()) renderDevices()
            }
        }
    }

    /** A sentence where the tiles would be: loading, none yet, not readable. */
    private fun note(text: String): View =
        TextView(this, null, 0, R.style.Text_Homes_Body).apply {
            this.text = text
            setBackgroundResource(R.drawable.card_homes)
            val pad = resources.getDimensionPixelSize(R.dimen.card_padding)
            setPadding(pad, pad, pad, pad)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    /** [page] of the paired Homes in a Custom Tab. */
    private fun openHomes(page: String) {
        val base = ServerStore.baseUrl(this) ?: return
        open(Uri.parse(HomesPages.url(base, page)))
    }

    // --- the widgets ----------------------------------------------------------

    /** The device widget atop „Deine Geräte“ (owner 2026-11-28); no other widget is offered. */
    private fun renderWidgetTypes() {
        showGeraetWidget()
        renderBereiche()
    }

    /** The tiles ([Ueberblick]), and the head's mic: what the box can do changed. */
    private fun renderBereiche() {
        Ueberblick.zeichnen(this, findViewById(R.id.ueberblick_section), findViewById(R.id.ueberblick_group))
        KachelIcon.faerben(this)
        mikro()
    }

    /** The head's mic: only while paired with a Homes that offers Sprechen, never a dead button. */
    private fun mikro() = sprechen.anbieten(paired() && Sprechen.angeboten(KannStore.kann(this)))

    /** „Jetzt“: at most two hints while something wants attention ([Jetzt]); gone without one. */
    private fun renderJetzt() {
        val group = findViewById<ViewGroup>(R.id.jetzt_group)
        val korrekturen = Jetzt.korrekturen(KorrekturJetzt.ohneErlaubnis(this), getString(R.string.korrektur_erlaubnis_zeile))
        val zuhause = Jetzt.zuhause(Laufwerk.neu(this), getString(R.string.laufwerk_neu))
        val weg = Weg.texte(this)
        val alle = listOfNotNull(zuhause, korrekturen) + devices.orEmpty().mapNotNull(Jetzt::geraet).filter { it.text !in weg } + Telefon.ueberfaellig(this)
        val zeigen = if (paired()) Jetzt.zeigen(alle, Jetzt.weg(this)) else emptyList() // what matters in the house is the household's
        group.removeAllViews()
        zeigen.forEach { h -> group.addView(hinweis(group, h)) }
        findViewById<View>(R.id.jetzt_section).visibility = if (zeigen.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun hinweis(group: ViewGroup, h: Jetzt.Hinweis): View {
        val v = layoutInflater.inflate(R.layout.item_hinweis, group, false)
        v.findViewById<TextView>(R.id.hinweis_text).text = h.text
        v.setOnClickListener {
            when (val z = h.ziel) {
                is Jetzt.Ziel.Seite -> openHomes(HomesPages.item(z.page))
                Jetzt.Ziel.Sicherung -> startActivity(Intent(this, SicherungActivity::class.java))
                Jetzt.Ziel.KontakteErlauben -> kontakteLauncher.launch(Erlaubnis.KONTAKTE_SCHALTER)
                Jetzt.Ziel.Zuhause -> startActivity(Intent(this, LaufwerkActivity::class.java))
            }
        }
        v.findViewById<View>(R.id.hinweis_weg).setOnClickListener {
            Jetzt.wegtun(this, h)
            renderJetzt()
        }
        return v
    }

    /**
     * „+ Gerät als Widget auf den Startbildschirm“ atop „Deine Geräte“ (owner 2026-11-28: „oben in die
     * Liste von Geräten“): one quiet row; while the box lacks it, a quiet trace there (homes ADR 0001 §10).
     */
    private fun showGeraetWidget() {
        val group = findViewById<ViewGroup>(R.id.geraet_widget_group)
        group.removeAllViews()
        if (!paired()) return
        val zeilen = WidgetTypes.ALL.map { e -> StartAngebot.Zeile(e.key, e.icon, getString(e.label)) { pin(e.provider) } }
        StartAngebot(this, KannStore.kann(this), ::renderWidgetTypes).fuellen(group, Liste.WIDGETS, zeilen, { z ->
            layoutInflater.inflate(R.layout.item_startbildschirm, group, false).also { v ->
                v.findViewById<TextView>(R.id.startbildschirm).text = z.label
                v.setOnClickListener { z.tap() }
            }
        })
    }

    /** Ask the launcher to place [provider]; without pinning (before Android 8, or a launcher that cannot) say how by hand. */
    private fun pin(provider: Class<*>) {
        if (!WidgetPin.request(this, provider)) toast(getString(R.string.home_add_widget_manual))
    }

    // --- pairing --------------------------------------------------------------

    /** The typed address: refused if http, else stored and paired at. */
    private fun onConnect() {
        val typed = findViewById<EditText>(R.id.server_url).text.toString().trim()
        if (typed.isBlank()) {
            toast(getString(R.string.home_enter_url))
            return
        }
        if (ServerStore.refusesHttp(typed)) {
            toast(getString(R.string.server_http_refused))
            return
        }
        val server = ServerStore.normalize(typed)
        if (server == null) {
            toast(getString(R.string.home_enter_url))
            return
        }
        ServerStore.setBaseUrl(this, server)
        openPairing(server)
    }

    /** Open `/pair-device` at [server]; its pair link is taken while this pairing is pending. */
    private fun openPairing(server: String) {
        open(Pairing.start(this, server))
    }

    private fun startScan(@StringRes was: Int = R.string.qr_prompt) {
        scanLauncher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(getString(was))
                .setBeepEnabled(false)
                .setOrientationLocked(false),
        )
    }

    /**
     * `cloud.dopp.homes://setup?server=…&code=…` from Homes' device page, or a
     * plain address. Nothing switches before the person confirms the host.
     */
    private fun handleScanned(text: String) {
        Display.code(text)?.let { c ->
            return displayFrage(c.server) { display { c } }
        }
        Gast.link(text)?.let { l ->
            return confirm(getString(R.string.gast_frage, ServerStore.hostOf(l)), getString(R.string.gast_frage_titel), R.string.gast_frage_ja) {
                Gast.merken(this, l)
                startActivity(GastActivity.intent(this))
            }
        }
        val setup = PairLinks.parseSetup(text)
        val raw = setup?.server ?: text.trim().takeIf { it.contains("://") }
        if (raw == null) {
            toast(getString(R.string.qr_invalid))
            return
        }
        if (ServerStore.refusesHttp(raw)) {
            toast(getString(R.string.server_http_refused))
            return
        }
        val server = ServerStore.normalize(raw)
        if (server == null) {
            toast(getString(R.string.qr_invalid))
            return
        }
        val host = ServerStore.hostOf(server)
        val code = setup?.code
        val name = setup?.name
        if (code != null && name != null) { // somebody new, invited (gestaltung ADR 0003): greeted, and in with one tap
            confirm(getString(R.string.pairing_neu, host), getString(R.string.pairing_neu_titel, name), R.string.pairing_neu_ja) { pair(server, code, "") }
        } else if (code != null) {
            confirm(getString(R.string.pairing_confirm_setup, host)) { pair(server, code, "") }
        } else {
            confirm(getString(R.string.pairing_confirm_server, host)) { openPairing(server) }
        }
    }

    /** What a guest can do with the line that says where they are. */
    private fun gastWege() = Frage.menue(
        this, getString(R.string.gast), null,
        listOf(
            ActionItem(R.string.anzeige_werden, icon = R.drawable.ic_modul_kalender, unter = R.string.anzeige_werden_was) to { displayWerden() },
            ActionItem(R.string.gast_ende_ja, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht) to { confirm(getString(R.string.gast_ende), getString(R.string.gast), R.string.gast_ende_ja) { unpair() } },
        ),
    )

    /** This device, a person's or a guest's, as a display: an admin's own word is enough, anybody else scans an admin's code. */
    private fun displayWerden() {
        if (paired() && KannStore.kann(this).hat(Liste.MEHR, KannKey.ANZEIGEN)) {
            displayFrage(ServerStore.baseUrl(this).orEmpty()) { display { Display.eigener(applicationContext) } }
        } else {
            startScan(R.string.anzeige_werden_code)
        }
    }

    private fun displayFrage(server: String, ja: () -> Unit) = confirm(
        listOfNotNull(getString(R.string.anzeige_frage, ServerStore.hostOf(server)), getString(R.string.anzeige_frage_konto).takeIf { drin() }).joinToString(" "),
        getString(R.string.anzeige_frage_titel), R.string.wort_einrichten, onYes = ja,
    )

    /** This tablet becomes one of the household's displays; whoever was signed in here is not any more, but only once it is one. */
    private fun display(code: () -> Display.Code?) {
        toast(getString(R.string.wort_moment))
        thread {
            val fehler = code()?.let { Display.koppeln(applicationContext, it) ?: OK } ?: ""
            runOnUiThread {
                if (fehler != OK) {
                    if (!isFinishing) toast(fehler.ifEmpty { getString(R.string.anzeige_nicht) })
                    return@runOnUiThread
                }
                if (drin()) Abmelden.alles(this)
                Gast.vergessen(this)
                if (isFinishing) return@runOnUiThread
                startActivity(Display.intent(this))
                finish()
            }
        }
    }

    /**
     * The redirect from /pair-device: `cloud.dopp.homes://pair#code=…`.
     * Taken only while a pairing started here waits for it, and only once the
     * person confirms the host.
     */
    private fun handleDeepLink(intent: Intent?) {
        if (intent == null) return
        val data = intent.data ?: return
        if (!PairLinks.isPairLink(data)) return
        intent.data = null // handled once, not again on a recreate
        val server = Pairing.pending(this)
        if (server == null) {
            toast(getString(R.string.pairing_not_started))
            return
        }
        val code = PairLinks.pairCode(data)
        if (code == null) {
            toast(getString(R.string.pairing_failed))
            return
        }
        confirm(
            getString(R.string.pairing_confirm_link, ServerStore.hostOf(server)),
            onNo = { Pairing.cancel(this) },
        ) { pair(server, code, Pairing.geheimnis(this)) }
    }

    /** Ask before pairing; [message] names the host. The app's one dialog ([ActionDialog]). */
    private fun confirm(message: String, titel: String = getString(R.string.pairing_confirm_title), ja: Int = R.string.wort_koppeln, onNo: () -> Unit = {}, onYes: () -> Unit) {
        ActionDialog.show(
            activity = this,
            title = titel,
            message = message,
            sheet = ActionSheet(listOf(ActionItem(ja, ActionTone.PRIMARY))),
            onPick = { onYes() },
            onCancel = onNo,
            paintScrim = false,
        )
    }

    /** Fetch the token for [code] from the Homes at [server] off the main thread, and say how it went. */
    private fun pair(server: String, code: String, geheimnis: String) {
        val app = applicationContext
        thread {
            val ergebnis = Pairing.abholen(app, server, code, geheimnis)
            runOnUiThread {
                toast(
                    ergebnis.satz ?: getString(
                        when (ergebnis.outcome) {
                            Pairing.Outcome.PAIRED -> R.string.pairing_success
                            Pairing.Outcome.REFUSED -> R.string.pairing_refused
                            Pairing.Outcome.UNREACHABLE -> R.string.pairing_unreachable
                            Pairing.Outcome.NOT_SAVED -> R.string.pairing_not_saved
                        },
                    ),
                )
                Live.ensure(app)
                if (!isFinishing) render()
            }
        }
    }

    /** The system's own question for the exemption, else its settings list. */
    private fun requestExemption() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            )
        } catch (e: Exception) {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    /** Ask for the live widgets' notification on Android 13+; without it they still run. */
    private fun askToNotify() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { notifyLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    private fun unpair() {
        Abmelden.alles(this)
        Gast.vergessen(this)
        devices = null
        devicesFailed = false
        findViewById<EditText>(R.id.server_url).setText("")
        render()
        toast(getString(R.string.home_logged_out))
    }

    /** In a Custom Tab (it shares the browser's Authelia session), else the browser. */
    private fun open(uri: Uri) = Abschnitte.oeffnen(this, uri)

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    companion object {
        private const val OK = "ok"
        private const val PREFS_ASKED = "homes_asked"
        private const val KEY_SPAETER = "aussuchen_spaeter"

        /** From „Dieses Telefon“'s „Kopplung aufheben“: unpair, here. */
        const val EXTRA_ENTKOPPELN = "cloud.dopp.homes.ENTKOPPELN"
        const val EXTRA_DISPLAY = "cloud.dopp.homes.DISPLAY"
    }
}
