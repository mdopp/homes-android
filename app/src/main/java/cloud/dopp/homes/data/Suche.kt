package cloud.dopp.homes.data

import java.text.Normalizer
import java.util.Locale

/**
 * What a typed word finds, the same in every list of the app (owner 2026-12-26: „das suchen überall gleich
 * funktionieren“): each word somewhere in the text, a part of it is enough, no matter the case, dots or accents.
 */
object Suche {
    private val AKZENTE = Regex("\\p{Mn}+")

    /** Lower case and without dots and accents: „Bücher“ is found by „bucher“. */
    fun flach(t: String): String = AKZENTE.replace(Normalizer.normalize(t, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    fun worte(suche: String): List<String> = flach(suche).split(' ').filter { it.isNotEmpty() }

    /** Every one of [worte] is in [texte]; none typed: all. */
    fun passt(worte: List<String>, vararg texte: String): Boolean = worte.isEmpty() || flach(texte.joinToString(" ")).let { t -> worte.all { it in t } }
}
