package rd.ajasociados.vigentedoc

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Copia de seguridad cifrada de todo Resguardo (tu ficha, la familia, los documentos y sus fotos y PDF) para pasarla
 * a otro teléfono. Es el mismo formato en Apple, así que una copia del Android se abre en el iPhone y al revés.
 *
 *   "RESGUARDO-COPIA\n" · u32 largo · cabecera JSON (kdf, vueltas, sal, número de partes) · partes
 *   parte = u32 largo · nonce (12) · AES-256-GCM(datos) · etiqueta (16)
 *
 * Clave = PBKDF2-HMAC-SHA256(contraseña en UTF-8 NFC, sal de 16 bytes, 600 000 vueltas). Cada parte autentica la cabecera,
 * su número y si es la última: no se puede cambiar, reordenar ni recortar la copia sin que se note.
 * Parte 0 = los datos (JSON en el formato de Apple); las demás, un archivo cada una, en el orden de `files`.
 * Se cifra parte por parte para no tener nunca toda la copia descifrada en memoria. Nada de esto va al registro (Log).
 */
object BackupFile {
    val MAGIC = "RESGUARDO-COPIA\n".toByteArray(Charsets.US_ASCII)
    const val ITERATIONS = 600_000
    private const val MAX_PART = 300 * 1024 * 1024

    class Error(val kind: Kind) : Exception() { enum class Kind { NOT_BACKUP, WRONG_PASSWORD, DAMAGED } }

    fun isBackup(head: ByteArray) = head.size >= MAGIC.size && head.copyOf(MAGIC.size).contentEquals(MAGIC)

