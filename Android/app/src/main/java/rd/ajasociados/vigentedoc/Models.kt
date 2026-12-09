package rd.ajasociados.vigentedoc

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

// ---------- Idioma ----------

object Lang {
    /** "auto", "es" o "en". Es estado de Compose: al cambiarlo se redibuja todo. */
    var mode by mutableStateOf("auto")
    val code: String get() = if (mode == "es" || mode == "en") mode else if (Locale.getDefault().language == "es") "es" else "en"
    val isSpanish get() = code == "es"
    val locale: Locale get() = if (isSpanish) Locale("es", "DO") else Locale.US
}

fun T(es: String, en: String) = if (Lang.isSpanish) es else en

fun TF(es: String, en: String, vararg args: Any): String {
    var s = T(es, en)
    args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
    return s
}

object Brand {
    val navy = Color(0xFF0B2A5B)
    val blue = Color(0xFF1A86D6)
    val green = Color(0xFF24B46E)
}

// ---------- Fechas (días sin hora, guardados como medianoche UTC) ----------

fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
fun LocalDate.toMs(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
fun today(): LocalDate = LocalDate.now(ZoneId.systemDefault())
fun longDate(ms: Long): String = dayOf(ms).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Lang.locale))

/** Plazo corto: "20 días", "3 meses", "hace 14 días", "hoy". */
fun shortDays(ms: Long): String {
    val days = ChronoUnit.DAYS.between(today(), dayOf(ms))
    if (days == 0L) return T("hoy", "today")
    val n = kotlin.math.abs(days)
    val text = when {
        n <= 60 -> if (n == 1L) T("1 día", "1 day") else TF("{0} días", "{0} days", n)
        n <= 730 -> (n / 30).let { if (it == 1L) T("1 mes", "1 month") else TF("{0} meses", "{0} months", it) }
        else -> (n / 365).let { if (it == 1L) T("1 año", "1 year") else TF("{0} años", "{0} years", it) }
    }
    return if (days < 0) TF("hace {0}", "{0} ago", text) else TF("en {0}", "in {0}", text)
}

// ---------- Ficha personal ----------

data class PersonalInfo(
    val fullName: String = "", val idNumber: String = "", val nationality: String = "", val birthDate: Long? = null,
    val phone: String = "", val email: String = "", val address: String = "",
    val sex: String = "", val height: String = "", val weight: String = "",
    val bloodType: String = "", val allergies: String = "", val medications: String = "", val conditions: String = "", val notes: String = "",
)

data class EmergencyContact(val id: String = UUID.randomUUID().toString(), val name: String = "", val phone: String = "", val relation: String = "")

/** Familiar con su propia pestaña: ficha, contactos y documentos (los documentos llevan `owner` = id del familiar). */
data class Member(
    val id: String = UUID.randomUUID().toString(), val name: String = "", val relation: String = "",
    val info: PersonalInfo = PersonalInfo(), val contacts: List<EmergencyContact> = emptyList(),
    /** Perfil del que vino al recibirlo (para actualizarlo si lo vuelven a enviar). */
    val origin: String? = null,
) {
    val shortName get() = name.trim().split(" ").firstOrNull { it.isNotBlank() } ?: T("Sin nombre", "No name")

    companion object {
        val relations get() = listOf(T("Esposa", "Wife"), T("Esposo", "Husband"), T("Hijo", "Son"), T("Hija", "Daughter"), T("Madre", "Mother"),
            T("Padre", "Father"), T("Hermano", "Brother"), T("Hermana", "Sister"), T("Abuelo", "Grandfather"), T("Abuela", "Grandmother"),
            T("Otro familiar", "Other relative"))
    }
}

// ---------- Tipos de documento ----------

enum class DocCategory(val icon: ImageVector, val color: Color) {
    IDENTITY(Icons.Filled.Badge, Color(0xFF1E7BE0)), TRAVEL(Icons.Filled.Flight, Color(0xFF14A3A3)),
    VEHICLE(Icons.Filled.DirectionsCar, Color(0xFFF08A24)), HEALTH(Icons.Filled.MedicalServices, Color(0xFFE5484D)),
    HOME(Icons.Filled.Home, Color(0xFF9A6B45)), STUDIES(Icons.Filled.School, Color(0xFF8E5BD8)),
    LEGAL(Icons.Filled.AccountBalance, Color(0xFF4F5BD5)), OTHER(Icons.Filled.Folder, Color(0xFF7D8590));

    val title get() = when (this) {
        IDENTITY -> T("Identidad", "Identity"); TRAVEL -> T("Viaje", "Travel"); VEHICLE -> T("Vehículo", "Vehicle")
        HEALTH -> T("Salud", "Health"); HOME -> T("Hogar y compras", "Home and purchases"); STUDIES -> T("Estudios y trabajo", "Education and work")
        LEGAL -> T("Finanzas y legal", "Finance and legal"); OTHER -> T("Otros", "Other")
    }
}

