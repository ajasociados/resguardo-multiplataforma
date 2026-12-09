package rd.ajasociados.vigentedoc

import jj2000.j2k.codestream.HeaderInfo
import jj2000.j2k.codestream.reader.BitstreamReaderAgent
import jj2000.j2k.codestream.reader.HeaderDecoder
import jj2000.j2k.decoder.Decoder
import jj2000.j2k.fileformat.reader.FileFormatReader
import jj2000.j2k.image.BlkImgDataSrc
import jj2000.j2k.image.DataBlkInt
import jj2000.j2k.image.ImgDataConverter
import jj2000.j2k.image.invcomptransf.InvCompTransf
import jj2000.j2k.util.ISRandomAccessIO
import jj2000.j2k.util.ParameterList
import jj2000.j2k.wavelet.synthesis.InverseWT
import java.io.ByteArrayInputStream

/**
 * Foto del chip (DG2). Casi todos los pasaportes la guardan en JPEG o en JPEG 2000; Android solo abre JPEG,
 * así que JPEG 2000 se decodifica aquí con JJ2000 (Java puro). Sin Android para poder probarlo.
 */
object FaceImage {
    enum class Type { JPEG, JP2, J2K, UNKNOWN }

    fun type(b: ByteArray, at: Int = 0): Type = when {
        b.size - at > 3 && b[at] == 0xFF.toByte() && b[at + 1] == 0xD8.toByte() && b[at + 2] == 0xFF.toByte() -> Type.JPEG
        b.size - at > 12 && b[at + 4] == 'j'.code.toByte() && b[at + 5] == 'P'.code.toByte() && b[at + 6] == ' '.code.toByte() -> Type.JP2
        b.size - at > 4 && b[at] == 0xFF.toByte() && b[at + 1] == 0x4F.toByte() && b[at + 2] == 0xFF.toByte() && b[at + 3] == 0x51.toByte() -> Type.J2K
        else -> Type.UNKNOWN
    }

    /** Si no se pudo interpretar el DG2, busca dónde empieza la imagen dentro de los bytes. */
    fun locate(b: ByteArray): Int? = (0 until b.size - 12).firstOrNull { type(b, it) != Type.UNKNOWN }

    class Pixels(val width: Int, val height: Int, val argb: IntArray)

    /** JPEG 2000 (con caja JP2 o el código directo) → píxeles ARGB. */
    fun decodeJpeg2000(data: ByteArray): Pixels {
        val defaults = ParameterList()
        Decoder.getAllParameters().forEach { p -> if (p[3] != null) defaults[p[0]] = p[3] }
        val pl = ParameterList(defaults)
        val input = ISRandomAccessIO(ByteArrayInputStream(data), data.size, 1, data.size)
        val ff = FileFormatReader(input)
        ff.readFileFormat()
        if (ff.JP2FFUsed) input.seek(ff.firstCodeStreamPos)
        val hi = HeaderInfo()
        val hd = HeaderDecoder(input, pl, hi)
        val comps = hd.numComps
        val specs = hd.decoderSpecs
        val depth = IntArray(comps) { hd.getOriginalBitDepth(it) }
        val reader = BitstreamReaderAgent.createInstance(input, hd, pl, specs, false, hi)
        val entropy = hd.createEntropyDecoder(reader, pl)
        val roi = hd.createROIDeScaler(entropy, pl, specs)
        val deq = hd.createDequantizer(roi, depth, specs)
        val wt = InverseWT.createInstance(deq, specs)
        wt.setImgResLevel(reader.imgRes)
        val src: BlkImgDataSrc = InvCompTransf(ImgDataConverter(wt, 0), specs, depth, pl)
        return toPixels(src, comps)
    }

    private fun toPixels(src: BlkImgDataSrc, comps: Int): Pixels {
        val w = src.getCompImgWidth(0); val h = src.getCompImgHeight(0)
        val channels = Array(minOf(comps, 3)) { IntArray(w * h) }
        val tiles = src.getNumTiles(null)
        for (ty in 0 until tiles.y) for (tx in 0 until tiles.x) {
            src.setTile(tx, ty)
            val t = src.tileIdx
            for (c in channels.indices) {
                val tw = src.getTileCompWidth(t, c); val th = src.getTileCompHeight(t, c)
                val ox = src.getCompULX(c) - Math.ceil(src.imgULX / src.getCompSubsX(c).toDouble()).toInt()
                val oy = src.getCompULY(c) - Math.ceil(src.imgULY / src.getCompSubsY(c).toDouble()).toInt()
                val fb = src.getFixedPoint(c)
                val bits = src.getNomRangeBits(c)
                val shift = 1 shl (bits - 1)
                val max = (1 shl bits) - 1
                val blk = DataBlkInt()
                for (row in 0 until th) {
                    blk.ulx = 0; blk.uly = row; blk.w = tw; blk.h = 1
                    val got = src.getInternCompData(blk, c) as DataBlkInt
                    val d = got.dataInt
                    for (col in 0 until tw) {
                        val x = ox + col; val y = oy + row
                        if (x !in 0 until w || y !in 0 until h) continue
                        var v = (d[got.offset + col] shr fb) + shift
                        v = v.coerceIn(0, max)
                        channels[c][y * w + x] = if (bits == 8) v else v * 255 / max
                    }
                }
            }
        }
        val out = IntArray(w * h) { i ->
            val r = channels[0][i]; val g = channels.getOrNull(1)?.get(i) ?: r; val b = channels.getOrNull(2)?.get(i) ?: r
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Pixels(w, h, out)
    }
}
