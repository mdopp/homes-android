package cloud.dopp.homes

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.PairLinks
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.HomeActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * Pairing with Homes (#176, laib ADR 0022 §1): the person enters Homes'
 * address, the app opens /pair-device with the fingerprint of a fresh secret, the
 * person confirms, Homes redirects to cloud.dopp.homes://pair#code=…, and the app
 * gets its token for code and secret together (homes ADR 0011), done. One set of names, and no
 * other: an old token or an old link pairs nothing.
 *
 * Nothing replaces the server or the token behind the person's back: a pair
 * link counts only while a pairing the app started is pending, a link or a
 * setup QR is stored only after a dialog that names the host, a token is
 * taken only from that Homes' answer, never from a link, and an address
 * over plain http is refused with a message. A token that cannot be saved is
 * said so, never toasted as a success.
 *
 * [Reach] finds the pairing's seams by name (red first): `Pairing.koppeln`
 * answers in place of Homes, `TokenStore.backend` in place of the keystore,
 * which Robolectric does not have.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PairingTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()
    private val oldPrefix = "sol" + "_device_"
    private val oldScheme = "cloud.dopp." + "sol" + "aris"

    private val pairing = "cloud.dopp.homes.data.Pairing"
    private val tokens = "cloud.dopp.homes.data.TokenStore"
    private val link = Uri.parse("cloud.dopp.homes://pair#code=CODE1")

    /** What the app showed Homes, and whether Homes gives the token. */
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val secrets = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile
    private var homesSays: Pairing.Antwort? = Pairing.Antwort("homes_device_TESTTOKEN123", null)

    @Before
    fun clean() {
        runCatching { Reach.set(tokens, "backend", ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)) }
        runCatching {
            Reach.set(pairing, "koppeln", { server: String, code: String, geheimnis: String -> asked += "$server $code"; secrets += geheimnis; homesSays })
        }
        runCatching { Reach.call(pairing, "cancel", ctx()) }
        TokenStore.clear(ctx())
        ServerStore.clear(ctx())
    }

    private fun string(name: String): String {
        val id = ctx().resources.getIdentifier(name, "string", ctx().packageName)
        assertTrue("no string resource $name", id != 0)
        return ctx().getString(id)
    }

    /** Run the main looper until [done], for work the activity hands to a thread. */
    private fun settle(done: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
    }

    private fun home() = Robolectric.buildActivity(HomeActivity::class.java).setup()

    private fun connect(a: HomeActivity, address: String) {
        a.findViewById<android.widget.EditText>(R.id.server_url).setText(address)
        a.findViewById<android.view.View>(R.id.connect_btn).performClick()
    }

    private fun scan(a: HomeActivity, text: String) {
        HomeActivity::class.java.getDeclaredMethod("handleScanned", String::class.java)
            .apply { isAccessible = true }.invoke(a, text)
    }

    private fun dialog(): BottomSheetDialog? = (ShadowDialog.getLatestDialog() as? BottomSheetDialog)

    /** The question the app's one dialog asks (ActionDialog: the card's message). */
    private fun message(d: BottomSheetDialog): String = d.findViewById<android.widget.TextView>(R.id.ad_message)?.text.toString()

    /** The dialog's yes: its first action. */
    private fun yes(d: BottomSheetDialog) = d.findViewById<android.view.ViewGroup>(R.id.ad_items)!!.getChildAt(0).performClick()

    /** Its footer: Abbrechen, Später. */
    private fun no(d: BottomSheetDialog) = d.cancel()

    /** Say yes; the dialog delivers the click through the main looper. */
    private fun confirm() {
        val d = dialog()
        assertNotNull("no confirmation dialog", d)
        yes(d!!)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun theNamesAreHomes() {
        assertEquals("cloud.dopp.homes", HomesConfig.SCHEME)
        assertEquals("homes_device_", HomesConfig.TOKEN_PREFIX)
        assertEquals("/pair-device", HomesConfig.PAIR_PATH)
        assertEquals("cloud.dopp.homes", ctx().packageName)
    }

    @Test
    fun onlyAHomesTokenIsADeviceToken() {
        assertTrue(PairLinks.isDeviceToken("homes_device_TESTTOKEN123"))
        assertFalse(PairLinks.isDeviceToken(oldPrefix + "TESTTOKEN123"))
        assertFalse(PairLinks.isDeviceToken("homes_device_"))
        assertFalse(PairLinks.isDeviceToken("x_homes_device_TESTTOKEN123"))
        assertFalse(PairLinks.isDeviceToken(null))
    }

    @Test
    fun homesPairLinkCarriesACode() {
        assertTrue(PairLinks.isPairLink(link))
        assertEquals("CODE1", PairLinks.pairCode(link))
        assertNull(PairLinks.pairCode(Uri.parse("cloud.dopp.homes://pair#code=")))
        assertNull(PairLinks.pairCode(Uri.parse("$oldScheme://pair#code=CODE1")))
        assertNull(PairLinks.pairCode(Uri.parse("homes://pair#code=CODE1")))
    }

    @Test
    fun theSetupQrNamesHomesAndMayCarryACode() {
        val s = PairLinks.parseSetup("cloud.dopp.homes://setup?server=https%3A%2F%2Fhomes.example&code=C1")
        assertEquals("https://homes.example", s?.server)
        assertEquals("C1", s?.code)
        assertNull(PairLinks.parseSetup("cloud.dopp.homes://setup?server=https%3A%2F%2Fhomes.example&token=homes_device_T")?.code)
        assertNull(PairLinks.parseSetup("cloud.dopp.homes://setup?code=C1"))
        assertNull(PairLinks.parseSetup("$oldScheme://setup?server=https%3A%2F%2Fhomes.example"))
    }

    /** RFC 7636, appendix B: the app and Homes (`devices.Pruefsumme`) compute the same. */
    @Test
    fun theFingerprintIsAsHomesComputesIt() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Pairing.pruefsumme("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    /** Homes sees the fingerprint, never the secret, before the code is shown; and each pairing has its own. */
    @Test
    fun eachPairingHasItsOwnSecretAndNamesOnlyItsFingerprint() {
        val first = Pairing.start(ctx(), "https://homes.example")
        val secret = Pairing.geheimnis(ctx())
        assertEquals(43, secret.length)
        assertEquals(Pairing.pruefsumme(secret), first.getQueryParameter("pruefsumme"))
        assertFalse(first.toString().contains(secret))
        assertFalse(first == Pairing.start(ctx(), "https://homes.example"))
        assertFalse(secret == Pairing.geheimnis(ctx()))
        Pairing.cancel(ctx())
        assertEquals("", Pairing.geheimnis(ctx()))
    }

    @Test
    fun enteringTheAddressOpensPairDevice() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        a.findViewById<android.widget.EditText>(R.id.server_url).setText("homes.example")
        a.findViewById<android.view.View>(R.id.connect_btn).performClick()
        assertEquals("https://homes.example", ServerStore.baseUrl(ctx()))
        val opened = shadowOf(a).nextStartedActivity
        assertEquals("https://homes.example/pair-device?pruefsumme=" + Pairing.pruefsumme(Pairing.geheimnis(ctx())), opened?.data?.toString())
    }

    /** The whole way: address, /pair-device, the redirect, the dialog, the code and secret shown, stored. */
    @Test
    fun theRedirectsCodeAndTheSecretGetTheToken() {
        val c = home()
        connect(c.get(), "homes.example")
        val secret = Pairing.geheimnis(ctx())
        c.newIntent(Intent(Intent.ACTION_VIEW, link))
        confirm()
        settle { ShadowToast.getLatestToast() != null }
        assertEquals(listOf("https://homes.example CODE1"), asked)
        assertEquals(listOf(secret), secrets)
        assertEquals("the secret is for one try", "", Pairing.geheimnis(ctx()))
        assertEquals("homes_device_TESTTOKEN123", TokenStore.get(ctx()))
        assertEquals("https://homes.example", ServerStore.baseUrl(ctx()))
        assertEquals(string("pairing_success"), ShadowToast.getTextOfLatestToast())
    }

    /**
     * Once paired, the app asks — once, and saying why — to be exempt from
     * battery optimization: only then may Android's restart of the live
     * service after a killed process go foreground (Android 12+).
     */
    @Test
    fun afterPairingItAsksOnceForTheExemptionAndSaysWhy() {
        val why = "Damit die Widgets von selbst aktuell bleiben"
        val c = home()
        connect(c.get(), "homes.example")
        c.newIntent(Intent(Intent.ACTION_VIEW, link))
        confirm()
        settle { TokenStore.get(ctx()) != null && dialog()?.let { message(it).contains(why) } == true }
        val d = dialog()
        assertNotNull(d)
        assertTrue("no explanation: ${message(d!!)}", message(d!!).contains(why))
        val activity = c.get()
        while (shadowOf(activity).nextStartedActivity != null) { /* the Custom Tab of the pairing */ }
        yes(d!!)
        shadowOf(Looper.getMainLooper()).idle()
        val started = generateSequence { shadowOf(activity).nextStartedActivity }.toList()
        val asked = started.firstOrNull { it.action == android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS }
        assertNotNull("not asked: ${started.map { it.action }}", asked)
        assertEquals(Uri.parse("package:" + ctx().packageName), asked?.data)

        // pairing again does not ask again
        TokenStore.clear(ctx())
        val again = home()
        connect(again.get(), "homes.example")
        again.newIntent(Intent(Intent.ACTION_VIEW, link))
        confirm()
        settle { TokenStore.get(ctx()) != null }
        settle { false }
        assertTrue("asked twice", dialog()?.let { message(it).contains(why) } != true || !dialog()!!.isShowing)
    }

    /** Any page or app can fire the pair link; without a pairing the app started, it pairs nothing. */
    @Test
    fun aPairLinkNobodyAskedForStoresNothing() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_VIEW, link)).setup()
        assertNull(TokenStore.get(ctx()))
        assertNull("no dialog for a link nobody asked for", dialog())
        assertTrue("Homes was asked", asked.isEmpty())
    }

    @Test
    fun aPairLinkAsksFirstAndNamesTheHost() {
        val c = home()
        connect(c.get(), "homes.example")
        c.newIntent(Intent(Intent.ACTION_VIEW, link))
        assertNull("stored before the person said yes", TokenStore.get(ctx()))
        val d = dialog()
        assertNotNull("no confirmation dialog", d)
        assertTrue(message(d!!).contains("homes.example"))
    }

    @Test
    fun aDeclinedPairLinkStoresNothingAndEndsThePairing() {
        val c = home()
        connect(c.get(), "homes.example")
        c.newIntent(Intent(Intent.ACTION_VIEW, link))
        val d = dialog()
        assertNotNull("no confirmation dialog", d)
        no(d!!)
        settle { false }
        assertNull(TokenStore.get(ctx()))
        c.newIntent(Intent(Intent.ACTION_VIEW, link))
        assertTrue("a second link after no", dialog() == null || !dialog()!!.isShowing)
    }

    /** Refused, Homes' own sentence is said; without one, or without an answer, the app's. */
    @Test
    fun aRefusalIsSaidAndStoresNothing() {
        for ((says, sentence) in listOf(
            Pairing.Antwort(null, "Diese Kopplung gilt nicht mehr.") to "Diese Kopplung gilt nicht mehr.",
            Pairing.Antwort(null, null) to string("pairing_refused"),
            Pairing.Antwort("kein_homes_token", null) to string("pairing_refused"),
            null to string("pairing_unreachable"),
        )) {
            homesSays = says
            ShadowToast.reset()
            val c = home()
            connect(c.get(), "homes.example")
            c.newIntent(Intent(Intent.ACTION_VIEW, link))
            confirm()
            settle { ShadowToast.getLatestToast() != null }
            assertNull(TokenStore.get(ctx()))
            assertEquals(sentence, ShadowToast.getTextOfLatestToast())
        }
    }

    /** A token in the link, as Homes sent before the code, pairs nothing even while a pairing waits. */
    @Test
    fun aTokenInTheLinkIsNotTaken() {
        val c = home()
        connect(c.get(), "homes.example")
        c.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("cloud.dopp.homes://pair#token=homes_device_FREMD&id=abc")))
        settle { ShadowToast.getLatestToast() != null }
        assertNull(TokenStore.get(ctx()))
        assertNull(dialog())
        assertTrue("Homes was asked", asked.isEmpty())
        assertEquals(string("pairing_failed"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aTokenThatCannotBeSavedSaysSo() {
        Reach.set(tokens, "backend", Unwritable())
        val c = home()
        connect(c.get(), "homes.example")
        c.newIntent(Intent(Intent.ACTION_VIEW, link))
        confirm()
        settle { ShadowToast.getLatestToast() != null }
        assertNull(TokenStore.get(ctx()))
        assertEquals(string("pairing_not_saved"), ShadowToast.getTextOfLatestToast())
        assertFalse(ShadowToast.showedToast(string("pairing_success")))
    }

    @Test
    fun theSetupQrAsksAndNamesTheHostBeforeItSwitches() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        val a = home().get()
        scan(a, "cloud.dopp.homes://setup?server=https%3A%2F%2Fother.example&code=C1")
        assertEquals("switched before the person said yes", "https://homes.example", ServerStore.baseUrl(ctx()))
        assertNull(TokenStore.get(ctx()))
        val d = dialog()
        assertNotNull("no confirmation dialog", d)
        assertTrue(message(d!!).contains("other.example"))
        confirm()
        settle { TokenStore.get(ctx()) != null && ServerStore.baseUrl(ctx()) != "https://homes.example" }
        assertEquals(listOf("https://other.example C1"), asked)
        assertEquals("a scanned code has no secret", listOf(""), secrets)
        assertEquals("https://other.example", ServerStore.baseUrl(ctx()))
        assertEquals("homes_device_TESTTOKEN123", TokenStore.get(ctx()))
    }

    @Test
    fun aScannedAddressAsksBeforeItOpensPairing() {
        val a = home().get()
        scan(a, "https://other.example")
        assertNull(ServerStore.baseUrl(ctx()))
        assertNull("opened before the person said yes", shadowOf(a).peekNextStartedActivity())
        val d = dialog()
        assertNotNull("no confirmation dialog", d)
        assertTrue(message(d!!).contains("other.example"))
        confirm()
        assertEquals("https://other.example/pair-device", shadowOf(a).nextStartedActivity?.data?.buildUpon()?.clearQuery()?.build()?.toString())
    }

    @Test
    fun plainHttpIsRefusedWithAMessage() {
        ServerStore.setBaseUrl(ctx(), "http://homes.example")
        assertNull("ServerStore kept an http address", ServerStore.baseUrl(ctx()))

        val a = home().get()
        connect(a, "http://homes.example")
        assertNull(ServerStore.baseUrl(ctx()))
        assertNull(shadowOf(a).peekNextStartedActivity())
        assertEquals(string("server_http_refused"), ShadowToast.getTextOfLatestToast())

        ShadowToast.reset()
        scan(a, "cloud.dopp.homes://setup?server=http%3A%2F%2Fhomes.example&code=C1")
        assertNull(ServerStore.baseUrl(ctx()))
        assertNull(TokenStore.get(ctx()))
        assertNull("a dialog for an http address", dialog())
        assertEquals(string("server_http_refused"), ShadowToast.getTextOfLatestToast())

        ShadowToast.reset()
        scan(a, "http://homes.example")
        assertNull(ServerStore.baseUrl(ctx()))
        assertEquals(string("server_http_refused"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun thePairLinkResolvesToTheHomeScreen() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("cloud.dopp.homes://pair#code=x"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(ctx().packageName)
        val hits = ctx().packageManager.queryIntentActivities(intent, 0)
        assertEquals(listOf(HomeActivity::class.java.name), hits.map { it.activityInfo.name })
    }

    /** The assistant's name comes from /napi/assistent; nothing else is read. */
    @Test
    fun theAssistantIsItsName() {
        assertEquals("Homes", Assistent.parse(JSONObject("""{"name":"Homes"}""")))
        assertEquals("Mira", Assistent.parse(JSONObject("""{"name":" Mira "}""")))
        assertNull(Assistent.parse(JSONObject("""{"name":""}""")))
        assertNull(Assistent.parse(JSONObject("{}")))
    }

    /** Pairing with another Homes forgets the name the old one gave. */
    @Test
    fun anotherHomesForgetsTheName() {
        ServerStore.setBaseUrl(ctx(), "https://homes.one")
        Assistent.save(ctx(), "Mira")
        assertEquals(Pairing.Outcome.PAIRED, Pairing.store(ctx(), "https://homes.two", "homes_device_T2"))
        assertEquals("Homes", Assistent.name(ctx()))
    }

    /** A store the keystore refused: every write fails, nothing is read back. */
    private class Unwritable : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = mutableMapOf<String, Any>()
        override fun getString(key: String?, defValue: String?): String? = defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int) = defValue
        override fun getLong(key: String?, defValue: Long) = defValue
        override fun getFloat(key: String?, defValue: Float) = defValue
        override fun getBoolean(key: String?, defValue: Boolean) = defValue
        override fun contains(key: String?) = false
        override fun edit(): SharedPreferences.Editor = Refusing()
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class Refusing : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?) = this
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = this
            override fun putLong(key: String?, value: Long) = this
            override fun putFloat(key: String?, value: Float) = this
            override fun putBoolean(key: String?, value: Boolean) = this
            override fun remove(key: String?) = this
            override fun clear() = this
            override fun commit() = false
            override fun apply() {}
        }
    }
}
