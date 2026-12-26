package cloud.dopp.homes.ui

import android.app.Activity
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.widget.DeviceLook
import cloud.dopp.homes.widget.HomesPages
import cloud.dopp.homes.widget.WidgetActionReceiver

/**
 * What a device's tile does when it is touched, the same on the start screen and on „Alle Geräte“ ([RaeumeActivity]):
 * a light, a switch or a cover switches, a lock opens its chooser, a vacuum its sheet, a level its slider, anything
 * else its page. The tap answers at once; the fresh state comes with [cloud.dopp.homes.widget.DeviceTaps.ACTION_DONE].
 */
class Bedienung(private val a: Activity, private val openHomes: (page: String) -> Unit) {

    /** The sheets open now, so a fresh read updates them instead of closing them. */
    private var levelSheet: LevelSheet? = null
    private var geraetBlatt: GeraetBlatt? = null

    fun ansicht(lange: (Card) -> Unit = ::seite) = FavoritenAnsicht(
        a,
        stale = { Verbindung.stand(a) != null },
        tap = ::tippen,
        longPress = lange,
        openLevel = ::stufe,
        send = { card, b, switching ->
            switching()
            a.sendBroadcast(WidgetActionReceiver.call(a, card.entityId, card.name, b.service, b.data))
        },
    )

    /** Everything about [card]: a vacuum's sheet (owner 2026-12-15), else its page. */
    fun seite(card: Card) = when {
        ServerStore.zuGast(a) -> Unit // a guest has the tile, no more
        card.domain == "vacuum" -> sauger(card)
        else -> openHomes(HomesPages.item(card.page))
    }

    /** [cards] were read anew. */
    fun neu(cards: List<Card>) {
        levelSheet?.let { sheet -> cards.firstOrNull { it.entityId == sheet.entityId }?.let { sheet.refresh(DeviceControls.of(it).slider) } }
        geraetBlatt?.takeIf { it.dialog.isShowing }?.refresh()
    }

    private fun tippen(card: Card, switching: () -> Unit) {
        if (!StartDevices.acts(card)) return seite(card) // a vacuum too: its buttons are on the tile, a tap starts nothing unseen
        if (card.domain != "lock") switching()
        a.sendBroadcast(WidgetActionReceiver.tap(a, card.entityId, card.name, card.supportedFeatures))
    }

    private fun sauger(card: Card) {
        geraetBlatt?.dialog?.dismiss()
        val blatt = GeraetBlatt(a, card, { service ->
            // one room: „vacuum.clean_area#<area>“ is clean_area with that area (owner 2026-12-15)
            val (call, area) = service.split('#', limit = 2).let { it[0] to it.getOrNull(1) }
            a.sendBroadcast(WidgetActionReceiver.call(a, card.entityId, card.name, call, area?.let { mapOf("cleaning_area_id" to listOf(it)) }))
        }, openHomes)
        blatt.dialog.setOnDismissListener { if (geraetBlatt === blatt) geraetBlatt = null }
        geraetBlatt = blatt
        blatt.show()
    }

    /** The level in its sheet (owner, 2026-11-03): each pick is one call through the device receiver. */
    private fun stufe(card: Card, level: DeviceControls.Slider, extra: List<DeviceControls.Button>, switching: () -> Unit) {
        levelSheet?.dialog?.dismiss()
        val sheet = LevelSheet(a, card.entityId, DeviceLook.shortName(card.name), level, { service, data ->
            switching()
            a.sendBroadcast(WidgetActionReceiver.call(a, card.entityId, card.name, service, data))
        }, extra)
        sheet.dialog.setOnDismissListener { if (levelSheet === sheet) levelSheet = null }
        levelSheet = sheet
        sheet.show()
    }
}
