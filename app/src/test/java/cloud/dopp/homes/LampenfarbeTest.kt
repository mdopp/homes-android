package cloud.dopp.homes

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.ui.DeviceControls
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.LevelSheet
import cloud.dopp.homes.ui.StartDevices
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * A colour lamp's chips (owner, 2026-12-09: „Du hast mir nirgends in der App
 * die Möglichkeit gelassen die Farbe anzupassen.“ Bambi stayed red), as on
 * Homes' sheet (mdopp/homes `internal/pages/lampenfarbe.go`): the whites for
 * colour temperature or colour, the colours for colour, the one the lamp
 * shows now marked; each one `light.turn_on`. And the sheet's states: idle,
 * running, done, failed, timed out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class LampenfarbeTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun paired() {
        ServerStore.clear(ctx())
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    private fun card(json: String): Card = ApiClient.parseCardJson(JSONObject(json))

    private val bambiRot = """{"entity_id":"light.wohnzimmer_bambi","name":"Bambi","domain":"light","state":"on","brightness":153,
        "supported_color_modes":["color_temp","hs"],"color_mode":"hs","rgb_color":[255,0,0]}"""
    private val bambiWarm = """{"entity_id":"light.wohnzimmer_bambi","name":"Bambi","domain":"light","state":"on","brightness":153,
        "supported_color_modes":["color_temp","hs"],"color_mode":"color_temp","color_temp_kelvin":2702}"""

    private fun farben(json: String) = DeviceControls.of(card(json)).slider!!.farben

    private fun jetzt(json: String) = farben(json).filter { it.jetzt }.map { it.label }

    @Test
    fun aColourLampHasWhitesAndColoursAndItsOwnMarked() {
        val f = farben(bambiRot)
        assertEquals(listOf("Warmweiß", "Neutral", "Kaltweiß", "Rot", "Orange", "Gelb", "Grün", "Blau", "Lila", "Pink"), f.map { it.label })
        assertEquals(listOf("Rot"), jetzt(bambiRot))
        assertEquals(mapOf<String, Any>("color_temp_kelvin" to 2700), f[0].data)
        assertEquals(mapOf<String, Any>("rgb_color" to listOf(0, 0, 255)), f.single { it.label == "Blau" }.data)
        assertEquals(listOf("Warmweiß"), jetzt(bambiWarm))
        // HA's older mireds, a colour by hue, a nearly white colour marks nothing
        assertEquals(listOf("Kaltweiß"), jetzt(bambiWarm.replace("\"color_temp_kelvin\":2702", "\"color_temp\":160")))
        assertEquals(listOf("Orange"), jetzt(bambiRot.replace("[255,0,0]", "[255,140,20]")))
        assertEquals(emptyList<String>(), jetzt(bambiRot.replace("[255,0,0]", "[255,240,230]")))
        // off: nothing is shown, every chip is there to turn it on
        assertEquals(emptyList<String>(), jetzt(bambiRot.replace("\"state\":\"on\"", "\"state\":\"off\"")))
    }

    @Test
    fun aWhiteLampHasWhitesAndADimmerNone() {
        val weiss = """{"entity_id":"light.lese","domain":"light","state":"on","brightness":255,"supported_color_modes":["color_temp"],"color_mode":"color_temp","color_temp_kelvin":4100}"""
        assertEquals(listOf("Warmweiß", "Neutral", "Kaltweiß"), farben(weiss).map { it.label })
        assertEquals(listOf("Neutral"), jetzt(weiss))
        assertTrue(farben("""{"entity_id":"light.k","domain":"light","state":"on","brightness":153,"supported_color_modes":["brightness"]}""").isEmpty())
    }

    private fun <T : View> all(v: View, type: Class<T>): List<T> =
        (if (type.isInstance(v)) listOf(type.cast(v)!!) else emptyList()) +
            (if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it), type) } else emptyList())

    private fun chips(s: LevelSheet) = all(s.dialog.window!!.decorView, Button::class.java).filter { it.contentDescription?.startsWith("Farbe ") == true }

    private fun chip(s: LevelSheet, label: String) = chips(s).single { it.contentDescription.toString().startsWith("Farbe $label") }

    @Test
    fun theSheetsChipsIdleRunningDoneFailedTimedOut() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val sent = mutableListOf<Pair<String, Map<String, Any>?>>()
        val s = LevelSheet(a, "light.wohnzimmer_bambi", "Bambi", DeviceControls.of(card(bambiRot)).slider!!, { svc, data -> sent += svc to data })
        s.show()
        ShadowLooper.idleMainLooper()
        // idle: ten chips, Rot marked and said so
        assertEquals(10, chips(s).size)
        assertTrue(chip(s, "Rot").isSelected)
        assertEquals("Farbe Rot, gewählt", chip(s, "Rot").contentDescription)
        assertFalse(chip(s, "Warmweiß").isSelected)
        assertEquals("Farbe Warmweiß", chip(s, "Warmweiß").contentDescription)

        // running: one call, the chip says „…“ at once, the chips wait
        chip(s, "Warmweiß").performClick()
        assertEquals(listOf("light.turn_on" to mapOf<String, Any>("color_temp_kelvin" to 2700)), sent)
        assertEquals("…", chip(s, "Warmweiß").text.toString())
        assertTrue(chips(s).none { it.isEnabled })
        chip(s, "Blau").performClick()
        assertEquals("a waiting chip sends nothing", 1, sent.size)

        // done: Homes' fresh card, Warmweiß marked in place
        s.refresh(DeviceControls.of(card(bambiWarm)).slider)
        assertEquals("Warmweiß", chip(s, "Warmweiß").text.toString())
        assertTrue(chip(s, "Warmweiß").isSelected)
        assertFalse(chip(s, "Rot").isSelected)
        assertTrue(chips(s).all { it.isEnabled })

        // failed: the receiver's toast says why, the call's end redraws with the old card: Warmweiß stays
        chip(s, "Blau").performClick()
        s.refresh(DeviceControls.of(card(bambiWarm)).slider)
        assertEquals("Blau", chip(s, "Blau").text.toString())
        assertFalse(chip(s, "Blau").isSelected)
        assertTrue(chip(s, "Warmweiß").isSelected)

        // timed out: no answer redraws them; after a minute the chips answer again
        chip(s, "Gelb").performClick()
        assertEquals("…", chip(s, "Gelb").text.toString())
        ShadowLooper.idleMainLooper(59, TimeUnit.SECONDS)
        assertEquals("…", chip(s, "Gelb").text.toString())
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertEquals("Gelb", chip(s, "Gelb").text.toString())
        assertTrue(chip(s, "Warmweiß").isSelected)
        assertTrue(chips(s).all { it.isEnabled })
        assertTrue("the sheet stays open throughout", s.isShowing)
    }

    /**
     * The owner's screenshot of 2026-12-10 (Bambi's sheet: „Helligkeit 100 %“, the steps, „Fertig“, no chips) is
     * this sheet as the build before #360 draws it. From Start, tapped like his: Bambi as the box's HA reports it
     * (tplink, a Tapo L900: supported_color_modes color_temp and hs, its effect list beside), in Homes'
     * /napi/portal/favorites shape, has its ten chips above „Fertig“ on the Fold's cover screen and unfolded.
     */
    @Test
    @Config(qualifiers = "w344dp-h882dp-xxhdpi")
    fun fromStartBambiHasItsChipsOnTheCoverScreen() = bambiFromStart()

    @Test
    @Config(qualifiers = "w768dp-h838dp-xhdpi")
    fun fromStartBambiHasItsChipsUnfolded() = bambiFromStart()

    private fun bambiFromStart() {
        StartDevices.clear(ctx())
        StartDevices.save(
            ctx(),
            """{"ok":true,"favorites":[{"entity_id":"light.wohnzimmer_bambi","name":"Bambi","domain":"light","state":"on",
            "page":"/raeume/light.wohnzimmer_bambi","brightness":255,"supported_features":36,"min_color_temp_kelvin":2500,
            "max_color_temp_kelvin":9000,"supported_color_modes":["color_temp","hs"],"color_mode":"hs","rgb_color":[255,0,0],
            "text":"an · 100 %","wort":"an"}]}""",
        )
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().visible().get()
        ShadowLooper.idleMainLooper()
        val level = Kacheln.of(a).single().findViewById<TextView>(R.id.row_level)
        assertEquals("100 %", level.text.toString())
        level.performClick()
        ShadowLooper.idleMainLooper()
        val sheet = ShadowDialog.getLatestDialog() as BottomSheetDialog
        val root = sheet.window!!.decorView
        val shown = all(root, Button::class.java).filter { it.isShown && it.contentDescription?.startsWith("Farbe ") == true }
        assertEquals(listOf("Warmweiß", "Neutral", "Kaltweiß", "Rot", "Orange", "Gelb", "Grün", "Blau", "Lila", "Pink"), shown.map { it.text.toString() })
        assertTrue(chip(shown, "Rot").isSelected)
        val done = root.findViewById<Button>(R.id.sheet_done)
        val unten = IntArray(2).also { shown.last().getLocationOnScreen(it) }[1] + shown.last().height
        val fertig = IntArray(2).also { done.getLocationOnScreen(it) }[1]
        assertTrue("the chips are laid out above „Fertig“", shown.last().height > 0 && unten <= fertig)
    }

    private fun chip(shown: List<Button>, label: String) = shown.single { it.text.toString() == label }
}
