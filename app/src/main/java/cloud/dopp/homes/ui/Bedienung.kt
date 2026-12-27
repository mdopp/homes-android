package cloud.dopp.homes.ui

import android.app.Activity
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.DeviceLook
import cloud.dopp.homes.widget.WidgetActionReceiver
import cloud.dopp.homes.widget.WidgetPin

/**
 * What a device's tile does when it is touched, the same on the start screen and on „Alle Geräte“ ([RaeumeActivity]):
 * a light, a switch or a cover switches, a lock opens its chooser, a level its slider, anything
 * else its sheet. Held, it offers the same everywhere: favourite, widget, everything about it. The tap answers at once; the fresh state comes with [cloud.dopp.homes.widget.DeviceTaps.ACTION_DONE].
 */
class Bedienung(private val a: Activity, private val openHomes: (page: String) -> Unit) {

    /** The sheets open now, so a fresh read updates them instead of closing them. */
    private var levelSheet: LevelSheet? = null
    private var geraetBlatt: GeraetBlatt? = null

    fun ansicht(lange: (Card) -> Unit) = FavoritenAnsicht(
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

    /** [card] held (owner 2026-12-27): a favourite or not, its widget (as a tile held becomes an icon), everything about it. */
    fun halten(card: Card, favorit: Boolean, umstellen: () -> Unit) {
        val gast = ServerStore.zuGast(a) // the pages are the household's, and a widget would outlast the visit
        val wahl = listOfNotNull(
            ActionItem(if (favorit) R.string.favorit_weg else R.string.favorit, ActionTone.PRIMARY, icon = if (favorit) R.drawable.ic_stern else R.drawable.ic_stern_voll) to umstellen,
            (ActionItem(R.string.geraet_widget, ActionTone.NORMAL, icon = R.drawable.ic_ctl_plus) to { WidgetPin.geraet(a, card); Unit }).takeIf { !gast && WidgetPin.geht(a) },
            (ActionItem(R.string.raeume_alles, ActionTone.NORMAL, icon = R.drawable.ic_weiter_pfeil) to { seite(card) }).takeUnless { gast },
        )
        ActionDialog.show(a, DeviceLook.shortName(card.name), StartDevices.stateText(card), ActionSheet(wahl.map { it.first }), { wahl[it].second() }, {}, paintScrim = false)
    }

    /** Everything about [card], in its sheet. */
    fun seite(card: Card) {
        if (!ServerStore.zuGast(a)) blatt(card) // a guest has the tile, no more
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

    private fun blatt(card: Card) {
        geraetBlatt?.dialog?.dismiss()
        val blatt = GeraetBlatt(a, card, { service ->
            // one room: „vacuum.clean_area#<area>“ is clean_area with that area (owner 2026-12-15)
            val (call, area) = service.split('#', limit = 2).let { it[0] to it.getOrNull(1) }
            a.sendBroadcast(WidgetActionReceiver.call(a, card.entityId, card.name, call, area?.let { mapOf("cleaning_area_id" to listOf(it)) }))
        }, openHomes)
        blatt.steuern = { b ->
            a.sendBroadcast(
                if (b == null) WidgetActionReceiver.tap(a, card.entityId, card.name, card.supportedFeatures)
                else WidgetActionReceiver.call(a, card.entityId, card.name, b.service, b.data),
            )
        }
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
