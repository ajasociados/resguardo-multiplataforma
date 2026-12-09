package rd.ajasociados.vigentedoc

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** Completar la ficha desde una tarjeta de Contactos. (En iPhone también se usa la app Salud; en Android no se usa Health Connect.) */
object ProfileImport {
    class Result {
        val filled = mutableListOf<String>()
        val contacts = mutableListOf<EmergencyContact>()
        val notes = mutableListOf<String>()
    }

    fun summary(r: Result): String {
        val parts = mutableListOf<String>()
        if (r.filled.isNotEmpty()) parts += T("Se completó: ", "Filled in: ") + r.filled.joinToString(", ") + "."
        if (r.contacts.isNotEmpty()) parts += TF("Contactos de emergencia añadidos desde tus familiares: {0}.",
            "Emergency contacts added from your relatives: {0}.", r.contacts.joinToString(", ") { it.name })
        parts += r.notes
        return if (parts.isEmpty()) T("Tus datos ya estaban al día.", "Your details were already up to date.") else parts.joinToString("\n\n")
    }

    fun digits(s: String) = s.filter { it.isDigit() }.takeLast(10)

    // ---------- Tarjeta de contacto ----------

    private class Row(val mime: String, val d1: String?, val d2: String?, val d3: String?, val d10: String?, val primary: Boolean)

