package rd.ajasociados.vigentedoc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.nfc.NfcAdapter
import android.nfc.cardemulation.HostApduService
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Compartir un documento entre dos teléfonos Android acercándolos (NFC).
 *
 * El que envía hace de «tarjeta» (HCE, [ResguardoHceService]) solo mientras el usuario tiene abierta la pantalla
 * «Compartir por NFC» de ese documento, y como mucho 45 segundos. El que recibe lo lee como lector (IsoDep):
 *   SELECT AID           → 01 + largo (4 bytes) + 90 00
 *   80 B0 00 00 04 <pos> → hasta 240 bytes desde <pos> + 90 00
 *   80 DD 00 00          → «recibido», el que envía termina.
 * El contenido es JSON versionado y comprimido (gzip): los datos del documento, la foto del titular y, si cabe,
 * una imagen del documento reducida. Nunca los PDF ni archivos grandes.
 */
object NfcShare {
    /** AID propio de Resguardo (F0 + «RESGUARDO»). Igual que en res/xml/apduservice.xml. */
    val AID: ByteArray = byteArrayOf(0xF0.toByte()) + "RESGUARDO".toByteArray()
    const val VERSION = 1
    const val CHUNK = 240
    const val SECONDS = 45
    /** Tamaño máximo del paquete (para que pase en pocos segundos). */
    private const val MAX_BYTES = 160_000

    private val OK = byteArrayOf(0x90.toByte(), 0x00)
    private val NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
    private val NOT_ALLOWED = byteArrayOf(0x69, 0x85.toByte())
    private val WRONG = byteArrayOf(0x6D, 0x00)

    @Volatile private var payload: ByteArray? = null
    @Volatile private var until = 0L
    /** El otro teléfono confirmó que lo recibió. */
    var sent by mutableStateOf(false)
        private set

    val armed get() = payload != null && SystemClock.elapsedRealtime() < until

    fun arm(data: ByteArray) { payload = data; until = SystemClock.elapsedRealtime() + SECONDS * 1000L; sent = false }
    fun disarm() { payload = null; until = 0 }

    // ---------- Disponibilidad ----------

    enum class State { READY, OFF, NONE }

    fun state(ctx: Context): State {
        val a = NfcAdapter.getDefaultAdapter(ctx) ?: return State.NONE
        return if (a.isEnabled) State.READY else State.OFF
    }

    fun canEmulate(ctx: Context) = ctx.packageManager.hasSystemFeature("android.hardware.nfc.hce")

    // ---------- Paquete ----------

    class Note(val skippedImage: Boolean)

    /** Arma el paquete del documento. Devuelve los bytes y si hubo que dejar fuera la imagen del documento. */
    fun encode(store: DocStore, d: PersonalDocument): Pair<ByteArray, Note> {
        fun json(withImage: Boolean): JSONObject {
            val o = JSONObject().put("format", "resguardo-nfc").put("version", VERSION)
                .put("kind", d.kind.id).put("title", d.title).put("number", d.number).put("issuer", d.issuer)
                .put("issued", d.issued?.let { dayOf(it).toString() } ?: "").put("expiry", d.expiry?.let { dayOf(it).toString() } ?: "")
                .put("notes", d.notes)
            val files = JSONArray()
            d.holder?.let { h ->
                val photo = h.photo?.let { small(store, it, 480, 80) }
                o.put("holder", h.copy(photo = if (photo != null) "photo.jpg" else null).toJson())
                if (photo != null) files.put(JSONObject().put("name", "photo.jpg").put("data", b64(photo)))
            }
            if (withImage) d.files.firstOrNull { !it.endsWith("pdf") && it != d.holder?.photo }?.let { f ->
                small(store, f, 1000, 60)?.let { files.put(JSONObject().put("name", "document.jpg").put("data", b64(it))) }
            }
            return o.put("files", files)
        }
        val full = gzip(json(true).toString().toByteArray())
        if (full.size <= MAX_BYTES) return full to Note(false)
        return gzip(json(false).toString().toByteArray()) to Note(true)
    }

    class Incoming(val doc: PersonalDocument, val files: Map<String, ByteArray>) {
        val photo: Bitmap? get() = doc.holder?.photo?.let { files[it] }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    fun decode(data: ByteArray): Incoming? = runCatching {
        val o = JSONObject(String(GZIPInputStream(data.inputStream()).readBytes()))
        if (o.optString("format") != "resguardo-nfc" || o.optInt("version") > VERSION) return null
        fun day(k: String) = o.optString(k).takeIf { it.isNotBlank() }?.let { runCatching { java.time.LocalDate.parse(it).toMs() }.getOrNull() }
        val files = o.optJSONArray("files") ?: JSONArray()
        val map = (0 until files.length()).associate { files.getJSONObject(it).let { f -> f.getString("name") to Base64.getDecoder().decode(f.getString("data")) } }
        Incoming(PersonalDocument(id = UUID.randomUUID().toString(), kind = DocKind.from(o.optString("kind")), title = o.optString("title"),
            number = o.optString("number"), issuer = o.optString("issuer"), issued = day("issued"), expiry = day("expiry"),
            notes = o.optString("notes"), holder = Holder.from(o.optJSONObject("holder"))), map)
    }.getOrNull()

