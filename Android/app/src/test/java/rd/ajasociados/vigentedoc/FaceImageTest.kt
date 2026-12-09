package rd.ajasociados.vigentedoc

import org.junit.Assert.assertEquals
import org.junit.Test

/** face.jp2: 40×30, sin pérdida, R = x·6, G = y·8, B = 200 a la izquierda y 50 a la derecha. */
class FaceImageTest {
    private val jp2 = javaClass.classLoader!!.getResourceAsStream("face.jp2")!!.readBytes()

    @Test fun detectsTypes() {
        assertEquals(FaceImage.Type.JP2, FaceImage.type(jp2))
        assertEquals(FaceImage.Type.JPEG, FaceImage.type(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        // La imagen dentro de otros datos (como en un DG2 que no se pudo interpretar).
        assertEquals(7, FaceImage.locate(ByteArray(7) + jp2))
    }

    @Test fun decodesLosslessJpeg2000() {
        val p = FaceImage.decodeJpeg2000(jp2)
        assertEquals(40, p.width); assertEquals(30, p.height)
        for ((x, y) in listOf(0 to 0, 10 to 5, 25 to 20, 39 to 29)) {
            val c = p.argb[y * 40 + x]
            assertEquals("R en $x,$y", x * 6, (c shr 16) and 0xFF)
            assertEquals("G en $x,$y", y * 8, (c shr 8) and 0xFF)
            assertEquals("B en $x,$y", if (x < 20) 200 else 50, c and 0xFF)
        }
    }
}
