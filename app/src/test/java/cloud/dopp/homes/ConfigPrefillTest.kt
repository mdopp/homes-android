package cloud.dopp.homes

import android.content.Context
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.widget.ConfigEntry
import cloud.dopp.homes.widget.ConfigPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The **pre-fill** half of re-entering a config screen (#96).
 *
 * `ReconfigureTest` pins the dangerous half — what a back-out answers. This pins
 * the half the device test found missing: a reconfigure must open **showing the
 * binding it already has**, and a first placement must show nothing, because there
 * is nothing.
 *
 * The rule itself ([ConfigPrefill.markedIndex]) and the painted mark — the mark
 * used to be a suffix on a muted second line, so a screen that "had" the
 * pre-fill still read as empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConfigPrefillTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    // --- the rule -------------------------------------------------------------

    @Test fun aReconfigureMarksTheRowCarryingTheCurrentBinding() {
        val rows = listOf("light.flur", "cover.buero", "switch.terrasse")
        assertEquals(
            1,
            ConfigPrefill.markedIndex(ConfigEntry.RECONFIGURE, rows) { it == "cover.buero" },
        )
        assertTrue(ConfigPrefill.marks(1))
    }

    @Test fun aFirstPlacementMarksNothingEvenWhenTheStoreWouldMatch() {
        // A recycled appWidgetId must not pre-fill a widget the user has not
        // chosen anything for yet — the entry mode decides, not the store.
        val rows = listOf("light.flur", "cover.buero")
        assertEquals(
            ConfigPrefill.NONE,
            ConfigPrefill.markedIndex(ConfigEntry.FIRST_PLACEMENT, rows) { it == "cover.buero" },
        )
        assertFalse(ConfigPrefill.marks(ConfigPrefill.NONE))
    }

    @Test fun aBindingHiddenByTheSearchFilterMarksNothing() {
        val rows = listOf("light.flur")
        assertEquals(
            ConfigPrefill.NONE,
            ConfigPrefill.markedIndex(ConfigEntry.RECONFIGURE, rows) { it == "cover.buero" },
        )
    }

    @Test fun theMarkedIndexCountsRenderRows_notDevices() {
        // The device picker interleaves room headers, so the index the list is
        // scrolled to must be the *render* position, not the device's ordinal.
        val rows = listOf("§Büro", "cover.buero", "§Flur", "light.flur")
        assertEquals(
            3,
            ConfigPrefill.markedIndex(ConfigEntry.RECONFIGURE, rows) { it == "light.flur" },
        )
    }

    @Test fun paintingARowTurnsTheMarkOnAndOffAgain() {
        // Rows are recycled: a row that stops being the current one must lose the
        // check as well as gain it, or the mark smears down the list.
        val row = View(ctx)
        val check = ImageView(ctx)
        ConfigPrefill.paint(row, current = true, check = check)
        assertEquals(View.VISIBLE, check.visibility)
        assertNotNull(row.background)
        ConfigPrefill.paint(row, current = false, check = check)
        assertEquals(View.GONE, check.visibility)
    }
}
