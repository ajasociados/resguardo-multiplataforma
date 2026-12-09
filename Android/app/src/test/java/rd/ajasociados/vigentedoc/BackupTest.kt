package rd.ajasociados.vigentedoc

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class BackupTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun pbkdf2MatchesRfcVectors() {
        assertEquals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b", hex(BackupFile.pbkdf2("password", "salt".toByteArray(), 1)))
        assertEquals("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a", hex(BackupFile.pbkdf2("password", "salt".toByteArray(), 4096)))
    }

    private fun backup(pw: String = "correcto-caballo-1"): Pair<ByteArray, List<ByteArray>> {
        val files = listOf(ByteArray(5000) { it.toByte() }, "pdf".toByteArray()).map { b ->
            File.createTempFile("copia", ".jpg").apply { writeBytes(b); deleteOnExit() }
        }
        val out = ByteArrayOutputStream()
        BackupFile.write(out, pw, """{"format":"resguardo-copia"}""".toByteArray(), files)
        return out.toByteArray() to files.map { it.readBytes() }
    }

    @Test fun roundTrip() {
        val (bytes, files) = backup()
        assertTrue(BackupFile.isBackup(bytes))
        BackupFile.Reader(ByteArrayInputStream(bytes)).use { r ->
            assertEquals("""{"format":"resguardo-copia"}""", String(r.open("correcto-caballo-1")))
            assertArrayEquals(files[0], r.next())
            assertArrayEquals(files[1], r.next())
            assertNull(r.next())
        }
    }

    @Test fun wrongPassword() {
        val (bytes, _) = backup()
        val e = assertThrows(BackupFile.Error::class.java) { BackupFile.Reader(ByteArrayInputStream(bytes)).open("otra-contraseña") }
        assertEquals(BackupFile.Error.Kind.WRONG_PASSWORD, e.kind)
    }

    @Test fun tamperedFileIsDetected() {
        val (bytes, _) = backup()
        val bad = bytes.copyOf().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
        BackupFile.Reader(ByteArrayInputStream(bad)).use { r ->
            r.open("correcto-caballo-1"); r.next()
            assertEquals(BackupFile.Error.Kind.DAMAGED, assertThrows(BackupFile.Error::class.java) { r.next() }.kind)
        }
    }

    @Test fun truncatedBackupIsDetected() {
        // Quitar el último archivo entero (cambiando el número de partes no vale: la cabecera está autenticada).
        val (bytes, _) = backup()
        val cut = bytes.copyOf(bytes.size - (4 + 12 + 3 + 16))
        BackupFile.Reader(ByteArrayInputStream(cut)).use { r ->
            r.open("correcto-caballo-1"); r.next()
            assertThrows(BackupFile.Error::class.java) { r.next() }
        }
    }

    @Test fun headerCannotAskForFewIterations() {
        val (bytes, _) = backup()
        val s = String(bytes, Charsets.ISO_8859_1).replace("\"iterations\":600000", "\"iterations\":000001")
        assertEquals(BackupFile.Error.Kind.NOT_BACKUP,
            assertThrows(BackupFile.Error::class.java) { BackupFile.Reader(ByteArrayInputStream(s.toByteArray(Charsets.ISO_8859_1))) }.kind)
    }

    /** Deja una copia para que la prueba de Apple compruebe que la abre (solo si existe la carpeta). */
    @Test fun fixtureForApple() {
        val dir = File(System.getProperty("user.home"), "Library/Developer/VigenteDOC-Android/fixture")
        if (!dir.isDirectory) return
        val (bytes, _) = backup()
        File(dir, "android.resguardo").writeBytes(bytes)
    }

    /** Abre la copia que dejó la prueba de Apple (contraseña con ñ y tilde), si está. */
    @Test fun readsAppleBackup() {
        val f = File(System.getProperty("user.home"), "Library/Developer/VigenteDOC-Android/fixture/apple.resguardo")
        if (!f.exists()) return
        BackupFile.Reader(f.inputStream()).use { r ->
            assertEquals("{\"x\":1}", String(r.open("contraseña-ñandú")))
            assertArrayEquals(ByteArray(1234) { 9 }, r.next())
            assertNull(r.next())
        }
    }

    /** Una copia hecha por la app del iPhone: Android entiende sus datos (perfiles, dueños y archivos). */
    @Test fun parsesAppleAppBackup() {
        val dir = File(System.getProperty("user.home"), "Library/Developer/VigenteDOC-Android/fixture")
        val f = File(dir, "apple-app.resguardo"); val pw = File(dir, "apple-app.pw")
        if (!f.exists() || !pw.exists()) return
        BackupFile.Reader(f.inputStream()).use { r ->
            val d = BackupData.from(r.open(pw.readText()))
            assertEquals("Prueba Copia Uno", d.info.fullName)
            assertEquals(1, d.members.size)
            assertEquals(2, d.documents.size)
            assertEquals(d.members[0].id, d.documents.first { it.kind == DocKind.ID_CARD }.owner)
            assertNull(d.documents.first { it.kind == DocKind.PASSPORT }.owner)
            assertEquals(1, d.files.size)
            assertEquals(10240, r.next()!!.size)
            assertNull(r.next())
        }
    }

    @Test fun unsafeFileNamesAreRejected() {
        assertTrue(BackupFile.safeName("3F2A9C1E-1111-2222-3333-444455556666.jpg"))
        assertFalse(BackupFile.safeName("../datos.json"))
        assertFalse(BackupFile.safeName("a/b.jpg"))
    }

    @Test fun generatedPasswordShape() {
        val p = BackupFile.generatePassword()
        assertTrue(Regex("([A-Z2-9]{4}-){4}[A-Z2-9]{4}").matches(p))
    }
}