    /** Guarda lo recibido en el perfil elegido, con sus archivos. */
    fun save(store: DocStore, inc: Incoming): PersonalDocument {
        val names = inc.files.mapValues { (_, bytes) -> store.addFile(bytes, "jpg") }
        val d = inc.doc.copy(owner = store.current, files = names.values.toList(),
            holder = inc.doc.holder?.let { h -> h.copy(photo = h.photo?.let { names[it] }) })
        store.upsert(d)
        return d
    }

    private fun small(store: DocStore, name: String, max: Int, quality: Int): ByteArray? = runCatching {
        val f = store.file(name)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = max.toFloat() / maxOf(bmp.width, bmp.height)
        val out = if (scale < 1) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        ByteArrayOutputStream().use { out.compress(Bitmap.CompressFormat.JPEG, quality, it); it.toByteArray() }
    }.getOrNull()

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().use { bo -> GZIPOutputStream(bo).use { it.write(b) }; bo.toByteArray() }

    // ---------- Lado que envía (HCE) ----------

    fun respond(apdu: ByteArray): ByteArray {
        if (apdu.size >= 4 && apdu[0] == 0x00.toByte() && apdu[1] == 0xA4.toByte() && apdu[2] == 0x04.toByte()) {
            val lc = apdu.getOrNull(4)?.toInt()?.and(0xFF) ?: return NOT_FOUND
            val aid = apdu.copyOfRange(5, minOf(apdu.size, 5 + lc))
            val p = payload
            if (!aid.contentEquals(AID) || p == null || !armed) return NOT_FOUND
            return byteArrayOf(VERSION.toByte()) + int4(p.size) + OK
        }
        val p = payload
        if (p == null || !armed) return NOT_ALLOWED
        if (apdu.size >= 9 && apdu[0] == 0x80.toByte() && apdu[1] == 0xB0.toByte()) {
            val pos = ((apdu[5].toInt() and 0xFF) shl 24) or ((apdu[6].toInt() and 0xFF) shl 16) or ((apdu[7].toInt() and 0xFF) shl 8) or (apdu[8].toInt() and 0xFF)
            if (pos < 0 || pos > p.size) return WRONG
            return p.copyOfRange(pos, minOf(p.size, pos + CHUNK)) + OK
        }
        if (apdu.size >= 2 && apdu[0] == 0x80.toByte() && apdu[1] == 0xDD.toByte()) { sent = true; disarm(); return OK }
        return WRONG
    }

    private fun int4(n: Int) = byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte())

    // ---------- Lado que recibe (lector) ----------

    fun receive(iso: IsoDep, progress: (Float) -> Unit): ByteArray {
        iso.timeout = 5000
        iso.connect()
        try { return receive(iso::transceive, progress) } finally { runCatching { iso.close() } }
    }

    /** El intercambio en sí (separado de IsoDep para poder probarlo). */
    fun receive(transceive: (ByteArray) -> ByteArray, progress: (Float) -> Unit): ByteArray {
        run {
            val sel = transceive(byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, AID.size.toByte()) + AID + byteArrayOf(0x00))
            if (!sel.endsWithOk() || sel.size < 7) throw IllegalStateException("select")
            if (sel[0].toInt() > VERSION) throw IllegalStateException("version")
            val size = ((sel[1].toInt() and 0xFF) shl 24) or ((sel[2].toInt() and 0xFF) shl 16) or ((sel[3].toInt() and 0xFF) shl 8) or (sel[4].toInt() and 0xFF)
            if (size <= 0 || size > MAX_BYTES * 2) throw IllegalStateException("size")
            val out = ByteArrayOutputStream(size)
            while (out.size() < size) {
                val r = transceive(byteArrayOf(0x80.toByte(), 0xB0.toByte(), 0x00, 0x00, 0x04) + int4(out.size()) + byteArrayOf(0x00))
                if (!r.endsWithOk() || r.size <= 2) throw IllegalStateException("read")
                out.write(r, 0, r.size - 2)
                progress(out.size().toFloat() / size)
            }
            runCatching { transceive(byteArrayOf(0x80.toByte(), 0xDD.toByte(), 0x00, 0x00)) }
            return out.toByteArray()
        }
    }

    private fun ByteArray.endsWithOk() = size >= 2 && this[size - 2] == 0x90.toByte() && this[size - 1] == 0x00.toByte()
}

/** Servicio de NFC de Resguardo: solo responde mientras alguien está compartiendo un documento. */
class ResguardoHceService : HostApduService() {
    override fun processCommandApdu(apdu: ByteArray, extras: Bundle?): ByteArray = NfcShare.respond(apdu)
    override fun onDeactivated(reason: Int) {}
}
