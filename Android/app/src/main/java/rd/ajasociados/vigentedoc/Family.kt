package rd.ajasociados.vigentedoc

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

// Perfiles de la familia: una pestaña por persona (tú, tu esposa, tus hijos…), cada una con su ficha y sus documentos.
// Un perfil se puede enviar como archivo .resguardo (mismo formato que la app de Apple); quien lo abre en Resguardo lo recibe como una pestaña más.

// ---------- Pestañas ----------

/** Fila de pestañas con los perfiles. Con `all` se muestra además «Todos» (para Vigencia). */
@Composable
fun ProfileBar(store: DocStore, all: Boolean? = null, onAll: (Boolean) -> Unit = {}) {
    var editing by remember { mutableStateOf<Member?>(null) }
    var sharing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Member?>(null) }
    var menu by remember { mutableStateOf(false) }
    val showAll = all == true
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) store.receiveUri(uri)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (all != null) FilterChip(showAll, { onAll(true) }, label = { Text(T("Todos", "Everyone")) }, leadingIcon = { Icon(Icons.Filled.Groups, null, Modifier.size(18.dp)) })
            FilterChip(!showAll && store.isMe, { onAll(false); store.current = null }, label = { Text(store.myShortName, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Filled.AccountCircle, null, Modifier.size(18.dp)) })
            store.members.forEach { m ->
                FilterChip(!showAll && store.current == m.id, { onAll(false); store.current = m.id },
                    label = { Text(m.shortName + if (m.relation.isBlank()) "" else " · ${m.relation}", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Filled.Person, null, Modifier.size(18.dp)) })
            }
            AssistChip({ editing = Member() }, label = { Text(T("Familiar", "Family")) }, leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)))
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, T("Opciones del perfil", "Profile options"), tint = MaterialTheme.colorScheme.primary) }
            DropdownMenu(menu, { menu = false }) {
                if (!showAll) {
                    DropdownMenuItem(text = { Text(TF("Enviar el perfil de {0}…", "Send {0}'s profile…", store.currentShortName)) },
                        leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { menu = false; sharing = true })
                    store.currentMember?.let { m ->
                        DropdownMenuItem(text = { Text(T("Cambiar nombre o parentesco", "Change name or relation")) }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                            onClick = { menu = false; editing = m })
                        DropdownMenuItem(text = { Text(TF("Borrar a {0}", "Delete {0}", m.shortName)) }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                            onClick = { menu = false; deleting = m })
                    }
                    HorizontalDivider()
                }
                DropdownMenuItem(text = { Text(T("Añadir familiar", "Add family member")) }, leadingIcon = { Icon(Icons.Filled.PersonAdd, null) },
                    onClick = { menu = false; editing = Member() })
                DropdownMenuItem(text = { Text(T("Abrir un perfil recibido…", "Open a received profile…")) }, leadingIcon = { Icon(Icons.Filled.Download, null) },
                    onClick = { menu = false; AppLock.pickerOpen(); open.launch(arrayOf("*/*")) })
            }
        }
    }
    editing?.let { m -> MemberEditor(store, m) { editing = null } }
    if (sharing) ProfileShareDialog(store) { sharing = false }
    deleting?.let { m ->
        Confirm(TF("¿Borrar el perfil de {0}?", "Delete {0}'s profile?", m.shortName),
            T("Se borran también su ficha, sus contactos y todos sus documentos.", "Their details, contacts and all their documents are deleted too."),
            onYes = { store.deleteMember(m) }, onDismiss = { deleting = null })
    }
}

// ---------- Añadir o cambiar un familiar ----------

