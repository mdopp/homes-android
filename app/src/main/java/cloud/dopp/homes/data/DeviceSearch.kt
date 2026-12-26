package cloud.dopp.homes.data

/**
 * The household's devices for the device widget's picker and the app-icon
 * menu: which may be offered (Homes offers cameras in the addable list too,
 * but draws no card for one, [Napi.CARD_DOMAINS]), and the picker's search by
 * name and room.
 */
object DeviceSearch {

    /** [devices] with every word of [query] in their name or room; none typed: all. */
    fun filter(devices: List<Device>, query: String): List<Device> = Suche.worte(query).let { w -> devices.filter { Suche.passt(w, it.name, it.room ?: it.domain) } }

    /** The devices Homes draws a card for. */
    fun pickable(devices: List<Device>): List<Device> = devices.filter { it.domain in Napi.CARD_DOMAINS }
}
