package rd.ajasociados.vigentedoc

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.nfc.tech.IsoDep
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

// ---------- Plantilla del documento (pasaporte / tarjeta) ----------

private fun docDate(ms: Long) = dayOf(ms).format(DateTimeFormatter.ofPattern("dd MMM yyyy", Lang.locale)).uppercase(Lang.locale).replace(".", "")

/** Muestra el documento con su diseño: pasaporte (página de datos) o tarjeta, con la foto del chip o una silueta. */
@Composable
fun DocumentTemplate(store: DocStore, d: PersonalDocument) {
    val h = d.holder
    val passport = d.kind == DocKind.PASSPORT
    val photo: Bitmap? = remember(h?.photo) { h?.photo?.let { runCatching { BitmapFactory.decodeFile(store.file(it).path) }.getOrNull() } }
    val paper = Color(0xFFF5F0E4); val ink = Color(0xFF1E2430); val soft = Color(0xFF6B6656)
    val band = if (passport) Color(0xFF5E1B2C) else Brand.navy
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(paper)) {
        Row(Modifier.fillMaxWidth().background(band).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (passport) T("PASAPORTE", "PASSPORT") else d.kind.title.uppercase(Lang.locale), color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                val country = h?.issuingState?.let(::countryName).orEmpty().ifBlank { d.issuer }
                if (country.isNotBlank()) Text(country.uppercase(Lang.locale), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
            }
            Icon(if (passport) Icons.Filled.Public else d.kind.icon, null, tint = Color(0xFFE8C77A))
        }
        Row(Modifier.padding(12.dp)) {
            Box(Modifier.width(96.dp).aspectRatio(0.78f).clip(RoundedCornerShape(6.dp)).background(Color(0xFFDAD3C2)), contentAlignment = Alignment.Center) {
                if (photo != null) Image(photo.asImageBitmap(), T("Foto del titular", "Holder photo"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Filled.Person, T("Sin foto", "No photo"), tint = Color(0xFFA59D88), modifier = Modifier.size(64.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                @Composable fun field(label: String, value: String?) {
                    if (value.isNullOrBlank()) return
                    Column {
                        Text(label.uppercase(Lang.locale), color = soft, fontSize = 9.sp, letterSpacing = 0.5.sp)
                        Text(value, color = ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                field(T("Apellidos", "Surname"), h?.surname)
                field(T("Nombres", "Given names"), h?.givenNames)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    field(T("Nacionalidad", "Nationality"), h?.nationality)
                    field(T("Sexo", "Sex"), h?.sex)
                }
                field(T("Fecha de nacimiento", "Date of birth"), h?.birthDate?.let(::docDate))
                field(T("Lugar de nacimiento", "Place of birth"), h?.placeOfBirth)
                field(if (passport) T("Pasaporte No.", "Passport No.") else T("Número", "Number"), d.number)
                field(T("No. personal", "Personal No."), h?.personalNumber)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    field(T("Expedición", "Issued"), d.issued?.let(::docDate))
                    field(T("Vencimiento", "Expiry"), d.expiry?.let(::docDate))
                }
                field(T("Autoridad", "Authority"), h?.authority?.ifBlank { null } ?: d.issuer.takeIf { h == null })
            }
        }
        if (h != null) Row(Modifier.fillMaxWidth().background(Color(0xFFE9E2D0)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (h.fromChip) Icons.Filled.Nfc else Icons.Filled.DocumentScanner, null, tint = soft, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (h.fromChip) T("Datos y foto leídos del chip del documento", "Details and photo read from the document's chip")
                 else T("Datos leídos de la zona MRZ", "Details read from the MRZ"), color = soft, style = MaterialTheme.typography.labelSmall)
        }
    }
}

// ---------- Compartir por NFC ----------

@Composable
fun NfcSendDialog(store: DocStore, d: PersonalDocument, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    var state by remember { mutableStateOf(NfcShare.state(ctx)) }
    val canEmulate = remember { NfcShare.canEmulate(ctx) }
    var left by remember { mutableIntStateOf(NfcShare.SECONDS) }
    var ready by remember { mutableStateOf(false) }
    var skipped by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); state = NfcShare.state(ctx) } }
    LaunchedEffect(state, round) {
        if (state != NfcShare.State.READY || !canEmulate) return@LaunchedEffect
        val (bytes, note) = withContext(Dispatchers.IO) { NfcShare.encode(store, d) }
        skipped = note.skippedImage
        NfcShare.arm(bytes); ready = true; left = NfcShare.SECONDS
        while (left > 0 && !NfcShare.sent) { delay(1000); left-- }
        if (!NfcShare.sent) NfcShare.disarm()
    }
    // Mientras se comparte, Resguardo tiene prioridad para responder por NFC.
    DisposableEffect(activity) {
        val emu = runCatching { CardEmulation.getInstance(NfcAdapter.getDefaultAdapter(ctx)) }.getOrNull()
        if (activity != null && emu != null) runCatching { emu.setPreferredService(activity, ComponentName(ctx, ResguardoHceService::class.java)) }
        onDispose {
            NfcShare.disarm()
            if (activity != null && emu != null) runCatching { emu.unsetPreferredService(activity) }
        }
    }
    val sent = NfcShare.sent && ready
    AlertDialog(onDismissRequest = onClose,
        icon = { Icon(if (sent) Icons.Filled.CheckCircle else Icons.Filled.Nfc, null, Modifier.size(40.dp), tint = if (sent) Brand.green else MaterialTheme.colorScheme.primary) },
        title = { Text(if (sent) T("Enviado", "Sent") else T("Compartir por NFC", "Share via NFC")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(d.displayTitle + (d.holder?.fullName?.let { " · $it" } ?: ""), fontWeight = FontWeight.Bold)
                when {
                    state == NfcShare.State.NONE || !canEmulate -> NoNfc(T("Este teléfono no puede compartir por NFC.", "This phone can't share via NFC."))
                    state == NfcShare.State.OFF -> NoNfc(T("El NFC está apagado.", "NFC is off."))
                    sent -> Text(T("El otro teléfono recibió el documento.", "The other phone received the document."))
                    left == 0 -> Text(T("Se acabó el tiempo. Vuelve a intentarlo cuando el otro teléfono esté listo.", "Time's up. Try again when the other phone is ready."))
                    else -> {
                        Text(T("Junta la parte trasera de este teléfono con la del otro. En el otro: Resguardo › Documentos › «Recibir por NFC».",
                            "Put the back of this phone against the other one. On the other: Resguardo › Documents › “Receive via NFC”."))
                        Text(T("Mantén esta pantalla abierta y el teléfono desbloqueado.", "Keep this screen open and the phone unlocked."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator({ left / NfcShare.SECONDS.toFloat() }, Modifier.fillMaxWidth())
                        Text(TF("Se deja de compartir en {0} s", "Stops sharing in {0} s", left), style = MaterialTheme.typography.labelSmall)
                        Text(if (skipped) T("Se envían los datos y la foto del titular; la imagen del documento no cabe por NFC.",
                            "The details and holder photo are sent; the document image is too big for NFC.")
                            else T("Se envían los datos, la foto del titular y una imagen reducida del documento (sin los PDF).",
                            "The details, holder photo and a reduced image of the document are sent (no PDFs)."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            when {
                state == NfcShare.State.OFF -> TextButton(onClick = { AppLock.pickerOpen(); ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text(T("Activar NFC", "Turn on NFC")) }
                left == 0 && !sent -> TextButton(onClick = { ready = false; left = NfcShare.SECONDS; round++ }) { Text(T("Otra vez", "Again")) }
                else -> TextButton(onClick = onClose) { Text(if (sent) "OK" else T("Cancelar", "Cancel")) }
            }
        },
        dismissButton = {
            if (state != NfcShare.State.READY || !canEmulate) TextButton(onClick = { onClose(); Sharing.more(ctx, Sharing.documentPayload(ctx, d, store)) }) {
                Text(T("Compartir de otra forma", "Share another way"))
            }
        })
}

@Composable
private fun NoNfc(text: String) {
    Text(text)
    Text(T("Puedes enviarlo como PDF por WhatsApp o correo, o enviar el perfil completo (⋯ › Enviar el perfil).",
        "You can send it as a PDF via WhatsApp or email, or send the whole profile (⋯ › Send the profile)."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------- Recibir por NFC ----------

@Composable
fun NfcReceiveDialog(store: DocStore, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    var state by remember { mutableStateOf(NfcShare.state(ctx)) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var incoming by remember { mutableStateOf<NfcShare.Incoming?>(null) }
    LaunchedEffect(Unit) { while (true) { delay(1000); state = NfcShare.state(ctx) } }
    val main = ContextCompat.getMainExecutor(ctx)
    ReaderMode(activity, state == NfcShare.State.READY && incoming == null) { tag ->
        val iso = IsoDep.get(tag) ?: return@ReaderMode
        main.execute { error = null; progress = 0f }
        val result = runCatching { NfcShare.receive(iso) { p -> main.execute { progress = p } } }
        main.execute {
            progress = null
            val inc = result.getOrNull()?.let(NfcShare::decode)
            if (inc != null) incoming = inc
            else error = T("No se pudo recibir. Mantén los teléfonos juntos hasta que termine, y revisa que el otro tenga abierto «Compartir por NFC».",
                "Couldn't receive. Keep the phones together until it finishes, and check the other one has “Share via NFC” open.")
        }
    }
    val inc = incoming
    AlertDialog(onDismissRequest = onClose,
        icon = { Icon(if (inc != null) Icons.Filled.Inventory2 else Icons.Filled.Nfc, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) },
        title = { Text(if (inc != null) T("¿Guardar este documento?", "Save this document?") else T("Recibir por NFC", "Receive via NFC")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    inc != null -> {
                        val photo = remember(inc) { inc.photo }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(56.dp, 72.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                                if (photo != null) Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else Icon(inc.doc.kind.icon, null)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(inc.doc.displayTitle, fontWeight = FontWeight.Bold)
                                inc.doc.holder?.fullName?.takeIf { it.isNotBlank() }?.let { Text(it) }
                                if (inc.doc.number.isNotBlank()) Text(inc.doc.number, fontFamily = FontFamily.Monospace)
                                inc.doc.expiry?.let { Text(T("Vence ", "Expires ") + longDate(it), style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                        Text(TF("Se guardará en el perfil de {0}.", "It will be saved in {0}'s profile.", store.currentShortName),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state == NfcShare.State.NONE -> NoNfc(T("Este teléfono no tiene NFC.", "This phone has no NFC."))
                    state == NfcShare.State.OFF -> NoNfc(T("El NFC está apagado.", "NFC is off."))
                    else -> {
                        Text(T("En el otro teléfono abre el documento y toca «Compartir por NFC». Luego junta las partes traseras de los dos teléfonos.",
                            "On the other phone open the document and tap “Share via NFC”. Then put the backs of both phones together."))
                        progress?.let {
                            Text(T("Recibiendo… no separes los teléfonos", "Receiving… keep the phones together"))
                            LinearProgressIndicator({ it }, Modifier.fillMaxWidth())
                        }
                        error?.let { Text(it, color = Validity.EXPIRED.color) }
                    }
                }
            }
        },
        confirmButton = {
            when {
                inc != null -> TextButton(onClick = { NfcShare.save(store, inc); onClose() }) { Text(T("Guardar", "Save")) }
                state == NfcShare.State.OFF -> TextButton(onClick = { AppLock.pickerOpen(); ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text(T("Activar NFC", "Turn on NFC")) }
                else -> TextButton(onClick = onClose) { Text(T("Cerrar", "Close")) }
            }
        },
        dismissButton = { if (inc != null) TextButton(onClick = onClose) { Text(T("Descartar", "Discard")) } })
}