    /** PBKDF2-HMAC-SHA256 (RFC 8018) con una sola salida de 32 bytes; igual que CCKeyDerivationPBKDF en Apple. */
    fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val pw = Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)
        if (pw.isEmpty()) throw Error(Error.Kind.WRONG_PASSWORD)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pw, "HmacSHA256")) }
        mac.update(salt); mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val t = u.copyOf()
        repeat(iterations - 1) { u = mac.doFinal(u); for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte() }
        return t
    }

    private fun bind(header: ByteArray) = MessageDigest.getInstance("SHA-256").run {
        update(MAGIC); update(int(header.size)); update(header); digest()
    }

    private fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun aad(bind: ByteArray, i: Int, last: Boolean) = bind + int(i) + byteArrayOf(if (last) 1 else 0)

    private fun seal(key: SecretKeySpec, plain: ByteArray, aad: ByteArray): ByteArray {
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)); updateAAD(aad) }
        return nonce + c.doFinal(plain)
    }

    /** Escribe la copia: `data` = los datos (JSON) y `files`, los archivos en ese orden. */
    fun write(out: OutputStream, password: String, data: ByteArray, files: List<File>) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = SecretKeySpec(pbkdf2(password, salt, ITERATIONS), "AES")
        val n = files.size + 1
        val header = JSONObject().put("version", 1).put("kdf", "pbkdf2-sha256").put("iterations", ITERATIONS)
            .put("salt", Base64.getEncoder().encodeToString(salt)).put("cipher", "aes-256-gcm").put("parts", n).toString().toByteArray()
        val b = bind(header)
        val o = DataOutputStream(BufferedOutputStream(out))
        o.write(MAGIC); o.writeInt(header.size); o.write(header)
        fun part(i: Int, plain: ByteArray) { val s = seal(key, plain, aad(b, i, i == n - 1)); o.writeInt(s.size); o.write(s) }
        part(0, data)
        files.forEachIndexed { k, f -> part(k + 1, f.readBytes()) }
        o.flush()
    }

    /** Lee una copia parte por parte. `open` comprueba la contraseña; luego `next()` da cada archivo. */
    class Reader(input: InputStream) : Closeable {
        private val input = DataInputStream(BufferedInputStream(input))
        private val salt: ByteArray
        private val iterations: Int
        private val bind: ByteArray
        val parts: Int
        private var key: SecretKeySpec? = null
        private var index = 0

        init {
            try {
                val magic = ByteArray(MAGIC.size).also { this.input.readFully(it) }
                if (!magic.contentEquals(MAGIC)) throw Error(Error.Kind.NOT_BACKUP)
                val len = this.input.readInt()
                if (len !in 2..16_384) throw Error(Error.Kind.NOT_BACKUP)
                val h = ByteArray(len).also { this.input.readFully(it) }
                val j = JSONObject(String(h))
                if (j.optInt("version") != 1 || j.optString("kdf") != "pbkdf2-sha256" || j.optString("cipher") != "aes-256-gcm") throw Error(Error.Kind.NOT_BACKUP)
                iterations = j.getInt("iterations")
                // Una copia alterada no puede pedir pocas vueltas (más fácil de adivinar) ni tantas que el teléfono se cuelgue.
                if (iterations !in 100_000..10_000_000) throw Error(Error.Kind.NOT_BACKUP)
                salt = Base64.getDecoder().decode(j.getString("salt"))
                if (salt.size < 16) throw Error(Error.Kind.NOT_BACKUP)
                parts = j.getInt("parts")
                if (parts !in 1..100_000) throw Error(Error.Kind.NOT_BACKUP)
                bind = bind(h)
            } catch (e: Error) { throw e } catch (e: Exception) { throw Error(Error.Kind.NOT_BACKUP) }
        }

        /** Abre la parte 0 (los datos). Tarda un par de segundos a propósito: llamarlo fuera del hilo principal. */
        fun open(password: String): ByteArray {
            key = SecretKeySpec(pbkdf2(password, salt, iterations), "AES")
            return try { part() } catch (e: Error) { key = null; index = 0; throw Error(Error.Kind.WRONG_PASSWORD) }
        }

        /** El siguiente archivo, o null si ya no quedan. */
        fun next(): ByteArray? = if (index >= parts) null else part()

        private fun part(): ByteArray {
            val k = key ?: throw Error(Error.Kind.WRONG_PASSWORD)
            try {
                val len = input.readInt()
                if (len !in 28..MAX_PART) throw Error(Error.Kind.DAMAGED)
                val s = ByteArray(len).also { input.readFully(it) }
                val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, s, 0, 12)); updateAAD(aad(bind, index, index == parts - 1))
                }
                return c.doFinal(s, 12, s.size - 12).also { index++ }
            } catch (e: Error) { throw e } catch (e: Exception) { throw Error(Error.Kind.DAMAGED) }
        }

        override fun close() = input.close()
    }

    /** Contraseña generada: 5 grupos de 4 (≈ 99 bits), sin letras que se confundan (0/O, 1/I/L). */
    fun generatePassword(): String {
        val abc = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        val r = SecureRandom()
        return (1..5).joinToString("-") { (1..4).map { abc[r.nextInt(abc.length)] }.joinToString("") }
    }

    /** Nombres de archivo de la copia: solo los de la app (evita rutas como ../). */
    fun safeName(n: String) = Regex("[A-Za-z0-9_-]{1,100}(\\.[A-Za-z0-9]{1,8})?").matches(n)
}

// ---------- Datos de la copia (JSON en el formato de Apple) ----------

/** Lo que hay en una copia, ya descifrado (sin los archivos). */
class BackupData(
    val created: Long, val profileID: String, val info: PersonalInfo, val contacts: List<EmergencyContact>,
    val members: List<Member>, val documents: List<PersonalDocument>, val files: List<String>,
) {
    val summary: String get() = listOfNotNull(
        info.fullName.ifBlank { null },
        if (members.isEmpty()) null else if (members.size == 1) T("1 familiar", "1 relative") else TF("{0} familiares", "{0} relatives", members.size),
        if (documents.size == 1) T("1 documento", "1 document") else TF("{0} documentos", "{0} documents", documents.size),
    ).joinToString(" · ")

    companion object {
        fun from(raw: ByteArray): BackupData = with(ProfilePackage) {
            val j = runCatching { JSONObject(String(raw)) }.getOrNull()?.takeIf { it.optString("format") == "resguardo-copia" }
                ?: throw BackupFile.Error(BackupFile.Error.Kind.DAMAGED)
            val ma = j.optJSONArray("members") ?: JSONArray()
            val members = (0 until ma.length()).map { k -> ma.getJSONObject(k).let { o ->
                Member(o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, o.optString("name"), o.optString("relation"),
                    infoFrom(o.optJSONObject("info")), contactsFrom(o.optJSONArray("contacts")), o.optString("origin").ifBlank { null })
            } }
            val ids = members.map { it.id }.toSet()
            val da = j.optJSONArray("documents") ?: JSONArray()
            val docs = (0 until da.length()).map { k -> da.getJSONObject(k).let { o ->
                docFrom(o).copy(owner = o.optString("owner").takeIf { it in ids })
            } }
            val fa = j.optJSONArray("files") ?: JSONArray()
            val files = (0 until fa.length()).map { fa.getString(it) }
            if (files.any { !BackupFile.safeName(it) }) throw BackupFile.Error(BackupFile.Error.Kind.DAMAGED)
            BackupData(((j.optDouble("created", 0.0) + APPLE_EPOCH) * 1000).toLong(), j.optString("profileID"),
                infoFrom(j.optJSONObject("info")), contactsFrom(j.optJSONArray("contacts")), members, docs, files)
        }
    }
}

