package cloud.dopp.homes.neu

/** A version by its name: „4.1.47“, or a build before it, „4.1.47-dev.1050“. */
internal object Version {
    private val NAME = Regex("""(\d+)\.(\d+)\.(\d+)(?:-dev\.(\d+))?""")

    /** [angebot] when it is newer than [hier], a build before a release only with [test]; else null. What is neither (a local build) says nothing. */
    fun neuer(angebot: String?, hier: String?, test: Boolean = false): String? {
        val a = teile(angebot) ?: return null
        val h = teile(hier) ?: return null
        if (a.last() != FEST && !test) return null
        return angebot.takeIf { (a zip h).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x > y } == true }
    }

    /** The numbers in their order; a release comes after every build before it. */
    private fun teile(v: String?): List<Long>? =
        NAME.matchEntire(v.orEmpty())?.groupValues?.drop(1)?.map { if (it.isEmpty()) FEST else it.toLongOrNull() ?: return null }

    private const val FEST = Long.MAX_VALUE
}