/** Los nombres (id) coinciden con los de la app de Apple. */
enum class DocKind(val id: String, val category: DocCategory, val icon: ImageVector) {
    ID_CARD("idCard", DocCategory.IDENTITY, Icons.Filled.Badge),
    PASSPORT("passport", DocCategory.IDENTITY, Icons.Filled.CardTravel),
    BIRTH("birthCert", DocCategory.IDENTITY, Icons.Filled.FamilyRestroom),
    MARRIAGE("marriageCert", DocCategory.IDENTITY, Icons.Filled.Favorite),
    RESIDENCE("residence", DocCategory.IDENTITY, Icons.Filled.Apartment),
    VISA("visa", DocCategory.TRAVEL, Icons.Filled.Verified),
    TRAVEL_INSURANCE("travelInsurance", DocCategory.TRAVEL, Icons.Filled.FlightTakeoff),
    LICENSE("license", DocCategory.VEHICLE, Icons.Filled.DirectionsCar),
    VEHICLE_REG("vehicleReg", DocCategory.VEHICLE, Icons.Filled.Description),
    VEHICLE_INSURANCE("vehicleInsurance", DocCategory.VEHICLE, Icons.Filled.CarCrash),
    VEHICLE_TAG("vehicleTag", DocCategory.VEHICLE, Icons.Filled.Sell),
    HEALTH_INSURANCE("healthInsurance", DocCategory.HEALTH, Icons.Filled.HealthAndSafety),
    VACCINE("vaccine", DocCategory.HEALTH, Icons.Filled.Vaccines),
    PRESCRIPTION("prescription", DocCategory.HEALTH, Icons.Filled.Medication),
    MEDICAL("medical", DocCategory.HEALTH, Icons.Filled.MonitorHeart),
    DEED("deed", DocCategory.HOME, Icons.Filled.Home),
    LEASE("lease", DocCategory.HOME, Icons.Filled.Key),
    HOME_INSURANCE("homeInsurance", DocCategory.HOME, Icons.Filled.Shield),
    WARRANTY("warranty", DocCategory.HOME, Icons.Filled.Receipt),
    DEGREE("degree", DocCategory.STUDIES, Icons.Filled.School),
    CERTIFICATE("certificate", DocCategory.STUDIES, Icons.Filled.WorkspacePremium),
    WORK_CONTRACT("workContract", DocCategory.STUDIES, Icons.Filled.Work),
    TAX("tax", DocCategory.LEGAL, Icons.Filled.Percent),
    CONTRACT("contract", DocCategory.LEGAL, Icons.Filled.Draw),
    LIFE_INSURANCE("lifeInsurance", DocCategory.LEGAL, Icons.Filled.VolunteerActivism),
    POWER_OF_ATTORNEY("powerOfAttorney", DocCategory.LEGAL, Icons.Filled.Gavel),
    OTHER("other", DocCategory.OTHER, Icons.Filled.Article);

    val title get() = when (this) {
        ID_CARD -> T("Cédula de identidad", "ID card"); PASSPORT -> T("Pasaporte", "Passport")
        BIRTH -> T("Acta de nacimiento", "Birth certificate"); MARRIAGE -> T("Acta de matrimonio", "Marriage certificate")
        RESIDENCE -> T("Residencia / permiso de trabajo", "Residence / work permit"); VISA -> T("Visa", "Visa")
        TRAVEL_INSURANCE -> T("Seguro de viaje", "Travel insurance"); LICENSE -> T("Licencia de conducir", "Driver's license")
        VEHICLE_REG -> T("Matrícula del vehículo", "Vehicle registration"); VEHICLE_INSURANCE -> T("Seguro del vehículo", "Car insurance")
        VEHICLE_TAG -> T("Marbete / inspección", "Registration sticker / inspection"); HEALTH_INSURANCE -> T("Seguro médico", "Health insurance")
        VACCINE -> T("Tarjeta de vacunas", "Vaccination card"); PRESCRIPTION -> T("Receta médica", "Prescription")
        MEDICAL -> T("Análisis / historial médico", "Lab results / medical record"); DEED -> T("Título de propiedad", "Property deed")
        LEASE -> T("Contrato de alquiler", "Lease"); HOME_INSURANCE -> T("Seguro de hogar", "Home insurance")
        WARRANTY -> T("Garantía / factura de compra", "Warranty / receipt"); DEGREE -> T("Título / diploma", "Degree / diploma")
        CERTIFICATE -> T("Certificado / curso", "Certificate / course"); WORK_CONTRACT -> T("Contrato de trabajo", "Employment contract")
        TAX -> T("Impuestos / RNC", "Taxes / tax ID"); CONTRACT -> T("Contrato", "Contract")
        LIFE_INSURANCE -> T("Seguro de vida", "Life insurance"); POWER_OF_ATTORNEY -> T("Poder notarial", "Power of attorney")
        OTHER -> T("Otro documento", "Other document")
    }

