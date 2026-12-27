package cloud.dopp.homes.hochladen

import cloud.dopp.homes.archiv.Export
import cloud.dopp.homes.standort.Import
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/** What a shared file holds, told by its entries' names or its first bytes, never read further. */
data class Fund(val was: Was, val ziel: Ziel) {
    enum class Was { MUSIK, STANDORT, FACEBOOK, FACEBOOK_POST, LINKEDIN, LINKEDIN_POST }

    companion object {
        private val ORTE = listOf("standortverlauf", "location history", "semantic location history", "records.json", "timeline.json", ".gpx", ".geojson")

        /** Everything in [datei] ([name], [mime] as its provider says them); a Takeout may hold several. */
        fun alle(datei: File, name: String?, mime: String?): List<Fund> {
            val namen = runCatching { ZipFile(datei).use { z -> z.entries().toList().map { it.name.lowercase(Locale.ROOT) } } }.getOrNull()
            val archiv = (Export.erkennen(datei) as? Export.Erkannt.Ja)?.let { ja -> ausArchiv(ja) }.orEmpty()
            return when {
                namen != null -> listOfNotNull(
                    Fund(Was.MUSIK, Ziel.MUSIK).takeIf { namen.any(MusikDatei::istTon) },
                    Fund(Was.STANDORT, Ziel.STANDORT).takeIf { namen.any { n -> ORTE.any { it in n } } },
                ) + archiv
                archiv.isNotEmpty() -> archiv
                MusikDatei.nimmt(name, mime) && !Import.istZip(name, mime) -> listOf(Fund(Was.MUSIK, Ziel.MUSIK))
                Import.nimmt(name, mime) && !Import.istZip(name, mime) -> listOf(Fund(Was.STANDORT, Ziel.STANDORT))
                else -> emptyList()
            }
        }

        private fun ausArchiv(ja: Export.Erkannt.Ja): List<Fund> {
            val facebook = ja.art == Export.Art.FACEBOOK
            return listOfNotNull(
                Fund(if (facebook) Was.FACEBOOK else Was.LINKEDIN, Ziel.ARCHIV).takeIf { ja.leute },
                Fund(if (facebook) Was.FACEBOOK_POST else Was.LINKEDIN_POST, Ziel.ARCHIV).takeIf { ja.post },
            )
        }
    }
}
