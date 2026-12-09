package rd.ajasociados.vigentedoc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Ficha, contactos y documentos del usuario y de cada familiar. Todo vive en la carpeta privada de la app (no se copia a respaldos).
 * `info`, `contacts` y `profileDocuments` son los del perfil elegido en las pestañas (`current`: null = el usuario).
 */
class DocStore(private val ctx: Context) {
    val context: Context get() = ctx
    val folder = File(ctx.filesDir, "docs").apply { mkdirs() }
    private val dataFile = File(folder, "datos.json")
    var myInfo by mutableStateOf(PersonalInfo())
    val myContacts = mutableStateListOf<EmergencyContact>()
    val members = mutableStateListOf<Member>()
    val documents = mutableStateListOf<PersonalDocument>()

    private var currentId by mutableStateOf(Notifier.prefs(ctx).getString("profile.current", null))
    /** Perfil elegido: null = el usuario. */
    var current: String?
        get() = currentId?.takeIf { id -> members.any { it.id == id } }
        set(v) { currentId = v; Notifier.prefs(ctx).edit().putString("profile.current", v).apply() }

    /** Perfil recibido con contraseña, esperando que la escriban. */
    var pendingImport by mutableStateOf<ByteArray?>(null)
    var importMessage by mutableStateOf<String?>(null)
    var importing by mutableStateOf(false)
    /** Copia de seguridad elegida (cifrada, en la caché), esperando la contraseña. */
    var pendingBackup by mutableStateOf<File?>(null)

    init { load(); scheduleExpiry() }

    val currentMember get() = current?.let { id -> members.firstOrNull { it.id == id } }
    val isMe get() = currentMember == null
    val myShortName get() = myInfo.fullName.trim().split(" ").firstOrNull { it.isNotBlank() } ?: T("Yo", "Me")
    val currentShortName get() = currentMember?.shortName ?: myShortName

    fun ownerName(owner: String?) = owner?.let { o -> members.firstOrNull { it.id == o }?.shortName }

    var info: PersonalInfo
        get() = currentMember?.info ?: myInfo
        set(v) = setInfo(current, v)

    fun setInfo(profile: String?, v: PersonalInfo) {
        val i = members.indexOfFirst { it.id == profile }
        if (profile != null && i >= 0) members[i] = members[i].copy(info = v) else if (profile == null) myInfo = v
    }

    val contacts: List<EmergencyContact> get() = currentMember?.contacts ?: myContacts

    /** Documentos del perfil elegido. Los que no tienen dueño conocido salen en el perfil del usuario. */
    val profileDocuments: List<PersonalDocument>
        get() {
            val c = current
            val ids = members.map { it.id }.toSet()
            return documents.filter { d -> if (c == null) d.owner == null || d.owner !in ids else d.owner == c }
        }

    val attentionCount get() = documents.count { it.status.needsAttention }

    fun documentsIn(c: DocCategory) = profileDocuments.filter { it.kind.category == c }.sortedBy { it.displayTitle.lowercase(Lang.locale) }

    /** Documentos de una persona (null = el usuario, incluyendo los sin dueño conocido), ordenados por categoría y título. */
    fun documentsOf(owner: String?): List<PersonalDocument> {
        val ids = members.map { it.id }.toSet()
        return sortDocumentsForOwner(documents, owner, ids)
    }

    fun fullNameOf(owner: String?): String {
        if (owner != null) members.firstOrNull { it.id == owner }?.let { return it.name }
        return myInfo.fullName.ifBlank { myShortName }
    }

    fun newDocument(kind: DocKind = DocKind.ID_CARD, owner: String? = current) = PersonalDocument(kind = kind, owner = owner)

    // ---------- Familia ----------

    fun addMember(m: Member) { members += m; current = m.id; save() }

    fun updateMember(m: Member) { val i = members.indexOfFirst { it.id == m.id }; if (i >= 0) members[i] = m; save() }

