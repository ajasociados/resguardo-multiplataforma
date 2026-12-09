package rd.ajasociados.vigentedoc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(store: DocStore) {
    val ctx = LocalContext.current
    val profile = store.current
    var i by remember(profile) { mutableStateOf(store.info) }
    var editContact by remember { mutableStateOf<EmergencyContact?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    // Se guarda al escribir (sin botón Guardar).
    LaunchedEffect(profile, i) { if (i != store.info) { kotlinx.coroutines.delay(400); store.setInfo(profile, i); store.save() } }
    var searchContacts by remember { mutableStateOf(false) }
    val fill = rememberAutoFill(store) { info, added ->
        i = info; store.setInfo(profile, info)
        added.forEach { store.upsert(it) }
        store.save()
    }
    var offerFill by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val p = Notifier.prefs(ctx)
        if (!p.getBoolean("autofill.offered", false) && store.isMe && store.info.fullName.isBlank()) { p.edit().putBoolean("autofill.offered", true).apply(); offerFill = true }
        else if (store.isMe && ProfileImport.autoEnabled(ctx)) fill.auto()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle(if (store.isMe) T("Mi ficha", "My info") else TF("Ficha de {0}", "{0}'s info", store.currentShortName))
        ProfileBar(store)
        AutoFillSection(store, fill)
        SectionLabel(T("Datos personales", "Personal details"))
        Field(i.fullName, T("Nombre completo", "Full name")) { i = i.copy(fullName = it) }
        Field(i.idNumber, T("Cédula / número de identidad", "ID number")) { i = i.copy(idNumber = it) }
        Field(i.nationality, T("Nacionalidad", "Nationality")) { i = i.copy(nationality = it) }
        OptionalDateField(T("Fecha de nacimiento", "Date of birth"), i.birthDate) { i = i.copy(birthDate = it) }
        Field(i.phone, T("Teléfono", "Phone")) { i = i.copy(phone = it) }
        Field(i.email, T("Correo electrónico", "Email")) { i = i.copy(email = it) }
        Field(i.address, T("Dirección", "Address"), singleLine = false) { i = i.copy(address = it) }

        SectionLabel(T("Salud", "Health"))
        Text(T("Tipo de sangre", "Blood type"))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("O+", "O-", "A+", "A-", "B+", "B-", "AB+", "AB-").forEach { b ->
                FilterChip(i.bloodType == b, { i = i.copy(bloodType = if (i.bloodType == b) "" else b) }, label = { Text(b) })
            }
        }
        Text(T("Sexo", "Sex"))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(T("Femenino", "Female"), T("Masculino", "Male"), T("Otro", "Other")).forEach { x ->
                FilterChip(i.sex == x, { i = i.copy(sex = if (i.sex == x) "" else x) }, label = { Text(x) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Field(i.height, T("Estatura", "Height")) { i = i.copy(height = it) } }
            Box(Modifier.weight(1f)) { Field(i.weight, T("Peso", "Weight")) { i = i.copy(weight = it) } }
        }
        Field(i.allergies, T("Alergias", "Allergies"), singleLine = false) { i = i.copy(allergies = it) }
        Field(i.medications, T("Medicamentos", "Medications"), singleLine = false) { i = i.copy(medications = it) }
        Field(i.conditions, T("Condiciones médicas", "Medical conditions"), singleLine = false) { i = i.copy(conditions = it) }

        SectionLabel(T("Contactos de emergencia", "Emergency contacts") + if (store.contacts.isEmpty()) "" else " (${store.contacts.size})")
        store.contacts.forEach { c ->
            Row(Modifier.fillMaxWidth().panel().clickable { editContact = c }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontWeight = FontWeight.SemiBold)
                    Text(listOf(c.relation, c.phone).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (c.phone.isNotBlank()) FilledIconButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + c.phone.filter { it.isDigit() || it == '+' })))
                }, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2E9E4F))) { Icon(Icons.Filled.Call, T("Llamar", "Call"), tint = Color.White) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { searchContacts = true }, Modifier.weight(1f)) {
                Icon(Icons.Filled.Search, null); Spacer(Modifier.width(6.dp)); Text(T("Buscar en mis contactos", "Search my contacts"), maxLines = 1)
            }
            OutlinedButton(onClick = { editContact = EmergencyContact() }) { Icon(Icons.Filled.Add, T("Añadir manualmente", "Add manually")) }
        }

        SectionLabel(T("Notas", "Notes"))
        Field(i.notes, T("Otra información importante", "Other important information"), singleLine = false) { i = i.copy(notes = it) }

        SectionLabel(T("Ficha de emergencia", "Emergency card"))
        Text(T("Tu nombre, datos de salud y contactos, para mandarla a un familiar o imprimirla.",
            "Your name, health details and contacts, to send to a relative or print."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ShareRow(enabled = i.fullName.isNotBlank() || store.contacts.isNotEmpty()) { emergencyCard(ctx, i, store.contacts) }

        TextButton(onClick = { confirmClear = true }, colors = ButtonDefaults.textButtonColors(contentColor = Validity.EXPIRED.color)) {
            Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text(if (store.isMe) T("Borrar mis datos personales", "Delete my personal details") else TF("Borrar los datos de {0}", "Delete {0}'s details", store.currentShortName))
        }
    }
    editContact?.let { c -> ContactDialog(store, c) { editContact = null } }
    if (searchContacts) ContactSearchDialog(T("Contactos de emergencia", "Emergency contacts"), multiple = true,
        onDismiss = { searchContacts = false }, beforeSystemUi = { AppLock.pickerOpen() },
        added = { e -> store.contacts.any { ProfileImport.digits(it.phone) == ProfileImport.digits(e.phone) } }) { picked ->
        searchContacts = false
        picked.forEach { e -> store.upsert(EmergencyContact(name = e.name, phone = e.phone)) }
    }
    fill.message?.let { m ->
        AlertDialog(onDismissRequest = { fill.message = null }, title = { Text(if (store.isMe) T("Mi ficha", "My info") else TF("Ficha de {0}", "{0}'s info", store.currentShortName)) },
            text = { Text(m) }, confirmButton = { TextButton(onClick = { fill.message = null }) { Text("OK") } })
    }
    if (offerFill) AlertDialog(onDismissRequest = { offerFill = false }, title = { Text(T("Completa tu ficha", "Fill in your details")) },
        text = { Text(T("Puedo tomar tus datos de tu tarjeta de contacto para no escribirlos a mano.",
            "I can take your details from your contact card so you don't have to type them.")) },
        confirmButton = { TextButton(onClick = { offerFill = false; fill.all() }) { Text(T("Completar ahora", "Fill in now")) } },
        dismissButton = { TextButton(onClick = { offerFill = false }) { Text(T("Ahora no", "Not now")) } })
    if (confirmClear) Confirm(if (store.isMe) T("¿Borrar todos tus datos personales?", "Delete all your personal details?") else TF("¿Borrar los datos de {0}?", "Delete {0}'s details?", store.currentShortName),
        T("Tus contactos de emergencia y documentos no se borran.", "Your emergency contacts and documents are kept."),
        onYes = { i = PersonalInfo(fullName = store.currentMember?.name ?: ""); store.setInfo(profile, i); store.save() }, onDismiss = { confirmClear = false })
}

