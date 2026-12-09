package rd.ajasociados.vigentedoc

import java.time.LocalDate

/**
 * Zona de lectura mecánica (MRZ, ICAO 9303) de pasaportes, cédulas y visas.
 * TD3 = pasaporte (2 líneas de 44), TD2 (2 de 36), TD1 = tarjeta (3 de 30). MRV-A/B = visas (como TD3/TD2 con código V).
 * Solo acepta el resultado si cuadran los dígitos de control del número, el nacimiento y el vencimiento
 * (son los datos que abren el chip). Código puro, sin Android, para poder probarlo.
 */
data class MrzData(
    val format: Format,
    /** P = pasaporte, I/A/C = documento de identidad, V = visa. */
    val documentCode: String,
    val issuingState: String,
    val documentNumber: String,
    val surname: String,
    val givenNames: String,
    val nationality: String,
    /** YYMMDD, tal cual (para el chip). */
    val birthRaw: String,
    val sex: String,
    /** YYMMDD, tal cual (para el chip). */
    val expiryRaw: String,
    val personalNumber: String,
) {
    enum class Format(val lines: Int, val length: Int) { TD1(3, 30), TD2(2, 36), TD3(2, 44) }

    val kind: DocKind get() = when (documentCode.firstOrNull()) {
        'P' -> DocKind.PASSPORT
        'V' -> DocKind.VISA
        else -> DocKind.ID_CARD
    }
    val birth: LocalDate? get() = Mrz.date(birthRaw, future = false)
    val expiry: LocalDate? get() = Mrz.date(expiryRaw, future = true)
}

object Mrz {
    private val weights = intArrayOf(7, 3, 1)

    fun checkDigit(s: String): Int = s.foldIndexed(0) { i, acc, c -> acc + value(c) * weights[i % 3] } % 10

