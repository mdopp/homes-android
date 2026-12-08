package cloud.dopp.homes.auftraege

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import cloud.dopp.homes.R
import cloud.dopp.homes.seite.Adresse
import cloud.dopp.homes.seite.Bilder
import cloud.dopp.homes.seite.Gelesen
import java.util.Date

/**
 * What a share puts on a card (Teilen → Homes, owner 2026-12-08). A web page: its text as one Markdown file (its head
 * says it is foreign text, [cloud.dopp.homes.seite.Seite.markdown]), its pictures, or its screenshot, or nothing but
 * its link — and the line „Inserat von mobile.de geteilt: <Titel>“ that tells the worker what is attached, that it is
 * data, and where it came from. Anything else: the text as the line, each file as it is. The note goes last.
 */
object TeilenPaket {
    private const val TITEL_MAX = 120
    private const val MARKDOWN = "text/markdown"

    fun ausSeite(ctx: Context, g: Gelesen, bilder: List<Bilder.Bild>, notiz: String, jetzt: Date = Date()): Paket {
        val ort = Adresse.ort(g.url)
        val art = ctx.getString(if (Adresse.istInserat(g.url)) R.string.teilen_art_inserat else R.string.teilen_art_seite)
        val quelle = ctx.getString(R.string.teilen_zeile_quelle, g.url)
        return when (g) {
            is Gelesen.Text -> {
                val titel = g.seite.titel.ifBlank { ort }
                val stamm = Adresse.dateiname(titel, ort)
                val namen = bilder.mapIndexed { i, b -> b.url to "$stamm-bild-${i + 1}.${b.endung}" }.toMap()
                val md = "$stamm.md"
                val inhalt = if (bilder.isEmpty()) {
                    ctx.getString(R.string.teilen_zeile_text, md)
                } else {
                    ctx.getString(R.string.teilen_zeile_text_bilder, md, ctx.resources.getQuantityString(R.plurals.teilen_bilder, bilder.size, bilder.size))
                }
                val teile = listOf(Teil(md, false) { Eingabe.Gelesen(md, MARKDOWN, g.seite.markdown(jetzt, namen).toByteArray()) }) +
                    bilder.map { b -> namen.getValue(b.url).let { n -> Teil(n, true) { Eingabe.Gelesen(n, b.typ, b.bytes) } } }
                val was = if (bilder.isEmpty()) {
                    ctx.getString(R.string.teilen_was_text, art)
                } else {
                    ctx.getString(R.string.teilen_was_text_bilder, art, ctx.resources.getQuantityString(R.plurals.teilen_mit_bildern, bilder.size, bilder.size))
                }
                Paket(titel.take(TITEL_MAX), teile, zeile(ctx, ctx.getString(R.string.teilen_zeile_kopf, art, ort, titel), inhalt, quelle, notiz), was)
            }
            is Gelesen.Foto -> {
                val titel = g.titel ?: g.url
                val name = "${Adresse.dateiname(titel, ort)}-bildschirmfoto.jpg"
                Paket(
                    titel.take(TITEL_MAX),
                    listOf(Teil(name, true) { Eingabe.Gelesen(name, "image/jpeg", g.jpeg) }),
                    zeile(ctx, ctx.getString(R.string.teilen_zeile_kopf, art, ort, titel), ctx.getString(R.string.teilen_zeile_foto, name), quelle, notiz),
                    ctx.getString(R.string.teilen_was_foto, art),
                )
            }
            is Gelesen.NurLink -> Paket(
                ctx.getString(R.string.teilen_zeile_link_kopf, ort, g.url).take(TITEL_MAX),
                emptyList(),
                zeile(
                    ctx,
                    ctx.getString(R.string.teilen_zeile_link_kopf, ort, g.url),
                    ctx.getString(if (g.zeit) R.string.teilen_zeile_link_zeit else R.string.teilen_zeile_link),
                    null,
                    notiz,
                ),
                ctx.getString(R.string.teilen_was_link),
            )
        }
    }

    /** A share without a web address: the text as the line (or the files named), each file as it is. */
    fun ausTeilen(ctx: Context, text: String?, dateien: List<Uri>, notiz: String): Paket {
        val namen = dateien.map { name(ctx, it) }
        val teile = dateien.mapIndexed { i, u -> Teil(namen[i], ctx.contentResolver.getType(u)?.startsWith("image/") == true) { Eingabe.lesen(ctx, u) } }
        val geteilt = namen.singleOrNull() ?: ctx.resources.getQuantityString(R.plurals.teilen_dateien, namen.size, namen.size)
        val kopf = text ?: ctx.getString(R.string.teilen_zeile_dateien, geteilt)
        val titel = Eingabe.titel(text.orEmpty(), namen.firstOrNull() ?: ctx.getString(R.string.auftrag_teilen_label))
        return Paket(titel, teile, zeile(ctx, kopf, null, null, notiz))
    }

    /** These files added to [p] (a page shared with a picture). */
    fun mit(p: Paket, dazu: Paket): Paket = Paket(p.titel, p.teile + dazu.teile, p.zeile, p.was)

    /** A file's name as its app gives it. */
    fun name(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "datei"

    private fun zeile(ctx: Context, kopf: String, inhalt: String?, quelle: String?, notiz: String): String =
        listOfNotNull(kopf, inhalt, quelle).joinToString("\n") +
            notiz.trim().takeIf { it.isNotEmpty() }?.let { "\n\n" + ctx.getString(R.string.teilen_zeile_notiz, it) }.orEmpty()
}
