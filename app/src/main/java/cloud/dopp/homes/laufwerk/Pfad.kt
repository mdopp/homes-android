package cloud.dopp.homes.laufwerk

/**
 * A document's id: the share, then the way in it, with slashes ("Gemeinsam/music/lied.mp3"); [WURZEL] is
 * „Zuhause“ itself, which holds the shares. Ids come back from other apps, so [von] takes none that leads
 * anywhere else.
 */
data class Pfad(val share: String, val weg: List<String>) {

    val id: String get() = (listOf(share) + weg).joinToString("/")

    /** The way as SMB writes it; "" is the share itself. */
    val smb: String get() = weg.joinToString("\\")

    val name: String get() = weg.lastOrNull() ?: share

    /** The folder it lies in; null for a share. */
    val ordner: Pfad? get() = if (weg.isEmpty()) null else copy(weg = weg.dropLast(1))

    fun kind(name: String) = copy(weg = weg + name)

    /** Whether this lies below [oben], at any depth. */
    fun unter(oben: Pfad) = share == oben.share && weg.size > oben.weg.size && weg.take(oben.weg.size) == oben.weg

    companion object {
        const val WURZEL = "zuhause"

        /** The shares of the box's network drive (laib templates/file-share/smb.conf), in the order they are shown. */
        val SHARES = listOf("Meine Dateien", "Gemeinsam", "Meine Fotos", "Mein bisheriger Ordner")

        /** The path of [id]; null when it is none of ours. */
        fun von(id: String): Pfad? {
            val teile = id.split("/")
            val fremd = teile.any { it.isEmpty() || it == "." || it == ".." || '\\' in it }
            return if (fremd || teile.first() !in SHARES) null else Pfad(teile.first(), teile.drop(1))
        }

        /** [name] without what SMB does not take in a file name. */
        fun erlaubt(name: String): String =
            name.map { if (it < ' ' || it in "\\/:*?\"<>|") '_' else it }.joinToString("").trim().trimEnd('.').ifEmpty { "_" }

        /** [name], or „name (1).txt“ and on, the first that [gibt] does not know. */
        fun frei(name: String, gibt: (String) -> Boolean): String {
            val punkt = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return generateSequence(0) { it + 1 }
                .map { if (it == 0) name else name.substring(0, punkt) + " ($it)" + name.substring(punkt) }
                .first { !gibt(it) }
        }
    }
}