    /** Borra al familiar con sus documentos y archivos. */
    fun deleteMember(m: Member) {
        documents.filter { it.owner == m.id }.forEach { d -> d.files.forEach { file(it).delete() } }
        documents.removeAll { it.owner == m.id }
        members.removeAll { it.id == m.id }
        if (currentId == m.id) current = null
        save()
    }

    // ---------- Guardar y leer ----------

    private fun Long?.orNull(): Any = this ?: JSONObject.NULL
    private fun JSONObject.optLongOrNull(k: String): Long? = if (!has(k) || isNull(k)) null else getLong(k)
    private fun JSONObject.optStringOrNull(k: String): String? = if (!has(k) || isNull(k)) null else getString(k).ifBlank { null }

    private fun infoJson(i: PersonalInfo) = JSONObject().put("fullName", i.fullName).put("idNumber", i.idNumber).put("nationality", i.nationality)
        .put("birthDate", i.birthDate.orNull()).put("phone", i.phone).put("email", i.email).put("address", i.address)
        .put("sex", i.sex).put("height", i.height).put("weight", i.weight)
        .put("bloodType", i.bloodType).put("allergies", i.allergies).put("medications", i.medications)
        .put("conditions", i.conditions).put("notes", i.notes)

    private fun infoFrom(o: JSONObject) = PersonalInfo(fullName = o.optString("fullName"), idNumber = o.optString("idNumber"),
        nationality = o.optString("nationality"), birthDate = o.optLongOrNull("birthDate"), phone = o.optString("phone"), email = o.optString("email"),
        address = o.optString("address"), sex = o.optString("sex"), height = o.optString("height"), weight = o.optString("weight"),
        bloodType = o.optString("bloodType"), allergies = o.optString("allergies"), medications = o.optString("medications"),
        conditions = o.optString("conditions"), notes = o.optString("notes"))

