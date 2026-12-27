package cloud.dopp.homes

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.widget.DeviceWidgetProvider
import cloud.dopp.homes.widget.WidgetPin
import cloud.dopp.homes.widget.WidgetPinReceiver
import cloud.dopp.homes.widget.WidgetStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Finishing a pinned widget (#105): most hosts never start the config activity
 * for a pinned instance, so the `successCallback` makes a fresh, unbound one
 * draw at once (its "einrichten" state and the tap into its picker) — and
 * leaves alone one the config activity already bound, or an answer without an id.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinBindingTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val id = 4711

    /** The callback as the launcher sends it back: ours, with the id it assigned filled in. */
    private fun answer(withId: Boolean): Intent {
        val i = Intent(ctx, WidgetPinReceiver::class.java)
            .putExtra(WidgetPin.EXTRA_PROVIDER, DeviceWidgetProvider::class.java.name)
        return if (withId) i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id) else i
    }

    private fun updates(): List<Intent> =
        shadowOf(ctx as Application).broadcastIntents.filter { it.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE }

    @Test fun aFreshInstanceIsMadeToDrawItself() {
        WidgetPinReceiver().onReceive(ctx, answer(withId = true))

        val update = updates().single()
        assertEquals(DeviceWidgetProvider::class.java.name, update.component?.className)
        assertArrayEquals(intArrayOf(id), update.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS))
    }

    @Test fun anInstanceTheConfigActivityBoundIsLeftAlone() {
        WidgetStore.bind(ctx, id, "light.flur", "Flur", "light", null)

        WidgetPinReceiver().onReceive(ctx, answer(withId = true))

        assertTrue(updates().isEmpty())
        assertEquals("light.flur", WidgetStore.entityId(ctx, id))
    }

    /** Asked for from a device held in the app: the widget has it, nothing left to pick. */
    @Test fun aDeviceHeldInTheAppIsBoundAtOnce() {
        WidgetPinReceiver().onReceive(ctx, answer(withId = true).putExtra(WidgetPin.EXTRA_GERAET, arrayOf("light.flur", "Flur", "light", null)))

        assertEquals("light.flur", WidgetStore.entityId(ctx, id))
        assertEquals("Flur", WidgetStore.name(ctx, id))
        assertEquals(null, WidgetStore.deviceClass(ctx, id))
    }

    @Test fun anAnswerWithoutAnIdDrawsNothing() {
        WidgetPinReceiver().onReceive(ctx, answer(withId = false))

        assertTrue(updates().isEmpty())
    }
}