private fun emergencyCard(ctx: Context, i: PersonalInfo, contacts: List<EmergencyContact>): SharePayload {
    val lines = mutableListOf<String>()
    fun add(label: String, v: String) { if (v.isNotBlank()) lines += "$label: $v" }
    add(T("Nombre", "Name"), i.fullName); add(T("Identidad", "ID"), i.idNumber); add(T("Nacionalidad", "Nationality"), i.nationality)
    i.birthDate?.let { add(T("Nacimiento", "Born"), longDate(it)) }
    add(T("Teléfono", "Phone"), i.phone); add(T("Dirección", "Address"), i.address); add(T("Tipo de sangre", "Blood type"), i.bloodType)
    add(T("Sexo", "Sex"), i.sex); add(T("Estatura", "Height"), i.height); add(T("Peso", "Weight"), i.weight)
    add(T("Alergias", "Allergies"), i.allergies); add(T("Medicamentos", "Medications"), i.medications); add(T("Condiciones médicas", "Medical conditions"), i.conditions)
    if (contacts.isNotEmpty()) {
        lines += ""; lines += T("Contactos de emergencia", "Emergency contacts") + ":"
        contacts.forEach { c -> lines += "• " + listOf(c.name, c.relation, c.phone).filter { it.isNotBlank() }.joinToString(" · ") }
    }
    val title = T("Ficha de emergencia", "Emergency card")
    val body = lines.joinToString("\n")
    return SharePayload(title + if (i.fullName.isBlank()) "" else " · ${i.fullName}", "$title\n$body", Sharing.textPDF(ctx, title, body))
}

@Composable
private fun ContactDialog(store: DocStore, original: EmergencyContact, onClose: () -> Unit) {
    var c by remember { mutableStateOf(original) }
    var search by remember { mutableStateOf(false) }
    FullDialog(T("Contacto de emergencia", "Emergency contact"), onClose, { store.upsert(c); onClose() }, saveEnabled = c.name.isNotBlank() || c.phone.isNotBlank()) {
        Field(c.name, T("Nombre", "Name")) { c = c.copy(name = it) }
        Field(c.phone, T("Teléfono", "Phone")) { c = c.copy(phone = it) }
        Field(c.relation, T("Parentesco (ej. madre, pareja)", "Relationship (e.g. mother, partner)")) { c = c.copy(relation = it) }
        OutlinedButton(onClick = { search = true }, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Search, null); Spacer(Modifier.width(6.dp)); Text(T("Buscar en mis contactos", "Search my contacts"))
        }
        if (store.contacts.any { it.id == c.id }) TextButton(onClick = { store.delete(c); onClose() },
            colors = ButtonDefaults.textButtonColors(contentColor = Validity.EXPIRED.color)) {
            Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text(T("Borrar contacto", "Delete contact"))
        }
    }
    if (search) ContactSearchDialog(T("Contacto de emergencia", "Emergency contact"), multiple = false,
        onDismiss = { search = false }, beforeSystemUi = { AppLock.pickerOpen() }) { picked ->
        search = false
        picked.firstOrNull()?.let { p -> c = c.copy(name = p.name, phone = p.phone) }
    }
}