@Composable
fun MemberEditor(store: DocStore, original: Member, onClose: () -> Unit) {
    var m by remember { mutableStateOf(original) }
    var relMenu by remember { mutableStateOf(false) }
    val isNew = store.members.none { it.id == m.id }
    FullDialog(if (isNew) T("Nuevo familiar", "New family member") else m.shortName, onClose, {
        val name = m.name.trim()
        var saved = m.copy(name = name)
        if (saved.info.fullName.isBlank()) saved = saved.copy(info = saved.info.copy(fullName = name))
        if (isNew) store.addMember(saved) else store.updateMember(saved)
        onClose()
    }, saveEnabled = m.name.isNotBlank()) {
        Field(m.name, T("Nombre completo", "Full name")) { m = m.copy(name = it) }
        Box {
            OutlinedButton(onClick = { relMenu = true }, Modifier.fillMaxWidth()) {
                Text(T("Parentesco", "Relation") + ": " + m.relation.ifBlank { T("sin indicar", "not set") }, Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(relMenu, { relMenu = false }) {
                DropdownMenuItem(text = { Text(T("Sin indicar", "Not set")) }, onClick = { m = m.copy(relation = ""); relMenu = false })
                Member.relations.forEach { r -> DropdownMenuItem(text = { Text(r) }, onClick = { m = m.copy(relation = r); relMenu = false }) }
            }
        }
        Text(T("Tendrá su propia pestaña con su ficha, sus contactos de emergencia y sus documentos, con los mismos avisos de vencimiento.",
            "They get their own tab with their details, emergency contacts and documents, with the same expiry reminders."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------- Enviar un perfil ----------

@Composable
private fun ProfileShareDialog(store: DocStore, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var withDocs by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val name = store.currentShortName
    FullDialog(TF("Perfil de {0}", "{0}'s profile", name), onClose, null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(TF("Incluir los documentos ({0})", "Include the documents ({0})", store.profileDocuments.size), Modifier.weight(1f)); Switch(withDocs, { withDocs = it })
        }
        Text(T("Se envía la ficha, los contactos de emergencia y, si lo eliges, los documentos con sus fotos y PDF. Quien lo abra en Resguardo lo recibe como una pestaña nueva; si se lo vuelves a enviar, se actualiza.",
            "The details, emergency contacts and, if you choose, the documents with their photos and PDFs are sent. Whoever opens it in Resguardo gets it as a new tab; if you send it again, it's updated."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SectionLabel(T("Proteger con contraseña", "Protect with a password"))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(T("Contraseña (opcional)", "Password (optional)")) },
            visualTransformation = PasswordVisualTransformation())
        Text(T("Recomendado: el archivo lleva datos personales. Dile la contraseña por otra vía (en persona o por llamada).",
            "Recommended: the file holds personal data. Tell them the password another way (in person or by phone)."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = {
            working = true; failed = false
            val c = ProfilePackage.content(ctx, store, withDocs)
            scope.launch {
                val f = withContext(Dispatchers.Default) { runCatching { ProfilePackage.write(ctx, c, password) }.getOrNull() }
                working = false
                if (f == null) { failed = true; return@launch }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, TF("Perfil de {0} (Resguardo)", "{0}'s profile (Resguardo)", name))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                AppLock.pickerOpen()
                runCatching { ctx.startActivity(Intent.createChooser(send, TF("Enviar el perfil de {0}", "Send {0}'s profile", name))) }
            }
        }, Modifier.fillMaxWidth(), enabled = !working) {
            if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Share, null)
            Spacer(Modifier.width(8.dp)); Text(TF("Enviar el perfil de {0}", "Send {0}'s profile", name))
        }
        if (failed) Text(T("No se pudo crear el archivo.", "Couldn't create the file."), color = Validity.EXPIRED.color)
    }
}

// ---------- Archivo .resguardo (JSON compatible con la app de Apple) ----------

object ProfilePackage {
    /** Las fechas de Apple son segundos desde el 1 de enero de 2001. */
    const val APPLE_EPOCH = 978307200L

    class ImportError(val kind: Kind) : Exception() { enum class Kind { NOT_PROFILE, NEEDS_PASSWORD, WRONG_PASSWORD, UNSUPPORTED } }

    /** Identificador fijo del perfil del usuario en este teléfono (para que quien lo reciba lo actualice). */
    fun myProfileID(ctx: Context): String {
        val p = Notifier.prefs(ctx)
        p.getString("profile.myID", null)?.let { return it }
        return UUID.randomUUID().toString().uppercase().also { p.edit().putString("profile.myID", it).apply() }
    }

    fun uuid(s: String?) = (runCatching { UUID.fromString(s) }.getOrNull() ?: UUID.randomUUID()).toString().uppercase()

    /** Día guardado (medianoche UTC) → fecha de Apple al mediodía local, para que el día no cambie con la zona horaria. */
    private fun dayToApple(ms: Long) = (dayOf(ms).atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond() - APPLE_EPOCH).toDouble()
    private fun appleToDay(s: Double) = Instant.ofEpochMilli(((s + APPLE_EPOCH) * 1000).toLong()).atZone(ZoneId.systemDefault()).toLocalDate().toMs()
    fun JSONObject.appleDay(k: String): Long? = if (!has(k) || isNull(k)) null else runCatching { appleToDay(getDouble(k)) }.getOrNull()

    fun infoJson(i: PersonalInfo) = JSONObject().put("fullName", i.fullName).put("idNumber", i.idNumber).put("nationality", i.nationality)
        .apply { i.birthDate?.let { put("birthDate", dayToApple(it)) } }
        .put("phone", i.phone).put("email", i.email).put("address", i.address).put("sex", i.sex).put("height", i.height).put("weight", i.weight)
        .put("bloodType", i.bloodType).put("allergies", i.allergies).put("medications", i.medications).put("conditions", i.conditions).put("notes", i.notes)

    fun infoFrom(o: JSONObject?) = if (o == null) PersonalInfo() else PersonalInfo(fullName = o.optString("fullName"), idNumber = o.optString("idNumber"),
        nationality = o.optString("nationality"), birthDate = o.appleDay("birthDate"), phone = o.optString("phone"), email = o.optString("email"),
        address = o.optString("address"), sex = o.optString("sex"), height = o.optString("height"), weight = o.optString("weight"),
        bloodType = o.optString("bloodType"), allergies = o.optString("allergies"), medications = o.optString("medications"),
        conditions = o.optString("conditions"), notes = o.optString("notes"))

    /** Contenido del perfil elegido (se arma en el hilo principal; leer los archivos y cifrar va aparte). */
    fun content(ctx: Context, store: DocStore, includeDocuments: Boolean): Pair<JSONObject, Map<String, File>> {
        val m = store.currentMember
        val list = if (includeDocuments) store.profileDocuments else emptyList()
        val c = JSONObject()
            .put("profileID", m?.let { uuid(it.origin ?: it.id) } ?: myProfileID(ctx))
            .put("name", m?.name ?: store.myInfo.fullName)
            .put("relation", m?.relation ?: "")
            .put("info", infoJson(store.info))
            .put("contacts", contactsJson(store.contacts))
            .put("documents", JSONArray().apply {
                list.forEach { put(docJson(it)) }
            })
        return c to list.flatMap { it.files }.associateWith { store.file(it) }
    }

    /** Documento en el formato de Apple (sin dueño). */
    fun docJson(d: PersonalDocument): JSONObject = JSONObject().put("id", uuid(d.id)).put("kind", d.kind.id).put("title", d.title).put("number", d.number).put("issuer", d.issuer)
        .apply { d.issued?.let { put("issued", dayToApple(it)) }; d.expiry?.let { put("expiry", dayToApple(it)) } }
        .put("notes", d.notes).put("files", JSONArray(d.files)).put("created", d.created / 1000.0 - APPLE_EPOCH)
        .apply { d.holder?.let { put("holder", it.toJson()) } }

    fun docFrom(o: JSONObject): PersonalDocument {
        val f = o.optJSONArray("files") ?: JSONArray()
        return PersonalDocument(id = o.optString("id").ifBlank { UUID.randomUUID().toString() }, kind = DocKind.from(o.optString("kind")),
            title = o.optString("title"), number = o.optString("number"), issuer = o.optString("issuer"), issued = o.appleDay("issued"),
            expiry = o.appleDay("expiry"), notes = o.optString("notes"), files = (0 until f.length()).map { f.getString(it) },
            created = if (o.has("created")) ((o.optDouble("created") + APPLE_EPOCH) * 1000).toLong() else System.currentTimeMillis(),
            holder = Holder.from(o.optJSONObject("holder")))
    }

    fun contactsJson(list: List<EmergencyContact>) = JSONArray().apply { list.forEach { put(JSONObject().put("id", uuid(it.id)).put("name", it.name).put("phone", it.phone).put("relation", it.relation)) } }

    fun contactsFrom(ca: JSONArray?) = if (ca == null) emptyList() else (0 until ca.length()).map { k ->
        ca.getJSONObject(k).let { EmergencyContact(it.optString("id").ifBlank { UUID.randomUUID().toString() }, it.optString("name"), it.optString("phone"), it.optString("relation")) }
    }

    /** Escribe el archivo .resguardo en la carpeta para compartir (cifrado si hay contraseña). */
    fun write(ctx: Context, c: Pair<JSONObject, Map<String, File>>, password: String): File {
        val (content, files) = c
        val enc = Base64.getEncoder()
        content.put("files", JSONObject().apply { files.forEach { (name, f) -> if (f.exists()) put(name, enc.encodeToString(f.readBytes())) } })
        val env = JSONObject().put("format", "resguardo-perfil").put("version", 1)
        if (password.isEmpty()) env.put("content", content)
        else {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = chacha() ?: throw ImportError(ImportError.Kind.UNSUPPORTED)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key(password, salt), "ChaCha20"), IvParameterSpec(nonce))
            env.put("salt", enc.encodeToString(salt)).put("sealed", enc.encodeToString(nonce + cipher.doFinal(content.toString().toByteArray())))
        }
        val name = content.optString("name").ifBlank { T("Perfil", "Profile") }.replace(Regex("[/\\\\:?*\"<>|]"), "-")
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        return File(dir, "$name.resguardo").apply { writeText(env.toString()) }
    }

    private fun envelope(data: ByteArray) = runCatching { JSONObject(String(data)) }.getOrNull()?.takeIf { it.optString("format") == "resguardo-perfil" }

    fun isProfile(data: ByteArray) = envelope(data) != null
    fun isLocked(data: ByteArray) = envelope(data)?.has("sealed") == true

    /** Abre el archivo; devuelve el contenido o lanza ImportError. Con contraseña tarda un poco: llamarlo fuera del hilo principal. */
    fun open(data: ByteArray, password: String): JSONObject {
        val env = envelope(data) ?: throw ImportError(ImportError.Kind.NOT_PROFILE)
        env.optJSONObject("content")?.let { return it }
        val dec = Base64.getDecoder()
        val sealed = runCatching { dec.decode(env.getString("sealed")) }.getOrNull()
        val salt = runCatching { dec.decode(env.getString("salt")) }.getOrNull()
        if (sealed == null || salt == null || sealed.size < 28) throw ImportError(ImportError.Kind.NOT_PROFILE)
        if (password.isEmpty()) throw ImportError(ImportError.Kind.NEEDS_PASSWORD)
        val cipher = chacha() ?: throw ImportError(ImportError.Kind.UNSUPPORTED)
        val raw = runCatching {
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key(password, salt), "ChaCha20"), IvParameterSpec(sealed.copyOfRange(0, 12)))
            cipher.doFinal(sealed, 12, sealed.size - 12)
        }.getOrNull() ?: throw ImportError(ImportError.Kind.WRONG_PASSWORD)
        return runCatching { JSONObject(String(raw)) }.getOrNull() ?: throw ImportError(ImportError.Kind.WRONG_PASSWORD)
    }

    /** ChaCha20-Poly1305 (Android 9 o más reciente). */
    private fun chacha(): Cipher? = listOf("ChaCha20-Poly1305", "ChaCha20/Poly1305/NoPadding").firstNotNullOfOrNull { runCatching { Cipher.getInstance(it) }.getOrNull() }

    /** Igual que en Apple: SHA-256(sal + contraseña) y luego 200 000 vueltas de SHA-256(h + sal). */
    private fun key(password: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        var h = md.digest(salt + password.toByteArray())
        repeat(200_000) { md.update(h); md.update(salt); h = md.digest() }
        return h
    }

    /** Pasa el contenido recibido a datos de la app. */
    fun parse(c: JSONObject): Received {
        val dec = Base64.getDecoder()
        val files = c.optJSONObject("files")
        val docs = c.optJSONArray("documents") ?: JSONArray()
        val list = (0 until docs.length()).map { k ->
            val doc = docFrom(docs.getJSONObject(k))
            val names = doc.files
            ReceivedDoc(doc.copy(files = emptyList()),
                names.mapNotNull { n -> files?.optString(n)?.takeIf { it.isNotEmpty() }?.let { s -> runCatching { n to dec.decode(s) }.getOrNull() } })
        }
        val contacts = contactsFrom(c.optJSONArray("contacts"))
        return Received(c.optString("profileID"), c.optString("name"), c.optString("relation"), infoFrom(c.optJSONObject("info")), contacts, list)
    }

    /** `files`: nombre original del archivo y su contenido. */
    class ReceivedDoc(val doc: PersonalDocument, val files: List<Pair<String, ByteArray>>)
    class Received(val profileID: String, val name: String, val relation: String, val info: PersonalInfo, val contacts: List<EmergencyContact>, val documents: List<ReceivedDoc>)
}

