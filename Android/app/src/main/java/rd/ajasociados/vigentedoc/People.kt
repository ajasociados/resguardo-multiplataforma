package rd.ajasociados.vigentedoc

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// Identidades: paridad con Apple/App/People.swift.
// Una fila por persona (tú y cada familiar). Al tocarla se abren todos sus documentos,
// uno debajo del otro, con sus datos, fotos o PDF y un botón para compartir cada uno.

/** Iniciales de hasta dos palabras del nombre (o "?" si está vacío). */
fun personInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
    return if (parts.isEmpty()) "?" else parts.map { it.first().uppercaseChar() }.joinToString("")
}

/** Filtra y ordena los documentos de una persona (null = usuario + dueños desconocidos) por categoría y título. */
fun sortDocumentsForOwner(
    documents: List<PersonalDocument>,
    owner: String?,
    memberIds: Set<String>,
): List<PersonalDocument> {
    val order = DocCategory.entries.withIndex().associate { (i, c) -> c to i }
    return documents
        .filter { d -> if (owner == null) d.owner == null || d.owner !in memberIds else d.owner == owner }
        .sortedWith(compareBy<PersonalDocument>({ order[it.kind.category] ?: 0 }, { it.displayTitle.lowercase(Lang.locale) }))
}

/** Fila de una persona: iniciales, nombre, parentesco, conteos y alerta de vencimiento. */
@Composable
fun PersonRow(
    store: DocStore,
    owner: String?,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val list = store.documentsOf(owner)
    val name = store.fullNameOf(owner)
    val relation = if (owner == null) T("Yo", "Me") else store.members.firstOrNull { it.id == owner }?.relation.orEmpty()
    val expired = list.count { it.status == Validity.EXPIRED }
    val soon = list.count { it.status == Validity.RENEW_SOON || it.status == Validity.SOON }
    var menu by remember { mutableStateOf(false) }

    val avatarBrush = if (owner == null) {
        Brush.linearGradient(listOf(Brand.blue, Color(0xFF1468C4)))
    } else {
        Brush.linearGradient(listOf(Color(0xFF009688), Color(0xFF00695C)))
    }

    Row(
        Modifier
            .fillMaxWidth()
            .panel()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(avatarBrush),
            contentAlignment = Alignment.Center,
        ) {
            Text(personInitials(name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val docCountText = if (list.size == 1) T("1 documento", "1 document") else TF("{0} documentos", "{0} documents", list.size)
            val subtitle = buildList {
                if (relation.isNotBlank()) add(relation)
                add(docCountText)
                if (expired > 0) add(TF("{0} vencido(s)", "{0} expired", expired))
                if (soon > 0) add(TF("{0} por vencer", "{0} expiring", soon))
            }.joinToString(" · ")
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (expired > 0) {
            Icon(Validity.EXPIRED.icon, Validity.EXPIRED.title, tint = Validity.EXPIRED.color, modifier = Modifier.padding(end = 4.dp))
        } else if (soon > 0) {
            Icon(Validity.RENEW_SOON.icon, Validity.RENEW_SOON.title, tint = Validity.SOON.color, modifier = Modifier.padding(end = 4.dp))
        }
        if (onEdit != null || onDelete != null) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, T("Opciones", "Options"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(menu, { menu = false }) {
                    onEdit?.let {
                        DropdownMenuItem(
                            text = { Text(T("Cambiar nombre o parentesco", "Change name or relation")) },
                            leadingIcon = { Icon(Icons.Filled.Edit, null) },
                            onClick = { menu = false; it() },
                        )
                    }
                    onDelete?.let {
                        DropdownMenuItem(
                            text = { Text(TF("Borrar a {0}", "Delete {0}", store.members.firstOrNull { m -> m.id == owner }?.shortName ?: name)) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Validity.EXPIRED.color) },
                            onClick = { menu = false; it() },
                        )
                    }
                }
            }
        } else {
            Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Pantalla completa con todos los documentos de una persona, uno debajo del otro, y botón «Compartir» por documento. */
@Composable
fun PersonDocumentsDialog(store: DocStore, owner: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var editing by remember(owner) { mutableStateOf<PersonalDocument?>(null) }
    var deleting by remember(owner) { mutableStateOf<PersonalDocument?>(null) }
    var sharingDoc by remember(owner) { mutableStateOf<PersonalDocument?>(null) }
    var nfcDoc by remember(owner) { mutableStateOf<PersonalDocument?>(null) }

    // Al abrir la persona, fijamos el perfil activo igual que en iOS (.onAppear { docs.current = owner }).
    LaunchedEffect(owner) { store.current = owner }

    val items = store.documentsOf(owner)
    val title = store.fullNameOf(owner)

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding()) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, T("Volver", "Back")) }
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                    IconButton(onClick = { editing = store.newDocument(owner = owner) }) {
                        Icon(Icons.Filled.Add, T("Añadir documento", "Add document"), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (items.isEmpty()) {
                        item { EmptyDocuments { editing = store.newDocument(it, owner) } }
                    }
                    items(items, key = { it.id }) { d ->
                        PersonDocumentCard(
                            store = store,
                            doc = d,
                            onEdit = { editing = d },
                            onDelete = { deleting = d },
                            onShare = { sharingDoc = d },
                            onNfc = { nfcDoc = d },
                        )
                    }
                    if (items.isNotEmpty()) {
                        item {
                            EmptyDocuments(
                                compact = true,
                                other = { editing = store.newDocument(owner = owner) },
                            ) { editing = store.newDocument(it, owner) }
                        }
                    }
                }
            }
        }
    }

    editing?.let { d -> DocumentEditor(store, d) { editing = null } }
    deleting?.let { d ->
        Confirm(
            T("¿Borrar este documento?", "Delete this document?"),
            T("Se borran también sus fotos y archivos.", "Its photos and files are deleted too."),
            onYes = { store.delete(d); deleting = null },
            onDismiss = { deleting = null },
        )
    }
    sharingDoc?.let { d ->
        AlertDialog(
            onDismissRequest = { sharingDoc = null },
            title = { Text(TF("Compartir {0}", "Share {0}", d.displayTitle)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(T("Se envía en PDF con sus datos y archivos.", "Sent as a PDF with its details and files."), style = MaterialTheme.typography.bodySmall)
                    ShareRow { Sharing.documentPayload(ctx, d, store) }
                }
            },
            confirmButton = { TextButton(onClick = { sharingDoc = null }) { Text(T("Cerrar", "Close")) } },
        )
    }
    nfcDoc?.let { d -> NfcSendDialog(store, d) { nfcDoc = null } }
}

