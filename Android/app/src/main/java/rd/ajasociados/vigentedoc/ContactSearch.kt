package rd.ajasociados.vigentedoc

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer

/** Un teléfono de la libreta de contactos (en modo «tarjetas», una fila por contacto aunque no tenga teléfono). */
data class PhoneEntry(val contactId: Long, val name: String, val label: String, val phone: String)

/** Lee la libreta de contactos del teléfono para el buscador. */
object ContactBook {
    fun canRead(ctx: Context) = ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun digits(s: String) = s.filter { it.isDigit() }.takeLast(10)

    /** Todos los teléfonos, ordenados por nombre (sin repetir el mismo número en un contacto). */
    fun phones(ctx: Context): List<PhoneEntry> = runCatching {
        ctx.contentResolver.query(Phone.CONTENT_URI,
            arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.TYPE, Phone.LABEL, Phone.NUMBER, Phone.IS_SUPER_PRIMARY),
            null, null, "${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC")?.use { c ->
            val seen = HashSet<String>()
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val number = c.getString(4)?.trim().orEmpty()
                    if (number.isEmpty() || !seen.add("$id/${digits(number)}")) continue
                    val label = runCatching { Phone.getTypeLabel(ctx.resources, c.getInt(2), c.getString(3)).toString() }.getOrDefault("")
                    add(PhoneEntry(id, c.getString(1)?.trim().orEmpty().ifEmpty { number }, label, number))
                }
            }
        }
    }.getOrNull().orEmpty()

    /** Una fila por contacto con su móvil (o su primer teléfono), para elegir una tarjeta completa. */
    fun cards(ctx: Context): List<PhoneEntry> = runCatching {
        val byId = phones(ctx).groupBy { it.contactId }
        ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null, null, "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1)?.trim().orEmpty()
                    if (name.isEmpty()) continue
                    val ps = byId[id].orEmpty()
                    val best = ps.firstOrNull { it.label == Phone.getTypeLabel(ctx.resources, Phone.TYPE_MOBILE, null).toString() } ?: ps.firstOrNull()
                    add(PhoneEntry(id, name, best?.label.orEmpty(), best?.phone.orEmpty()))
                }
            }
        }
    }.getOrNull().orEmpty()

    /** Minúsculas y sin acentos, para que «jose» encuentre «José». */
    fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun matches(e: PhoneEntry, query: String): Boolean {
        val q = fold(query.trim())
        if (q.isEmpty()) return true
        val name = fold(e.name)
        // Cada palabra escrita debe estar en el nombre («ana per» encuentra «Ana María Pérez»).
        if (q.split(' ').filter { it.isNotBlank() }.all { name.contains(it) }) return true
        val qd = q.filter { it.isDigit() }
        return qd.length >= 2 && e.phone.filter { it.isDigit() }.contains(qd)
    }
}

/**
 * Buscador de contactos dentro de la app: se escribe parte del nombre o del número y se marcan los que se quieran.
 * `multiple` = se pueden marcar varios; `cards` = una fila por contacto (para elegir tu propia tarjeta).
 * `onPick` recibe lo elegido (quien llama cierra el buscador); `onDismiss` = se canceló.
 * `added` marca los que ya están en la lista. `beforeSystemUi` se llama antes de abrir la ventana de permisos.
 */
@Composable
fun ContactSearchDialog(
    title: String,
    multiple: Boolean,
    onDismiss: () -> Unit,
    cards: Boolean = false,
    added: (PhoneEntry) -> Boolean = { false },
    beforeSystemUi: () -> Unit = {},
    onPick: (List<PhoneEntry>) -> Unit,
) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContactBook.canRead(ctx)) }
    var denied by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf<List<PhoneEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<PhoneEntry>() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; denied = !ok }
    LaunchedEffect(Unit) { if (!granted) { beforeSystemUi(); ask.launch(android.Manifest.permission.READ_CONTACTS) } }
    LaunchedEffect(granted) {
        if (granted) all = withContext(Dispatchers.IO) { if (cards) ContactBook.cards(ctx) else ContactBook.phones(ctx) }
    }
    val shown = remember(all, query) { all.orEmpty().filter { ContactBook.matches(it, query) } }
    val focus = remember { FocusRequester() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, T("Cancelar", "Cancel")) }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (multiple) Button(onClick = { onPick(selected.toList()) }, enabled = selected.isNotEmpty(),
                        modifier = Modifier.padding(end = 8.dp)) { Text(TF("Añadir ({0})", "Add ({0})", selected.size)) }
                }
                OutlinedTextField(query, { query = it },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
                    placeholder = { Text(T("Nombre o número", "Name or number")) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, T("Borrar", "Clear")) } },
                    singleLine = true, shape = CircleShape,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                LaunchedEffect(granted) { if (granted) runCatching { focus.requestFocus() } }
                when {
                    denied -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(T("Para buscar en tus contactos, permite el acceso a Contactos.", "To search your contacts, allow access to Contacts."))
                        Button(onClick = {
                            beforeSystemUi()
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                        }) { Text(T("Abrir ajustes de la app", "Open app settings")) }
                        OutlinedButton(onClick = { denied = false; beforeSystemUi(); ask.launch(android.Manifest.permission.READ_CONTACTS) }) {
                            Text(T("Volver a preguntar", "Ask again"))
                        }
                    }
                    all == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    shown.isEmpty() -> Text(
                        if (query.isBlank()) T("No hay contactos en este teléfono.", "There are no contacts on this phone.")
                        else TF("Ningún contacto coincide con «{0}».", "No contact matches “{0}”.", query.trim()),
                        Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        Text(if (multiple) T("Toca para marcar todos los que quieras.", "Tap to tick as many as you want.")
                             else T("Toca un contacto para elegirlo.", "Tap a contact to choose it."),
                            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(shown, key = { "${it.contactId}/${it.phone}" }) { e ->
                                val already = added(e)
                                val on = e in selected
                                Row(Modifier.fillMaxWidth().clickable(enabled = !already) {
                                    if (!multiple) onPick(listOf(e))
                                    else if (on) selected.remove(e) else selected.add(e)
                                }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Initial(e.name)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(e.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val sub = if (already) T("Ya está en tu lista", "Already on your list")
                                                  else listOf(e.label, e.phone).filter { it.isNotBlank() }.joinToString(" · ")
                                        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    when {
                                        already -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        multiple -> Checkbox(on, { if (it) selected.add(e) else selected.remove(e) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Initial(name: String) {
    val colors = listOf(0xFF1E7BE0, 0xFF14A3A3, 0xFFF08A24, 0xFF8E5BD8, 0xFF2E9E4F, 0xFFE5484D)
    val color = Color(colors[(name.hashCode() and 0x7fffffff) % colors.size])
    Box(Modifier.size(40.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(name.trim().firstOrNull()?.uppercase() ?: "?", color = Color.White, fontWeight = FontWeight.Bold)
    }
}
