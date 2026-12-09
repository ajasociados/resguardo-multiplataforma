package rd.ajasociados.vigentedoc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** El que recibe habla directamente con el que envía (sin radio): mismo protocolo que por NFC. */
class NfcShareTest {
    @Test fun transfersInChunksAndConfirms() {
        val data = Random(7).nextBytes(NfcShare.CHUNK * 5 + 17)
        NfcShare.arm(data)
        var last = 0f
        val got = NfcShare.receive({ NfcShare.respond(it) }) { last = it }
        assertArrayEquals(data, got)
        assertEquals(1f, last)
        assertTrue(NfcShare.sent)
        assertTrue(!NfcShare.armed)
    }

    @Test fun answersNothingWhenNotSharing() {
        NfcShare.disarm()
        val select = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, NfcShare.AID.size.toByte()) + NfcShare.AID + byteArrayOf(0x00)
        assertArrayEquals(byteArrayOf(0x6A, 0x82.toByte()), NfcShare.respond(select))
        val read = byteArrayOf(0x80.toByte(), 0xB0.toByte(), 0, 0, 4, 0, 0, 0, 0, 0)
        assertArrayEquals(byteArrayOf(0x69, 0x85.toByte()), NfcShare.respond(read))
    }

    @Test fun ignoresOtherApps() {
        NfcShare.arm(byteArrayOf(1, 2, 3))
        val other = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, 0x07, 0xA0.toByte(), 0, 0, 2, 0x47, 0x10, 1, 0)
        assertArrayEquals(byteArrayOf(0x6A, 0x82.toByte()), NfcShare.respond(other))
        NfcShare.disarm()
    }
}
