package rd.ajasociados.vigentedoc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Ejemplos oficiales de ICAO 9303 (documentos ficticios de «Utopia»). */
class MrzTest {
    private val td3 = "P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<\nL898902C36UTO7408122F1204159ZE184226B<<<<<10"
    private val td1 = "I<UTOD231458907<<<<<<<<<<<<<<<\n7408122F1204159UTO<<<<<<<<<<<6\nERIKSSON<<ANNA<MARIA<<<<<<<<<<"

    @Test fun checkDigit() {
        assertEquals(6, Mrz.checkDigit("L898902C3"))
        assertEquals(2, Mrz.checkDigit("740812"))
        assertEquals(9, Mrz.checkDigit("120415"))
    }

    @Test fun passportTD3() {
        val m = assertNotNullAnd(Mrz.find(td3))
        assertEquals(MrzData.Format.TD3, m.format)
        assertEquals(DocKind.PASSPORT, m.kind)
        assertEquals("UTO", m.issuingState)
        assertEquals("L898902C3", m.documentNumber)
        assertEquals("ERIKSSON", m.surname)
        assertEquals("ANNA MARIA", m.givenNames)
        assertEquals("740812", m.birthRaw)
        assertEquals("120415", m.expiryRaw)
        assertEquals("F", m.sex)
        assertEquals("ZE184226B", m.personalNumber)
        assertEquals(1974, m.birth?.year)
        assertEquals(2012, m.expiry?.year)
    }

    @Test fun idCardTD1() {
        val m = assertNotNullAnd(Mrz.find(td1))
        assertEquals(MrzData.Format.TD1, m.format)
        assertEquals(DocKind.ID_CARD, m.kind)
        assertEquals("D23145890", m.documentNumber)
        assertEquals("ERIKSSON", m.surname)
        assertEquals("UTO", m.nationality)
    }

    @Test fun ocrNoiseIsCorrected() {
        // Espacios, minúsculas, « por << y una O en vez de 0 en la fecha de vencimiento.
        val noisy = "Some text above\np<uto eriksson«anna<maria<<<<<<<<<<<<<<<<<<<\nL898902C36UTO7408122F12O4159ZE184226B<<<<<10\nbelow"
        val m = assertNotNullAnd(Mrz.find(noisy))
        assertEquals("120415", m.expiryRaw)
    }

    @Test fun shortLinesFromOcr() {
        // El OCR pierde los <<< del final y lee « en lugar de <<.
        val m = assertNotNullAnd(Mrz.find("P<UTOERIKSSON«ANNA<MARIA\nL898902C36UTO7408122F1204159ZE184226B"))
        assertEquals("L898902C3", m.documentNumber)
        assertEquals("ANNA MARIA", m.givenNames)
    }

    @Test fun visaIsVisa() {
        val m = assertNotNullAnd(Mrz.find(td3.replaceFirst("P<", "V<")))
        assertEquals(DocKind.VISA, m.kind)
    }

    @Test fun badCheckDigitIsRejected() {
        assertNull(Mrz.find(td3.replace("7408122F", "7408125F")))
    }

    @Test fun guessesKindWithoutMrz() {
        assertEquals(DocKind.LICENSE, guessKind("REPÚBLICA DOMINICANA\nLICENCIA DE CONDUCIR"))
        assertEquals(DocKind.ID_CARD, guessKind("Cédula de Identidad y Electoral"))
        assertNull(guessKind("hola"))
    }

    private fun assertNotNullAnd(m: MrzData?): MrzData { assertNotNull(m); return m!! }
}