// ---------- Recibir un perfil ----------

/** Llegó un archivo (abierto desde otra app o elegido en Archivos). */
fun DocStore.receive(data: ByteArray?) {
    when {
        data == null -> importMessage = T("No se pudo leer el archivo.", "Couldn't read the file.")
        !ProfilePackage.isProfile(data) -> importMessage = T("Este archivo no es un perfil de Resguardo.", "This file isn't a Resguardo profile.")
        ProfilePackage.isLocked(data) -> pendingImport = data
        else -> runCatching { addReceived(ProfilePackage.parse(ProfilePackage.open(data, ""))) }
            .onSuccess { importMessage = it }.onFailure { importMessage = T("Este archivo no es un perfil de Resguardo.", "This file isn't a Resguardo profile.") }
    }
}

fun DocStore.receiveUri(uri: android.net.Uri) {
    // Las copias de seguridad pueden ser grandes: no se cargan enteras en memoria.
    val head = runCatching { context.contentResolver.openInputStream(uri)?.use { s -> ByteArray(BackupFile.MAGIC.size).also { java.io.DataInputStream(s).readFully(it) } } }.getOrNull()
    if (head != null && BackupFile.isBackup(head)) {
        pendingBackup = copyBackupToCache(context, uri)
        if (pendingBackup == null) importMessage = T("No se pudo leer el archivo.", "Couldn't read the file.")
        return
    }
    receive(runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull())
}