    private fun rows(ctx: Context, uri: Uri, where: String?, args: Array<String>?): List<Row> =
        ctx.contentResolver.query(uri, arrayOf(ContactsContract.Data.MIMETYPE, "data1", "data2", "data3", "data10", ContactsContract.Data.IS_PRIMARY),
            where, args, null)?.use { c ->
            buildList { while (c.moveToNext()) add(Row(c.getString(0) ?: "", c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5) != 0)) }
        } ?: emptyList()

    private val profileData: Uri = Uri.withAppendedPath(ContactsContract.Profile.CONTENT_URI, ContactsContract.Contacts.Data.CONTENT_DIRECTORY)

    /** Datos de la tarjeta «Yo» del teléfono, si tiene algo más que el nombre y la foto. */
    fun profileHasDetails(ctx: Context): Boolean = runCatching {
        rows(ctx, profileData, null, null).any { it.mime != StructuredName.CONTENT_ITEM_TYPE && it.mime != ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE }
    }.getOrDefault(false)

    /** Id del contacto elegido en el selector (content://com.android.contacts/contacts/lookup/…). */
    fun contactId(ctx: Context, picked: Uri): Long? = runCatching {
        ctx.contentResolver.query(picked, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()

    /** Copia nombre, teléfono, correo, cumpleaños y dirección de la tarjeta (contactId null = tarjeta «Yo»).
     *  Con `relatives`, los familiares de la tarjeta que estén en tus contactos pasan a contactos de emergencia. */
    fun fillFromCard(ctx: Context, contactId: Long?, info: PersonalInfo, existing: List<EmergencyContact>, r: Result, relatives: Boolean): PersonalInfo {
        val data = runCatching {
            if (contactId == null) rows(ctx, profileData, null, null)
            else rows(ctx, ContactsContract.Data.CONTENT_URI, "${ContactsContract.Data.CONTACT_ID} = ?", arrayOf(contactId.toString()))
        }.getOrElse { r.notes += T("No pude leer la tarjeta. Revisa que Resguardo tenga permiso de Contactos.", "I couldn't read the card. Check that Resguardo has Contacts permission."); return info }
        var i = info
        fun set(v: String?, label: String, get: (PersonalInfo) -> String, put: (PersonalInfo, String) -> PersonalInfo) {
            val t = v?.trim().orEmpty()
            if (t.isNotEmpty() && get(i) != t) { i = put(i, t); r.filled += label }
        }
        fun of(mime: String) = data.filter { it.mime == mime }

        set(of(StructuredName.CONTENT_ITEM_TYPE).firstOrNull()?.d1, T("nombre", "name"), { it.fullName }) { p, v -> p.copy(fullName = v) }
        val phones = of(Phone.CONTENT_ITEM_TYPE)
        val phone = phones.firstOrNull { it.d2 == Phone.TYPE_MOBILE.toString() } ?: phones.firstOrNull { it.primary } ?: phones.firstOrNull()
        set(phone?.d1, T("teléfono", "phone"), { it.phone }) { p, v -> p.copy(phone = v) }
        val emails = of(Email.CONTENT_ITEM_TYPE)
        set((emails.firstOrNull { it.primary } ?: emails.firstOrNull())?.d1, T("correo", "email"), { it.email }) { p, v -> p.copy(email = v) }
        of(Event.CONTENT_ITEM_TYPE).firstOrNull { it.d2 == Event.TYPE_BIRTHDAY.toString() }?.d1?.let(::birthday)?.let { b ->
            if (i.birthDate != b) { i = i.copy(birthDate = b); r.filled += T("fecha de nacimiento", "date of birth") }
        }
        of(StructuredPostal.CONTENT_ITEM_TYPE).firstOrNull()?.let { a ->
            set(a.d1?.replace("\n", ", "), T("dirección", "address"), { it.address }) { p, v -> p.copy(address = v) }
            if (i.nationality.isBlank()) set(a.d10, T("país", "country"), { it.nationality }) { p, v -> p.copy(nationality = v) }
        }
        if (relatives) r.contacts += relativesOf(ctx, of(Relation.CONTENT_ITEM_TYPE), existing)
        return i
    }

    /** «1980-05-12», «19800512» o «1980-05-12T00:00:00Z». Sin año («--05-12») no sirve como fecha de nacimiento. */
    private fun birthday(s: String): Long? {
        val t = s.trim()
        Regex("""^(\d{4})-?(\d{2})-?(\d{2})""").find(t)?.let { m ->
            val (y, mo, d) = m.destructured
            return runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).toMs() }.getOrNull()
        }
        return null
    }

    /** Busca en Contactos el teléfono de cada familiar de la tarjeta. */
    private fun relativesOf(ctx: Context, relations: List<Row>, existing: List<EmergencyContact>): List<EmergencyContact> {
        val out = mutableListOf<EmergencyContact>()
        for (rel in relations) {
            val name = rel.d1?.trim().orEmpty()
            if (name.isEmpty()) continue
            val match = runCatching {
                ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE),
                    "${Phone.DISPLAY_NAME} LIKE ?", arrayOf(name), "${Phone.IS_SUPER_PRIMARY} DESC")?.use { c ->
                    var best: Pair<String, String>? = null
                    while (c.moveToNext()) {
                        val p = c.getString(0).orEmpty() to c.getString(1).orEmpty()
                        if (best == null || c.getInt(2) == Phone.TYPE_MOBILE) best = p
                        if (c.getInt(2) == Phone.TYPE_MOBILE) break
                    }
                    best
                }
            }.getOrNull() ?: continue
            val (full, phone) = match
            if (phone.isBlank() || (existing + out).any { digits(it.phone) == digits(phone) }) continue
            out += EmergencyContact(name = full.ifBlank { name }, phone = phone, relation = relationLabel(rel.d2?.toIntOrNull(), rel.d3))
        }
        return out
    }

    private fun relationLabel(type: Int?, custom: String?): String = when (type) {
        Relation.TYPE_MOTHER -> T("Madre", "Mother"); Relation.TYPE_FATHER -> T("Padre", "Father")
        Relation.TYPE_SPOUSE -> T("Cónyuge", "Spouse"); Relation.TYPE_PARTNER, Relation.TYPE_DOMESTIC_PARTNER -> T("Pareja", "Partner")
        Relation.TYPE_CHILD -> T("Hijo/a", "Child"); Relation.TYPE_BROTHER -> T("Hermano", "Brother"); Relation.TYPE_SISTER -> T("Hermana", "Sister")
        Relation.TYPE_PARENT -> T("Padre/madre", "Parent"); Relation.TYPE_FRIEND -> T("Amigo/a", "Friend")
        Relation.TYPE_RELATIVE -> T("Familiar", "Relative"); Relation.TYPE_ASSISTANT -> T("Asistente", "Assistant")
        Relation.TYPE_MANAGER -> T("Jefe/a", "Manager"); Relation.TYPE_REFERRED_BY -> T("Referido por", "Referred by")
        else -> custom.orEmpty()
    }

    // ---------- Automático ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("vigentedoc", Context.MODE_PRIVATE)
    fun autoEnabled(ctx: Context) = prefs(ctx).getBoolean("autofill.auto", true)
    fun setAutoEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("autofill.auto", on).apply()
    fun rememberCard(ctx: Context, id: Long) = prefs(ctx).edit().putLong("card.id", id).apply()
    private fun cardId(ctx: Context) = prefs(ctx).getLong("card.id", -1L).takeIf { it > 0 }

    /** Números que ya se añadieron solos alguna vez: si el usuario los borra, no vuelven. */
    private fun autoAdded(ctx: Context) = prefs(ctx).getStringSet("auto.added", emptySet()).orEmpty()
    private fun rememberAutoAdded(ctx: Context, phones: List<String>) {
        if (phones.isNotEmpty()) prefs(ctx).edit().putStringSet("auto.added", autoAdded(ctx) + phones.map { digits(it) }).apply()
    }

    private val family: List<Pair<List<String>, () -> String>> = listOf(
        listOf("mama", "mami", "madre", "mom", "mommy", "mother", "mum") to { T("Madre", "Mother") },
        listOf("papa", "papi", "padre", "dad", "daddy", "father") to { T("Padre", "Father") },
        listOf("esposa", "esposo", "wife", "husband", "conyuge") to { T("Cónyuge", "Spouse") },
        listOf("pareja", "novia", "novio", "amor", "partner") to { T("Pareja", "Partner") },
        listOf("hijo", "hija", "son", "daughter") to { T("Hijo/a", "Child") },
        listOf("hermano", "brother") to { T("Hermano", "Brother") },
        listOf("hermana", "sister") to { T("Hermana", "Sister") },
        listOf("abuela", "abuelo", "abu", "grandma", "grandpa", "tia", "tio", "aunt", "uncle", "prima", "primo", "cousin") to { T("Familiar", "Relative") },
        listOf("emergencia", "emergencias", "emergency", "ice") to { "" },
    )

    private fun relationOf(name: String): String? {
        val words = ContactBook.fold(name).split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        return family.firstOrNull { (keys, _) -> words.any { it in keys } }?.second?.invoke()
    }

    /** Los que se llaman como un familiar (Mamá, Papá, Mi esposa…) y, si hay menos de 5, tus favoritos del teléfono. */
    fun suggestedContacts(ctx: Context, existing: List<EmergencyContact>): List<EmergencyContact> {
        if (!ContactBook.canRead(ctx)) return emptyList()
        val skip = autoAdded(ctx) + existing.map { digits(it.phone) }
        val mobile = runCatching { Phone.getTypeLabel(ctx.resources, Phone.TYPE_MOBILE, null).toString() }.getOrDefault("")
        val best = ContactBook.phones(ctx).groupBy { it.contactId }.mapValues { (_, ps) -> ps.firstOrNull { it.label == mobile } ?: ps.first() }
        val out = mutableListOf<EmergencyContact>()
        fun take(e: PhoneEntry, relation: String) {
            val d = digits(e.phone)
            if (d.length < 7 || d in skip || out.any { digits(it.phone) == d }) return
            out += EmergencyContact(name = e.name, phone = e.phone, relation = relation)
        }
        best.values.forEach { e -> relationOf(e.name)?.let { take(e, it) } }
        if (existing.size + out.size < 5) {
            val starred = runCatching {
                ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID),
                    "${ContactsContract.Contacts.STARRED} = 1", null, null)?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
            }.getOrNull().orEmpty()
            for (id in starred) { if (existing.size + out.size >= 5) break; best[id]?.let { take(it, "") } }
        }
        return out
    }

    /** Al abrir Mi ficha (tú): vuelve a leer tu tarjeta, añade familiares y favoritos como contactos de emergencia
     *  Sin preguntar nada. */
    suspend fun autoFill(ctx: Context, info: PersonalInfo, existing: List<EmergencyContact>): Pair<PersonalInfo, Result> {
        val r = Result()
        var i = info
        val id = cardId(ctx)
        if (ContactBook.canRead(ctx) && (id != null || profileHasDetails(ctx)))
            i = fillFromCard(ctx, if (profileHasDetails(ctx)) null else id, i, existing, r, relatives = true)
        r.notes.clear()
        val gone = autoAdded(ctx)
        r.contacts.removeAll { digits(it.phone) in gone }
        r.contacts += suggestedContacts(ctx, existing + r.contacts)
        rememberAutoAdded(ctx, r.contacts.map { it.phone })
        return i to r
    }
}
