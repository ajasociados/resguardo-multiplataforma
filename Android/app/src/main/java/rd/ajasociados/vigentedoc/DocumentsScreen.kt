@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package rd.ajasociados.vigentedoc

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

// ---------- Lista ----------

private data class PersonSelection(val owner: String?)

@Composable
fun DocumentsScreen(store: DocStore) {
    var edit by remember { mutableStateOf<PersonalDocument?>(null) }
    var show by remember { mutableStateOf<String?>(null) }
    var selectedPerson by remember { mutableStateOf<PersonSelection?>(null) }
    var editMember by remember { mutableStateOf<Member?>(null) }
    var deleteMember by remember { mutableStateOf<Member?>(null) }
    var shareSeveral by remember { mutableStateOf(false) }
    var receiveNfc by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }

    val allDocs = store.documents.toList()
    val filtered = remember(allDocs, search) {
        if (search.isBlank()) emptyList()
        else allDocs.filter { d ->
            listOf(d.displayTitle, d.kind.title, d.number, d.issuer, d.notes).any { it.contains(search, ignoreCase = true) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ScreenTitle(T("Documentos", "Documents")) }
                    IconButton(onClick = { receiveNfc = true }) { Icon(Icons.Filled.Nfc, T("Recibir por NFC", "Receive via NFC")) }
                    if (allDocs.isNotEmpty()) IconButton(onClick = { shareSeveral = true }) { Icon(Icons.Filled.Share, T("Compartir varios", "Share several")) }
                }
            }
            item {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text(T("Buscar documentos", "Search documents")) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Clear, null) } },
                    shape = RoundedCornerShape(28.dp))
            }
            if (search.isBlank()) {
                if (allDocs.isEmpty()) {
                    item { EmptyDocuments { edit = store.newDocument(it, owner = null) } }
                } else {
                    item { SummaryRow(allDocs) }
                }
                item {
                    Row(Modifier.padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Groups, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(T("Identidades", "People"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item(key = "person-me") {
                    PersonRow(store = store, owner = null, onClick = { selectedPerson = PersonSelection(null) })
                }
                items(store.members, key = { "person-${it.id}" }) { m ->
                    PersonRow(
                        store = store,
                        owner = m.id,
                        onClick = { selectedPerson = PersonSelection(m.id) },
                        onEdit = { editMember = m },
                        onDelete = { deleteMember = m },
                    )
                }
                item(key = "add-member") {
                    OutlinedButton(onClick = { editMember = Member() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.PersonAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(T("Añadir familiar", "Add family member"))
                    }
                }
                item(key = "people-footer") {
                    Text(
                        T("Toca una persona para ver todos sus documentos.", "Tap a person to see all their documents."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            } else {
                items(filtered, key = { it.id }) { d -> DocumentRow(d, ownerLabel = store.ownerName(d.owner)) { show = d.id } }
                if (filtered.isEmpty()) item { Text(TF("No hay documentos que coincidan con «{0}».", "No documents match “{0}”.", search)) }
            }
        }
        ExtendedFloatingActionButton(onClick = { edit = store.newDocument() }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            icon = { Icon(Icons.Filled.Add, null) }, text = { Text(T("Añadir", "Add")) })
    }

    selectedPerson?.let { sel -> PersonDocumentsDialog(store, sel.owner) { selectedPerson = null } }
    edit?.let { d -> DocumentEditor(store, d) { edit = null } }
    editMember?.let { m -> MemberEditor(store, m) { editMember = null } }
    deleteMember?.let { m ->
        Confirm(
            TF("¿Borrar el perfil de {0}?", "Delete {0}'s profile?", m.shortName),
            T("Se borran también su ficha, sus contactos y todos sus documentos.", "Their details, contacts and all their documents are deleted too."),
            onYes = { store.deleteMember(m); deleteMember = null },
            onDismiss = { deleteMember = null },
        )
    }
    show?.let { id -> store.documents.firstOrNull { it.id == id }?.let { d -> DocumentDetail(store, d, onClose = { show = null }, onEdit = { edit = it }) } ?: run { show = null } }
    if (shareSeveral) ShareSeveralDialog(store) { shareSeveral = false }
    if (receiveNfc) NfcReceiveDialog(store) { receiveNfc = false }
}

@Composable
fun DocumentRow(d: PersonalDocument, ownerLabel: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().panel().clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).background(d.kind.category.color, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
            Icon(d.kind.icon, null, tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(d.displayTitle, fontWeight = FontWeight.SemiBold)
            val parts = buildList {
                if (!ownerLabel.isNullOrBlank()) add(ownerLabel)
                if (d.number.isNotBlank()) add(d.number)
                d.expiry?.let { add((if (d.status == Validity.EXPIRED) T("Venció ", "Expired ") else T("Vence ", "Expires ")) + shortDays(it)) }
                if (d.files.isNotEmpty()) add(TF("{0} archivo(s)", "{0} file(s)", d.files.size))
                if (isEmpty()) add(Validity.NO_EXPIRY.title)
            }
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (d.expiry != null) Icon(d.status.icon, d.status.title, tint = d.status.color)
    }
}

@Composable
private fun SummaryRow(docs: List<PersonalDocument>) {
    val s = docs.map { it.status }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun tile(n: Int, label: String, color: Color) = Column(Modifier.weight(1f).panel().padding(12.dp)) {
            Text("$n", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = color)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        tile(s.count { it == Validity.VALID || it == Validity.NO_EXPIRY }, T("Vigentes", "Valid"), Brand.green)
        tile(s.count { it == Validity.SOON || it == Validity.RENEW_SOON }, T("Por vencer", "Expiring"), Validity.SOON.color)
        tile(s.count { it == Validity.EXPIRED }, T("Vencidos", "Expired"), Validity.EXPIRED.color)
    }
}

@Composable
fun EmptyDocuments(compact: Boolean = false, other: (() -> Unit)? = null, add: (DocKind) -> Unit) {
    Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (compact) Text(T("Añadir un documento", "Add a document"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        else {
            Text(T("Guarda aquí tus documentos", "Keep your documents here"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(T("Escanea o fotografía cédula, pasaporte, licencia, seguros, actas y más. Te avisamos antes de que venzan. Todo queda protegido en este teléfono.",
                "Scan or photograph your ID, passport, license, insurance, certificates and more. We remind you before they expire. Everything stays protected on this phone."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val quick: List<DocKind?> = listOf(DocKind.ID_CARD, DocKind.PASSPORT, DocKind.LICENSE, DocKind.HEALTH_INSURANCE, DocKind.VEHICLE_REG, DocKind.BIRTH) +
            (if (other != null) listOf(null) else emptyList())
        quick.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k ->
                    OutlinedButton(onClick = { if (k != null) add(k) else other?.invoke() }, Modifier.weight(1f)) {
                        Icon(k?.icon ?: Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(k?.title ?: T("Otro tipo…", "Other type…"), maxLines = 1)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ---------- Editor ----------

@Composable
fun DocumentEditor(store: DocStore, original: PersonalDocument, onClose: () -> Unit) {
    var d by remember { mutableStateOf(original) }
    val added = remember { mutableStateListOf<String>() }
    var kindMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf(false) }
    var idScan by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf<ScanResult?>(null) }
    fun add(names: List<String>) { d = d.copy(files = d.files + names); added += names }

    /** Pasa lo leído (cámara y, si hubo, chip) al documento. */
    fun apply(r: ScanResult, chip: ChipReader.Result?) {
        val m = chip?.mrz ?: r.mrz
        val images = r.images.mapNotNull { store.addFile(jpeg(it, 88), "jpg") }
        val face = chip?.photo?.let { store.addFile(jpeg(it, 92), "jpg") }
        val files = listOfNotNull(face) + images
        added += files
        d = d.copy(
            kind = m?.kind ?: r.kind ?: d.kind,
            number = m?.documentNumber ?: d.number,
            issuer = chip?.authority?.ifBlank { null } ?: m?.let { countryName(it.issuingState) } ?: d.issuer,
            issued = chip?.issued?.toMs() ?: d.issued,
            expiry = m?.expiry?.toMs() ?: d.expiry,
            files = d.files + files,
            holder = if (m == null) d.holder else Holder(
                surname = m.surname, givenNames = m.givenNames, nationality = countryName(m.nationality), sex = m.sex,
                birthDate = m.birth?.toMs(), personalNumber = chip?.personalNumber?.ifBlank { null } ?: m.personalNumber,
                placeOfBirth = chip?.placeOfBirth.orEmpty(), issuingState = m.issuingState, authority = chip?.authority.orEmpty(),
                photo = face ?: d.holder?.photo, fromChip = chip != null),
        )
    }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> add(uris.mapNotNull { store.importFile(it) }) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> add(uris.mapNotNull { store.importFile(it) }) }
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    val scanner = remember {
        GmsDocumentScanning.getClient(GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(false)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF, GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build())
    }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val res = GmsDocumentScanningResult.fromActivityResultIntent(r.data) ?: return@rememberLauncherForActivityResult
        res.pdf?.uri?.let { uri -> store.importFile(uri, pdf = true)?.let { add(listOf(it)) } }
    }
    val isNew = store.documents.none { it.id == d.id }
    val close = { store.discardFiles(added); onClose() }

    FullDialog(if (isNew) T("Nuevo documento", "New document") else T("Editar documento", "Edit document"), close, {
        store.upsert(d); store.discardFiles(added.filter { it !in d.files }); onClose()
    }) {
        Box {
            OutlinedButton(onClick = { kindMenu = true }, Modifier.fillMaxWidth()) {
                Icon(d.kind.icon, null); Spacer(Modifier.width(8.dp)); Text(d.kind.title, Modifier.weight(1f)); Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(kindMenu, { kindMenu = false }) {
                DocCategory.entries.forEach { c ->
                    Text(c.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    DocKind.inCategory(c).forEach { k ->
                        DropdownMenuItem(text = { Text(k.title) }, leadingIcon = { Icon(k.icon, null) }, onClick = { d = d.copy(kind = k); kindMenu = false })
                    }
                }
            }
        }
        if (store.members.isNotEmpty()) {
            var ownerMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { ownerMenu = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Person, null); Spacer(Modifier.width(8.dp))
                    Text(T("De quién es: ", "Whose: ") + (store.ownerName(d.owner) ?: store.myShortName), Modifier.weight(1f)); Icon(Icons.Filled.ArrowDropDown, null)
                }
                DropdownMenu(ownerMenu, { ownerMenu = false }) {
                    DropdownMenuItem(text = { Text(store.myShortName) }, onClick = { d = d.copy(owner = null); ownerMenu = false })
                    store.members.forEach { m ->
                        DropdownMenuItem(text = { Text(m.shortName + if (m.relation.isBlank()) "" else " · ${m.relation}") }, onClick = { d = d.copy(owner = m.id); ownerMenu = false })
                    }
                }
            }
        }
        Button(onClick = { idScan = true }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.CenterFocusStrong, null); Spacer(Modifier.width(8.dp))
            Text(T("Escanear y leer (MRZ y chip)", "Scan and read (MRZ and chip)"))
        }
        Text(T("Para documentos de identidad: cédulas, pasaportes, visados, licencias, carnés de seguro… Frente y parte trasera. Lee la MRZ y, si el documento tiene chip, también su foto oficial.",
            "For identity documents: ID cards, passports, visas, licenses, insurance cards… Front and back. Reads the MRZ and, if the document has a chip, its official photo too."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (d.kind == DocKind.OTHER) Field(d.title, T("¿Qué documento es? (ej. visa, carnet del club)", "What document is it? (e.g. visa, club card)")) { d = d.copy(title = it) }
        Field(d.number, T("Número del documento", "Document number")) { d = d.copy(number = it) }
        Field(d.issuer, T("Emitido por (opcional)", "Issued by (optional)")) { d = d.copy(issuer = it) }
        OptionalDateField(T("Fecha de emisión", "Issue date"), d.issued) { d = d.copy(issued = it) }
        OptionalDateField(T("Fecha de vencimiento", "Expiry date"), d.expiry) { d = d.copy(expiry = it) }
        if (d.expiry != null) Text(T("Te avisaremos 6, 3 y 1 mes antes, una semana antes y el mismo día.",
            "We'll remind you 6, 3 and 1 month before, one week before and on the day."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SectionLabel(T("Archivos", "Files"))
        d.files.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileThumb(store, f, Modifier.size(56.dp)); Spacer(Modifier.width(10.dp))
                Text(if (f.endsWith("pdf")) "PDF" else T("Imagen", "Image"), Modifier.weight(1f))
                IconButton(onClick = { d = d.copy(files = d.files - f) }) { Icon(Icons.Filled.RemoveCircle, T("Quitar", "Remove"), tint = Validity.EXPIRED.color) }
            }
        }
        OutlinedButton(onClick = {
            if (activity == null) { scanError = true; return@OutlinedButton }
            AppLock.pickerOpen()
            scanner.getStartScanIntent(activity)
                .addOnSuccessListener { scan.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { scanError = true }
        }, Modifier.fillMaxWidth()) { Icon(Icons.Filled.DocumentScanner, null); Spacer(Modifier.width(6.dp)); Text(T("Escanear con la cámara (actas, contratos…)", "Scan with the camera (certificates, contracts…)")) }
        OutlinedButton(onClick = { AppLock.pickerOpen(); photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Image, null); Spacer(Modifier.width(6.dp)); Text(T("Añadir fotos", "Add photos"))
        }
        OutlinedButton(onClick = { AppLock.pickerOpen(); files.launch(arrayOf("application/pdf", "image/*")) }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.AttachFile, null); Spacer(Modifier.width(6.dp)); Text(T("Añadir archivo (PDF o imagen)", "Add file (PDF or image)"))
        }
        SectionLabel(T("Notas", "Notes"))
        Field(d.notes, T("Dónde está el original, a quién llamar…", "Where the original is, who to call…"), singleLine = false) { d = d.copy(notes = it) }
        if (!isNew) TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = Validity.EXPIRED.color)) {
            Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text(T("Borrar documento", "Delete document"))
        }
    }
    if (idScan) IdScanDialog(d.kind, onClose = { idScan = false }) { r ->
        idScan = false
        if (r.mrz != null && r.mrz.kind != DocKind.VISA) scanned = r else apply(r, null)
    }
    scanned?.let { r ->
        ChipReadDialog(r.mrz!!, onRescan = { scanned = null; idScan = true }) { chip -> apply(r, chip); scanned = null }
    }
    if (scanError) AlertDialog(onDismissRequest = { scanError = false },
        confirmButton = { TextButton(onClick = { scanError = false }) { Text("OK") } },
        text = { Text(T("No se pudo abrir el escáner. Revisa que Google Play Services esté actualizado, o añade una foto del documento.",
            "Couldn't open the scanner. Make sure Google Play Services is up to date, or add a photo of the document.")) })
    if (confirmDelete) Confirm(T("¿Borrar este documento?", "Delete this document?"), T("Se borran también sus fotos y archivos.", "Its photos and files are deleted too."),
        onYes = { store.documents.firstOrNull { it.id == d.id }?.let { store.delete(it) }; store.discardFiles(added); onClose() }, onDismiss = { confirmDelete = false })
}

// ---------- Detalle ----------

@Composable
fun DocumentDetail(store: DocStore, d: PersonalDocument, onClose: () -> Unit, onEdit: (PersonalDocument) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var nfc by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    FullDialog(d.displayTitle, onClose, null) {
        Row {
            TextButton(onClick = { onEdit(d) }) { Icon(Icons.Filled.Edit, null); Spacer(Modifier.width(4.dp)); Text(T("Editar", "Edit")) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { confirm = true }, colors = ButtonDefaults.textButtonColors(contentColor = Validity.EXPIRED.color)) { Text(T("Borrar", "Delete")) }
        }
        if (d.holder != null || d.kind == DocKind.PASSPORT) DocumentTemplate(store, d)
        Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(d.kind.icon, null); Spacer(Modifier.width(8.dp)); Text(d.kind.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (d.expiry != null) StatusPill(d.status)
            }
            @Composable fun line(label: String, value: String) = Row {
                Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, fontWeight = FontWeight.Bold)
            }
            if (d.number.isNotBlank()) line(T("Número", "Number"), d.number)
            if (d.issuer.isNotBlank()) line(T("Emitido por", "Issued by"), d.issuer)
            d.issued?.let { line(T("Emitido", "Issued"), longDate(it)) }
            d.expiry?.let { line(if (d.status == Validity.EXPIRED) T("Venció", "Expired") else T("Vence", "Expires"), "${longDate(it)} (${shortDays(it)})") }
            if (d.notes.isNotBlank()) Text(d.notes)
        }
        Text(T("Compartir el documento (PDF)", "Share the document (PDF)"), style = MaterialTheme.typography.titleSmall)
        ShareRow { Sharing.documentPayload(ctx, d, store) }
        OutlinedButton(onClick = { nfc = true }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Nfc, null); Spacer(Modifier.width(6.dp)); Text(T("Compartir por NFC (con otro Android)", "Share via NFC (with another Android)"))
        }
        if (d.files.isEmpty()) Text(T("Este documento no tiene fotos ni archivos.", "This document has no photos or files."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        d.files.forEach { f ->
            pages(store, f).forEach { bmp -> Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp))) }
            TextButton(onClick = { Sharing.shareFile(ctx, store.file(f)) }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.width(6.dp)); Text(T("Compartir este archivo", "Share this file")) }
        }
    }
    if (confirm) Confirm(T("¿Borrar este documento?", "Delete this document?"), T("Se borran también sus fotos y archivos.", "Its photos and files are deleted too."),
        onYes = { store.delete(d); onClose() }, onDismiss = { confirm = false })
    if (nfc) NfcSendDialog(store, d) { nfc = false }
}

private fun jpeg(b: Bitmap, quality: Int): ByteArray =
    java.io.ByteArrayOutputStream().use { b.compress(Bitmap.CompressFormat.JPEG, quality, it); it.toByteArray() }

@Composable
fun StatusPill(s: Validity) {
    Row(Modifier.background(s.color, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(s.icon, null, tint = Color.White, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
        Text(s.title, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

/** Imagen tal cual, o las primeras páginas de un PDF dibujadas como imágenes (decodificado en Dispatchers.IO). */
@Composable
fun pages(store: DocStore, name: String): List<Bitmap> {
    val result by produceState<List<Bitmap>>(initialValue = emptyList(), key1 = name) {
        value = withContext(Dispatchers.IO) {
            val f = store.file(name)
            if (!name.endsWith("pdf")) listOfNotNull(BitmapFactory.decodeFile(f.path))
            else runCatching {
                PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { r ->
                    (0 until minOf(r.pageCount, 10)).map { i ->
                        r.openPage(i).use { p ->
                            Bitmap.createBitmap(p.width * 2, p.height * 2, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(android.graphics.Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
    return result
}

@Composable
private fun FileThumb(store: DocStore, name: String, modifier: Modifier) {
    val bmp = pages(store, name).firstOrNull()
    if (bmp != null) Image(bmp.asImageBitmap(), null, modifier.background(Color.White, RoundedCornerShape(6.dp)))
    else Icon(Icons.Filled.Description, null, modifier)
}

// ---------- Compartir varios ----------

@Composable
private fun ShareSeveralDialog(store: DocStore, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val selected = remember { mutableStateListOf<String>() }
    var cover by remember { mutableStateOf(true) }
    val order = DocCategory.entries.withIndex().associate { (i, c) -> c to i }
    val ordered = store.documents.sortedWith(
        compareBy<PersonalDocument>({ order[it.kind.category] ?: 0 }, { it.displayTitle.lowercase(Lang.locale) })
    )
    FullDialog(T("Compartir varios", "Share several"), onClose, null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(T("Elige los documentos", "Choose the documents"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (ordered.isNotEmpty()) {
                TextButton(onClick = { if (selected.size == ordered.size) selected.clear() else { selected.clear(); selected += ordered.map { it.id } } }) {
                    Text(if (selected.size == ordered.size) T("Ninguno", "None") else T("Todos", "All"))
                }
            }
        }
        ordered.forEach { d ->
            val ownerName = store.ownerName(d.owner)
            Row(Modifier.fillMaxWidth().clickable { if (d.id in selected) selected.remove(d.id) else selected += d.id }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(d.id in selected, { if (it) selected += d.id else selected.remove(d.id) })
                Icon(d.kind.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.displayTitle)
                    if (!ownerName.isNullOrBlank()) Text(ownerName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (d.files.isEmpty()) Text(T("sin archivos", "no files"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(T("Primera página con la lista de documentos", "First page listing the documents"), Modifier.weight(1f)); Switch(cover, { cover = it })
        }
        Text(T("Se crea un solo PDF con las copias de todos los documentos elegidos.", "A single PDF is made with the copies of every chosen document."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ShareRow(enabled = selected.isNotEmpty()) {
            val list = ordered.filter { it.id in selected }
            SharePayload(if (list.size == 1) list[0].displayTitle else TF("{0} documentos", "{0} documents", list.size),
                list.joinToString("\n\n") { Sharing.documentText(it) }, Sharing.combinedPDF(ctx, list, store, cover))
        }
    }
}
