package rd.ajasociados.vigentedoc

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

// Compartir: WhatsApp, correo (con el PDF adjunto), otras opciones e imprimir.

data class SharePayload(val subject: String, val text: String, val pdf: File?)

object Sharing {
    private const val W = 612; private const val H = 792   // carta, en puntos

    private fun folder(ctx: Context) = File(ctx.cacheDir, "share").apply { mkdirs() }
    private fun out(ctx: Context, name: String) = File(folder(ctx), name.replace(Regex("[/\\\\:?*\"<>|]"), "-") + ".pdf")
    private fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)

    // ---------- PDF ----------

    private class Builder {
        val pdf = PdfDocument()
        var n = 0
        fun addImage(bmp: Bitmap) {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(W, H, ++n).create())
            val m = 24f; val s = minOf((W - 2 * m) / bmp.width, (H - 2 * m) / bmp.height)
            val w = bmp.width * s; val h = bmp.height * s
            page.canvas.drawBitmap(bmp, null, RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            pdf.finishPage(page)
        }
        fun addText(title: String, body: String) {
            val m = 54; val width = W - 2 * m
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(25, 25, 25) }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; color = Color.rgb(25, 25, 25) }
            val titleLayout = StaticLayout.Builder.obtain(title, 0, title.length, titlePaint, width).build()
            val layout = StaticLayout.Builder.obtain(body, 0, body.length, bodyPaint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).build()
            var line = 0; var first = true
            while (line < layout.lineCount || first) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(W, H, ++n).create())
                val c = page.canvas
                var top = m.toFloat()
                if (first) { c.save(); c.translate(m.toFloat(), top); titleLayout.draw(c); c.restore(); top += titleLayout.height + 18; first = false }
                if (line < layout.lineCount) {
                    val startY = layout.getLineTop(line)
                    var last = line
                    while (last < layout.lineCount && layout.getLineBottom(last) - startY <= H - m - top) last++
                    if (last == line) last = line + 1
                    c.save(); c.translate(m.toFloat(), top - startY)
                    c.clipRect(0f, startY.toFloat(), width.toFloat(), layout.getLineBottom(last - 1).toFloat())
                    layout.draw(c); c.restore()
                    line = last
                }
                pdf.finishPage(page)
            }
        }
        fun addFiles(d: PersonalDocument, store: DocStore) {
            for (name in d.files) {
                val f = store.file(name)
                if (name.endsWith("pdf")) runCatching {
                    PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
                        for (i in 0 until r.pageCount) r.openPage(i).use { p ->
                            val b = Bitmap.createBitmap(p.width * 2, p.height * 2, Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            addImage(b); b.recycle()
                        }
                    }
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.path, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
                    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })?.let { addImage(it); it.recycle() }
                }
            }
        }
        fun write(file: File): File? {
            if (n == 0) { pdf.close(); return null }
            FileOutputStream(file).use { pdf.writeTo(it) }
            pdf.close()
            return file
        }
    }

    fun documentPDF(ctx: Context, d: PersonalDocument, store: DocStore): File? = runCatching {
        Builder().apply { addFiles(d, store) }.write(out(ctx, d.displayTitle))
    }.getOrNull()

    /** Varios documentos en un solo PDF, con una primera página que los lista (opcional). */
    fun combinedPDF(ctx: Context, list: List<PersonalDocument>, store: DocStore, cover: Boolean): File? = runCatching {
        val owner = store.info.fullName
        val b = Builder()
        if (cover) b.addText(T("Documentos", "Documents") + if (owner.isBlank()) "" else " · $owner", list.joinToString("\n\n") { documentText(it) })
        list.forEach { b.addFiles(it, store) }
        b.write(out(ctx, T("Documentos", "Documents") + if (owner.isBlank()) "" else " - $owner"))
    }.getOrNull()

    fun textPDF(ctx: Context, title: String, body: String): File? = runCatching {
        Builder().apply { addText(title, body) }.write(out(ctx, title))
    }.getOrNull()

    fun documentText(d: PersonalDocument) = buildList {
        add(d.displayTitle)
        if (d.displayTitle != d.kind.title) add(d.kind.title)
        if (d.number.isNotBlank()) add(T("Número", "Number") + ": " + d.number)
        if (d.issuer.isNotBlank()) add(T("Emitido por", "Issued by") + ": " + d.issuer)
        d.issued?.let { add(T("Emitido", "Issued") + ": " + longDate(it)) }
        d.expiry?.let { add(T("Vence", "Expires") + ": " + longDate(it)) }
    }.joinToString("\n")

    fun documentPayload(ctx: Context, d: PersonalDocument, store: DocStore) = SharePayload(d.displayTitle, documentText(d), documentPDF(ctx, d, store))

    // ---------- Acciones ----------

    private fun start(ctx: Context, i: Intent): Boolean {
        AppLock.pickerOpen()   // al volver no se pide la huella otra vez
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    private fun send(ctx: Context, p: SharePayload) = Intent(Intent.ACTION_SEND).apply {
        val f = p.pdf
        type = if (f != null) "application/pdf" else "text/plain"
        if (f != null) { putExtra(Intent.EXTRA_STREAM, uri(ctx, f)); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        putExtra(Intent.EXTRA_SUBJECT, p.subject)
        putExtra(Intent.EXTRA_TEXT, p.text)
    }

    fun whatsApp(ctx: Context, p: SharePayload) {
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) if (start(ctx, send(ctx, p).setPackage(pkg))) return
        more(ctx, p)
    }

    fun email(ctx: Context, p: SharePayload) {
        val i = send(ctx, p).apply { selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) }
        if (!start(ctx, Intent.createChooser(i, T("Enviar por correo", "Send by email")))) more(ctx, p)
    }

    fun more(ctx: Context, p: SharePayload) { start(ctx, Intent.createChooser(send(ctx, p), T("Compartir", "Share"))) }

    fun shareFile(ctx: Context, f: File) {
        val i = Intent(Intent.ACTION_SEND).setType(if (f.name.endsWith("pdf")) "application/pdf" else "image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, uri(ctx, f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(ctx, Intent.createChooser(i, null))
    }

    fun print(ctx: Context, p: SharePayload) {
        val f = p.pdf ?: return
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
        AppLock.pickerOpen()
        pm.print(p.subject, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
                if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
                cb.onLayoutFinished(PrintDocumentInfo.Builder(f.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }
            override fun onWrite(pages: Array<out PageRange>?, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
                runCatching { f.inputStream().use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } } }
                    .onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
                    .onFailure { cb.onWriteFailed(it.message) }
            }
        }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.NA_LETTER).build())
    }
}

/** Las cuatro opciones en fila. `payload` se arma al tocar una opción. */
@Composable
fun ShareRow(enabled: Boolean = true, payload: () -> SharePayload?) {
    val ctx = LocalContext.current
    fun go(action: (Context, SharePayload) -> Unit) { payload()?.let { action(ctx, it) } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(enabled = enabled, onClick = { go(Sharing::whatsApp) }) { Icon(Icons.AutoMirrored.Filled.Send, null); Spacer(Modifier.width(4.dp)); Text("WhatsApp") }
        TextButton(enabled = enabled, onClick = { go(Sharing::email) }) { Icon(Icons.Filled.Email, null); Spacer(Modifier.width(4.dp)); Text(T("Correo", "Email")) }
        TextButton(enabled = enabled, onClick = { go(Sharing::more) }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.width(4.dp)); Text(T("Más", "More")) }
        IconButton(enabled = enabled, onClick = { go(Sharing::print) }) { Icon(Icons.Filled.Print, T("Imprimir", "Print")) }
    }
}
