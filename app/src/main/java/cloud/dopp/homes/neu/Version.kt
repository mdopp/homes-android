package cloud.dopp.homes.neu

/** A version by its name: „4.1.47“, or a build before it, „4.1.47-dev.1050“. */
internal object Version {
    private val NAME = Regex("""(\d+)\.(\d+)\.(\d+)(-dev\.\d+)?""")

    /** [angebot] when it is a fixed release and newer than [hier], else null; what neither is (a local build) says nothing. */
    fun neuer(angebot: String?, hier: String?): String? {
        val a = NAME.matchEntire(angebot.orEmpty()) ?: return null
        val h = NAME.matchEntire(hier.orEmpty()) ?: return null
        if (vorab(a)) return null
        val stelle = (1..3).firstNotNullOfOrNull { i -> a.groupValues[i].toLong().compareTo(h.groupValues[i].toLong()).takeIf { it != 0 } }
        return angebot.takeIf { (stelle ?: if (vorab(h)) 1 else 0) > 0 }
    }

    private fun vorab(m: MatchResult) = m.groupValues.last().isNotEmpty()
}