/** Añade el perfil recibido como pestaña (o actualiza el que ya vino antes de la misma persona). */
fun DocStore.addReceived(r: ProfilePackage.Received): String {
    if (r.profileID.equals(ProfilePackage.myProfileID(context), ignoreCase = true))
        return T("Este es tu propio perfil: no hace falta importarlo.", "This is your own profile: no need to import it.")
    val existing = members.firstOrNull { it.origin.equals(r.profileID, ignoreCase = true) || it.id.equals(r.profileID, ignoreCase = true) }
    val member = (existing ?: Member(name = r.name.ifBlank { T("Familiar", "Relative") }, relation = r.relation, origin = r.profileID))
        .let { it.copy(info = r.info, contacts = r.contacts, relation = it.relation.ifBlank { r.relation }) }
    val incoming = r.documents.map { rd ->
        val renamed = rd.files.associate { (name, data) -> name to addFile(data, name.substringAfterLast('.', "jpg")) }
        rd.doc.copy(owner = member.id, files = renamed.values.toList(), holder = rd.doc.holder?.let { h -> h.copy(photo = h.photo?.let { renamed[it] }) })
    }
    val ids = incoming.map { it.id.lowercase() }.toSet()
    documents.filter { it.owner == member.id && it.id.lowercase() in ids }.forEach { delete(it, persist = false) }
    if (existing != null) { val i = members.indexOfFirst { it.id == member.id }; members[i] = member } else members += member
    documents += incoming
    current = member.id
    save()
    return if (existing != null) TF("Se actualizó el perfil de {0} ({1} documentos).", "{0}'s profile was updated ({1} documents).", member.shortName, incoming.size)
    else TF("Se añadió el perfil de {0} con {1} documentos.", "{0}'s profile was added with {1} documents.", member.shortName, incoming.size)
}

