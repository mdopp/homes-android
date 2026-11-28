package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.widget.ConfigEntry
import cloud.dopp.homes.widget.WidgetStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Re-entering a widget's config screen (#96).
 *
 * `android:widgetFeatures="reconfigurable"` is what puts *Einrichten* into the
 * launcher's long-press menu, and it hands the config activities something they
 * never saw before: an `appWidgetId` that is **already bound**. The dangerous half
 * is the answer a back-out gives — on a first placement `RESULT_CANCELED` tells
 * the host to drop the half-placed widget, on a reconfigure the very same answer
 * would offer up a working widget for removal. That decision is pure logic
 * ([ConfigEntry]), so it is pinned here rather than on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReconfigureTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun anUnboundIdIsAFirstPlacement() {
        assertEquals(ConfigEntry.FIRST_PLACEMENT, ConfigEntry.of(alreadyBound = false))
        assertFalse(ConfigEntry.of(alreadyBound = false).isReconfigure)
    }

    @Test fun aBoundIdIsAReconfigure() {
        assertEquals(ConfigEntry.RECONFIGURE, ConfigEntry.of(alreadyBound = true))
        assertTrue(ConfigEntry.of(alreadyBound = true).isReconfigure)
    }

    @Test fun backingOutOfAFirstPlacementLetsTheHostDropTheWidget() {
        assertEquals(
            Activity.RESULT_CANCELED,
            ConfigEntry.FIRST_PLACEMENT.backOutResult,
        )
    }

    @Test fun backingOutOfAReconfigureKeepsTheWidget() {
        // The whole point: cancelling an edit must NOT read as "not wanted".
        assertEquals(Activity.RESULT_OK, ConfigEntry.RECONFIGURE.backOutResult)
        assertNotEquals(
            ConfigEntry.FIRST_PLACEMENT.backOutResult,
            ConfigEntry.RECONFIGURE.backOutResult,
        )
    }

    // --- what the store says about a given instance --------------------------

    @Test fun theStoreIsWhatTellsThePathsApart() {
        // The host sends the same extras either way, so the binding decides.
        assertEquals(ConfigEntry.FIRST_PLACEMENT, ConfigEntry.of(WidgetStore.entityId(ctx, 11) != null))
        WidgetStore.bind(ctx, 11, "light.flur", "Flur", "light", null)
        assertEquals(ConfigEntry.RECONFIGURE, ConfigEntry.of(WidgetStore.entityId(ctx, 11) != null))
        // …per instance: a second, fresh widget is still a first placement.
        assertEquals(ConfigEntry.FIRST_PLACEMENT, ConfigEntry.of(WidgetStore.entityId(ctx, 12) != null))
    }
}