    private fun value(c: Char) = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'Z' -> c - 'A' + 10
        else -> 0
    }

    private fun ok(field: String, check: Char) = check.isDigit() && checkDigit(field) == check - '0'

    /** Errores típicos del OCR en campos que solo llevan números. */
    private fun digits(s: String) = s.map {
        when (it) { 'O', 'Q', 'D', 'U' -> '0'; 'I', 'L', 'T' -> '1'; 'Z' -> '2'; 'S' -> '5'; 'G' -> '6'; 'B' -> '8'; else -> it }
    }.joinToString("")

    /** YYMMDD → fecha. Nacimiento: siglo pasado si el año aún no llegó. Vencimiento: 2000–2069. */
    fun date(raw: String, future: Boolean): LocalDate? = runCatching {
        val yy = raw.substring(0, 2).toInt(); val mm = raw.substring(2, 4).toInt(); val dd = raw.substring(4, 6).toInt()
        val thisYear = LocalDate.now().year % 100
        val year = if (future) (if (yy < 70) 2000 + yy else 1900 + yy) else (if (yy > thisYear) 1900 + yy else 2000 + yy)
        LocalDate.of(year, mm, dd)
    }.getOrNull()

    /** Limpia una línea leída por el OCR: mayúsculas, sin espacios, «/‹ como <. */
    fun clean(line: String): String = line.uppercase()
        .replace("«", "<<").replace("‹", "<").replace("〈", "<").replace("く", "<").replace(" ", "")
        .filter { it in 'A'..'Z' || it in '0'..'9' || it == '<' }

    /** Busca una MRZ válida en el texto reconocido (una línea por renglón). */
    fun find(text: String): MrzData? {
        val lines = text.lines().map(::clean).filter { it.length >= 10 && ('<' in it || it.length >= 26) }
        for (i in lines.indices) {
            for (f in listOf(MrzData.Format.TD3, MrzData.Format.TD2, MrzData.Format.TD1)) {
                if (i + f.lines > lines.size) continue
                val group = lines.subList(i, i + f.lines)
                // El OCR suele perder los <<< del final (se rellenan); no puede sobrar más de 3.
                // Las líneas con los dígitos de control tienen que estar casi completas; las del nombre, no.
                if (group.any { it.length > f.length + 3 }) continue
                if (if (f == MrzData.Format.TD1) group[0].length < 15 || group[1].length < 22 else group[1].length < f.length - 8) continue
                parse(group.map { fit(it, f.length) }, f)?.let { return it }
            }
        }
        return null
    }

    private fun fit(s: String, n: Int) = if (s.length >= n) s.substring(0, n) else s.padEnd(n, '<')

    fun parse(lines: List<String>, f: MrzData.Format): MrzData? = when (f) {
        MrzData.Format.TD3, MrzData.Format.TD2 -> parseTwoLines(lines[0], lines[1], f)
        MrzData.Format.TD1 -> parseTD1(lines[0], lines[1], lines[2])
    }

    private fun name(s: String): Pair<String, String> {
        val parts = s.trimEnd('<').split("<<", limit = 2)
        val surname = parts[0].replace('<', ' ').trim()
        val given = parts.getOrNull(1)?.replace('<', ' ')?.trim()?.replace(Regex(" +"), " ") ?: ""
        return surname to given
    }

    /** Número del documento: se prueba tal cual y, si no cuadra, corrigiendo letras que parecen números. */
    private fun number(field: String, check: Char): String? = when {
        ok(field, check) -> field
        ok(digits(field), check) -> digits(field)
        else -> null
    }

    private fun parseTwoLines(l1: String, l2: String, f: MrzData.Format): MrzData? {
        if (l1[0] !in "PVIAC") return null
        val num = number(l2.substring(0, 9), digits(l2.substring(9, 10))[0]) ?: return null
        val birth = digits(l2.substring(13, 19)); val bc = digits(l2.substring(19, 20))[0]
        val exp = digits(l2.substring(21, 27)); val ec = digits(l2.substring(27, 28))[0]
        if (!ok(birth, bc) || !ok(exp, ec)) return null
        val (sur, given) = name(l1.substring(5))
        val personal = if (f == MrzData.Format.TD3) l2.substring(28, 42).trimEnd('<') else l2.substring(28, 35).trimEnd('<')
        return MrzData(f, l1.substring(0, 2).trimEnd('<'), l1.substring(2, 5).trimEnd('<'), num.trimEnd('<'), sur, given,
            l2.substring(10, 13).trimEnd('<'), birth, sex(l2[20]), exp, personal.replace('<', ' ').trim())
    }

    private fun parseTD1(l1: String, l2: String, l3: String): MrzData? {
        if (l1[0] !in "IACV") return null
        var numField = l1.substring(5, 14); var numCheck = l1[14]
        val opt1 = l1.substring(15, 30)
        // Números de más de 9 caracteres: siguen en el dato opcional y el dígito de control va al final de esa parte.
        if (numCheck == '<') {
            val rest = opt1.substringBefore('<')
            if (rest.isNotEmpty()) { numField += rest.dropLast(1); numCheck = rest.last() }
        }
        val num = number(numField, digits(numCheck.toString())[0]) ?: return null
        val birth = digits(l2.substring(0, 6)); val bc = digits(l2.substring(6, 7))[0]
        val exp = digits(l2.substring(8, 14)); val ec = digits(l2.substring(14, 15))[0]
        if (!ok(birth, bc) || !ok(exp, ec)) return null
        val (sur, given) = name(l3)
        return MrzData(MrzData.Format.TD1, l1.substring(0, 2).trimEnd('<'), l1.substring(2, 5).trimEnd('<'), num.trimEnd('<'), sur, given,
            l2.substring(15, 18).trimEnd('<'), birth, sex(l2[7]), exp,
            (if (l1[14] == '<') "" else opt1).replace('<', ' ').trim())
    }

    private fun sex(c: Char) = when (c) { 'M' -> "M"; 'F' -> "F"; else -> "" }
}

/** Si no hay MRZ (licencias, cédulas antiguas…), adivina el tipo por las palabras del documento. */
fun guessKind(text: String): DocKind? {
    val t = text.uppercase()
    return when {
        "PASAPORTE" in t || "PASSPORT" in t || "PASSEPORT" in t -> DocKind.PASSPORT
        "LICENCIA" in t || "DRIVER" in t || "CONDUCIR" in t -> DocKind.LICENSE
        "VISA" in t -> DocKind.VISA
        "CÉDULA" in t || "CEDULA" in t || "IDENTIDAD" in t || "IDENTITY" in t || "IDENTIFICACI" in t -> DocKind.ID_CARD
        "RESIDENCIA" in t || "RESIDENCE" in t || "PERMANENT RESIDENT" in t -> DocKind.RESIDENCE
        else -> null
    }
}