/** Arma los datos de la copia y la lista de archivos que van en ella. */
fun DocStore.backupContent(): Pair<ByteArray, List<File>> = with(ProfilePackage) {
    val memberIds = members.associate { it.id to uuid(it.id) }
    val files = documents.flatMap { it.files }.distinct().filter { BackupFile.safeName(it) && file(it).exists() }
    val j = JSONObject().put("format", "resguardo-copia").put("version", 1)
        .put("created", System.currentTimeMillis() / 1000.0 - APPLE_EPOCH)
        .put("profileID", myProfileID(context))
        .put("info", infoJson(myInfo)).put("contacts", contactsJson(myContacts))
        .put("members", JSONArray().apply {
            members.forEach { m ->
                put(JSONObject().put("id", memberIds[m.id]).put("name", m.name).put("relation", m.relation).put("info", infoJson(m.info))
                    .put("contacts", contactsJson(m.contacts)).apply { m.origin?.let { put("origin", uuid(it)) } })
            }
        })
        .put("documents", JSONArray().apply {
            documents.forEach { d -> put(docJson(d).apply { d.owner?.let { memberIds[it] }?.let { put("owner", it) } }) }
        })
        .put("files", JSONArray(files))
    j.toString().toByteArray() to files.map { file(it) }
}

/**
 * Restaura la copia: primero descifra y comprueba TODOS los archivos en una carpeta aparte; solo si todo cuadra
 * reemplaza los datos de este teléfono. Si algo falla, no se cambia nada. Llamar fuera del hilo principal.
 */
fun DocStore.stageBackup(reader: BackupFile.Reader, data: BackupData): File {
    val staging = File(context.filesDir, "restaurando").apply { deleteRecursively(); mkdirs() }
    try {
        for (name in data.files) {
            val bytes = reader.next() ?: throw BackupFile.Error(BackupFile.Error.Kind.DAMAGED)
            File(staging, name).writeBytes(bytes)
        }
        if (reader.next() != null) throw BackupFile.Error(BackupFile.Error.Kind.DAMAGED)
    } catch (e: Exception) { staging.deleteRecursively(); throw e }
    return staging
}

/** Segundo paso (hilo principal): cambia los datos por los de la copia y borra los archivos viejos. */
fun DocStore.applyBackup(data: BackupData, staging: File) {
    val old = folder.listFiles().orEmpty().filter { it.isFile && it.name != "datos.json" }
    old.forEach { it.delete() }
    staging.listFiles().orEmpty().forEach { it.renameTo(File(folder, it.name)) }
    staging.deleteRecursively()
    if (data.profileID.isNotBlank()) Notifier.prefs(context).edit().putString("profile.myID", data.profileID).apply()
    myInfo = data.info
    myContacts.clear(); myContacts += data.contacts
    members.clear(); members += data.members
    documents.clear(); documents += data.documents
    current = null
    save()
}

/** Copia el archivo elegido (cifrado) a la caché para leerlo con calma. Devuelve null si no es una copia de Resguardo. */
fun copyBackupToCache(ctx: Context, uri: Uri): File? = runCatching {
    val f = File(ctx.cacheDir, "copia.resguardo")
    ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
    val head = ByteArray(BackupFile.MAGIC.size)
    val ok = f.inputStream().use { it.read(head) == head.size && BackupFile.isBackup(head) }
    if (ok) f else { f.delete(); null }
}.getOrNull()