@Composable
private fun PersonDocumentCard(
    store: DocStore,
    doc: PersonalDocument,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onNfc: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(doc.kind.category.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(doc.kind.category.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreHoriz, T("Editar o borrar", "Edit or delete"), tint = Brand.blue)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(T("Editar", "Edit")) }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(T("Compartir por NFC", "Share via NFC")) }, leadingIcon = { Icon(Icons.Filled.Nfc, null) }, onClick = { menu = false; onNfc() })
                    DropdownMenuItem(
                        text = { Text(T("Borrar", "Delete"), color = Validity.EXPIRED.color) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Validity.EXPIRED.color) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }

        if (doc.holder != null || doc.kind == DocKind.PASSPORT) {
            DocumentTemplate(store, doc)
        }

        Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(doc.kind.icon, null, tint = doc.kind.category.color)
                Spacer(Modifier.width(8.dp))
                Text(doc.displayTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (doc.expiry != null) StatusPill(doc.status)
            }
            @Composable fun line(label: String, value: String) = Row {
                Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, fontWeight = FontWeight.SemiBold)
            }
            if (doc.number.isNotBlank()) line(T("Número", "Number"), doc.number)
            if (doc.issuer.isNotBlank()) line(T("Emitido por", "Issued by"), doc.issuer)
            doc.issued?.let { line(T("Emitido", "Issued"), longDate(it)) }
            doc.expiry?.let { line(if (doc.status == Validity.EXPIRED) T("Venció", "Expired") else T("Vence", "Expires"), "${longDate(it)} (${shortDays(it)})") }
            if (doc.notes.isNotBlank()) Text(doc.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (doc.files.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    T("Este documento no tiene fotos ni archivos.", "This document has no photos or files."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onEdit) { Text(T("Añadir", "Add")) }
            }
        } else {
            doc.files.forEach { f ->
                pages(store, f).forEach { bmp ->
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White))
                }
            }
        }

        if (doc.files.isNotEmpty() || doc.number.isNotBlank()) {
            Button(
                onClick = onShare,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Brand.blue.copy(alpha = 0.14f),
                    contentColor = Brand.blue,
                ),
            ) {
                Icon(Icons.Filled.Share, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(TF("Compartir {0}", "Share {0}", doc.displayTitle), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
