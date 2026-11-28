package cloud.dopp.homes.data

/**
 * One cumulative total from `/napi/portal/energy` (`totals`) — e.g. PV-Erzeugung,
 * Einspeisung, Netzbezug. Homes' totals carry no key of their own: [words] is
 * the entity id and the label, lower case, by which the Energie tile tells
 * them apart; [today] is the kWh it added since the house's midnight, null
 * when Homes could not say.
 */
data class EnergyTotal(val words: String, val today: Double?)

/**
 * What the start screen's Energie tile says of the house: what it draws now
 * ([house], W, the flow leg whose `sense` is `draw`; null while Homes does not
 * say) and the [totals].
 */
data class Energy(val house: Double?, val totals: List<EnergyTotal> = emptyList())