    /** Consejo que acompaña el aviso de vencimiento. */
    val renewTip get() = when (this) {
        PASSPORT -> T("Muchos países exigen que el pasaporte tenga al menos 6 meses de vigencia para viajar.",
            "Many countries require your passport to be valid for at least 6 months to travel.")
        LICENSE, ID_CARD, RESIDENCE, VISA -> T("Renovarlo puede tardar: pide la cita con tiempo.", "Renewal can take a while: book your appointment early.")
        TRAVEL_INSURANCE, VEHICLE_INSURANCE, HEALTH_INSURANCE, HOME_INSURANCE, LIFE_INSURANCE ->
            T("Revisa la renovación de la póliza para no quedarte sin cobertura.", "Check the policy renewal so you don't lose coverage.")
        else -> T("Renuévalo con tiempo.", "Renew it in time.")
    }

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: OTHER
        fun inCategory(c: DocCategory) = entries.filter { it.category == c }
    }
}

data class PersonalDocument(
    val id: String = UUID.randomUUID().toString(), val kind: DocKind = DocKind.ID_CARD, val title: String = "",
    val number: String = "", val issuer: String = "", val issued: Long? = null, val expiry: Long? = null,
    val notes: String = "", val files: List<String> = emptyList(), val created: Long = System.currentTimeMillis(),
    /** Familiar dueño del documento (null = el usuario). */
    val owner: String? = null,
    /** Titular leído de la MRZ o del chip (pasaportes, cédulas y visas). */
    val holder: Holder? = null,
) {
    /** Cada documento se llama por su tipo; solo «Otro documento» usa el nombre que se le puso. */
    val displayTitle get() = if (kind == DocKind.OTHER && title.isNotBlank()) title else kind.title
    val status get() = Validity.of(expiry)
}

/** Datos del titular como vienen en el documento (MRZ o chip ICAO 9303). `photo` es uno de los archivos del documento. */
data class Holder(
    val surname: String = "", val givenNames: String = "", val nationality: String = "", val sex: String = "",
    val birthDate: Long? = null, val personalNumber: String = "", val placeOfBirth: String = "",
    val issuingState: String = "", val authority: String = "", val photo: String? = null,
    /** true = leído del chip (datos firmados por el país emisor); false = solo de la MRZ. */
    val fromChip: Boolean = false,
) {
    val fullName get() = listOf(givenNames, surname).filter { it.isNotBlank() }.joinToString(" ")

    fun toJson(): org.json.JSONObject = org.json.JSONObject().put("surname", surname).put("givenNames", givenNames).put("nationality", nationality)
        .put("sex", sex).put("birthDate", birthDate?.let { dayOf(it).toString() } ?: "").put("personalNumber", personalNumber)
        .put("placeOfBirth", placeOfBirth).put("issuingState", issuingState).put("authority", authority)
        .put("photo", photo ?: "").put("fromChip", fromChip)

    companion object {
        fun from(o: org.json.JSONObject?): Holder? = o?.let {
            Holder(it.optString("surname"), it.optString("givenNames"), it.optString("nationality"), it.optString("sex"),
                it.optString("birthDate").takeIf { d -> d.isNotBlank() }?.let { d -> runCatching { LocalDate.parse(d).toMs() }.getOrNull() },
                it.optString("personalNumber"), it.optString("placeOfBirth"), it.optString("issuingState"), it.optString("authority"),
                it.optString("photo").ifBlank { null }, it.optBoolean("fromChip"))
        }
    }
}

/** Nombre del país a partir del código de 3 letras de la MRZ (DOM → República Dominicana). */
fun countryName(code: String): String {
    val c = code.trim('<').uppercase()
    if (c.isEmpty()) return ""
    if (c == "D") return Locale("", "DE").getDisplayCountry(Lang.locale)
    return Locale.getISOCountries().firstOrNull { runCatching { Locale("", it).isO3Country == c }.getOrDefault(false) }
        ?.let { Locale("", it).getDisplayCountry(Lang.locale) } ?: c
}

// ---------- Vigencia ----------

enum class Validity(val color: Color, val icon: ImageVector) {
    EXPIRED(Color(0xFFE5484D), Icons.Filled.Cancel), SOON(Color(0xFFF08A24), Icons.Filled.Warning),
    RENEW_SOON(Color(0xFFE0A100), Icons.Filled.Schedule), VALID(Brand.green, Icons.Filled.Verified), NO_EXPIRY(Color(0xFF7D8590), Icons.Filled.AllInclusive);

    val title get() = when (this) {
        EXPIRED -> T("Vencido", "Expired"); SOON -> T("Vence pronto", "Expires soon"); RENEW_SOON -> T("Renovar en 6 meses", "Renew within 6 months")
        VALID -> T("Vigente", "Valid"); NO_EXPIRY -> T("Sin vencimiento", "No expiry")
    }
    val needsAttention get() = this == EXPIRED || this == SOON

    companion object {
        fun of(expiry: Long?): Validity {
            val e = expiry?.let { dayOf(it) } ?: return NO_EXPIRY
            val t = today()
            return when {
                e.isBefore(t) -> EXPIRED
                !e.isAfter(t.plusMonths(1)) -> SOON
                !e.isAfter(t.plusMonths(6)) -> RENEW_SOON
                else -> VALID
            }
        }
    }
}
