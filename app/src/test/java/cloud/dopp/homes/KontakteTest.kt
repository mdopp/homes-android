package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.ContactsContract
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kontakte.KontaktActivity
import cloud.dopp.homes.kontakte.KontakteActivity
import cloud.dopp.homes.teilen.Austausch
import cloud.dopp.homes.teilen.AustauschActivity
import cloud.dopp.homes.teilen.Behalten
import cloud.dopp.homes.teilen.EinladenActivity
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.teilen.Visitenkarte
import cloud.dopp.homes.ui.EinstellungenActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.Collections
import javax.crypto.KeyGenerator

/** Kontakte, the people in the middle (owner 2026-12-26), against Homes' answer (homes `internal/pages/kontakte_app.go`); invented people only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class KontakteTest {
    private val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val schluessel = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vorher = Tresor.schluessel

    @Volatile private var antwort: MockResponse = MockResponse().setBody(ADMIN)

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                return if (request.path == "/napi/kontakte") antwort else MockResponse().setResponseCode(404)
            }
        }
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        Tresor.schluessel = { schluessel }
        server.start()
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx())
        Behalten.setzeVisitenkarte(ctx(), Visitenkarte.vcard(Visitenkarte.Kontakt("Anna Muster", null, "anna@example.org", null, null), Visitenkarte.Feld.entries.toSet()))
    }

    @After
    fun zu() {
        Tresor.schluessel = vorher
        Austausch.jetzt = null
        Austausch.getippt = false
        runCatching { server.shutdown() }
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
        KannStore.clear(ctx())
        Vorrat.leeren(ctx())
        listOf("tresor", "austausch").forEach { ctx().getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt")
    }

    private fun warten() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))

    private fun <A : ComponentActivity> auf(art: Class<A>, wort: String, i: Intent = Intent(ctx(), art)): A =
        Robolectric.buildActivity(art, i).setup().visible().get().also { a -> bis("drawn $wort") { wort in worte(root(a)) } }

    private fun kontakte(wort: String = "Berta Brunnen") = auf(KontakteActivity::class.java, wort)

    /** The page a tap on [wer] opens. */
    private fun mensch(a: Activity, wer: String): KontaktActivity {
        tippen(root(a), wer)
        return auf(KontaktActivity::class.java, "Bearbeiten", shadowOf(a).nextStartedActivity)
    }

    private fun root(a: Activity): View = a.findViewById(R.id.blatt_root)
    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }
    private fun worte(v: View) = texte(v).map { it.text.toString() }
    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    private fun tippen(v: View, wort: String) {
        var ziel: View? = texte(v).last { it.text.toString() == wort }
        while (ziel != null && !ziel.hasOnClickListeners()) ziel = ziel.parent as? View
        ziel!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun suchen(a: Activity, wort: String) = a.findViewById<EditText>(R.id.such_feld).setText(wort).also { warten() }

    @Test
    fun thePeopleAreInTheMiddleOnePartAtATime() {
        val a = kontakte()
        malen(a, "kontakte")
        assertTrue(worte(root(a)).containsAll(listOf("Meine Karte", "Vorname, Nachname", "Teilen", "Haushalt", "Meine", "Gäste")))
        assertFalse("one's own are another part", "Clara Feld" in worte(root(a)))
        tippen(root(a), "Meine")
        assertTrue("Clara Feld" in worte(root(a)) && "Berta Brunnen" !in worte(root(a)))
        tippen(root(a), "Gäste")
        malen(a, "kontakte-gaeste")
        tippen(root(a), "Emil Ernst")
        assertEquals(EinladenActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    /** Somebody who is no admin has no guests, and only the house's may be there. */
    @Test
    fun onlyThePartsHomesSendsAreThere() {
        antwort = MockResponse().setBody("""{"teile":[$HAUS]}""")
        val a = kontakte()
        assertTrue("Haushalt" in worte(root(a)) && "Meine" !in worte(root(a)) && "Gäste" !in worte(root(a)))
    }

    @Test
    fun theFieldFindsInAllOfThemWithoutAskingHomes() {
        val a = kontakte()
        suchen(a, "clara")
        assertTrue("Clara Feld" in worte(root(a)) && "Meine" in worte(root(a)) && "Berta Brunnen" !in worte(root(a)))
        malen(a, "kontakte-suche")
        suchen(a, "klempner")
        assertTrue("by what they are", "Berta Brunnen" in worte(root(a)))
        suchen(a, "030123")
        assertTrue("a number without its spaces", "Berta Brunnen" in worte(root(a)))
        suchen(a, "030 123")
        assertTrue("and with them", "Berta Brunnen" in worte(root(a)))
        suchen(a, "niemand")
        assertTrue("Niemand passt zu „niemand“. Mit dem Plus nimmst du jemanden dazu." in worte(root(a)))
        suchen(a, "")
        assertTrue("Haushalt" in worte(root(a)) && "Berta Brunnen" in worte(root(a)))
        assertEquals("all of it is in the phone", 1, gefragt.count { it.startsWith("GET /napi/kontakte") })
    }

    @Test
    fun oneTapCallsAndWhoHasNoNumberHasNoReceiver() {
        val a = kontakte()
        val ruf = views(root(a)).filter { it.id == R.id.kontakt_ruf }
        assertEquals(listOf(true, false), ruf.map { it.isShown })
        assertEquals("Berta Brunnen anrufen", ruf[0].contentDescription)
        ruf[0].performClick()
        val i = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL to "030 12 34", i.action to i.data?.schemeSpecificPart)
    }

    @Test
    fun aTapOpensSomebodyWithAllThatIsKnown() {
        val b = mensch(kontakte(), "Berta Brunnen")
        malen(b, "kontakt")
        assertTrue(worte(root(b)).containsAll(listOf("030 12 34", "berta@example.org", "Am Brunnen 1", "3. Mai")))
        tippen(root(b), "berta@example.org")
        assertEquals("mailto:berta@example.org", shadowOf(b).nextStartedActivity.dataString)
        tippen(root(b), "Am Brunnen 1")
        assertEquals("geo:0,0?q=Am%20Brunnen%201", shadowOf(b).nextStartedActivity.dataString)
        tippen(root(b), "Daten prüfen lassen")
        val f = shadowOf(b).nextStartedActivity
        assertEquals(KontaktFragenActivity::class.java.name, f.component?.className)
        assertEquals("Berta Brunnen b1", f.getStringExtra("name") + " " + f.getStringExtra("uid"))
        tippen(root(b), "Bearbeiten")
        assertTrue("the web has that", shadowOf(b).nextStartedActivity.toUri(0).contains("/kontakte/b1"))
    }

    /** The question goes out for the contact Homes has, by its UID; the phone's own contacts are not read. */
    @Test
    fun askingIsForThisContact() {
        val b = mensch(kontakte(), "Berta Brunnen")
        tippen(root(b), "Daten prüfen lassen")
        Robolectric.buildActivity(KontaktFragenActivity::class.java, shadowOf(b).nextStartedActivity).setup()
        bis("asked") { gefragt.any { it.startsWith("POST /napi/kontakte/fragen") } }
        val f = JSONObject(gefragt.first { it.startsWith("POST /napi/kontakte/fragen") }.substringAfter("fragen "))
        assertEquals("Berta Brunnen b1", f.getString("name") + " " + f.getString("uid"))
    }

    @Test
    fun whoMayNotAskIsNotOfferedIt() {
        val a = kontakte()
        tippen(root(a), "Meine")
        val b = mensch(a, "Clara Feld")
        assertFalse("Daten prüfen lassen" in worte(root(b)))
    }

    @Test
    fun teilenOpensTheCardAsReleased() {
        val a = kontakte()
        tippen(root(a), "Teilen")
        assertTrue(Austausch.getippt)
        assertEquals(AustauschActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    @Test
    fun withoutACardItAsksWhoOneIs() {
        Behalten.setzeVisitenkarte(ctx(), null)
        val a = kontakte()
        tippen(root(a), "Welcher Kontakt bist du?")
        assertEquals(Intent.ACTION_PICK, shadowOf(a).nextStartedActivity.action)
    }

    @Test
    fun thePlusHasEveryWayInOnePlace() {
        KannStore.neu(ctx(), """{"version":1,"module":[],"app":{"mehr":["gaeste"]}}""", "\"a\"")
        val a = kontakte()
        suchen(a, "Paul")
        a.findViewById<View>(R.id.such_dazu).performClick()
        malenBlatt("kontakte-dazu")
        assertTrue(worte(blatt()).containsAll(listOf("Wer kommt dazu?", "Selbst eintragen\nName und Nummer tippen", "Zu Homes einladen\nZu Besuch oder als Teil der Familie")))
        tippen(blatt(), "Selbst eintragen\nName und Nummer tippen")
        val i = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_INSERT to "Paul", i.action to i.getStringExtra(ContactsContract.Intents.Insert.NAME))
    }

    /** No net: the people the phone knows; none known, one's own card still shares. */
    @Test
    fun withoutHomesThePeopleStay() {
        kontakte()
        server.shutdown()
        assertTrue("Berta Brunnen" in worte(root(kontakte())))
        Vorrat.leeren(ctx())
        assertTrue("Teilen" in worte(root(kontakte("Meine Karte"))))
    }

    @Test
    fun holdingPhonesTogetherIsSetInTheGear() {
        val a = Robolectric.buildActivity(EinstellungenActivity::class.java).setup().visible().get()
        assertTrue("on by default", Austausch.beiBeruehrung(ctx()))
        tippen(a.window.decorView, "Beim Dranhalten sofort teilen")
        assertFalse(Austausch.beiBeruehrung(ctx()))
        assertTrue("Beim Dranhalten sofort teilen" in worte(a.window.decorView))
    }

    private fun malen(a: Activity, name: String) = root(a).let { v ->
        val d = v.resources.displayMetrics.density
        val w = (411 * d).toInt()
        val hoch = views(v.findViewById(R.id.blatt_inhalt)).first().height + 260 * d
        malen(v, name, w, maxOf(891 * d, hoch).toInt())
    }

    private fun malenBlatt(name: String) = warten().let { blatt() }.let { malen(it, name, (411 * it.resources.displayMetrics.density).toInt(), it.height.coerceAtLeast(1)) }

    private fun malen(v: View, name: String, w: Int, h: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(v.context.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "seite-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val HAUS = """{"titel":"Haushalt","fragen":true,"kontakte":[
            {"uid":"b1","name":"Berta Brunnen","text":"Klempnerin","seite":"/kontakte/b1","zeilen":[{"art":"telefon","wert":"030 12 34","text":"Arbeit"},{"art":"mail","wert":"berta@example.org","text":"Mail"},{"art":"adresse","wert":"Am Brunnen 1","text":"Adresse"},{"wert":"3. Mai","text":"Geburtstag"}]},
            {"uid":"d1","name":"Dora Dach","seite":"/kontakte/d1","zeilen":[]}]}"""
        const val ADMIN = """{"teile":[$HAUS,{"titel":"Meine","kontakte":[
            {"uid":"c1","name":"Clara Feld","text":"Clärchen","seite":"/kontakte/privat/c1","zeilen":[{"art":"telefon","wert":"0170 5678","text":"Mobil"}]}]},
            {"titel":"Gäste","gaeste":true,"kontakte":[{"uid":"","name":"Emil Ernst","text":"seit heute dabei"}]}]}"""
    }
}