    private fun contactsJson(list: List<EmergencyContact>) =
        JSONArray().apply { list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone).put("relation", it.relation)) } }

    private fun contactsFrom(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { k ->
        a!!.getJSONObject(k).let { EmergencyContact(it.optString("id").ifBlank { UUID.randomUUID().toString() }, it.optString("name"), it.optString("phone"), it.optString("relation")) }
    }

    fun save() {
        val j = JSONObject()
            .put("info", infoJson(myInfo))
            .put("contacts", contactsJson(myContacts))
            .put("members", JSONArray().apply {
                members.forEach { m ->
                    put(JSONObject().put("id", m.id).put("name", m.name).put("relation", m.relation).put("info", infoJson(m.info))
                        .put("contacts", contactsJson(m.contacts)).put("origin", m.origin ?: JSONObject.NULL))
                }
            })
            .put("documents", JSONArray().apply {
                documents.forEach { d ->
                    put(JSONObject().put("id", d.id).put("kind", d.kind.id).put("title", d.title).put("number", d.number).put("issuer", d.issuer)
                        .put("issued", d.issued.orNull()).put("expiry", d.expiry.orNull()).put("notes", d.notes)
                        .put("files", JSONArray(d.files)).put("created", d.created).put("owner", d.owner ?: JSONObject.NULL)
                        .put("holder", d.holder?.toJson() ?: JSONObject.NULL))
                }
            })
        val tmp = File(folder, "datos.tmp")
        tmp.writeText(j.toString())
        tmp.renameTo(dataFile)
        scheduleExpiry()
    }

    /** Avisos de todos los perfiles; los de un familiar llevan su nombre: «Pasaporte (María)». */
    private fun scheduleExpiry() {
        val items = documents.mapNotNull { d ->
            d.expiry?.let { Notifier.ExpiryItem(d.id, d.displayTitle + (ownerName(d.owner)?.let { n -> " ($n)" } ?: ""), it, d.kind.renewTip) }
        }
        runCatching { Notifier.documentsChanged(ctx, items) }
    }

    private fun load() {
        val j = runCatching { JSONObject(dataFile.readText()) }.getOrNull() ?: return
        j.optJSONObject("info")?.let { myInfo = infoFrom(it) }
        myContacts += contactsFrom(j.optJSONArray("contacts"))
        j.optJSONArray("members")?.let { a ->
            for (k in 0 until a.length()) a.getJSONObject(k).let { o ->
                members += Member(o.optString("id").ifBlank { UUID.randomUUID().toString() }, o.optString("name"), o.optString("relation"),
                    o.optJSONObject("info")?.let { infoFrom(it) } ?: PersonalInfo(), contactsFrom(o.optJSONArray("contacts")), o.optStringOrNull("origin"))
            }
        }
        j.optJSONArray("documents")?.let { a ->
            for (k in 0 until a.length()) a.getJSONObject(k).let { o ->
                val f = o.optJSONArray("files") ?: JSONArray()
                documents += PersonalDocument(o.optString("id"), DocKind.from(o.optString("kind")), o.optString("title"), o.optString("number"),
                    o.optString("issuer"), o.optLongOrNull("issued"), o.optLongOrNull("expiry"), o.optString("notes"),
                    (0 until f.length()).map { f.getString(it) }, o.optLong("created", System.currentTimeMillis()), o.optStringOrNull("owner"),
                    Holder.from(o.optJSONObject("holder")))
            }
        }
    }

    // ---------- Archivos ----------

    /** Copia el archivo elegido a la carpeta privada y devuelve su nombre. Las fotos grandes se reducen. */
    fun importFile(uri: Uri, pdf: Boolean = false): String? = runCatching {
        val type = ctx.contentResolver.getType(uri) ?: ""
        val isPdf = pdf || type.contains("pdf")
        val name = "${UUID.randomUUID()}.${if (isPdf) "pdf" else "jpg"}"
        val dest = File(folder, name)
        if (isPdf) {
            ctx.contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
        } else {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3000) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            if (bmp != null) FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) } else dest.writeBytes(bytes)
        }
        name
    }.getOrNull()

    /** Guarda bytes recibidos (p. ej. de un perfil) con un nombre nuevo. */
    fun addFile(data: ByteArray, ext: String): String {
        val name = "${UUID.randomUUID()}.${ext.lowercase().ifBlank { "jpg" }}"
        File(folder, name).writeBytes(data)
        return name
    }

    fun file(name: String) = File(folder, name)

    fun upsert(d: PersonalDocument) {
        val i = documents.indexOfFirst { it.id == d.id }
        if (i >= 0) {
            (documents[i].files - d.files.toSet()).forEach { file(it).delete() }   // archivos quitados en el editor
            documents[i] = d
        } else documents += d
        save()
    }

    fun delete(d: PersonalDocument, persist: Boolean = true) {
        d.files.forEach { file(it).delete() }; documents.removeAll { it.id == d.id }; if (persist) save()
    }

    /** Archivos añadidos en un editor que se canceló. */
    fun discardFiles(names: List<String>) {
        val used = documents.flatMap { it.files }.toSet()
        names.filter { it !in used }.forEach { file(it).delete() }
    }

    // ---------- Contactos de emergencia (del perfil elegido) ----------

    fun upsert(c: EmergencyContact) {
        val m = currentMember
        if (m != null) {
            val list = m.contacts.toMutableList(); val i = list.indexOfFirst { it.id == c.id }
            if (i >= 0) list[i] = c else list += c
            updateMember(m.copy(contacts = list))
        } else {
            val i = myContacts.indexOfFirst { it.id == c.id }; if (i >= 0) myContacts[i] = c else myContacts += c; save()
        }
    }

    fun delete(c: EmergencyContact) {
        val m = currentMember
        if (m != null) updateMember(m.copy(contacts = m.contacts.filter { it.id != c.id }))
        else { myContacts.removeAll { it.id == c.id }; save() }
    }
}
