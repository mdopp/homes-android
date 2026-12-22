package cloud.dopp.homes.laufwerk

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import cloud.dopp.homes.R
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.DiskShare
import java.io.FileNotFoundException
import java.util.EnumSet

/**
 * „Zuhause“ in Android's file picker and Files app: the box's network drive, straight from the box ([Verbindung]).
 * In the manifest it is switched off; [Laufwerk] switches it on. Only Android's own documents interface may ask it
 * (`MANAGE_DOCUMENTS`), which passes an app the one file or folder the person picked.
 *
 * A failure is said where the person looks: as the list's error line, or in the exception's words, which Android's
 * Files app and most others show.
 */
@RequiresApi(Build.VERSION_CODES.O)
class ZuhauseProvider : DocumentsProvider() {

    private val ctx: Context get() = requireNotNull(context)

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: ROOT).apply {
        newRow().add(Root.COLUMN_ROOT_ID, Pfad.WURZEL)
            .add(Root.COLUMN_DOCUMENT_ID, Pfad.WURZEL)
            .add(Root.COLUMN_TITLE, ctx.getString(R.string.laufwerk_zuhause))
            .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val c = MatrixCursor(projection ?: DOKUMENT)
        val p = if (documentId == Pfad.WURZEL) null else pfad(documentId)
        if (p?.ordner == null) return c.apply { fest(this, p) }
        val info = gesagt { nutzen(p) { it.getFileInformation(p.smb) } }
        val stand = info.standardInformation
        zeile(c, p, stand.isDirectory, stand.endOfFile, info.basicInformation.lastWriteTime.toEpochMillis())
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(projection ?: DOKUMENT)
        c.setNotificationUri(ctx.contentResolver, DocumentsContract.buildChildDocumentsUri(Laufwerk.autoritaet(ctx), parentDocumentId))
        try {
            if (parentDocumentId == Pfad.WURZEL) {
                Laufwerk.nutzen(ctx) { v -> Pfad.SHARES.filter(v::hat) }.also { Laufwerk.ordner(ctx, it) }.forEach { fest(c, Pfad(it, emptyList())) }
            } else {
                val p = pfad(parentDocumentId)
                Laufwerk.nutzen(ctx) { it.liste(p.share, p.smb) }.forEach { f ->
                    val ordner = f.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                    zeile(c, p.kind(f.fileName), ordner, f.endOfFile, f.lastWriteTime.toEpochMillis())
                }
            }
        } catch (e: LaufwerkFehler) {
            c.extras = Bundle().apply { putString(DocumentsContract.EXTRA_ERROR, Laufwerk.satz(ctx, e)) }
        }
        return c
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val p = Pfad.von(documentId) ?: return false
        return parentDocumentId == Pfad.WURZEL || Pfad.von(parentDocumentId)?.let(p::unter) == true
    }

    /** How to get to a folder: the file browser asks when it opens one directly (the widget's tap). */
    override fun findDocumentPath(parentDocumentId: String?, childDocumentId: String): DocumentsContract.Path {
        val p = pfad(childDocumentId)
        val alle = listOf(Pfad.WURZEL) + (0..p.weg.size).map { p.copy(weg = p.weg.take(it)).id }
        return DocumentsContract.Path(if (parentDocumentId == null) Pfad.WURZEL else null, alle.dropWhile { parentDocumentId != null && it != parentDocumentId })
    }

    override fun getDocumentType(documentId: String): String = queryDocument(documentId, arrayOf(Document.COLUMN_MIME_TYPE)).use {
        it.moveToFirst()
        it.getString(0)
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val p = pfad(documentId)
        val schreiben = 'w' in mode
        val wie = if (mode == "w" || 't' in mode) SMB2CreateDisposition.FILE_OVERWRITE_IF else SMB2CreateDisposition.FILE_OPEN
        val datei = gesagt {
            val f = nutzen(p) { if (schreiben) Verbindung.zumSchreiben(it, p.smb, wie) else Verbindung.zumLesen(it, p.smb) }
            if (schreiben) OffeneDatei.zumSchreiben(f) else OffeneDatei.zumLesen(f)
        }
        val faden = HandlerThread("zuhause").apply { start() }
        datei.danach = {
            faden.quitSafely()
            if (schreiben) geaendert(p)
        }
        return ctx.getSystemService(StorageManager::class.java)
            .openProxyFileDescriptor(ParcelFileDescriptor.parseMode(mode), datei, Handler(faden.looper))
    }

    override fun openDocumentThumbnail(documentId: String, sizeHint: Point, signal: CancellationSignal?): AssetFileDescriptor {
        val p = pfad(documentId)
        val bild = gesagt {
            nutzen(p) { s -> Verbindung.zumLesen(s, p.smb).use { f -> Vorschau.von(f.length) { offset, ziel -> f.read(ziel, offset) } } }
        } ?: throw FileNotFoundException()
        val (lesen, schreiben) = ParcelFileDescriptor.createPipe()
        Thread { runCatching { ParcelFileDescriptor.AutoCloseOutputStream(schreiben).use { it.write(bild.jpeg) } } }.start()
        val extras = Bundle().apply { putInt(DocumentsContract.EXTRA_ORIENTATION, bild.gedreht) }
        return AssetFileDescriptor(lesen, 0, bild.jpeg.size.toLong(), extras)
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val ordner = pfad(parentDocumentId)
        val neu = gesagt {
            nutzen(ordner) { s ->
                val p = ordner.kind(Pfad.frei(Pfad.erlaubt(displayName)) { gibt(s, ordner.kind(it)) })
                if (mimeType == Document.MIME_TYPE_DIR) s.mkdir(p.smb) else Verbindung.zumSchreiben(s, p.smb, SMB2CreateDisposition.FILE_CREATE).close()
                p
            }
        }
        geaendert(neu)
        return neu.id
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val alt = pfad(documentId)
        val ordner = alt.ordner ?: throw FileNotFoundException(ctx.getString(R.string.laufwerk_verboten))
        val neu = gesagt {
            nutzen(alt) { s ->
                val p = ordner.kind(Pfad.frei(Pfad.erlaubt(displayName)) { it != alt.name && gibt(s, ordner.kind(it)) })
                s.open(alt.smb, EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
                    .use { it.rename(p.smb) }
                p
            }
        }
        revokeDocumentPermission(documentId)
        geaendert(neu)
        return neu.id
    }

    /** Into the bin of the same people, by the box; a folder's files one by one, as Samba takes them. */
    override fun deleteDocument(documentId: String) {
        val p = pfad(documentId)
        if (p.ordner == null) throw FileNotFoundException(ctx.getString(R.string.laufwerk_verboten))
        gesagt { nutzen(p) { if (it.folderExists(p.smb)) it.rmdir(p.smb, true) else it.rm(p.smb) } }
        revokeDocumentPermission(documentId)
        geaendert(p)
    }

    private fun gibt(s: DiskShare, p: Pfad) = s.fileExists(p.smb) || s.folderExists(p.smb)

    private fun <T> nutzen(p: Pfad, tun: (DiskShare) -> T): T = Laufwerk.nutzen(ctx) { it.mit(p.share, tun) }

    /** [tun]; its failure as Android passes it on to the asking app, in the person's words. */
    private fun <T> gesagt(tun: () -> T): T = try {
        tun()
    } catch (e: LaufwerkFehler) {
        throw FileNotFoundException(Laufwerk.satz(ctx, e)).initCause(e)
    }

    private fun pfad(id: String): Pfad = Pfad.von(id) ?: throw FileNotFoundException(ctx.getString(R.string.laufwerk_fehlt))

    private fun geaendert(p: Pfad) {
        val ordner = p.ordner?.id ?: Pfad.WURZEL
        ctx.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(Laufwerk.autoritaet(ctx), ordner), null)
    }

    /** „Zuhause“ itself (null) or a share: known without asking the box, so the picker shows them at once. */
    private fun fest(c: MatrixCursor, p: Pfad?) {
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, p?.id ?: Pfad.WURZEL)
            .add(Document.COLUMN_DISPLAY_NAME, p?.name ?: ctx.getString(R.string.laufwerk_zuhause))
            .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            .add(Document.COLUMN_FLAGS, if (p == null) 0 else Document.FLAG_DIR_SUPPORTS_CREATE)
    }

    private fun zeile(c: MatrixCursor, p: Pfad, ordner: Boolean, groesse: Long, geaendert: Long) {
        val typ = if (ordner) Document.MIME_TYPE_DIR else typ(p.name)
        val koennen = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or
            (if (ordner) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE) or
            (if (typ.startsWith("image/")) Document.FLAG_SUPPORTS_THUMBNAIL else 0)
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, p.id)
            .add(Document.COLUMN_DISPLAY_NAME, p.name)
            .add(Document.COLUMN_MIME_TYPE, typ)
            .add(Document.COLUMN_SIZE, if (ordner) null else groesse)
            .add(Document.COLUMN_LAST_MODIFIED, geaendert)
            .add(Document.COLUMN_FLAGS, koennen)
    }

    private fun typ(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    private companion object {
        val ROOT = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        val DOKUMENT = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )
    }
}