// ---------- Completar automáticamente ----------

class AutoFill(val all: () -> Unit, val card: () -> Unit, val auto: () -> Unit = {}) {
    var message by mutableStateOf<String?>(null)
}

/** Tú: tu tarjeta de Contactos (la «Yo» del teléfono si tiene datos; si no, la eliges).
 *  Un familiar: solo su tarjeta. Los datos se aplican con `apply`.
 *  (Health Connect no se usa: Google Play exige cuenta de organización a las apps con funciones de salud.) */
@Composable
private fun rememberAutoFill(store: DocStore, onApply: (PersonalInfo, List<EmergencyContact>) -> Unit): AutoFill {
    val ctx = LocalContext.current
    val apply by rememberUpdatedState(onApply)
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf(ProfileImport.Result()) }
    lateinit var state: AutoFill

    fun finish() { state.message = ProfileImport.summary(result) }

    fun fromCard(id: Long?) {
        if (id != null && store.isMe) ProfileImport.rememberCard(ctx, id)
        val r = result
        val info = ProfileImport.fillFromCard(ctx, id, store.info, store.contacts, r, relatives = store.isMe)
        apply(info, r.contacts.toList())
        finish()
    }
    var pickingCard by remember { mutableStateOf(false) }
    if (pickingCard) ContactSearchDialog(if (store.isMe) T("Elige tu tarjeta", "Choose your card") else TF("Tarjeta de {0}", "{0}'s card", store.currentShortName), multiple = false, cards = true,
        onDismiss = { pickingCard = false; finish() }, beforeSystemUi = { AppLock.pickerOpen() }) { picked ->
        pickingCard = false
        picked.firstOrNull()?.let { fromCard(it.contactId) } ?: finish()
    }
    fun cardStep() {
        if (store.isMe && ProfileImport.profileHasDetails(ctx)) { fromCard(null); return }
        pickingCard = true
    }
    val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) cardStep() else {
            result.notes += T("Sin permiso de Contactos no puedo leer la tarjeta. Puedes darlo en Ajustes › Apps › Resguardo › Permisos.",
                "Without Contacts permission I can't read the card. You can allow it in Settings › Apps › Resguardo › Permissions.")
            finish()
        }
    }
    fun start() {
        result = ProfileImport.Result()
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) cardStep()
        else { AppLock.pickerOpen(); contactsPerm.launch(android.Manifest.permission.READ_CONTACTS) }
    }
    fun autoRun() {
        scope.launch {
            val (info, r) = ProfileImport.autoFill(ctx, store.info, store.contacts)
            apply(info, r.contacts.toList())
            if (r.filled.isNotEmpty() || r.contacts.isNotEmpty())
                state.message = ProfileImport.summary(r) + "\n\n" + T("Puedes cambiar o borrar lo que quieras. Esto se hace solo cada vez que abres Mi ficha; se apaga aquí arriba.",
                    "You can change or delete anything. This happens on its own each time you open My info; turn it off above.")
        }
    }
    state = remember { AutoFill(all = { start() }, card = { start() }, auto = { autoRun() }) }
    return state
}

@Composable
private fun AutoFillSection(store: DocStore, fill: AutoFill) {
    val ctx = LocalContext.current
    SectionLabel(T("Completar automáticamente", "Fill in automatically"))
    if (store.isMe) {
        OutlinedButton(onClick = fill.all, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.ContactPage, null); Spacer(Modifier.width(6.dp))
            Text(T("Desde mi tarjeta de contacto", "From my contact card"))
        }
        var auto by remember { mutableStateOf(ProfileImport.autoEnabled(ctx)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(T("Cada vez que abro Mi ficha", "Every time I open My info"), fontWeight = FontWeight.SemiBold)
                Text(T("Al abrir Mi ficha se vuelve a leer tu tarjeta y se añaden como contactos de emergencia tus familiares (Mamá, Papá, tu pareja…) y favoritos. Si borras uno, no vuelve.",
                    "When you open My info, your card is read again and your relatives (Mom, Dad, your partner…) and favorites are added as emergency contacts. If you delete one, it doesn't come back."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Switch(auto, { auto = it; ProfileImport.setAutoEnabled(ctx, it) })
        }
        Text(T("Elige tu propia tarjeta en Contactos: se copian nombre, teléfono, correo, cumpleaños y dirección, y tus familiares de la tarjeta pasan a contactos de emergencia.",
            "Choose your own card in Contacts: name, phone, email, birthday and address are copied, and the relatives on your card become emergency contacts."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        OutlinedButton(onClick = fill.card, Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.ContactPage, null); Spacer(Modifier.width(6.dp))
            Text(TF("Desde la tarjeta de {0} en Contactos", "From {0}'s card in Contacts", store.currentShortName))
        }
        Text(T("Se copian nombre, teléfono, correo, cumpleaños y dirección.", "Name, phone, email, birthday and address are copied."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
