package rd.ajasociados.vigentedoc

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import net.sf.scuba.smartcards.CardService
import net.sf.scuba.smartcards.CardServiceException
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.jmrtd.BACKey
import org.jmrtd.PassportService
import org.jmrtd.lds.CardAccessFile
import org.jmrtd.lds.PACEInfo
import org.jmrtd.lds.icao.DG11File
import org.jmrtd.lds.icao.DG12File
import org.jmrtd.lds.icao.DG1File
import org.jmrtd.lds.icao.DG2File
import java.io.IOException
import java.io.InputStream
import java.security.Security
import java.time.LocalDate

/**
 * Lee el chip de un pasaporte o documento electrónico (eMRTD, ICAO 9303) con los datos de la MRZ:
 * PACE si el chip lo ofrece y, si no, BAC. Lee DG1 (datos), DG2 (foto), DG11 y DG12 (datos extra, si existen).
 * Nada de esto se escribe en el registro (Log) ni sale del teléfono.
 */
object ChipReader {
    enum class Step { CONNECTING, AUTHENTICATING, READING_DATA, READING_PHOTO, DONE }

    class Result(
        val mrz: MrzData, val photo: Bitmap?, val issued: LocalDate?, val authority: String,
        val placeOfBirth: String, val fullName: String, val personalNumber: String, val pace: Boolean,
    )

    class Failure(override val message: String) : Exception(message)

    private var providerReady = false

    /** JMRTD necesita el Bouncy Castle completo (el que trae Android está recortado). */
    @Synchronized private fun provider() {
        if (providerReady) return
        Security.removeProvider("BC")
        Security.insertProviderAt(BouncyCastleProvider(), 1)
        providerReady = true
    }

    fun read(tag: Tag, key: MrzData, step: (Step) -> Unit): Result {
        val iso = IsoDep.get(tag) ?: throw Failure(T("Este documento no tiene un chip compatible.", "This document has no compatible chip."))
        provider()
        try {
            step(Step.CONNECTING)
            iso.timeout = 10_000
            val card = CardService.getInstance(iso)
            card.open()
            val service = PassportService(card, PassportService.NORMAL_MAX_TRANCEIVE_LENGTH, PassportService.DEFAULT_MAX_BLOCKSIZE, false, false)
            service.open()

            step(Step.AUTHENTICATING)
            val bac = BACKey(key.documentNumber, key.birthRaw, key.expiryRaw)
            var pace = false
            runCatching {
                val access = CardAccessFile(service.getInputStream(PassportService.EF_CARD_ACCESS))
                access.securityInfos.filterIsInstance<PACEInfo>().firstOrNull()?.let { info ->
                    service.doPACE(bac, info.objectIdentifier, PACEInfo.toParameterSpec(info.parameterId), null)
                    pace = true
                }
            }
            service.sendSelectApplet(pace)
            if (!pace) {
                try { service.doBAC(bac) } catch (e: CardServiceException) {
                    throw Failure(T("El chip no aceptó los datos. Revisa que el número, la fecha de nacimiento y el vencimiento leídos sean correctos.",
                        "The chip didn't accept the data. Check that the number, birth date and expiry that were read are correct."))
                }
            }

            step(Step.READING_DATA)
            val dg1 = DG1File(service.getInputStream(PassportService.EF_DG1)).mrzInfo
            val mrz = key.copy(
                documentCode = dg1.documentCode ?: key.documentCode, issuingState = dg1.issuingState ?: key.issuingState,
                documentNumber = dg1.documentNumber?.trimEnd('<') ?: key.documentNumber,
                surname = dg1.primaryIdentifier?.replace('<', ' ')?.trim() ?: key.surname,
                givenNames = dg1.secondaryIdentifier?.replace('<', ' ')?.trim()?.replace(Regex(" +"), " ") ?: key.givenNames,
                nationality = dg1.nationality ?: key.nationality, birthRaw = dg1.dateOfBirth ?: key.birthRaw,
                expiryRaw = dg1.dateOfExpiry ?: key.expiryRaw,
                personalNumber = dg1.personalNumber?.replace('<', ' ')?.trim() ?: key.personalNumber,
                sex = dg1.gender?.toString()?.let { g -> when { g.startsWith("M") -> "M"; g.startsWith("F") -> "F"; else -> "" } } ?: key.sex,
            )
            val dg11 = optional { DG11File(service.getInputStream(PassportService.EF_DG11)) }
            val dg12 = optional { DG12File(service.getInputStream(PassportService.EF_DG12)) }

            step(Step.READING_PHOTO)
            val photo = optional { photo(service.getInputStream(PassportService.EF_DG2)) }
            step(Step.DONE)
            return Result(mrz, photo, dg12?.dateOfIssue?.let(::fullDate), dg12?.issuingAuthority.orEmpty().trim(),
                dg11?.placeOfBirth?.joinToString(", ")?.trim().orEmpty(),
                dg11?.nameOfHolder?.let { n -> n.split("<<").reversed().joinToString(" ").replace('<', ' ').trim() }.orEmpty(),
                dg11?.personalNumber?.trim().orEmpty(), pace)
        } catch (e: Failure) { throw e }
        catch (e: TagLostException) { throw lost() }
        catch (e: IOException) { throw lost() }
        catch (e: CardServiceException) {
            throw if (e.cause is TagLostException || e.cause is IOException) lost()
            else Failure(T("No se pudo leer el chip. Inténtalo de nuevo sin mover el documento.", "Couldn't read the chip. Try again without moving the document."))
        } finally { runCatching { iso.close() } }
    }

    private fun lost() = Failure(T("Se perdió el contacto con el chip. Deja el documento quieto sobre la parte trasera del teléfono e inténtalo otra vez.",
        "Lost contact with the chip. Keep the document still on the back of the phone and try again."))

    /** DG11 y DG12 no siempre existen: si fallan, se sigue sin ellos. */
    private fun <T> optional(block: () -> T): T? = try { block() } catch (e: Exception) { null }

    private fun fullDate(s: String): LocalDate? = runCatching {
        val d = s.filter { it.isDigit() }
        LocalDate.of(d.substring(0, 4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt())
    }.getOrNull()

    private fun photo(input: InputStream): Bitmap? {
        val raw = input.readBytes()
        val fromInfo = runCatching {
            DG2File(raw.inputStream()).faceInfos.flatMap { it.faceImageInfos }.firstOrNull()?.imageInputStream?.readBytes()
        }.getOrNull()
        val bytes = fromInfo ?: FaceImage.locate(raw)?.let { raw.copyOfRange(it, raw.size) } ?: return null
        return decode(bytes)
    }

    fun decode(bytes: ByteArray): Bitmap? = when (FaceImage.type(bytes)) {
        FaceImage.Type.JPEG -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        FaceImage.Type.JP2, FaceImage.Type.J2K -> runCatching {
            val p = FaceImage.decodeJpeg2000(bytes)
            Bitmap.createBitmap(p.argb, p.width, p.height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
        FaceImage.Type.UNKNOWN -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}