/** Pide la contraseña de un perfil recibido y muestra el resultado. Va después del bloqueo. */
@Composable
fun ProfileImportDialogs(store: DocStore) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    store.pendingImport?.let { data ->
        AlertDialog(onDismissRequest = { if (!store.importing) { store.pendingImport = null; password = "" } },
            title = { Text(T("Perfil protegido", "Protected profile")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(T("Escribe la contraseña que te dio quien te envió el perfil.", "Type the password the sender gave you."))
                    OutlinedTextField(password, { password = it }, singleLine = true, label = { Text(T("Contraseña", "Password")) },
                        visualTransformation = PasswordVisualTransformation(), enabled = !store.importing)
                    if (store.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = password.isNotEmpty() && !store.importing, onClick = {
                    val pw = password
                    store.importing = true
                    scope.launch {
                        val r = withContext(Dispatchers.Default) { runCatching { ProfilePackage.parse(ProfilePackage.open(data, pw)) } }
                        store.importing = false; store.pendingImport = null; password = ""
                        store.importMessage = r.fold({ store.addReceived(it) }, { e ->
                            when ((e as? ProfilePackage.ImportError)?.kind) {
                                ProfilePackage.ImportError.Kind.WRONG_PASSWORD -> T("La contraseña no es correcta.", "The password is wrong.")
                                ProfilePackage.ImportError.Kind.UNSUPPORTED -> T("Este teléfono no puede abrir perfiles con contraseña (hace falta Android 9 o más reciente).",
                                    "This phone can't open password-protected profiles (Android 9 or later is needed).")
                                else -> T("Este archivo no es un perfil de Resguardo.", "This file isn't a Resguardo profile.")
                            }
                        })
                    }
                }) { Text(T("Abrir", "Open")) }
            },
            dismissButton = { TextButton(enabled = !store.importing, onClick = { store.pendingImport = null; password = "" }) { Text(T("Cancelar", "Cancel")) } })
    }
    store.importMessage?.let { msg ->
        AlertDialog(onDismissRequest = { store.importMessage = null }, title = { Text(T("Perfil recibido", "Profile received")) }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { store.importMessage = null }) { Text("OK") } })
    }
}
